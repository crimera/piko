/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.profileheader

import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.destinationRegisterOrNull
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.newx.models.fieldForToStringLabel
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.SETTINGS_REGISTRY_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val PROFILE_MENU_ITEMS_PREFIX = "ProfileMenuItems(askGrokItem="
private const val PROFILE_COVER_TRAILING_ACTIONS_PREFIX = "ProfileCoverTrailingActions(grok="

private val profileMenuItemsToStringFingerprint =
    Fingerprint(
        definingClass = "Lcom/x/profile/header/",
        name = "toString",
        returnType = STRING_DESCRIPTOR,
        parameters = emptyList(),
        filters = listOf(string(PROFILE_MENU_ITEMS_PREFIX)),
    )

private val profileCoverTrailingActionsToStringFingerprint =
    Fingerprint(
        definingClass = "Lcom/x/profile/header/",
        name = "toString",
        returnType = STRING_DESCRIPTOR,
        parameters = emptyList(),
        filters = listOf(string(PROFILE_COVER_TRAILING_ACTIONS_PREFIX)),
    )

private fun hookNullableObjectFieldToNull(
    classType: String,
    field: FieldReference,
    settingId: String,
    label: String,
) {
    if (!field.type.startsWith("L")) {
        throw PatchException("Expected object field for $label, got $field")
    }

    val mutableClass = mutableClassDefBy(classType)
    val constructor =
        requireExactlyOne(
            "$label constructor",
            mutableClass.methods.filter { method ->
                if (method.name != "<init>") return@filter false
                val insns = method.implementation?.instructions.orEmpty()
                insns.any {
                    it.opcode == Opcode.IPUT_OBJECT &&
                        it.getReference<FieldReference>()?.toString() == field.toString()
                }
            },
        ) { it.toString() }

    val implementation =
        constructor.implementation
            ?: throw PatchException("$label constructor has no implementation: $constructor")
    if (implementation.registerCount < 2) {
        throw PatchException("$label constructor needs at least 2 registers: ${implementation.registerCount}")
    }

    val thisRegister = constructor.p0Register
    val constructorInstructions = constructor.instructions.toList()
    if (constructorInstructions.any { it.destinationRegisterOrNull() == thisRegister }) {
        throw PatchException("$label constructor overwrites receiver register v$thisRegister: $constructor")
    }

    val returnIndices =
        constructorInstructions.indices
            .filter { constructorInstructions[it].opcode == Opcode.RETURN_VOID }
            .sortedDescending()
    if (returnIndices.isEmpty()) {
        throw PatchException("$label constructor has no return-void instruction: $constructor")
    }

    val receiverReg = if (thisRegister <= 15) thisRegister else 0
    val scratchReg = if (thisRegister <= 15) (if (thisRegister == 0) 1 else 0) else 1

    returnIndices.forEach { returnIndex ->
        constructor.insertHook(index = returnIndex, relocateBranchTargets = true) {
            constString(scratchReg, settingId)
            invokeStatic(
                methodReference(
                    "$SETTINGS_REGISTRY_DESCRIPTOR->getBooleanOrDefault(Ljava/lang/String;)Z",
                ),
                scratchReg,
            )
            moveResult(scratchReg, "Z")
            ifEqz(scratchReg, Target.Original)
            if (thisRegister > 15) {
                move(receiverReg, thisRegister, classType)
            }
            constInt(scratchReg, 0)
            iput(scratchReg, receiverReg, field)
        }
    }
}

@Suppress("unused")
val newXHideProfileGrokButtonPatch =
    patch(
        name = "NewX: Hide profile Grok button",
        description = "Hides the Grok button from NewX profile headers.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        val hideProfileGrokButton =
            newXToggle(
                id = "newx.post_actions_media.hide_profile_grok_button",
                category = Categories.POST_ACTIONS_MEDIA,
                strings = settingStrings("piko_newx_hide_profile_grok_button"),
                order = 165,
                defaultValue = false,
            )

        execute {
            val menuItemsMatch =
                requireExactlyOne(
                    "NewX ProfileMenuItems.toString",
                    profileMenuItemsToStringFingerprint.scopedMatchAllOrNull().orEmpty(),
                ) { it.classDef.type }
            val askGrokItemField =
                menuItemsMatch.originalMethod.fieldForToStringLabel(PROFILE_MENU_ITEMS_PREFIX)
            hookNullableObjectFieldToNull(
                classType = menuItemsMatch.classDef.type,
                field = askGrokItemField,
                settingId = hideProfileGrokButton.id,
                label = "NewX ProfileMenuItems",
            )

            val coverTrailingMatch =
                requireAtMostOne(
                    "NewX ProfileCoverTrailingActions.toString",
                    profileCoverTrailingActionsToStringFingerprint.scopedMatchAllOrNull().orEmpty(),
                ) { it.classDef.type }
            if (coverTrailingMatch != null) {
                val grokField =
                    coverTrailingMatch.originalMethod.fieldForToStringLabel(PROFILE_COVER_TRAILING_ACTIONS_PREFIX)
                hookNullableObjectFieldToNull(
                    classType = coverTrailingMatch.classDef.type,
                    field = grokField,
                    settingId = hideProfileGrokButton.id,
                    label = "NewX ProfileCoverTrailingActions",
                )
            }
        }
    }
