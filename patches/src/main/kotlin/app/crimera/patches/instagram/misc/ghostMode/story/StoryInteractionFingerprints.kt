/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.ghostMode.story

import app.crimera.patches.instagram.entity.decoder.EditMediaInfoGetCurrentMediaIdFingerprint
import app.crimera.patches.instagram.entity.decoder.MEDIA_CLASS_NAME
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.checkCast
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val OBJECT = "Ljava/lang/Object;"

internal object StoryCommentArgumentsFingerprint : Fingerprint(
    isStatic = true,
    parameters = listOf("L", USER_SESSION_CLASS),
    returnType = "Landroid/os/Bundle;",
    filters = listOf(
        string("media_id"),
        fieldAccess(type = STRING_CLASS, opcode = Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
        string("is_story_comments"),
        fieldAccess(type = "Z", opcode = Opcode.IGET_BOOLEAN, location = MatchAfterImmediately()),
    ),
)

internal fun storyCommentFingerprint(arguments: String) = Fingerprint(
    isStatic = true,
    parameters = listOf("L", arguments, "L", USER_SESSION_CLASS, MEDIA_CLASS_NAME, "L", "L",
        STRING_CLASS, STRING_CLASS, STRING_CLASS, STRING_CLASS, "L"),
    returnType = OBJECT,
    filters = listOf(
        string("media/%s/comment/"),
        opcode(Opcode.IPUT),
        methodCall(opcode = Opcode.INVOKE_VIRTUAL, parameters = listOf("L"), returnType = OBJECT,
            location = MatchAfterImmediately()),
        // The same continuation also restores the session on asynchronous completion.
        checkCast(USER_SESSION_CLASS),
        opcode(Opcode.INSTANCE_OF),
        opcode(Opcode.CONST_4, location = MatchAfterImmediately()),
        opcode(Opcode.IF_EQZ, location = MatchAfterImmediately()),
        opcode(Opcode.CHECK_CAST, location = MatchAfterImmediately()),
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = OBJECT, location = MatchAfterImmediately()),
        opcode(Opcode.CHECK_CAST, location = MatchAfterImmediately()),
        // A successful response can still have no comment or no server-assigned comment ID.
        fieldAccess(opcode = Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
        opcode(Opcode.IF_EQZ, location = MatchAfterImmediately()),
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = STRING_CLASS, location = MatchAfterImmediately()),
        opcode(Opcode.IF_EQZ, location = MatchAfterImmediately()),
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = STRING_CLASS, location = MatchAfterImmediately()),
        string("itas-android"),
        opcode(Opcode.RETURN_OBJECT),
        opcode(Opcode.MOVE_OBJECT, location = MatchAfterImmediately()),
        opcode(Opcode.CHECK_CAST),
        string("comment_client_error"),
    ),
)

internal object StoryLikeRequestFingerprint : Fingerprint(
    isStatic = false,
    parameters = listOf("L", "L", "Ljava/lang/Integer;", STRING_CLASS, STRING_CLASS, STRING_CLASS,
        STRING_CLASS, STRING_CLASS, "I"),
    returnType = "L",
    filters = listOf(
        fieldAccess(type = STRING_CLASS, opcode = Opcode.IPUT_OBJECT),
        opcode(Opcode.SGET_OBJECT, location = MatchAfterImmediately()),
        opcode(Opcode.IF_NE, location = MatchAfterImmediately()),
        string("send_story_like", location = MatchAfterImmediately()),
        string("unsend_story_like"),
    ),
)

internal fun storyLikeSuccessFingerprint(request: MethodReference, coroutine: Boolean): Fingerprint {
    val release = methodCall(
        definingClass = request.definingClass, parameters = listOf(request.returnType),
        opcode = Opcode.INVOKE_VIRTUAL, returnType = "V",
    )
    val success = methodCall(name = "flowEndSuccess", parameters = listOf("J"), returnType = "V")
    // Only the coroutine also releases the request on failure in this method.
    return Fingerprint(
        isStatic = false,
        parameters = listOf(OBJECT),
        returnType = if (coroutine) OBJECT else "V",
        filters = (if (coroutine) listOf(success, release) else listOf(release, success)) +
            string("on_story_like_success"),
    )
}

internal object StoryReplyDispatchFingerprint : Fingerprint(
    isStatic = false,
    parameters = listOf("L"),
    returnType = "Z",
    filters = listOf(string("MutationManager.dispatch")),
)

internal fun storyReplyConstructorFingerprint() = Fingerprint(
    name = "<init>",
    filters = listOf(
        string("reel"),
        fieldAccess(type = MEDIA_CLASS_NAME, opcode = Opcode.IPUT_OBJECT),
    ),
    custom = { method, _ ->
        method.parameterTypes.drop(1).take(4) == listOf(
            MEDIA_CLASS_NAME, "Lcom/instagram/model/direct/DirectThreadKey;",
            "Lcom/instagram/model/direct/gifs/DirectAnimatedMedia;",
            "Lcom/instagram/model/direct/stickerstore/DirectStoreSticker;",
        )
    },
)

internal fun storyReplyFingerprint(constructor: MethodReference, dispatch: MethodReference, kind: String?) =
    Fingerprint(
        isStatic = kind == null,
        parameters = if (kind == null) {
            listOf(USER_SESSION_CLASS, MEDIA_CLASS_NAME, "Lcom/instagram/model/direct/DirectShareTarget;",
                "Ljava/lang/Boolean;") + List(11) { STRING_CLASS }
        } else null,
        filters = buildList {
            add(string("reel"))
            if (kind != null) add(string(kind))
            add(methodCall(reference = constructor))
            add(methodCall(reference = dispatch))
        },
    )

internal fun storyMediaIdFingerprint() = Fingerprint(
    definingClass = EditMediaInfoGetCurrentMediaIdFingerprint.originalClassDef.type,
    name = EditMediaInfoGetCurrentMediaIdFingerprint.originalMethod.name,
    returnType = STRING_CLASS,
    filters = listOf(
        checkCast(MEDIA_CLASS_NAME),
        fieldAccess(definingClass = MEDIA_CLASS_NAME, opcode = Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
        fieldAccess(type = STRING_CLASS, opcode = Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
        opcode(Opcode.RETURN_OBJECT, location = MatchAfterImmediately()),
    ),
)

internal fun storyReplySuccessFingerprint(manager: String, mutation: String) = Fingerprint(
    isStatic = false,
    parameters = listOf("L", STRING_CLASS),
    returnType = "V",
    filters = listOf(
        string("uploaded"),
        string("mutation_success"),
        fieldAccess(definingClass = mutation, type = STRING_CLASS, opcode = Opcode.IGET_OBJECT),
        methodCall(definingClass = manager, opcode = Opcode.INVOKE_STATIC, returnType = "V",
            parameters = listOf(manager, mutation, STRING_CLASS, "Z")),
        string("sendAfterSuccess", location = MatchAfterImmediately()),
    ),
)

internal fun storyReplyFailureFingerprint(manager: String, mutation: String) = Fingerprint(
    definingClass = manager,
    isStatic = true,
    parameters = listOf("L", manager, mutation, "L", "L"),
    returnType = "V",
    filters = listOf(
        string("queued"),
        string("upload_failed_transient"),
        string("upload_failed_permanent"),
        fieldAccess(type = STRING_CLASS, opcode = Opcode.IGET_OBJECT),
        methodCall(parameters = listOf(STRING_CLASS, STRING_CLASS), returnType = "V",
            location = MatchAfterImmediately()),
    ),
)

internal fun storyReplyCancelFingerprint(manager: String, mutation: String) = Fingerprint(
    definingClass = manager,
    isStatic = false,
    parameters = listOf(mutation, "L"),
    returnType = "V",
    filters = listOf(string("dmm_cancel_mutation"), string("onCancelMutation")),
)
