package app.crimera.patches.newx.misc.inlineactions

import app.crimera.bytecode.Block
import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.hasComposeShape
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.models.ResolvedNewXInlineActionModels
import app.crimera.patches.newx.models.ResolvedNewXInlineDownloadModels
import app.crimera.patches.newx.settings.resolveNewXIconField
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.literal
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
private const val INTEGER_DESCRIPTOR = "Ljava/lang/Integer;"
private const val INTEGER_VALUE_OF = "Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;"

/**
 * Adds the injected inline download action to the new video player's vertical action rail.
 *
 * The player's GalleryActionBar keeps only action entries whose type has an integer rank, then
 * renders each entry with the inline action item renderer. The injected download entry carries
 * TwitterShare, which the gallery rank mapper does not know and the item renderer has no branch
 * for. Teach both about TwitterShare: give it a rank after Share, route it through the Share arm,
 * and swap that arm's label and icon to Download and the download icon. Click handling already
 * reaches [InlineDownloadButton.handleEvent] through the shared action presenter.
 */
internal fun patchGalleryActionRailDownload(
    entryModels: ResolvedNewXInlineActionModels,
    downloadModels: ResolvedNewXInlineDownloadModels,
) {
    val actionType = entryModels.postActionTypeDescriptor
    val twitterShare = downloadModels.twitterShareActionField
    if (twitterShare.type != actionType) {
        throw PatchException(
            "NewX gallery download action type mismatch: $twitterShare vs $actionType",
        )
    }
    val shareLabel = resourceId(ResourceType.STRING, "button_action_share").toInt()
    val downloadLabel = resourceId(ResourceType.STRING, "download").toInt()
    val downloadIcon =
        resolveNewXIconField(drawableName = "ic_vector_incoming_stroke", label = "gallery download")

    patchGalleryActionRank(actionType, twitterShare)
    patchGalleryActionItemRenderer(
        actionType = actionType,
        twitterShare = twitterShare,
        downloadIcon = downloadIcon,
        shareLabel = shareLabel,
        downloadLabel = downloadLabel,
    )
}

/**
 * The rank mapper is the only static method that maps an action type to a boxed Integer. The gallery
 * filter (null means "not shown") and the gallery sort comparator both read it. Download takes the
 * rank after the highest one the mapper returns, so it stays last if the app adds actions.
 */
private fun patchGalleryActionRank(
    actionType: String,
    twitterShare: FieldReference,
) {
    val method =
        requireExactlyOne(
            "NewX gallery action rank mapper",
            Fingerprint(
                returnType = INTEGER_DESCRIPTOR,
                custom = { method, _ ->
                    AccessFlags.STATIC.isSet(method.accessFlags) &&
                        method.implementation != null &&
                        method.parameterDescriptors().count { it == actionType } == 1
                },
            ).scopedMatchAll(),
        ).method
    val instructions = method.instructions.toList()
    val ranks =
        instructions.indices
            .filter { index ->
                instructions[index].getReference<MethodReference>()?.toString() == INTEGER_VALUE_OF
            }.map { index ->
                val origin =
                    instructions[index].registersUsed.singleOrNull()?.let { register ->
                        method.resolveValueOriginAt(index, register)
                    } as? ValueOrigin.Definition
                origin?.let { (instructions[it.index] as? NarrowLiteralInstruction)?.narrowLiteral }
                    ?: throw PatchException("NewX gallery action rank is not a constant at $index in $method")
            }
    val downloadRank =
        ranks.maxOrNull()?.plus(1)
            ?: throw PatchException("NewX gallery action rank mapper returns no ranks: $method")
    val actionRegister = method.parameterRegister(method.parameterDescriptors().indexOf(actionType))
    requireFourBitRegister(actionRegister, method)

    method.insertHook(0, relocateBranchTargets = false) {
        val scratch = scratchRegister(RegisterLimit.FOUR_BIT)
        sget(scratch, twitterShare)
        ifNe(actionRegister, scratch, Target.Original)
        constInt(scratch, downloadRank)
        invokeStatic(methodReference(INTEGER_VALUE_OF), scratch)
        moveResult(scratch, INTEGER_DESCRIPTOR)
        returnObject(scratch)
    }
}

/**
 * The item renderer is the only static composable that takes an action type and loads the share
 * label. It switches on the action type, and the Share arm loads the share label and then its icon.
 */
private fun patchGalleryActionItemRenderer(
    actionType: String,
    twitterShare: FieldReference,
    downloadIcon: FieldReference,
    shareLabel: Int,
    downloadLabel: Int,
) {
    val method =
        requireExactlyOne(
            "NewX gallery action item renderer",
            Fingerprint(
                returnType = "V",
                filters = listOf(literal(shareLabel)),
                custom = { method, _ ->
                    AccessFlags.STATIC.isSet(method.accessFlags) &&
                        method.parameterDescriptors().let { parameters ->
                            parameters.hasComposeShape(required = listOf(COMPOSER_DESCRIPTOR)) &&
                                parameters.count { it == actionType } == 1
                        }
                },
            ).scopedMatchAll(),
        ).method
    val instructions = method.instructions.toList()
    val actionParameter = method.parameterRegister(method.parameterDescriptors().indexOf(actionType))

    val (switchIndex, actionRegister) =
        requireExactlyOne(
            "NewX gallery action type switch in $method",
            instructions.indices.mapNotNull { index ->
                method.actionTypeSwitchReceiver(index, actionType, actionParameter)?.let { index to it }
            },
        )
    requireFourBitRegister(actionRegister, method)
    val switchRegister = (instructions[switchIndex] as OneRegisterInstruction).registerA
    val entries =
        method.switchEntries(switchIndex)
            ?: throw PatchException("NewX gallery action switch payload is unsupported in $method")

    val shareLabelIndex =
        requireExactlyOne(
            "NewX gallery share label load in $method",
            instructions.indices.filter { index ->
                (instructions[index] as? NarrowLiteralInstruction)?.narrowLiteral == shareLabel
            },
        )
    val successors =
        method.normalControlFlowSuccessors()
            ?: throw PatchException("NewX gallery action control flow is unsupported in $method")
    val (shareEntry, sharePath) =
        requireExactlyOne(
            "NewX gallery share arm in $method",
            (entries.byKey.values + entries.fallthrough)
                .distinct()
                .map { entry -> entry to successors.unconditionalPathFrom(entry) }
                .filter { (_, path) -> shareLabelIndex in path },
        )
    val shareIconIndex =
        requireExactlyOne(
            "NewX gallery share icon load in $method",
            sharePath.drop(sharePath.indexOf(shareLabelIndex) + 1).filter { index ->
                instructions[index].opcode == Opcode.SGET_OBJECT &&
                    instructions[index].getReference<FieldReference>()?.type == downloadIcon.type
            },
        )
    // An absent key selects the default arm, so any unused key reaches Share when it is the default.
    val shareSwitchValue =
        entries.byKey.entries.firstOrNull { (_, target) -> target == shareEntry }?.key
            ?: generateSequence(0) { it + 1 }.first { it !in entries.byKey }

    fun registerWrittenAt(index: Int): Int = (instructions[index] as OneRegisterInstruction).registerA

    // Every hook compares the action type just before the instruction at its index.
    val hooks =
        listOf<Pair<Int, Block.() -> Unit>>(
            switchIndex to { constInt(switchRegister, shareSwitchValue) },
            shareLabelIndex + 1 to { constInt(registerWrittenAt(shareLabelIndex), downloadLabel) },
            shareIconIndex + 1 to { sget(registerWrittenAt(shareIconIndex), downloadIcon) },
        )
    hooks.forEach { (index, _) ->
        if (!method.provesParameterValue(index, actionRegister, actionParameter)) {
            throw PatchException("NewX gallery action type is not in v$actionRegister at $index in $method")
        }
    }
    // Insert from the highest index down so the remaining indices stay valid.
    hooks.sortedByDescending { (index, _) -> index }.forEach { (index, replaceValue) ->
        method.insertHook(index, relocateBranchTargets = true) {
            val scratch = scratchRegister(RegisterLimit.FOUR_BIT)
            sget(scratch, twitterShare)
            ifNe(actionRegister, scratch, Target.Original)
            replaceValue()
        }
    }
}

/**
 * Returns the register holding the action type when the switch at [switchIndex] selects on that
 * parameter's ordinal, either directly or through R8's ordinal lookup array.
 */
private fun Method.actionTypeSwitchReceiver(
    switchIndex: Int,
    actionType: String,
    actionParameter: Int,
): Int? {
    val code = implementation?.instructions?.toList() ?: return null
    val switch = code[switchIndex]
    if (switch.opcode != Opcode.PACKED_SWITCH && switch.opcode != Opcode.SPARSE_SWITCH) return null

    fun definitionOf(index: Int, register: Int): Int? =
        (resolveValueOriginAt(index, register) as? ValueOrigin.Definition)?.index

    val selector = definitionOf(switchIndex, (switch as OneRegisterInstruction).registerA) ?: return null
    val ordinalResult =
        if (code[selector].opcode == Opcode.AGET) {
            definitionOf(selector, (code[selector] as ThreeRegisterInstruction).registerC) ?: return null
        } else {
            selector
        }
    if (code[ordinalResult].opcode != Opcode.MOVE_RESULT) return null
    // The verifier requires move-result to directly follow its invoke.
    val ordinalCall = ordinalResult - 1
    val reference = code[ordinalCall].getReference<MethodReference>() ?: return null
    if (reference.name != "ordinal" || reference.returnType != "I" ||
        reference.definingClass !in setOf("Ljava/lang/Enum;", actionType)
    ) {
        return null
    }
    return code[ordinalCall].registersUsed.singleOrNull()?.takeIf { register ->
        provesParameterValue(ordinalCall, register, actionParameter)
    }
}

/** Indices executed from [entry] until control flow first branches, ends, or repeats. */
private fun List<List<Int>>.unconditionalPathFrom(entry: Int): List<Int> {
    val path = linkedSetOf<Int>()
    var index: Int? = entry
    while (index != null && path.add(index)) index = this[index].singleOrNull()
    return path.toList()
}

private fun requireFourBitRegister(register: Int, method: Method) {
    if (register > RegisterLimit.FOUR_BIT.maximum) {
        throw PatchException("NewX gallery action type register v$register exceeds 4 bits in $method")
    }
}
