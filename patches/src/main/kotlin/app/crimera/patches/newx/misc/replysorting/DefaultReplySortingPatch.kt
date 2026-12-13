/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.replysorting

import app.crimera.patches.newx.misc.inlineactions.argumentRegister
import app.crimera.patches.newx.misc.inlineactions.normalControlFlowSuccessors
import app.crimera.patches.newx.misc.inlineactions.provesParameterValue
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.newx.misc.inlineactions.reachableIndicesFrom
import app.crimera.patches.common.OBJECT_MOVE_OPCODES
import app.crimera.patches.common.destinationRegisterOrNull
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.Groups
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.group
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.singleChoice
import app.crimera.patches.settings.toggle
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.REPLY_SORTING_RESOLVER_DESCRIPTOR
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.resolveIntegerLiteralOnCurrentPath
import app.crimera.patches.common.scopedMatchAllOrNull
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private fun isRelevanceSget(instruction: Instruction): Boolean {
    if (instruction.opcode != Opcode.SGET_OBJECT) return false
    val field = instruction.getReference<FieldReference>() ?: return false
    return field.name == "Relevance" && field.type == field.definingClass
}

private const val ENUM_DESCRIPTOR = "Ljava/lang/Enum;"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"

/** Kotlin coroutine StateFlow factories; the PostDetail InstanceKeeper stores the flow built here. */
private const val FLOW_PACKAGE = "Lkotlinx/coroutines/flow/"

/** A `Relevance` read of the resolved enum, with the register that holds its value after the read. */
internal data class ReplySortingSeed(val index: Int, val register: Int)

/** A resolved insertion to run after every resolver has finished. Applied in descending [index]. */
private class PlannedReplySortingHook(val index: Int, val applyHook: () -> Unit)

/**
 * Replaces the resolved `Relevance` seed in [register] with the configured default ranking mode
 * after [sgetIndex]. The register keeps its original type, so the consuming instruction range is
 * unchanged.
 */
internal fun MutableMethod.insertReplySortingDefault(
    sgetIndex: Int,
    register: Int,
    enumClass: String,
) {
    insertHook(
        index = sgetIndex + 1,
        // The old plain insertion left any incoming label on the instruction behind the seed, so a
        // branch that targeted it kept skipping the rewrite. Keep that policy rather than making
        // those paths run the hook.
        relocateBranchTargets = false,
    ) {
        constClass(register, enumClass)
        invokeStatic(
            methodReference(
                "$REPLY_SORTING_RESOLVER_DESCRIPTOR->getEnumDefault(Ljava/lang/Class;)Ljava/lang/Object;",
            ),
            register,
        )
        moveResult(register, "Ljava/lang/Object;")
        checkCast(register, enumClass)
    }
}

/**
 * True when the value that [seedRegister] holds after [seedIndex] is proven, on every path, to be
 * the argument of an invoke that [accepts] at that parameter. Branch joins, clobbers and copies made
 * on only some paths fail the proof, so a moved or shadowed register cannot stand in for the seed.
 */
private fun Method.seedFlowsIntoInvoke(
    seedIndex: Int,
    seedRegister: Int,
    accepts: (MethodReference, Int) -> Boolean,
): Boolean {
    val code = implementation?.instructions?.toList() ?: return false
    return code.withIndex().any { (index, instruction) ->
        val reference = instruction.getReference<MethodReference>() ?: return@any false
        reference.parameterTypes.indices.any { parameterIndex ->
            if (!accepts(reference, parameterIndex)) return@any false
            val register = instruction.argumentRegister(reference, parameterIndex) ?: return@any false
            provesValueFromInstruction(seedIndex, seedRegister, index, register)
        }
    }
}

/**
 * True when the value placed in [seedRegister] at [seedIndex] reaches an invoke argument accepted
 * by [accepts] along at least one normal control-flow path (tolerating branch joins such as
 * `cachedMode ?: Relevance` when R8 inlines a prefetch helper).
 */
private fun Method.seedFlowsIntoInvokeOnSomePath(
    seedIndex: Int,
    seedRegister: Int,
    accepts: (MethodReference, Int) -> Boolean,
): Boolean {
    val code = implementation?.instructions?.toList() ?: return false
    val successorTable = normalControlFlowSuccessors() ?: return false
    val visited = HashSet<Pair<Int, Int>>()
    val worklist = ArrayDeque<Pair<Int, Int>>()
    val next = seedIndex + 1
    if (next in code.indices) worklist.add(next to seedRegister)
    while (worklist.isNotEmpty()) {
        val state = worklist.removeFirst()
        if (!visited.add(state)) continue
        val (index, tracked) = state
        val instruction = code[index]
        val reference = instruction.getReference<MethodReference>()
        if (reference != null) {
            val matches = reference.parameterTypes.indices.any { parameterIndex ->
                accepts(reference, parameterIndex) &&
                    instruction.argumentRegister(reference, parameterIndex) == tracked
            }
            if (matches) return true
        }
        val successors = successorTable.getOrNull(index) ?: continue
        val destination = instruction.destinationRegisterOrNull()
        val movedTo =
            if (instruction.opcode in OBJECT_MOVE_OPCODES &&
                (instruction as? TwoRegisterInstruction)?.registerB == tracked
            ) {
                instruction.registerA
            } else {
                null
            }
        val nextTracked = buildList {
            if (destination != tracked) add(tracked)
            if (movedTo != null && movedTo != tracked) add(movedTo)
        }
        for (successor in successors) {
            if (successor !in code.indices) continue
            for (reg in nextTracked) {
                worklist.add(successor to reg)
            }
        }
    }
    return false
}

internal fun Method.enumSeedsOnSomePath(
    enumClass: String,
    excludedIndices: Set<Int> = emptySet(),
    accepts: (MethodReference, Int) -> Boolean,
): List<ReplySortingSeed> {
    val code = implementation?.instructions?.toList().orEmpty()
    return code.withIndex().mapNotNull { (index, instruction) ->
        if (index in excludedIndices ||
            !isRelevanceSget(instruction) ||
            instruction.getReference<FieldReference>()?.definingClass != enumClass
        ) {
            return@mapNotNull null
        }
        val register = (instruction as OneRegisterInstruction).registerA
        ReplySortingSeed(index, register).takeIf { seedFlowsIntoInvokeOnSomePath(index, register, accepts) }
    }
}

/**
 * Every `Relevance` read of [enumClass] in this method whose value is proven to reach an argument
 * accepted by [accepts]. Returns the seeds in instruction order; callers decide the cardinality.
 */
internal fun Method.enumSeeds(
    enumClass: String,
    accepts: (MethodReference, Int) -> Boolean,
): List<ReplySortingSeed> {
    val code = implementation?.instructions?.toList().orEmpty()
    return code.withIndex().mapNotNull { (index, instruction) ->
        if (!isRelevanceSget(instruction) ||
            instruction.getReference<FieldReference>()?.definingClass != enumClass
        ) {
            return@mapNotNull null
        }
        val register = (instruction as OneRegisterInstruction).registerA
        ReplySortingSeed(index, register).takeIf { seedFlowsIntoInvoke(index, register, accepts) }
    }
}

/** Stable identity for a method across the distinct wrappers a fingerprint match can return. */
private fun Method.signatureKey(): String =
    "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

/**
 * Targets the NewX post-detail timeline repository initialization in `invokeSuspend`.
 * 12.45.1 seeds `TimelineRankingMode.Relevance` directly before creating the repository;
 * 12.46.1 delegates the default seed to a Kotlin `$default` factory bridge.
 */
private object NewXComposeReplySortingFingerprint : Fingerprint(
    definingClass = "Lcom/x/postdetail/",
    strings = listOf("timelineRepository"),
    name = "invokeSuspend",
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;"),
    isStatic = false,
    superclass = "Lkotlin/coroutines/jvm/internal/SuspendLambda;",
    interfaces = listOf("Lkotlin/jvm/functions/Function2;"),
)

private data class DefaultRepositorySeedCall(
    val callIndex: Int,
    val enumClass: String,
    val enumArgRegister: Int,
    val maskArgRegister: Int,
    val maskValue: Int,
    val defaultBit: Int,
)

private fun Method.matchesMethodReference(reference: MethodReference): Boolean =
    definingClass == reference.definingClass &&
        name == reference.name &&
        returnType == reference.returnType &&
        parameterTypes.map(CharSequence::toString) ==
        reference.parameterTypes.map(CharSequence::toString)

private fun findDefaultRepositorySeedCalls(repositoryMethod: Method): List<DefaultRepositorySeedCall> {
    val instructions = repositoryMethod.implementation?.instructions?.toList() ?: return emptyList()
    return buildList {
        for ((callIndex, instruction) in instructions.withIndex()) {
            if (instruction.opcode != Opcode.INVOKE_STATIC &&
                instruction.opcode != Opcode.INVOKE_STATIC_RANGE
            ) {
                continue
            }
            val reference = instruction.getReference<MethodReference>() ?: continue
            val parameters = reference.parameterTypes.map(CharSequence::toString)
            if (parameters.size < 2 || parameters.last() != "I") continue

            val owner = classDefByOrNull(reference.definingClass) ?: continue
            val callee =
                requireAtMostOne(
                    label = "NewX reply sorting \$default helper $reference",
                    candidates = owner.methods.filter { it.matchesMethodReference(reference) },
                ) ?: continue
            val calleeCode = callee.implementation?.instructions?.toList() ?: continue
            val calleeOffsets = calleeCode.runningFold(0) { offset, insn -> offset + insn.codeUnits }

            val maskParamIndex = parameters.lastIndex
            val maskParamSlot =
                parameters.take(maskParamIndex).sumOf { type ->
                    if (type == "J" || type == "D") 2 else 1
                }
            val maskCalleeRegister = callee.p0Register + maskParamSlot

            val sgetMatches =
                calleeCode.withIndex().filter { (_, insn) ->
                    if (!isRelevanceSget(insn)) return@filter false
                    val enumType = insn.getReference<FieldReference>()?.definingClass ?: return@filter false
                    enumType in parameters
                }
            val sgetMatch =
                requireAtMostOne(
                    label = "NewX reply sorting \$default Relevance seed in $reference",
                    candidates = sgetMatches,
                ) ?: continue
            val enumClass = sgetMatch.value.getReference<FieldReference>()!!.definingClass
            val enumParamIndex =
                requireAtMostOne(
                    label = "NewX reply sorting enum parameter in $reference",
                    candidates = parameters.indices.filter { parameters[it] == enumClass },
                ) ?: continue

            val defaultBits =
                (0 until sgetMatch.index).mapNotNull { andIndex ->
                    val andInsn = calleeCode[andIndex]
                    if (andInsn.opcode != Opcode.AND_INT_LIT8 &&
                        andInsn.opcode != Opcode.AND_INT_LIT16
                    ) {
                        return@mapNotNull null
                    }
                    val twoReg = andInsn as? TwoRegisterInstruction ?: return@mapNotNull null
                    if (twoReg.registerB != maskCalleeRegister) return@mapNotNull null
                    val bit = (andInsn as? NarrowLiteralInstruction)?.narrowLiteral ?: return@mapNotNull null
                    if (bit <= 0 || (bit and (bit - 1)) != 0) return@mapNotNull null
                    val branchIndex = andIndex + 1
                    val branchInsn = calleeCode.getOrNull(branchIndex) ?: return@mapNotNull null
                    if (branchInsn.opcode != Opcode.IF_EQZ) return@mapNotNull null
                    if ((branchInsn as? OneRegisterInstruction)?.registerA != twoReg.registerA) {
                        return@mapNotNull null
                    }
                    val branchOffset = (branchInsn as? OffsetInstruction)?.codeOffset ?: return@mapNotNull null
                    val targetOffset = calleeOffsets[branchIndex] + branchOffset
                    bit.takeIf { targetOffset > calleeOffsets[sgetMatch.index] }
                }
            val defaultBit =
                requireAtMostOne(
                    label = "NewX reply sorting \$default mask bit in $reference",
                    candidates = defaultBits.distinct(),
                ) ?: continue

            val enumArgRegister = instruction.argumentRegister(reference, enumParamIndex) ?: continue
            val maskArgRegister = instruction.argumentRegister(reference, maskParamIndex) ?: continue
            if (enumArgRegister == maskArgRegister ||
                enumArgRegister !in 0..255 ||
                maskArgRegister !in 0..255 ||
                instruction.registersUsed.count { it == enumArgRegister } != 1 ||
                instruction.registersUsed.count { it == maskArgRegister } != 1
            ) {
                continue
            }
            val maskValue = instructions.resolveIntegerLiteralOnCurrentPath(callIndex, maskArgRegister)
                ?: continue
            if ((maskValue and defaultBit) == 0) continue

            add(
                DefaultRepositorySeedCall(
                    callIndex = callIndex,
                    enumClass = enumClass,
                    enumArgRegister = enumArgRegister,
                    maskArgRegister = maskArgRegister,
                    maskValue = maskValue,
                    defaultBit = defaultBit,
                ),
            )
        }
    }
}

private fun resolveDefaultRepositorySeedCall(repositoryMethod: Method): DefaultRepositorySeedCall =
    requireExactlyOne(
        label = "NewX reply sorting \$default repository seed call in $repositoryMethod",
        candidates = findDefaultRepositorySeedCalls(repositoryMethod),
    )

/**
 * Targets the synthetic FunctionReference that handles a reply-sorting choice from the sheet.
 * The callback owner and package are release-specific; resolve it from the stable Kotlin
 * function-reference shape and the semantic branch strings instead. The method name is not part
 * of the contract either: 12.33 alpha.02 un-merged the callback's `invoke` switch into private
 * per-case methods (`B(Object)`) while keeping the same body.
 */
private object NewXComposeReplySortingSelectionFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;"),
    isStatic = false,
    superclass = "Lkotlin/jvm/internal/FunctionReferenceImpl;",
    interfaces = listOf("Lkotlin/jvm/functions/Function1;"),
    filters =
        listOf(
            string("timelineRepository"),
            string("defaultUrtTimelineComponent"),
        ),
)

// R8 can extract the selection body from the erased callback into a typed post-detail method.
private fun replySortingSelectionMethodFingerprint(enumClass: String) = Fingerprint(
    definingClass = "Lcom/x/postdetail/",
    returnType = "V",
    parameters = listOf(enumClass),
    isStatic = false,
    strings = listOf("timelineRepository", "defaultUrtTimelineComponent"),
)

/**
 * Targets the PostDetail constructor that owns the reply-sorting UI state on 12.45.1+. The state is
 * an InstanceKeeper entry keyed by `post_detail_reply_ranking_mode` and holds a StateFlow seeded
 * from `TimelineRankingMode.Relevance`.
 */
private object NewXPostDetailReplyRankingModeFingerprint : Fingerprint(
    definingClass = "Lcom/x/postdetail/",
    name = "<init>",
    returnType = "V",
    filters =
        listOf(
            string("post_detail_reply_ranking_mode"),
        ),
)

/**
 * Targets the unconditional PostDetail constructor prefetch. Its request is built from the
 * `TimelineRankingMode.Relevance` seed and logged with these two strings.
 */
private object NewXComposeReplySortingPrefetchFingerprint : Fingerprint(
    definingClass = "Lcom/x/postdetail/",
    name = "<init>",
    returnType = "V",
    // Filters match in instruction order: the supersede log precedes the request it builds.
    filters =
        listOf(
            string("superseded by post "),
            string("PrefetchedConversationRequest"),
        ),
)

/**
 * Accepts the coroutine StateFlow factory (`(Object) -> StateFlow`) that wraps the InstanceKeeper
 * UI state. Proving the seed reaches this argument separates it from the prefetch request seed.
 */
internal fun isStateFlowFactoryArgument(reference: MethodReference, parameterIndex: Int): Boolean =
    reference.definingClass.startsWith(FLOW_PACKAGE) &&
        reference.returnType.startsWith(FLOW_PACKAGE) &&
        reference.parameterTypes[parameterIndex].toString() == OBJECT_DESCRIPTOR

/**
 * Validated selection: the check-cast that narrows the selected callback parameter to the resolved
 * ranking enum, and the field store of that same value. [register] is the store's value register,
 * which holds the chosen enum on every incoming path to [storeIndex].
 */
internal data class ReplySortingSelectionSite(
    val castIndex: Int?,
    val storeIndex: Int,
    val register: Int,
)

/**
 * Resolves the single cast-to-store tuple that persists the reply-sorting choice. The callback
 * parameter is located from the instance-method register layout, and the cast and store are proven
 * through the shared all-path provenance helpers, so branch-local moves and clobbers are handled
 * without assuming adjacency or fixed registers.
 */
internal fun resolveReplySortingSelectionSite(
    method: Method,
    enumClass: String,
    defaultUrtIndex: Int,
): ReplySortingSelectionSite {
    val implementation = method.implementation
        ?: throw PatchException("Reply sorting selection handler has no implementation")
    val parameterType = method.parameterTypes.singleOrNull()?.toString()
    if (AccessFlags.STATIC.isSet(method.accessFlags) ||
        parameterType != OBJECT_DESCRIPTOR && parameterType != enumClass
    ) {
        throw PatchException(
            "Unexpected reply sorting selection handler parameters: ${method.parameterTypes}",
        )
    }
    // The receiver and the single reference argument occupy the last two registers.
    val selectedParameterRegister = implementation.registerCount - 1
    if (selectedParameterRegister < 1) {
        throw PatchException("Invalid reply sorting selection handler register layout")
    }

    val instructions = implementation.instructions.toList()
    val anchorInstruction = instructions.getOrNull(defaultUrtIndex)
    if (anchorInstruction?.getReference<StringReference>()?.string != "defaultUrtTimelineComponent") {
        throw PatchException(
            "Reply sorting selection boundary index $defaultUrtIndex is not the defaultUrtTimelineComponent anchor in $method",
        )
    }
    val sources: List<Pair<Int?, Int>> =
        if (parameterType == enumClass) {
            listOf(null to selectedParameterRegister)
        } else {
            instructions.withIndex().mapNotNull { (index, instruction) ->
                if (index >= defaultUrtIndex || instruction.opcode != Opcode.CHECK_CAST) return@mapNotNull null
                val cast = instruction as? OneRegisterInstruction ?: return@mapNotNull null
                if (instruction.getReference<TypeReference>()?.type != enumClass) return@mapNotNull null
                if (!method.provesParameterValue(index, cast.registerA, selectedParameterRegister)) {
                    return@mapNotNull null
                }
                index to cast.registerA
            }
        }

    val successors = method.normalControlFlowSuccessors()
        ?: throw PatchException("Reply sorting selection handler has unsupported control flow: $method")
    val sites = sources.flatMap { (castIndex, sourceRegister) ->
        instructions.withIndex().mapNotNull { (storeIndex, instruction) ->
            if (storeIndex >= defaultUrtIndex || castIndex != null && storeIndex <= castIndex) {
                return@mapNotNull null
            }
            if (instruction.opcode != Opcode.IPUT_OBJECT) return@mapNotNull null
            val store = instruction as? TwoRegisterInstruction ?: return@mapNotNull null
            val fieldType = instruction.getReference<FieldReference>()?.type
            if (fieldType != OBJECT_DESCRIPTOR && fieldType != enumClass) return@mapNotNull null
            // A store in an unrelated returning arm cannot feed the boundary, so it is not a selection.
            if (defaultUrtIndex !in successors.reachableIndicesFrom(storeIndex).orEmpty()) {
                return@mapNotNull null
            }
            val storesSelection = if (castIndex == null) {
                method.provesParameterValue(storeIndex, store.registerA, sourceRegister)
            } else {
                method.provesValueFromInstruction(castIndex, sourceRegister, storeIndex, store.registerA)
            }
            ReplySortingSelectionSite(castIndex, storeIndex, store.registerA).takeIf { storesSelection }
        }
    }

    val resolvedSites =
        sites.ifEmpty {
            // 12.49+ keeps the timelineRepository ranking-mode setter outlined instead of inlining
            // its IPUT_OBJECT into the selection handler.
            sources.flatMap { (castIndex, sourceRegister) ->
                instructions.withIndex().mapNotNull { (callIndex, instruction) ->
                    if (callIndex >= defaultUrtIndex || castIndex != null && callIndex <= castIndex) {
                        return@mapNotNull null
                    }
                    if (instruction.opcode !in setOf(
                            Opcode.INVOKE_VIRTUAL,
                            Opcode.INVOKE_VIRTUAL_RANGE,
                            Opcode.INVOKE_INTERFACE,
                            Opcode.INVOKE_INTERFACE_RANGE,
                        )
                    ) return@mapNotNull null
                    val reference = instruction.getReference<MethodReference>() ?: return@mapNotNull null
                    if (reference.parameterTypes.map(CharSequence::toString) != listOf(enumClass)) {
                        return@mapNotNull null
                    }
                    if (defaultUrtIndex !in successors.reachableIndicesFrom(callIndex).orEmpty()) {
                        return@mapNotNull null
                    }
                    val argRegister = instruction.argumentRegister(reference, 0) ?: return@mapNotNull null
                    val passesSelection = if (castIndex == null) {
                        method.provesParameterValue(callIndex, argRegister, sourceRegister)
                    } else {
                        method.provesValueFromInstruction(castIndex, sourceRegister, callIndex, argRegister)
                    }
                    ReplySortingSelectionSite(castIndex, callIndex, argRegister).takeIf { passesSelection }
                }
            }
        }

    return requireExactlyOne(
        label = "reply sorting selection cast-to-store site for $enumClass",
        candidates = resolvedSites,
        describe = { site ->
            "$method cast@${site.castIndex} store@${site.storeIndex} " +
                "ref=${instructions[site.storeIndex].getReference<FieldReference>() ?: instructions[site.storeIndex].getReference<MethodReference>()} v${site.register}"
        },
    )
}

/**
 * Remembers the chosen ranking mode immediately before the validated store. Branch targets are
 * relocated so every incoming path to the store runs the remember call, and the original store and
 * its later refresh stay intact.
 */
internal fun MutableMethod.installReplySortingSelectionHook(site: ReplySortingSelectionSite) {
    insertHook(
        index = site.storeIndex,
        relocateBranchTargets = true,
    ) {
        invokeStatic(
            methodReference("$REPLY_SORTING_RESOLVER_DESCRIPTOR->remember(Ljava/lang/Object;)V"),
            site.register,
        )
    }
}

@Suppress("unused")
val newXDefaultReplySortingPatch =
    patch(
        name = "NewX: Set default reply sorting",
        description = "Lets you choose the default reply sorting order for NewX post detail.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        newXSettings {
            category(Categories.POST_ACTIONS_MEDIA) {
                group(Groups.REPLY_SORTING) {
                    singleChoice(
                        id = "newx.timeline.default_reply_sorting",
                        strings = settingStrings("piko_newx_default_reply_sorting"),
                        order = 100,
                        defaultValue = "Relevance",
                        options =
                            listOf(
                                choice("Relevance", "piko_newx_reply_sort_relevance"),
                                choice("Recency", "piko_newx_reply_sort_recency"),
                                choice("Likes", "piko_newx_reply_sort_likes"),
                            ),
                    )

                    toggle(
                        id = "newx.timeline.remember_reply_sorting",
                        strings = settingStrings("piko_newx_remember_reply_sorting"),
                        order = 200,
                        defaultValue = false,
                    )
                }
            }
        }

        execute {
            // Resolve every seed before mutating anything. Several seeds can live in one method
            // (12.45.1's PostDetail constructor holds both the UI state and the prefetch), so each
            // hook is planned against the untouched instruction indices and applied last.
            val hooks = mutableListOf<PlannedReplySortingHook>()

            // Repository seed: either direct Relevance sget (12.45.1 / 12.49.0) or Kotlin $default call (12.46.1).
            // Disambiguate by semantic behavior so unrelated postdetail SuspendLambdas mentioning
            // "timelineRepository" do not cause cardinality failures.
            val match =
                requireExactlyOne(
                    label = "NewX Compose reply sorting initializer",
                    candidates =
                        NewXComposeReplySortingFingerprint.scopedMatchAllOrNull().orEmpty().filter { candidate ->
                            val method = candidate.originalMethod
                            method.implementation?.instructions?.any(::isRelevanceSget) == true ||
                                findDefaultRepositorySeedCalls(method).isNotEmpty()
                        },
                )
            val repositoryMethod = match.method
            val defaultCalls = findDefaultRepositorySeedCalls(repositoryMethod)
            val enumClass: String
            if (defaultCalls.isNotEmpty()) {
                val defaultCall =
                    requireExactlyOne(
                        label = "NewX reply sorting \$default repository seed call in $repositoryMethod",
                        candidates = defaultCalls,
                    )
                enumClass = defaultCall.enumClass
                hooks += PlannedReplySortingHook(defaultCall.callIndex) {
                    repositoryMethod.insertHook(
                        index = defaultCall.callIndex,
                        relocateBranchTargets = true,
                    ) {
                        constClass(defaultCall.enumArgRegister, enumClass)
                        invokeStatic(
                            methodReference(
                                "$REPLY_SORTING_RESOLVER_DESCRIPTOR->getEnumDefault(Ljava/lang/Class;)Ljava/lang/Object;",
                            ),
                            defaultCall.enumArgRegister,
                        )
                        moveResult(defaultCall.enumArgRegister, OBJECT_DESCRIPTOR)
                        checkCast(defaultCall.enumArgRegister, enumClass)
                        constInt(
                            defaultCall.maskArgRegister,
                            defaultCall.maskValue and defaultCall.defaultBit.inv(),
                        )
                    }
                }
            } else {
                val directSeeds =
                    repositoryMethod.instructions.withIndex().filter { (_, instruction) ->
                        isRelevanceSget(instruction)
                    }
                val targetSget =
                    requireExactlyOne(
                        label = "reply sorting initializer Relevance sget-object",
                        candidates = directSeeds,
                    )
                val targetSgetIndex = targetSget.index
                val sgetInstruction = targetSget.value as? OneRegisterInstruction
                    ?: throw PatchException("Reply sorting initializer Relevance sget-object has no register")
                val sortRegister = sgetInstruction.registerA
                val fieldRef = targetSget.value.getReference<FieldReference>()
                    ?: throw PatchException("Missing field reference in reply sorting sget-object")
                enumClass = fieldRef.definingClass
                hooks += PlannedReplySortingHook(targetSgetIndex) {
                    repositoryMethod.insertReplySortingDefault(targetSgetIndex, sortRegister, enumClass)
                }
            }
            val enumDefinition =
                runCatching { mutableClassDefBy(enumClass) }.getOrNull()
                    ?: throw PatchException("Resolved reply sorting enum is missing: $enumClass")
            if (enumDefinition.superclass != ENUM_DESCRIPTOR) {
                throw PatchException(
                    "Resolved reply sorting type $enumClass is not an enum: " +
                        "superclass=${enumDefinition.superclass}",
                )
            }

            // UI state: InstanceKeeper StateFlow in PostDetail constructor.
            val instanceKeeperMatch =
                requireExactlyOne(
                    label = "NewX PostDetail reply ranking mode InstanceKeeper constructor",
                    candidates = NewXPostDetailReplyRankingModeFingerprint.scopedMatchAllOrNull().orEmpty(),
                )
            val instanceKeeperMethod = instanceKeeperMatch.method
            val instanceKeeperSeed =
                requireExactlyOne(
                    label = "NewX PostDetail reply ranking mode StateFlow seed for $enumClass",
                    candidates = instanceKeeperMethod.enumSeeds(enumClass, ::isStateFlowFactoryArgument),
                )
            hooks += PlannedReplySortingHook(instanceKeeperSeed.index) {
                instanceKeeperMethod.insertReplySortingDefault(
                    instanceKeeperSeed.index,
                    instanceKeeperSeed.register,
                    enumClass,
                )
            }

            // Conversation prefetch in PostDetail constructor.
            val prefetchMatch =
                requireAtMostOne(
                    label = "NewX Compose reply sorting conversation prefetch method",
                    candidates = NewXComposeReplySortingPrefetchFingerprint.scopedMatchAllOrNull().orEmpty(),
                    describe = { it.method.signatureKey() },
                )
            if (prefetchMatch != null) {
                val prefetchMethod = prefetchMatch.method
                val acceptsEnum: (MethodReference, Int) -> Boolean = { reference, parameterIndex ->
                    reference.parameterTypes[parameterIndex].toString() == enumClass
                }
                val strictSeeds = prefetchMethod.enumSeeds(enumClass, acceptsEnum)
                val excluded =
                    if (prefetchMethod.signatureKey() == instanceKeeperMethod.signatureKey()) {
                        setOf(instanceKeeperSeed.index)
                    } else {
                        emptySet()
                    }
                val prefetchSeed =
                    requireExactlyOne(
                        label = "NewX Compose reply sorting conversation prefetch seed for $enumClass",
                        candidates =
                            strictSeeds.ifEmpty {
                                // 12.49+ inlines the prefetch helper into PostDetail.<init>, so the
                                // default Relevance seed joins with the cached ranking mode before
                                // reaching the prefetch coroutine constructor.
                                prefetchMethod.enumSeedsOnSomePath(enumClass, excluded, acceptsEnum)
                            },
                    )
                hooks += PlannedReplySortingHook(prefetchSeed.index) {
                    prefetchMethod.insertReplySortingDefault(
                        prefetchSeed.index,
                        prefetchSeed.register,
                        enumClass,
                    )
                }
            }

            // Selection: remember the last choice. Resolved against the untouched selection method.
            val selectionMatch =
                requireExactlyOne(
                    label = "NewX Compose reply sorting selection handler",
                    candidates = NewXComposeReplySortingSelectionFingerprint.matchAllOrNull().orEmpty() +
                        replySortingSelectionMethodFingerprint(enumClass).scopedMatchAllOrNull().orEmpty(),
                )
            val selectionMethod = selectionMatch.method
            val defaultUrtAnchor =
                requireExactlyOne(
                    label = "selection handler defaultUrtTimelineComponent anchor",
                    candidates = selectionMethod.instructions.withIndex().filter { (_, instruction) ->
                        instruction.getReference<StringReference>()?.string == "defaultUrtTimelineComponent"
                    },
                )
            val selectionSite =
                resolveReplySortingSelectionSite(
                    method = selectionMethod,
                    enumClass = enumClass,
                    defaultUrtIndex = defaultUrtAnchor.index,
                )
            hooks += PlannedReplySortingHook(selectionSite.storeIndex) {
                selectionMethod.installReplySortingSelectionHook(selectionSite)
            }

            // Descending order keeps every planned index valid while earlier insertions shift the
            // instructions after them, including when two hooks share one method.
            hooks.sortedByDescending { it.index }.forEach { it.applyHook() }
        }
    }
