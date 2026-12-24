/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.comment.copyComment

import app.crimera.patches.instagram.entity.commentDataEntity.commentDataEntity
import app.crimera.patches.instagram.entity.decoder.decoderEntity
import app.crimera.patches.instagram.misc.comment.CommentActionButtonFingerprint
import app.crimera.patches.instagram.misc.comment.HANDLE_COMMENT_BUTTON_EXTENSION_CLASS
import app.crimera.patches.instagram.misc.comment.addButtonAttribute
import app.crimera.patches.instagram.misc.comment.addButtonInterface
import app.crimera.patches.instagram.misc.comment.addCommentPatch
import app.crimera.patches.instagram.misc.comment.chatButtonConstructorFingerprint
import app.crimera.patches.instagram.misc.comment.commentButtonClickCheckPatch
import app.crimera.patches.instagram.misc.comment.debugComment.debugCommentPatch
import app.crimera.patches.instagram.misc.comment.nativeChatButtonResources
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.registersUsed

internal fun nativeCopyButtonResources() = nativeChatButtonResources(
    chatButtonConstructorFingerprint(CopyTextChatButtonToStringFingerprint.originalClassDef.type),
)

// Both copy patches share one label renderer, even when installed together.
internal val copyCommentLabelsPatch =
    patch(description = "Resolves custom comment button labels.") {
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        dependsOn(
            settingsPatch,
            addCommentPatch,
            commentButtonClickCheckPatch,
            commentDataEntity,
            decoderEntity,
            debugCommentPatch,
        )
        execute {
            CommentActionButtonFingerprint.clearMatch()
            val constructor = CommentActionButtonFingerprint.instructionMatches[7].methodReference
            val label = commentButtonLabelFingerprint(constructor.parameterTypes[2].toString())
            val getString = label.instructionMatches.last()
            val registers = getString.instruction.registersUsed
            if (registers.size != 2) throw PatchException("Expected a context and a comment label resource ID")
            val (context, resourceId) = registers
            label.method.replaceInstruction(
                getString.index,
                "invoke-static {v$context, v$resourceId}, $HANDLE_COMMENT_BUTTON_EXTENSION_CLASS->getLabel(Landroid/content/Context;I)Ljava/lang/String;",
            )
        }
    }

// Thanks to MyInsta.
@Suppress("unused")
val copyCommentPatch =
    patch(
        name = "Copy comment",
        description = "Adds buttons to copy comments and their authors' usernames on posts and reels.",
        default = true,
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        dependsOn(copyCommentLabelsPatch)
        execute {
            val (stringLateral, drawableLateral) = nativeCopyButtonResources()

            addButtonAttribute(
                stringLateral,
                drawableLateral,
                InitCopyButtonExtensionFingerprint,
                InitCopyButtonInitExtensionFingerprint,
            )

            addButtonInterface(InitCopyButtonExtensionFingerprint)

            addButtonAttribute(
                stringLateral,
                drawableLateral,
                CopyUsernameButtonExtensionFingerprint,
                InitCopyUsernameButtonExtensionFingerprint,
                stringIdMethod = "$COPY_USERNAME_BUTTON_EXTENSION_CLASS->getLabelResourceId()I",
            )
            addButtonInterface(CopyUsernameButtonExtensionFingerprint)

            enableSettings("copyCommentButton")
        }
    }
