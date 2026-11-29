/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.dm

import app.crimera.patches.instagram.misc.directMessage.markChatAsReadPatch.ThreadLongPressButtonActionFingerprint
import app.crimera.patches.instagram.misc.directMessage.markChatAsReadPatch.ThreadLongPressButtonsEnumInitFingerprint
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.smali.ExternalLabel

// Only the manual read action needs the message cursor carried by this parameter.
internal var chatMenuThreadInfoParameter: Int? = null

internal val chatMenuActionPatch = patch {
    dependsOn(settingsPatch)
    execute {
        chatMenuThreadInfoParameter = null
    }
    finalize {
        val contextType = "Landroid/content/Context;"
        val keyType = "Lcom/instagram/model/direct/DirectThreadKey;"
        val buttonType = ThreadLongPressButtonsEnumInitFingerprint.classDef.type
        ThreadLongPressButtonActionFingerprint.apply {
            val context = classDef.fields.single { it.type == contextType }
            val session = classDef.fields.single { it.type == USER_SESSION_CLASS }
            method.apply {
                val button = parameters.indices.single { parameters[it].type == buttonType } + 1
                val key = parameters.indices.single { parameters[it].type == keyType } + 1
                val threadInfo = chatMenuThreadInfoParameter?.let { "move-object/from16 v4, p$it" } ?: "const/4 v4, 0x0"
                addInstructionsWithLabels(
                    0,
                    """
                    move-object/from16 v0, p0
                    iget-object v1, v0, $context
                    iget-object v2, v0, $session
                    move-object/from16 v3, p$button
                    $threadInfo
                    move-object/from16 v5, p$key
                    invoke-static/range {v1 .. v5}, $PATCHES_DESCRIPTOR/dm/ChatMenu;->onButton(${contextType}${USER_SESSION_CLASS}Ljava/lang/Object;Ljava/lang/Object;$keyType)Z
                    move-result v0
                    if-eqz v0, :original
                    return-void
                    """.trimIndent(),
                    ExternalLabel("original", getInstruction(0)),
                )
            }
        }
    }
}
