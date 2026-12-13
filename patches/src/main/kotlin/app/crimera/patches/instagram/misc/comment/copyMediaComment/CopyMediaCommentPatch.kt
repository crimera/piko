/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.comment.copyMediaComment

import app.crimera.patches.instagram.entity.mediadata.mediaDataEntity
import app.crimera.patches.instagram.misc.comment.addButtonAttribute
import app.crimera.patches.instagram.misc.comment.addButtonInterface
import app.crimera.patches.instagram.misc.comment.copyComment.copyCommentLabelsPatch
import app.crimera.patches.instagram.misc.comment.copyComment.nativeCopyButtonResources
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.patch.patch

@Suppress("unused")
val copyMediaCommentPatch =
    patch(
        name = "Copy media comment",
        description = "Adds a button to copy images and GIFs from comments on posts and reels.",
        default = true,
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        dependsOn(copyCommentLabelsPatch, mediaDataEntity)
        execute {
            val (stringId, drawableId) = nativeCopyButtonResources()
            addButtonAttribute(
                stringId,
                drawableId,
                CopyMediaButtonExtensionFingerprint,
                InitCopyMediaButtonExtensionFingerprint,
                stringIdMethod = "$COPY_MEDIA_BUTTON_EXTENSION_CLASS->getLabelResourceId()I",
            )
            addButtonInterface(CopyMediaButtonExtensionFingerprint)
            enableSettings("copyMediaCommentButton")
        }
    }
