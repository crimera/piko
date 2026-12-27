/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.overflowMenuButton.reels

import app.crimera.patches.instagram.entity.decoder.CURRENT_MEDIA_FIELD
import app.crimera.patches.instagram.entity.decoder.MEDIA_ADD_INFO_CLASS_NAME
import app.crimera.patches.instagram.entity.decoder.MEDIA_CLASS_NAME
import app.crimera.patches.instagram.entity.decoder.decoderEntity
import app.crimera.patches.instagram.misc.download.AddReelButtonFingerprint
import app.crimera.patches.instagram.utils.Constants.ADD_REEL_BTN_OVERFLOW_MENU_BUTTON_CLASS
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.FRAGMENT_ACTIVITY
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.newInstance
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

internal object ClipsItemStateToStringFingerprint : Fingerprint(
    name = "toString",
    strings = listOf("ClipsItemState(lastUserPausedPositionMs="),
)

// Static reel menu builder parameters.
private const val REEL_MENU_STATE_PARAMETER = 2
private const val REEL_MENU_MEDIA_PARAMETER = 3
private const val REEL_MENU_CONTROLLER_PARAMETER = 4
private const val INCLUDE_REEL_BUTTONS =
    "$ADD_REEL_BTN_OVERFLOW_MENU_BUTTON_CLASS->includeCustomReelOverflowButtons" +
        "(Landroid/content/Context;Ljava/lang/Object;Ljava/lang/Object;ILjava/lang/Object;)V"

/**
 * Builds the reel overflow menu, where the carousel state is read for the menu options.
 */
private fun reelMenuBuilderFingerprint(mediaExtraDataField: FieldReference) = Fingerprint(
    classFingerprint = AddReelButtonFingerprint,
    isStatic = true,
    strings = listOf("reels"),
    filters = listOf(
        string("ClipsOrganicMediaItemViewMoreOptionsController"),
        newInstance("L", location = MatchAfterImmediately()),
        fieldAccess(reference = mediaExtraDataField, opcode = Opcode.IGET_OBJECT),
        newInstance("Ljava/util/ArrayList;", location = MatchAfterWithin(1)),
        // The menu rows belong to a separate sheet. Use the viewer that opened it.
        fieldAccess(definingClass = "this", opcode = Opcode.IGET_OBJECT),
        methodCall(
            smali = "Landroidx/fragment/app/Fragment;->requireContext()Landroid/content/Context;",
            location = MatchAfterImmediately(),
        ),
    ),
)

@Suppress("unused")
val hookReelOverflowMenuButton =
    patch(
        description = "This patch hooks reel overflow button list adder",
    ) {
        dependsOn(reelsOverflowMenuButtonEntity, decoderEntity)
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        execute {
            val appActivityField = AddReelButtonFingerprint.originalClassDef.fields.single { it.type == FRAGMENT_ACTIVITY }
            val mediaExtraDataField =
                ClipsItemStateToStringFingerprint.originalClassDef.fields.single { it.type == MEDIA_ADD_INFO_CLASS_NAME }

            val reelMenuBuilder = reelMenuBuilderFingerprint(mediaExtraDataField)
            reelMenuBuilder.method.apply {
                val matches = reelMenuBuilder.instructionMatches
                val builderRegister = matches[1].instruction.registersUsed.single()
                val insertionIndex = matches[2].index
                val viewerField = matches[4].fieldReference
                require(matches[4].instruction.registersUsed.first() == matches[5].instruction.registersUsed.single()) {
                    "Unexpected fragment receiver in the Reels menu"
                }
                require(
                    parameterTypes[REEL_MENU_CONTROLLER_PARAMETER].toString() == definingClass &&
                        parameterTypes[REEL_MENU_MEDIA_PARAMETER].toString() == MEDIA_CLASS_NAME &&
                        parameterTypes[REEL_MENU_STATE_PARAMETER].toString() == mediaExtraDataField.definingClass
                ) { "Unexpected Reels menu parameters" }

                val controllerParameter = p0Register + REEL_MENU_CONTROLLER_PARAMETER
                val mediaParameter = p0Register + REEL_MENU_MEDIA_PARAMETER
                val stateParameter = p0Register + REEL_MENU_STATE_PARAMETER

                // Native overflow menus use index 0 when no carousel state is attached.
                addInstructions(
                    insertionIndex,
                    """
                    move-object/from16 t0, v$controllerParameter
                    iget-object t3, t0, $viewerField
                    iget-object t0, t0, $appActivityField
                    move-object/from16 t1, v$mediaParameter
                    move-object/from16 t2, v$stateParameter
                    iget-object t2, t2, $mediaExtraDataField
                    if-eqz t2, :piko_no_carousel_state
                    iget t2, t2, $CURRENT_MEDIA_FIELD
                    goto :piko_carousel_index_ready
                    :piko_no_carousel_state
                    const/4 t2, 0x0
                    :piko_carousel_index_ready
                    invoke-static {t0, v$builderRegister, t1, t2, t3}, $INCLUDE_REEL_BUTTONS
                    """.trimIndent(),
                )
            }
        }
    }
