/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.dm

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode

internal object ThreadLongPressButtonsEnumInitFingerprint : Fingerprint(
    name = "<clinit>",
    strings = listOf("LEAVE", "NFB_SETTINGS"),
    filters = listOf(
        string("MARK_AS_READ"),
        fieldAccess(definingClass = "this", opcode = Opcode.SPUT_OBJECT),
    ),
)

internal object ThreadLongPressButtonActionFingerprint : Fingerprint(
    isStatic = false,
    returnType = "V",
    filters = listOf(string("inbox_thread_long_press"), string("thread_mark_unread"), string("thread_unflag")),
)
