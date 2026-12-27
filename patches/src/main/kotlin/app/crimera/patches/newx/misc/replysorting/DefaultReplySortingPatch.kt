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
import app.crimera.patches.newx.misc.inlineactions.valueReachesOnSomePath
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

private data class ReplySortingSeed(val index: Int, val register: Int)

/** A resolved insertion to run after every resolver has finished. Applied in descending [index]. */
private class PlannedReplySortingHook(val index: Int, val applyHook: () -> Unit)

private fun MutableMethod.insertReplySortingDefault(
    sgetIndex: Int,
    register: Int,
    enumClass: String,
) {
    insertHook(
        index = sgetIndex + 1,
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

private fun Method.enumSeedsMatching(
    enumClass: String,
    excludedIndices: Set<Int> = emptySet(),
    accepts: (MethodReference, Int) -> Boolean,
    reaches: (seedIndex: Int, seedRegister: Int, callIndex: Int, argRegister: Int) -> Boolean,
): List<ReplySortingSeed> {
    val code = implementation?.instructions?.toList().orEmpty()
    return code.withIndex().mapNotNull { (index, instruction) ->
        if (index in excludedIndices ||
            !isRelevanceSget(instruction) ||
            instruction.getReference<FieldReference>()?.definingClass != enumClass
        ) return@mapNotNull null
        val register = (instruction as OneRegisterInstruction).registerA
        val flows = code.withIndex().any { (callIndex, call) ->
            val reference = call.getReference<MethodReference>() ?: return@any false
            reference.parameterTypes.indices.any { parameterIndex ->
                accepts(reference, parameterIndex) &&
                    call.argumentRegister(reference, parameterIndex)?.let { reaches(index, register, callIndex, it) } == true
            }
        }
        ReplySortingSeed(index, register).takeIf { flows }
    }
}

private fun Method.enumSeeds(
    enumClass: String,
    accepts: (MethodReference, Int) -> Boolean,
): List<ReplySortingSeed> = enumSeedsMatching(enumClass, accepts = accepts) { si, sr, ci, ar ->
    provesValueFromInstruction(si, sr, ci, ar)
}

private fun Method.enumSeedsOnSomePath(
    enumClass: String,
    excludedIndices: Set<Int> = emptySet(),
    accepts: (MethodReference, Int) -> Boolean,
): List<ReplySortingSeed> = enumSeedsMatching(enumClass, excludedIndices, accepts) { si, sr, ci, ar ->
    valueReachesOnSomePath(si, sr, ci, ar)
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

// R8 extracts the selection body into a typed post-detail method.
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
private fun isStateFlowFactoryArgument(reference: MethodReference, parameterIndex: Int): Boolean =
    reference.definingClass.startsWith(FLOW_PACKAGE) &&
        reference.returnType.startsWith(FLOW_PACKAGE) &&
        reference.parameterTypes[parameterIndex].toString() == OBJECT_DESCRIPTOR

private data class ReplySortingSelectionSite(
    val storeIndex: Int,
    val register: Int,
)

private fun resolveReplySortingSelectionSite(
    method: Method,
    enumClass: String,
    defaultUrtIndex: Int,
): ReplySortingSelectionSite {
    val implementation = method.implementation
        ?: throw PatchException("Reply sorting selection handler has no implementation")
    if (AccessFlags.STATIC.isSet(method.accessFlags) ||
        method.parameterTypes.singleOrNull()?.toString() != enumClass
    ) {
        throw PatchException("Unexpected reply sorting selection handler parameters: ${method.parameterTypes}")
    }
    val selectedParameterRegister = implementation.registerCount - 1
    if (selectedParameterRegister < 1) {
        throw PatchException("Invalid reply sorting selection handler register layout")
    }
    val instructions = implementation.instructions.toList()
    if (instructions.getOrNull(defaultUrtIndex)?.getReference<StringReference>()?.string != "defaultUrtTimelineComponent") {
        throw PatchException(
            "Reply sorting selection boundary index $defaultUrtIndex is not the defaultUrtTimelineComponent anchor in $method",
        )
    }
    val successors = method.normalControlFlowSuccessors()
        ?: throw PatchException("Reply sorting selection handler has unsupported control flow: $method")

    fun sitesMatching(match: (Instruction) -> Int?): List<ReplySortingSelectionSite> =
        instructions.withIndex().mapNotNull { (index, instruction) ->
            if (index >= defaultUrtIndex) return@mapNotNull null
            val argRegister = match(instruction) ?: return@mapNotNull null
            if (defaultUrtIndex !in successors.reachableIndicesFrom(index).orEmpty()) return@mapNotNull null
            ReplySortingSelectionSite(index, argRegister).takeIf {
                method.provesParameterValue(index, argRegister, selectedParameterRegister)
            }
        }

    // 12.48.1 inlines the IPUT_OBJECT store; 12.49+ calls a ranking-mode setter method.
    val sites = sitesMatching { instruction ->
        if (instruction.opcode != Opcode.IPUT_OBJECT) return@sitesMatching null
        val fieldType = instruction.getReference<FieldReference>()?.type
        if (fieldType != OBJECT_DESCRIPTOR && fieldType != enumClass) return@sitesMatching null
        (instruction as? TwoRegisterInstruction)?.registerA
    }.ifEmpty {
        sitesMatching { instruction ->
            if (instruction.opcode !in setOf(
                    Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE,
                    Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE,
                )
            ) return@sitesMatching null
            val reference = instruction.getReference<MethodReference>() ?: return@sitesMatching null
            if (reference.parameterTypes.map(CharSequence::toString) != listOf(enumClass)) return@sitesMatching null
            instruction.argumentRegister(reference, 0)
        }
    }

    return requireExactlyOne(
        label = "reply sorting selection store site for $enumClass",
        candidates = sites,
        describe = { site ->
            "$method store@${site.storeIndex} ref=${
                instructions[site.storeIndex].getReference<FieldReference>()
                    ?: instructions[site.storeIndex].getReference<MethodReference>()
            } v${site.register}"
        },
    )
}

private fun MutableMethod.installReplySortingSelectionHook(site: ReplySortingSelectionSite) {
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
                        strings = settingStrings("piko_newx_default_reply_sorting_title", summary = "piko_newx_default_reply_sorting_summary"),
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
                        strings = settingStrings("piko_newx_remember_reply_sorting_title", summary = "piko_newx_remember_reply_sorting_summary"),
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

            val match = requireExactlyOne(
                label = "NewX Compose reply sorting initializer",
                candidates = NewXComposeReplySortingFingerprint.scopedMatchAllOrNull().orEmpty().filter { candidate ->
                    findDefaultRepositorySeedCalls(candidate.originalMethod).isNotEmpty()
                },
            )
            val repositoryMethod = match.method
            val defaultCall = requireExactlyOne(
                label = "NewX reply sorting \$default repository seed call in $repositoryMethod",
                candidates = findDefaultRepositorySeedCalls(repositoryMethod),
            )
            val enumClass = defaultCall.enumClass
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
            val enumDefinition = classDefByOrNull(enumClass)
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
            val selectionMatch = requireExactlyOne(
                label = "NewX Compose reply sorting selection handler",
                candidates = replySortingSelectionMethodFingerprint(enumClass).scopedMatchAllOrNull().orEmpty(),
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
