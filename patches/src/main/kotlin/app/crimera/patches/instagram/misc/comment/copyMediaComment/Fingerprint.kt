/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.comment.copyMediaComment

import app.crimera.patches.instagram.utils.Constants.COMMENT_BUTTON_EXTENSION_CLASS
import app.morphe.patcher.Fingerprint

private const val COPY_MEDIA_PACKAGE = "$COMMENT_BUTTON_EXTENSION_CLASS/copyMediaButton"
internal const val COPY_MEDIA_BUTTON_EXTENSION_CLASS = "$COPY_MEDIA_PACKAGE/CopyMediaButton;"

internal object CopyMediaButtonExtensionFingerprint : Fingerprint(
    name = "<init>",
    definingClass = COPY_MEDIA_BUTTON_EXTENSION_CLASS,
)

internal object InitCopyMediaButtonExtensionFingerprint : Fingerprint(
    name = "<init>",
    definingClass = "$COPY_MEDIA_PACKAGE/InitCopyMediaButton;",
)
