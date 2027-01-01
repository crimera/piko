package app.crimera.patches.newx.misc.postdetails

import com.android.tools.smali.dexlib2.iface.ClassDef
import app.crimera.bytecode.Block
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.valueReachesRegister
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.SETTINGS_REGISTRY_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.Match
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.numberOfParameterRegisters
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.util.cloneMutable
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val INLINE_COMPOSER_SLOT_TAG = "inline-composer-slot"
private const val SLOT_NAVIGATION_PREFIX = "Lcom/arkivanov/decompose/router/slot/"
private const val COMPOSER_PACKAGE_PREFIX = "Lcom/x/composer/"
private const val FUNCTION1_DESCRIPTOR = "Lkotlin/jvm/functions/Function1;"
private const val FUNCTION2_DESCRIPTOR = "Lkotlin/jvm/functions/Function2;"

private const val REPLY_TEXT_FIELD_TAG = "post-detail-reply-text-field"
private const val STATIC_REPLY_BAR_FLAG = "x_android_performance_defer_transition_reply_bar_and_haze_enabled"
private const val QUICK_REPLY_BAR_FLAG = "x_android_conversation_quick_reply_bar_enabled"
private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"

// Function references the two slot hosts pass to their children; their names survive obfuscation.
private const val POST_DETAIL_CALLBACK = "setRepliesInSideColumn"
private const val MEDIA_VIEWER_CALLBACK = "updateReplyBarVisibility"

private fun ClassDef.usesString(value: String): Boolean =
    methods.any { method -> method.implementation?.instructions?.toList()?.stringIndices(value)?.isNotEmpty() == true }

private val inlineComposerSlotFingerprint =
    Fingerprint(
        name = "<init>",
        filters = listOf(string(INLINE_COMPOSER_SLOT_TAG)),
    )

/**
 * 12.53+ draws a static copy of the reply bar while the inline-composer slot is empty. Unlike the
 * live text field, which takes a text input state, the static bar takes the draft as a String.
 */
private val staticReplyBarFingerprint =
    Fingerprint(
        filters = listOf(string(REPLY_TEXT_FIELD_TAG)),
        custom = { method, _ ->
            val parameters = method.parameterTypes.map { it.toString() }
            "Ljava/lang/String;" in parameters &&
                COMPOSER_DESCRIPTOR in parameters
        },
    )

private data class MediaInlineComposerFactoryGate(
    val ifEqzIndex: Int,
    val factoryRegister: Int,
)

private fun List<Instruction>.inlineComposerSlotStringIndex(label: String): Int =
    requireExactlyOne("$label $INLINE_COMPOSER_SLOT_TAG string", stringIndices(INLINE_COMPOSER_SLOT_TAG)) {
        "index=$it"
    }

private fun List<Instruction>.stringIndices(value: String): List<Int> =
    indices.filter { index ->
        val insn = this[index]
        (insn.opcode == Opcode.CONST_STRING || insn.opcode == Opcode.CONST_STRING_JUMBO) &&
            (insn as? ReferenceInstruction)?.reference?.toString() == value
    }

private fun List<Instruction>.codeUnitOffsets(): IntArray {
    val offsets = IntArray(size)
    var runningOffset = 0
    for (index in indices) {
        offsets[index] = runningOffset
        runningOffset += this[index].codeUnits
    }
    return offsets
}

private fun Block.readToggle(register: Int, settingId: String) {
    constString(register, settingId)
    invokeStatic(
        methodReference("$SETTINGS_REGISTRY_DESCRIPTOR->getBooleanOrDefault(Ljava/lang/String;)Z"),
        register,
    )
    moveResult(register, "Z")
}

private fun mediaInlineComposerFactoryGateCandidates(
    ownerType: String,
    instructions: List<Instruction>,
): List<MediaInlineComposerFactoryGate> {
    val offsets = instructions.codeUnitOffsets()
    val stringIndex = instructions.inlineComposerSlotStringIndex("Media")

    val candidates = mutableListOf<MediaInlineComposerFactoryGate>()
    for (ifIdx in 0 until stringIndex) {
        val ifInsn = instructions[ifIdx]
        if (ifInsn.opcode != Opcode.IF_EQZ) continue
        val targetOffset = offsets[ifIdx] + (ifInsn as OffsetInstruction).codeOffset
        if (targetOffset <= offsets[stringIndex]) continue

        val factoryReg = (ifInsn as OneRegisterInstruction).registerA
        val hasProvenFactoryLoad =
            (0 until ifIdx).any { igetIdx ->
                val iget = instructions[igetIdx]
                if (iget.opcode != Opcode.IGET_OBJECT) return@any false
                val field = (iget as? ReferenceInstruction)?.reference as? FieldReference ?: return@any false
                field.definingClass == ownerType &&
                    field.type.startsWith(COMPOSER_PACKAGE_PREFIX) &&
                    instructions.valueReachesRegister(
                        igetIdx,
                        (iget as TwoRegisterInstruction).registerA,
                        ifIdx,
                        factoryReg,
                    )
            }
        if (hasProvenFactoryLoad) {
            candidates += MediaInlineComposerFactoryGate(ifEqzIndex = ifIdx, factoryRegister = factoryReg)
        }
    }

    return candidates.distinct()
}

private data class MediaInlineComposerSlotSkip(
    val firstBranchIndex: Int,
    val skipIndex: Int,
    // Registers the skipped checks write; the skip zeroes them, as on the original null path.
    val skippedWrites: List<Int>,
)

/**
 * 12.52+ no longer gates the media slot on a non-null composer factory: the slot is created when
 * a flag or a lazy dependency is set, and both checks branch forward into the straight-line slot
 * block while the fall-through stores a null slot and jumps past it. The skip jumps from the first
 * check straight to that null fall-through.
 */
private fun resolveMediaInlineComposerSlotSkip(instructions: List<Instruction>): MediaInlineComposerSlotSkip {
    val offsets = instructions.codeUnitOffsets()
    val indexAtOffset = offsets.withIndex().associate { (index, offset) -> offset to index }
    val stringIndex = instructions.inlineComposerSlotStringIndex("Media")

    fun isBlockEnd(insn: Instruction) =
        insn is OffsetInstruction ||
            insn.opcode == Opcode.RETURN_VOID ||
            insn.opcode == Opcode.RETURN_OBJECT ||
            insn.opcode == Opcode.THROW

    // The slot block: from the branch target to the slot string without leaving straight-line code.
    val branches =
        (0 until stringIndex).mapNotNull { index ->
            val insn = instructions[index]
            if (insn !is OffsetInstruction || insn.opcode !in CONDITIONAL_BRANCH_OPCODES) return@mapNotNull null
            val target = indexAtOffset[offsets[index] + insn.codeOffset] ?: return@mapNotNull null
            if (target <= index || target > stringIndex) return@mapNotNull null
            if ((target until stringIndex).any { isBlockEnd(instructions[it]) }) return@mapNotNull null
            index to target
        }
    val slotBlockStart =
        requireExactlyOne("NewX media inline-composer slot block", branches.map { it.second }.distinct()) {
            "index=$it"
        }
    val firstBranch = branches.minOf { it.first }
    val lastBranch = branches.maxOf { it.first }
    // The null fall-through after the last check ends in a goto past the slot string.
    val fallThrough = (lastBranch + 1 until slotBlockStart).map { instructions[it] }
    val exit = fallThrough.lastOrNull()
    val exitTarget = (exit as? OffsetInstruction)?.let { indexAtOffset[offsets[lastBranch + fallThrough.size] + it.codeOffset] }
    if (exit == null || exit.opcode !in GOTO_OPCODES || exitTarget == null || exitTarget <= stringIndex ||
        fallThrough.dropLast(1).any(::isBlockEnd) ||
        fallThrough.none { it.opcode == Opcode.CONST_4 && (it as? NarrowLiteralInstruction)?.narrowLiteral == 0 }
    ) {
        throw PatchException("NewX media inline-composer null fall-through has changed shape")
    }
    // Instructions between the checks only feed the later checks.
    if ((firstBranch + 1 until lastBranch).any { index ->
            val insn = instructions[index]
            isBlockEnd(insn) && index !in branches.map { it.first }
        }
    ) {
        throw PatchException("NewX media inline-composer slot checks are not contiguous")
    }
    // Every register written between firstBranch and lastBranch must be proven zero/null on the
    // original fall-through path (tested by an IF_NEZ into slotBlockStart and not overwritten
    // afterward before skipIndex), so zeroing it on the skip reproduces the exact null-path state
    // without clobbering any live non-null register.
    val branchIndices = branches.map { it.first }.toSet()
    val skippedWrites = buildList {
        for (index in firstBranch + 1 until lastBranch) {
            val insn = instructions[index]
            if (!insn.opcode.setsRegister()) continue
            if (insn.opcode.setsWideRegister()) {
                throw PatchException("NewX media inline-composer slot checks write a wide register")
            }
            val dest = (insn as? OneRegisterInstruction)?.registerA
                ?: throw PatchException("NewX media inline-composer slot check write has no destination: $insn")
            val provenZeroOnFallThrough =
                (index + 1..lastBranch).any { checkIndex ->
                    if (checkIndex !in branchIndices) return@any false
                    val check = instructions[checkIndex]
                    check.opcode == Opcode.IF_NEZ &&
                        (check as? OneRegisterInstruction)?.registerA == dest &&
                        (index + 1 until checkIndex).none { mid ->
                            instructions[mid].opcode.setsRegister() &&
                                (instructions[mid] as? OneRegisterInstruction)?.registerA == dest
                        } &&
                        (checkIndex + 1..lastBranch).none { after ->
                            instructions[after].opcode.setsRegister() &&
                                (instructions[after] as? OneRegisterInstruction)?.registerA == dest
                        }
                }
            if (!provenZeroOnFallThrough) {
                throw PatchException(
                    "NewX media inline-composer slot check writes v$dest at index $index without " +
                        "proving it zero on the null fall-through path",
                )
            }
            add(dest)
        }
    }.distinct()
    return MediaInlineComposerSlotSkip(
        firstBranchIndex = firstBranch,
        skipIndex = lastBranch + 1,
        skippedWrites = skippedWrites,
    )
}

private val CONDITIONAL_BRANCH_OPCODES = setOf(
    Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT, Opcode.IF_LE,
    Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
)

private val GOTO_OPCODES = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)

private fun staticCallArgumentRegisters(instruction: Instruction, parameterTypes: List<CharSequence>): List<Int>? {
    val regs = instruction.registersUsed
    val result = mutableListOf<Int>()
    var pos = 0
    for (type in parameterTypes) {
        if (pos >= regs.size) return null
        result += regs[pos]
        pos += if (type.toString() == "J" || type.toString() == "D") 2 else 1
    }
    return result
}

private fun resolvePostDetailSlotNavigationField(postDetailInit: Match): FieldReference {
    val instructions = postDetailInit.originalMethod.implementation?.instructions?.toList().orEmpty()
    val stringIndex = instructions.inlineComposerSlotStringIndex("PostDetail")
    val stringReg = (instructions[stringIndex] as OneRegisterInstruction).registerA

    val slotNavTypes = mutableListOf<String>()
    for (callIndex in (stringIndex + 1) until instructions.size) {
        val insn = instructions[callIndex]
        if (insn.opcode != Opcode.INVOKE_STATIC && insn.opcode != Opcode.INVOKE_STATIC_RANGE) continue
        val method = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
        val paramTypes = method.parameterTypes
        val slotTypes = paramTypes.map { it.toString() }.filter { it.startsWith(SLOT_NAVIGATION_PREFIX) }
        if (slotTypes.isEmpty()) continue
        val slotType = requireExactlyOne("PostDetail inline-composer SlotNavigation parameter", slotTypes)
        val argRegs = staticCallArgumentRegisters(insn, paramTypes) ?: continue
        val stringArgMatched =
            paramTypes.indices.any { paramIndex ->
                paramTypes[paramIndex].toString() == "Ljava/lang/String;" &&
                    instructions.valueReachesRegister(stringIndex, stringReg, callIndex, argRegs[paramIndex])
            }
        if (stringArgMatched) {
            slotNavTypes += slotType
        }
    }

    val slotNavType = requireExactlyOne("NewX PostDetail inline-composer SlotNavigation type", slotNavTypes.distinct())
    return requireExactlyOne(
        "NewX PostDetail inline-composer SlotNavigation field",
        postDetailInit.originalClassDef.instanceFields.filter { it.type == slotNavType },
    ) { "${it.definingClass}->${it.name}:${it.type}" }
}

private fun resolvePostDetailSlotActivationCallIndex(
    method: Method,
    slotNavField: FieldReference,
): Int {
    val instructions =
        method.implementation?.instructions?.toList()
            ?: throw PatchException("Method has no implementation: ${method.definingClass}->${method.name}")
    val expectedParams = listOf(FUNCTION1_DESCRIPTOR, FUNCTION2_DESCRIPTOR)
    val candidates = mutableListOf<Int>()

    for (igetIndex in instructions.indices) {
        val iget = instructions[igetIndex]
        if (iget.opcode != Opcode.IGET_OBJECT) continue
        val field = (iget as? ReferenceInstruction)?.reference as? FieldReference ?: continue
        if (field != slotNavField) continue

        val slotReg = (iget as TwoRegisterInstruction).registerA
        for (callIndex in (igetIndex + 1) until instructions.size) {
            val call = instructions[callIndex]
            val isVirtualOrInterface =
                call.opcode == Opcode.INVOKE_VIRTUAL ||
                    call.opcode == Opcode.INVOKE_VIRTUAL_RANGE ||
                    call.opcode == Opcode.INVOKE_INTERFACE ||
                    call.opcode == Opcode.INVOKE_INTERFACE_RANGE
            if (!isVirtualOrInterface) continue

            val method = (call as? ReferenceInstruction)?.reference as? MethodReference ?: continue
            if (method.definingClass != slotNavField.type) continue
            if (method.returnType != "V") continue
            // 12.52+ R8 swaps the SlotNavigation navigate parameters to (Function2, Function1).
            if (method.parameterTypes.map { it.toString() }.sorted() != expectedParams) continue

            val receiverReg =
                when (call) {
                    is FiveRegisterInstruction -> call.registerC
                    is RegisterRangeInstruction -> call.startRegister
                    else -> continue
                }
            if (instructions.valueReachesRegister(igetIndex, slotReg, callIndex, receiverReg)) {
                candidates += callIndex
            }
        }
    }

    return requireExactlyOne("NewX PostDetail SlotNavigation activation call", candidates.distinct()) {
        "index=$it in ${method.definingClass}->${method.name}"
    }
}

private fun MutableClass.expandWithReservedByteRegister(original: MutableMethod): Pair<MutableMethod, Int> {
    val originalRegisterCount =
        original.implementation?.registerCount
            ?: throw PatchException("Method has no implementation: ${original.definingClass}->${original.name}")
    if (originalRegisterCount > 255) {
        throw PatchException(
            "Reserved setting register v$originalRegisterCount exceeds 8-bit limit in " +
                "${original.definingClass}->${original.name}",
        )
    }
    val expanded = original.cloneMutable(additionalRegisters = original.numberOfParameterRegisters + 1)
    methods.remove(original)
    methods.add(expanded)
    return expanded to originalRegisterCount
}

/**
 * Reads the flag that lets a host draw the static reply bar over an empty slot as disabled, so the
 * host falls through to its own "no composer" arm.
 */
private fun MutableMethod.disableStaticReplyBar(label: String, settingRegister: Int, settingId: String) {
    val instructions = instructions.toList()
    val flagIndex =
        requireExactlyOne("NewX $label static reply bar flag", instructions.stringIndices(STATIC_REPLY_BAR_FLAG)) {
            "index=$it"
        }
    val flagRegister = (instructions[flagIndex] as OneRegisterInstruction).registerA
    val call = instructions.getOrNull(flagIndex + 1)
    val callee = (call as? ReferenceInstruction)?.reference as? MethodReference
    val result = instructions.getOrNull(flagIndex + 2)
    if (call == null || callee?.returnType != "Z" || flagRegister !in call.registersUsed ||
        result?.opcode != Opcode.MOVE_RESULT
    ) {
        throw PatchException("NewX $label static reply bar flag read has changed shape: $callee")
    }
    val valueRegister = (result as OneRegisterInstruction).registerA
    insertHook(index = flagIndex + 3, relocateBranchTargets = false) {
        readToggle(settingRegister, settingId)
        ifEqz(settingRegister, Target.Original)
        constInt(valueRegister, 0)
    }
}

/**
 * The post-detail sheet draws the static bar over an empty slot whenever the reply bar style is
 * Quick, without reading [STATIC_REPLY_BAR_FLAG]. The Classic style has no such arm.
 */
private fun MutableMethod.forceClassicReplyBarStyle(ownerType: String, settingRegister: Int, settingId: String) {
    val instructions = instructions.toList()
    val flagIndex =
        requireExactlyOne("NewX quick reply bar flag", instructions.stringIndices(QUICK_REPLY_BAR_FLAG)) { "index=$it" }
    val styles =
        instructions.drop(flagIndex)
            .filter { it.opcode == Opcode.SGET_OBJECT }
            .mapNotNull { (it as? ReferenceInstruction)?.reference as? FieldReference }
            .filter { it.type == it.definingClass }
            .distinct()
    val quick = requireExactlyOne("NewX Quick reply bar style", styles.filter { it.name == "Quick" })
    val classic =
        requireExactlyOne(
            "NewX Classic reply bar style",
            styles.filter { it.name == "Classic" && it.type == quick.type },
        )
    val storeIndex =
        requireExactlyOne(
            "NewX reply bar style store",
            instructions.indices.filter { index ->
                val field = (instructions[index] as? ReferenceInstruction)?.reference as? FieldReference
                instructions[index].opcode == Opcode.IPUT_OBJECT &&
                    field?.definingClass == ownerType && field.type == quick.type
            },
        ) { "index=$it" }
    val styleRegister = (instructions[storeIndex] as TwoRegisterInstruction).registerA
    insertHook(index = storeIndex, relocateBranchTargets = true) {
        readToggle(settingRegister, settingId)
        ifEqz(settingRegister, Target.Original)
        sget(styleRegister, classic)
    }
}

@Suppress("unused")
val newXHidePostReplyBarPatch =
    patch(
        name = "NewX: Hide post reply bar",
        description = "Hides the persistent post-detail reply bar while keeping the compose button available.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)

        val hidePostReplyBar =
            newXToggle(
                id = "newx.post_actions_media.hide_post_reply_bar",
                category = Categories.POST_ACTIONS_MEDIA,
                strings = settingStrings("piko_newx_hide_post_reply_bar_title", summary = "piko_newx_hide_post_reply_bar_summary"),
                order = 100,
                defaultValue = false,
            )

        execute {
            val slotMatches = inlineComposerSlotFingerprint.matchAllOrNull().orEmpty()
            if (slotMatches.size != 2) {
                throw PatchException(
                    "Expected exactly 2 constructors defining '$INLINE_COMPOSER_SLOT_TAG', found ${slotMatches.size}: " +
                        slotMatches.joinToString { "${it.originalClassDef.type}->${it.originalMethod.name}" },
                )
            }

            // Part A: PostDetail activates its inline-composer SlotNavigation in an async coroutine;
            // skipping that activation leaves the child slot empty so post detail and sheet hosts omit
            // the inline composer natively.
            val postDetailInit =
                requireExactlyOne(
                    "NewX PostDetail inline-composer-slot constructor",
                    slotMatches.filter { it.originalClassDef.usesString(POST_DETAIL_CALLBACK) },
                ) { it.originalClassDef.type }
            val slotNavField = resolvePostDetailSlotNavigationField(postDetailInit)
            val activationReaders =
                Fingerprint(
                    filters =
                        listOf(
                            fieldAccess(
                                opcode = Opcode.IGET_OBJECT,
                                definingClass = slotNavField.definingClass,
                                name = slotNavField.name,
                                type = slotNavField.type,
                            ),
                        ),
                ).matchAllOrNull().orEmpty()
            val activationMatch =
                requireExactlyOne("NewX PostDetail inline-composer activation method", activationReaders) {
                    "${it.originalClassDef.type}->${it.originalMethod.name}"
                }
            val activationOwner = mutableClassDefBy(activationMatch.originalClassDef.type)
            val (expandedActivationMethod, activationSettingRegister) =
                activationOwner.expandWithReservedByteRegister(activationMatch.method)
            val activationCallIndex = resolvePostDetailSlotActivationCallIndex(expandedActivationMethod, slotNavField)
            expandedActivationMethod.insertHook(index = activationCallIndex, relocateBranchTargets = true) {
                readToggle(activationSettingRegister, hidePostReplyBar.id)
                ifNez(activationSettingRegister, Target.AfterOriginal(1))
            }

            // Part B: Media viewer checks whether its minimal-composer factory field is non-null before
            // constructing "inline-composer-slot"; zeroing that local right before if-eqz skips slot
            // initialization while preserving Media navigationBars gesture padding.
            val mediaInit =
                requireExactlyOne(
                    "NewX Media inline-composer-slot constructor",
                    slotMatches.filter { it.originalClassDef.usesString(MEDIA_VIEWER_CALLBACK) },
                ) { it.originalClassDef.type }
            val mediaOwner = mutableClassDefBy(mediaInit.originalClassDef.type)
            val (expandedMediaInit, mediaSettingRegister) =
                mediaOwner.expandWithReservedByteRegister(mediaInit.method)
            val mediaInstructions = expandedMediaInit.instructions.toList()
            val gates = mediaInlineComposerFactoryGateCandidates(mediaInit.originalClassDef.type, mediaInstructions)
            if (gates.size > 1) {
                throw PatchException("Expected one NewX media inline-composer factory gate, found ${gates.size}")
            }
            if (gates.isEmpty()) {
                val skip = resolveMediaInlineComposerSlotSkip(mediaInstructions)
                expandedMediaInit.insertHook(index = skip.firstBranchIndex, relocateBranchTargets = true) {
                    readToggle(mediaSettingRegister, hidePostReplyBar.id)
                    ifEqz(mediaSettingRegister, Target.Original)
                    skip.skippedWrites.forEach { register -> constInt(register, 0) }
                    goto(Target.AfterOriginal(skip.skipIndex - skip.firstBranchIndex))
                }
            } else {
                val gate = gates.single()
                if (gate.factoryRegister !in 0..15) {
                    throw PatchException(
                        "Media inline-composer factory register out of 4-bit range: v${gate.factoryRegister}",
                    )
                }
                expandedMediaInit.insertHook(index = gate.ifEqzIndex, relocateBranchTargets = true) {
                    readToggle(mediaSettingRegister, hidePostReplyBar.id)
                    ifEqz(mediaSettingRegister, Target.Original)
                    constInt(gate.factoryRegister, 0)
                }
            }

            // Part C: with the slot left empty, 12.53+ hosts draw a static copy of the bar in its
            // place, so turn that off too. Older targets have no static bar and none of its flags.
            val staticReplyBars = staticReplyBarFingerprint.matchAllOrNull().orEmpty()
            val flagStrings =
                listOf(postDetailInit to STATIC_REPLY_BAR_FLAG, mediaInit to STATIC_REPLY_BAR_FLAG, postDetailInit to QUICK_REPLY_BAR_FLAG)
                    .filter { (init, flag) -> init.originalMethod.instructions.toList().stringIndices(flag).isNotEmpty() }
            if (staticReplyBars.isNotEmpty() || flagStrings.isNotEmpty()) {
                requireExactlyOne("NewX static reply bar", staticReplyBars) {
                    "${it.originalClassDef.type}->${it.originalMethod.name}"
                }
                val postDetailOwner = mutableClassDefBy(postDetailInit.originalClassDef.type)
                val (expandedPostDetailInit, postDetailSettingRegister) =
                    postDetailOwner.expandWithReservedByteRegister(postDetailInit.method)
                expandedPostDetailInit.disableStaticReplyBar("PostDetail", postDetailSettingRegister, hidePostReplyBar.id)
                expandedPostDetailInit.forceClassicReplyBarStyle(
                    postDetailInit.originalClassDef.type,
                    postDetailSettingRegister,
                    hidePostReplyBar.id,
                )
                expandedMediaInit.disableStaticReplyBar("Media", mediaSettingRegister, hidePostReplyBar.id)
            }
        }
    }
