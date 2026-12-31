/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.profileheader

import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.SETTINGS_REGISTRY_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.instanceOf
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11n
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction20t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction22b
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference

private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
private const val ENUM_DESCRIPTOR = "Ljava/lang/Enum;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val SUPER_FOLLOW_BUTTON_LABEL = "SuperFollowButton"
private val REQUIRED_PROFILE_ACTION_TYPES =
    setOf("Edit", "Mention", "Message", "Share", "Subscribe", "Subscribed")
private val REQUIRED_PROFILE_BUTTON_TONES = setOf("Purple", "Red")

private val profileButtonToneEnumFingerprint =
    Fingerprint(
        name = "<clinit>",
        custom = { _, classDef ->
            classDef.superclass == ENUM_DESCRIPTOR &&
                classDef.type.startsWith("Lcom/x/profile/header/") &&
                classDef.fields
                    .mapTo(mutableSetOf()) { it.name }
                    .containsAll(REQUIRED_PROFILE_BUTTON_TONES)
        },
    )

private val profileActionTypeEnumFingerprint =
    Fingerprint(
        name = "<clinit>",
        custom = { _, classDef ->
            classDef.superclass == ENUM_DESCRIPTOR &&
                classDef.fields
                    .mapTo(mutableSetOf()) { it.name }
                    .containsAll(REQUIRED_PROFILE_ACTION_TYPES)
        },
    )

private val superFollowButtonToStringFingerprint =
    Fingerprint(
        name = "toString",
        returnType = STRING_DESCRIPTOR,
        parameters = emptyList(),
        filters = listOf(string(SUPER_FOLLOW_BUTTON_LABEL, comparison = StringComparisonType.EQUALS)),
        custom = { _, classDef ->
            classDef.interfaces.isNotEmpty()
        },
    )

private val followButtonToStringFingerprint =
    Fingerprint(
        name = "toString",
        returnType = STRING_DESCRIPTOR,
        parameters = emptyList(),
        filters = listOf(string("FollowButton(", comparison = StringComparisonType.STARTS_WITH)),
        custom = { _, classDef ->
            classDef.interfaces.isNotEmpty()
        },
    )

@Suppress("unused")
val newXHideProfileSubscribeButtonPatch =
    patch(
        name = "NewX: Hide profile Subscribe button",
        description = "Hides the Subscribe button on NewX profile pages.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)

        val hideProfileSubscribeButton =
            newXToggle(
                id = "newx.post_actions_media.hide_profile_subscribe_button",
                category = Categories.POST_ACTIONS_MEDIA,
                strings = settingStrings(
                    "piko_newx_hide_profile_subscribe_button_title",
                    summary = "piko_newx_hide_profile_subscribe_button_summary",
                ),
                order = 116,
                defaultValue = false,
            )

        execute {
            val followInterfaces =
                followButtonToStringFingerprint
                    .matchAllOrNull()
                    .orEmpty()
                    .flatMap { it.originalClassDef.interfaces.map(CharSequence::toString) }
                    .toSet()
            val superFollowDescriptor =
                requireExactlyOne(
                    "NewX profile SuperFollowButton model",
                    superFollowButtonToStringFingerprint
                        .matchAllOrNull()
                        .orEmpty()
                        .filter { match ->
                            match.originalClassDef.interfaces.any { it.toString() in followInterfaces }
                        },
                ) { it.originalClassDef.type }.originalClassDef.type

            val rendererMatch =
                requireExactlyOne(
                    "NewX profile primary button renderer",
                    Fingerprint(
                        returnType = "V",
                        filters = listOf(instanceOf(superFollowDescriptor)),
                        custom = { method, _ ->
                            val params = method.parameterDescriptors()
                            COMPOSER_DESCRIPTOR in params &&
                                params.lastOrNull() == "I"
                        },
                    ).matchAllOrNull().orEmpty(),
                ) { it.originalMethod.toString() }

            val method = rendererMatch.method
            val impl = method.implementation
                ?: throw PatchException("NewX profile primary button renderer has no implementation: $method")
            val code = method.instructions.toList()
            val (offsets, indexByOffset) = code.instructionOffsets()

            val instanceOfIndex =
                requireExactlyOne(
                    "NewX SuperFollowButton instance-of check in $method",
                    code.indices.filter { idx ->
                        code[idx].opcode == Opcode.INSTANCE_OF &&
                            code[idx].getReference<TypeReference>()?.type == superFollowDescriptor
                    },
                )
            val ifEqzIndex = instanceOfIndex + 1
            val ifEqz = code.getOrNull(ifEqzIndex) as? OffsetInstruction
                ?: throw PatchException("Expected IF_EQZ after SuperFollowButton INSTANCE_OF in $method")
            if (code[ifEqzIndex].opcode != Opcode.IF_EQZ) {
                throw PatchException("Expected IF_EQZ after SuperFollowButton INSTANCE_OF in $method, found ${code[ifEqzIndex].opcode}")
            }
            val skipTargetIndex = indexByOffset[offsets[ifEqzIndex] + ifEqz.codeOffset]
                ?: throw PatchException("Unresolved IF_EQZ target for SuperFollowButton in $method")

            // Keep Compose's startReplaceGroup/endReplaceGroup calls balanced so slot tables stay
            // valid and the renderer never falls through to ThrowNoWhenBranchMatchedException.
            val startReplaceGroupIndex =
                ((ifEqzIndex + 1) until minOf(skipTargetIndex, ifEqzIndex + 5)).firstOrNull { idx ->
                    val insn = code[idx]
                    val ref = insn.getReference<MethodReference>()
                    insn.opcode == Opcode.INVOKE_VIRTUAL &&
                        ref != null &&
                        ref.returnType == "V" &&
                        ref.parameterTypes.map(CharSequence::toString) == listOf("I")
                } ?: throw PatchException("NewX SuperFollowButton startReplaceGroup call not found in $method")

            val startRef = code[startReplaceGroupIndex].getReference<MethodReference>()!!
            val composerImpl = startRef.definingClass
            val composerReg = code[startReplaceGroupIndex].registersUsed.getOrNull(0)
                ?: throw PatchException("NewX SuperFollowButton startReplaceGroup has no composer register in $method")
            val groupKeyReg = code[startReplaceGroupIndex].registersUsed.getOrNull(1)
                ?: throw PatchException("NewX SuperFollowButton startReplaceGroup has no key register in $method")
            if (composerReg > 15 || groupKeyReg > 15) {
                throw PatchException("NewX SuperFollowButton registers exceed 4-bit limit (c=v$composerReg, k=v$groupKeyReg) in $method")
            }

            val endReplaceGroupIndex = skipTargetIndex - 2
            val gotoIndex = skipTargetIndex - 1
            val endRef = code.getOrNull(endReplaceGroupIndex)?.getReference<MethodReference>()
            if (code.getOrNull(gotoIndex)?.opcode !in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32) ||
                code.getOrNull(endReplaceGroupIndex)?.opcode != Opcode.INVOKE_VIRTUAL ||
                endRef == null ||
                endRef.definingClass != composerImpl ||
                endRef.returnType != "V" ||
                endRef.parameterTypes.map(CharSequence::toString) != listOf("Z")
            ) {
                throw PatchException("NewX SuperFollowButton endReplaceGroup/goto pattern changed in $method")
            }

            // Prove groupKeyReg is immediately overwritten after startReplaceGroup without being read.
            val nextInsn = code.getOrNull(startReplaceGroupIndex + 1)
                ?: throw PatchException("Missing instruction after startReplaceGroup in $method")
            val nextTwo = nextInsn as? TwoRegisterInstruction
            val nextOne = nextInsn as? OneRegisterInstruction
            val overwrittenCleanly =
                (nextInsn.opcode == Opcode.AND_INT_LIT8 &&
                    nextTwo != null &&
                    nextTwo.registerA == groupKeyReg &&
                    nextTwo.registerB != groupKeyReg) ||
                    (nextInsn.opcode in setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST) &&
                        nextOne != null &&
                        nextOne.registerA == groupKeyReg)
            if (!overwrittenCleanly) {
                throw PatchException(
                    "Cannot prove v$groupKeyReg is dead after startReplaceGroup in $method (next=${nextInsn.opcode})",
                )
            }

            val getBoolRef = ImmutableMethodReference(
                SETTINGS_REGISTRY_DESCRIPTOR,
                "getBooleanOrDefault",
                listOf(STRING_DESCRIPTOR),
                "Z",
            )
            val insertAt = startReplaceGroupIndex + 1
            val origLabel = impl.newLabelForIndex(insertAt)
            val gotoLabel = impl.newLabelForIndex(gotoIndex)
            val injected = listOf(
                BuilderInstruction21c(
                    Opcode.CONST_STRING,
                    groupKeyReg,
                    ImmutableStringReference(hideProfileSubscribeButton.id),
                ),
                BuilderInstruction35c(
                    Opcode.INVOKE_STATIC,
                    1,
                    groupKeyReg,
                    0,
                    0,
                    0,
                    0,
                    getBoolRef,
                ),
                BuilderInstruction11x(Opcode.MOVE_RESULT, groupKeyReg),
                BuilderInstruction21t(Opcode.IF_EQZ, groupKeyReg, origLabel),
                BuilderInstruction11n(
                    Opcode.CONST_4,
                    groupKeyReg,
                    0,
                ),
                BuilderInstruction35c(
                    Opcode.INVOKE_VIRTUAL,
                    2,
                    composerReg,
                    groupKeyReg,
                    0,
                    0,
                    0,
                    endRef,
                ),
                BuilderInstruction20t(Opcode.GOTO_16, gotoLabel),
            )
            injected.forEachIndexed { offset, instruction ->
                impl.addInstruction(insertAt + offset, instruction)
            }
            // Touch instructions size to force dexlib2 offset fixup check.
            impl.instructions.size
            // Ensure the sealed interface class still exists in the APK.
            if (classDefByOrNull(superFollowDescriptor) == null) {
                throw PatchException("Missing SuperFollowButton class: $superFollowDescriptor")
            }

            // Also hide the compact Subscribe/Subscribed icon button in profile additionalSmallActionButtons.
            val actionTypeEnumDescriptor =
                requireExactlyOne(
                    "NewX profile action button type enum",
                    profileActionTypeEnumFingerprint
                        .matchAllOrNull()
                        .orEmpty()
                        .distinctBy { it.originalClassDef.type },
                ) { it.originalClassDef.type }.originalClassDef.type

            val smallActionsBuilderMatch =
                requireExactlyOne(
                    "NewX profile small Subscribe action builder",
                    Fingerprint(
                        filters = listOf(
                            fieldAccess(
                                opcode = Opcode.SGET_OBJECT,
                                definingClass = actionTypeEnumDescriptor,
                                name = "Subscribed",
                            ),
                        ),
                        custom = { method, classDef ->
                            classDef.type != actionTypeEnumDescriptor &&
                                !AccessFlags.STATIC.isSet(method.accessFlags) &&
                                method.name != "<clinit>" &&
                                method.implementation?.instructions?.any { insn ->
                                    val ref = insn.getReference<FieldReference>()
                                    insn.opcode == Opcode.SGET_OBJECT &&
                                        ref?.definingClass == actionTypeEnumDescriptor &&
                                        ref.name == "Subscribe"
                                } == true
                        },
                    ).matchAllOrNull().orEmpty(),
                ) { it.originalMethod.toString() }

            val builderMethod = smallActionsBuilderMatch.method
            val builderImpl = builderMethod.implementation
                ?: throw PatchException("NewX small Subscribe builder has no implementation: $builderMethod")
            val builderCode = builderMethod.instructions.toList()
            val subscribeIdx =
                requireExactlyOne(
                    "Subscribe enum access in $builderMethod",
                    builderCode.indices.filter { idx ->
                        val ref = builderCode[idx].getReference<FieldReference>()
                        builderCode[idx].opcode == Opcode.SGET_OBJECT &&
                            ref?.definingClass == actionTypeEnumDescriptor &&
                            ref.name == "Subscribe"
                    },
                )
            val subscribedIdx =
                requireExactlyOne(
                    "Subscribed enum access in $builderMethod",
                    builderCode.indices.filter { idx ->
                        val ref = builderCode[idx].getReference<FieldReference>()
                        builderCode[idx].opcode == Opcode.SGET_OBJECT &&
                            ref?.definingClass == actionTypeEnumDescriptor &&
                            ref.name == "Subscribed"
                    },
                )
            val firstEnumIdx = minOf(subscribeIdx, subscribedIdx)
            val guardIdx =
                ((firstEnumIdx - 1) downTo maxOf(0, firstEnumIdx - 20)).firstOrNull { idx ->
                    val invokeInsn = builderCode.getOrNull(idx - 2) ?: return@firstOrNull false
                    val moveResultInsn = builderCode.getOrNull(idx - 1) ?: return@firstOrNull false
                    val branchInsn = builderCode[idx]
                    val ref = invokeInsn.getReference<MethodReference>()
                    invokeInsn.opcode in setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE) &&
                        ref != null &&
                        ref.returnType == "Z" &&
                        ref.parameterTypes.size == 1 &&
                        moveResultInsn.opcode == Opcode.MOVE_RESULT &&
                        branchInsn.opcode in setOf(Opcode.IF_EQZ, Opcode.IF_NEZ) &&
                        (moveResultInsn as OneRegisterInstruction).registerA ==
                        (branchInsn as OneRegisterInstruction).registerA
                } ?: throw PatchException(
                    "NewX Subscribe eligibility check before enum access not found in $builderMethod",
                )

            val flagReg = (builderCode[guardIdx] as OneRegisterInstruction).registerA
            if (flagReg > 15) {
                throw PatchException(
                    "NewX Subscribe eligibility register v$flagReg exceeds 4-bit limit in $builderMethod",
                )
            }
            val (builderOffsets, builderIndexByOffset) = builderCode.instructionOffsets()
            val isTargeted =
                builderCode.indices.any { idx ->
                    val offsetInsn = builderCode[idx] as? OffsetInstruction ?: return@any false
                    builderIndexByOffset[builderOffsets[idx] + offsetInsn.codeOffset] == guardIdx
                }
            if (isTargeted) {
                throw PatchException("Unexpected branch target at Subscribe guard idx=$guardIdx in $builderMethod")
            }

            val origBranchLabel = builderImpl.newLabelForIndex(guardIdx)
            val smallActionInjected = listOf(
                BuilderInstruction21t(Opcode.IF_EQZ, flagReg, origBranchLabel),
                BuilderInstruction21c(
                    Opcode.CONST_STRING,
                    flagReg,
                    ImmutableStringReference(hideProfileSubscribeButton.id),
                ),
                BuilderInstruction35c(
                    Opcode.INVOKE_STATIC,
                    1,
                    flagReg,
                    0,
                    0,
                    0,
                    0,
                    getBoolRef,
                ),
                BuilderInstruction11x(Opcode.MOVE_RESULT, flagReg),
                BuilderInstruction22b(Opcode.XOR_INT_LIT8, flagReg, flagReg, 1),
            )
            smallActionInjected.forEachIndexed { offset, instruction ->
                builderImpl.addInstruction(guardIdx + offset, instruction)
            }
            builderImpl.instructions.size

            // Also hide the Purple Subscribe icon button in the redesigned profile secondary action row.
            val toneEnumDescriptor =
                requireExactlyOne(
                    "NewX profile button tone enum",
                    profileButtonToneEnumFingerprint
                        .matchAllOrNull()
                        .orEmpty()
                        .distinctBy { it.originalClassDef.type },
                ) { it.originalClassDef.type }.originalClassDef.type

            val secondaryBuilderMatch =
                requireExactlyOne(
                    "NewX profile secondary Subscribe action builder",
                    Fingerprint(
                        filters = listOf(
                            fieldAccess(
                                opcode = Opcode.SGET_OBJECT,
                                definingClass = toneEnumDescriptor,
                                name = "Purple",
                            ),
                        ),
                        custom = { method, classDef ->
                            classDef.type != toneEnumDescriptor &&
                                !AccessFlags.STATIC.isSet(method.accessFlags) &&
                                method.name != "<clinit>"
                        },
                    ).matchAllOrNull().orEmpty(),
                ) { it.originalMethod.toString() }

            val secMethod = secondaryBuilderMatch.method
            val secCode = secMethod.instructions.toList()
            val (secOffsets, secIndexByOffset) = secCode.instructionOffsets()
            val purpleIndices =
                secCode.indices.filter { idx ->
                    val ref = secCode[idx].getReference<FieldReference>()
                    secCode[idx].opcode == Opcode.SGET_OBJECT &&
                        ref?.definingClass == toneEnumDescriptor &&
                        ref.name == "Purple"
                }
            if (purpleIndices.size != 2) {
                throw PatchException(
                    "Expected 2 Purple Subscribe accesses in $secMethod, found ${purpleIndices.size}",
                )
            }
            val firstPurple = purpleIndices[0]
            val gotoAfterFirst =
                ((firstPurple + 1) until minOf(secCode.size, firstPurple + 6)).firstOrNull { idx ->
                    secCode[idx].opcode in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)
                } ?: throw PatchException("Missing GOTO after first Purple Subscribe button in $secMethod")
            val moveToResult = secCode.getOrNull(gotoAfterFirst - 1) as? TwoRegisterInstruction
                ?: throw PatchException("Expected MOVE_OBJECT storing Subscribe item before GOTO in $secMethod")
            val subscribeReg = moveToResult.registerA
            val mergeOffset = secOffsets[gotoAfterFirst] + (secCode[gotoAfterFirst] as OffsetInstruction).codeOffset
            val mergeIndex = secIndexByOffset[mergeOffset]
                ?: throw PatchException("Unresolved merge target after Purple Subscribe button in $secMethod")
            val mergeInvoke = secCode.getOrNull(mergeIndex)
                ?: throw PatchException("Missing merge instruction at idx=$mergeIndex in $secMethod")
            val mergeMoveResult = secCode.getOrNull(mergeIndex + 1) as? OneRegisterInstruction
            if (mergeInvoke.opcode !in setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE) ||
                mergeInvoke.getReference<MethodReference>()?.returnType != "Z" ||
                secCode.getOrNull(mergeIndex + 1)?.opcode != Opcode.MOVE_RESULT ||
                mergeMoveResult == null
            ) {
                throw PatchException("Unexpected instruction at Purple Subscribe merge idx=$mergeIndex in $secMethod")
            }
            val tempReg = mergeMoveResult.registerA
            if (subscribeReg > 15 || tempReg > 15 || tempReg == subscribeReg || tempReg in mergeInvoke.registersUsed) {
                throw PatchException(
                    "Invalid registers for Purple Subscribe hook (sub=v$subscribeReg, tmp=v$tempReg) in $secMethod",
                )
            }
            // Both Purple Subscribe branches converge at mergeIndex (and the null branch falls through
            // with v<subscribeReg> = null). Clear the item there when the setting is enabled.
            secMethod.insertHook(index = mergeIndex, relocateBranchTargets = true) {
                ifEqz(subscribeReg, Target.Original)
                constString(tempReg, hideProfileSubscribeButton.id)
                invokeStatic(
                    methodReference("$SETTINGS_REGISTRY_DESCRIPTOR->getBooleanOrDefault(Ljava/lang/String;)Z"),
                    tempReg,
                )
                moveResult(tempReg, "Z")
                ifEqz(tempReg, Target.Original)
                constInt(subscribeReg, 0)
            }
        }
    }

private fun List<Instruction>.instructionOffsets(): Pair<IntArray, Map<Int, Int>> {
    val offsets = IntArray(size)
    val indexByOffset = mutableMapOf<Int, Int>()
    var codeOffset = 0
    forEachIndexed { index, instruction ->
        offsets[index] = codeOffset
        indexByOffset[codeOffset] = index
        codeOffset += instruction.codeUnits
    }
    return offsets to indexByOffset
}
