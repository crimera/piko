/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.ghostMode

import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

internal const val REPLY_READ_EXTENSION = "$PATCHES_DESCRIPTOR/dm/MarkAsReadAfterReply;"

internal object DmMutationSuccessFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("L", "L"),
    filters = listOf(string("success"), string("Mutation Successfully Sent")),
)

// Runs instead of the success callback when the sent item syncs back before the send response.
internal object DmMutationConfirmFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("L"),
    filters = listOf(string("confirm_mutation")),
)

internal object DmTextSendNameFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(string("send_text_message")),
)

internal object DmReactionSendFingerprint : Fingerprint(
    isStatic = false,
    returnType = "V",
    parameters = listOf("L", "L", "L"),
    filters = listOf(
        opcode(Opcode.CHECK_CAST),
        // Collection reactions also send reaction_status, but use collection_item_id.
        string("reaction_type"),
        string("reaction_status"),
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = "Ljava/lang/String;", location = MatchAfterImmediately()),
        string("node_type"),
        string("item_id"),
        string("emoji"),
    ),
)

internal object ReplyReadThreadIdFingerprint : Fingerprint(
    definingClass = REPLY_READ_EXTENSION,
    name = "getThreadId",
)

internal object ReplyReadSendReceiptFingerprint : Fingerprint(
    definingClass = REPLY_READ_EXTENSION,
    name = "sendReceipt",
)
