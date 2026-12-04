/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.comment.copyMediaComment

import app.crimera.patches.instagram.entity.commentDataEntity.commentDataEntity
import app.crimera.patches.instagram.entity.decoder.decoderEntity
import app.crimera.patches.instagram.entity.mediadata.mediaDataEntity
import app.crimera.patches.instagram.misc.comment.addButtonAttribute
import app.crimera.patches.instagram.misc.comment.addButtonInterface
import app.crimera.patches.instagram.misc.comment.addCommentPatch
import app.crimera.patches.instagram.misc.comment.chatButtonConstructorFingerprint
import app.crimera.patches.instagram.misc.comment.commentButtonClickCheckPatch
import app.crimera.patches.instagram.misc.comment.copyComment.CopyTextChatButtonToStringFingerprint
import app.crimera.patches.instagram.misc.comment.debugComment.debugCommentPatch
import app.crimera.patches.instagram.misc.comment.nativeChatButtonResources
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.patch.patch

// Mirrors the save media comment patch, but copies the comment image itself
// to the clipboard instead of saving it as a file.
@Suppress("unused")
val copyMediaCommentPatch =
    patch(
        name = "Copy media comment",
        description = "Adds a button to copy media comments on posts and reels as an image.",
        default = true,
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        dependsOn(
            settingsPatch,
            addCommentPatch,
            commentButtonClickCheckPatch,
            commentDataEntity,
            mediaDataEntity,
            decoderEntity,
            debugCommentPatch,
        )
        execute {
            // Reuse the native copy action's icon; the label comes from our own
            // string so the row reads "Copy media" instead of "Copy".
            val (stringLateral, drawableLateral) = nativeChatButtonResources(
                chatButtonConstructorFingerprint(CopyTextChatButtonToStringFingerprint.originalClassDef.type),
            )

            addButtonAttribute(
                stringLateral,
                drawableLateral,
                InitCopyMediaButtonExtensionFingerprint,
                InitCopyMediaButtonInitExtensionFingerprint,
                stringIdMethod = "$COPY_MEDIA_BUTTON_EXTENSION_CLASS->getLabelResourceId()I",
            )
            addButtonInterface(InitCopyMediaButtonExtensionFingerprint)

            enableSettings("copyMediaCommentButton")
        }
    }
