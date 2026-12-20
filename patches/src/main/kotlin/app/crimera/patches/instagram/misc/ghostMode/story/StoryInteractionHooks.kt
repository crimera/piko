/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.ghostMode.story

import app.crimera.patches.instagram.misc.ghostMode.OptionalGhostModeHooks
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.Match
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val INTERACTION = "$PATCHES_DESCRIPTOR/story/MarkStorySeenAfterInteraction;"
private const val START = "$INTERACTION->onStart(${USER_SESSION_CLASS}${STRING_CLASS}Ljava/lang/Object;)V"
private const val SUCCESS = "$INTERACTION->onSuccess(${USER_SESSION_CLASS}Ljava/lang/Object;)V"
private const val FAILURE = "$INTERACTION->onFailure(${USER_SESSION_CLASS}Ljava/lang/Object;)V"

internal fun addStoryInteractionHooks() {
    OptionalGhostModeHooks.install("markStorySeenAfterInteraction") {
        addCommentHooks()
        addLikeHooks()
        addReplyHooks()
    }
}

private fun publicField(owner: String, type: String): FieldReference =
    classDefBy(owner).fields.singleOrNull {
        it.type == type && !AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
    } ?: throw PatchException("Could not identify a unique public $type field on $owner")

private fun Match.InstructionMatch.registers(count: Int) = instruction.registersUsed.also {
    if (it.size != count) throw PatchException("Unexpected story interaction registers for ${instruction.opcode}")
}

private fun OptionalGhostModeHooks.addCommentHooks() {
    val arguments = StoryCommentArgumentsFingerprint
    val mediaId = arguments.instructionMatches[1].fieldReference
    val isStory = arguments.instructionMatches[3].fieldReference
    if (mediaId.definingClass != isStory.definingClass ||
        mediaId.definingClass != arguments.originalMethod.parameterTypes.first()
    ) throw PatchException("Unexpected story comment arguments")

    val post = storyCommentFingerprint(mediaId.definingClass).match()
    val matches = post.instructionMatches
    val send = matches[2]
    val continuation = send.registers(2)[1]
    val session = matches[3].registers(1).single()
    if (matches[1].registers(2)[1] != continuation ||
        send.methodReference.parameterTypes.single() != post.originalMethod.parameterTypes.last() ||
        matches[10].fieldReference.type != matches[12].fieldReference.definingClass ||
        matches[14].registers(2)[0] != continuation
    ) throw PatchException("Unexpected story comment continuation or response")

    post.method.apply {
        val discard = "invoke-static {v$session, v$continuation}, $FAILURE"
        queueInstructions(matches[18].index + 1, discard)
        queueInstructions(matches[17].index + 1, discard)
        queueInstructions(matches[14].index, "invoke-static {v$session, v$continuation}, $SUCCESS")
        queueInstructions(
            send.index,
            """
            move-object/from16 t0, p1
            iget-boolean t1, t0, $isStory
            if-eqz t1, :piko_post
            iget-object t1, t0, $mediaId
            move-object/from16 t0, p3
            invoke-static {t0, t1, v$continuation}, $START
            """.trimIndent(),
            ExternalLabel("piko_post", getInstruction(send.index)),
        )
    }
}

private fun OptionalGhostModeHooks.addLikeHooks() {
    val create = StoryLikeRequestFingerprint
    val request = create.originalMethod
    val session = publicField(request.definingClass, USER_SESSION_CLASS)
    val media = create.instructionMatches.first()
    val (id, token) = media.registers(2)
    if (media.fieldReference.definingClass != request.returnType) {
        throw PatchException("Story like did not store the media ID on the request")
    }

    // Only the add branch falls through here. Unlike jumps to unsend_story_like.
    create.method.queueInstructions(
        create.instructionMatches[3].index,
        """
        iget-object t0, p0, $session
        invoke-static {t0, v$id, v$token}, $START
        """.trimIndent(),
    )

    val callback = storyLikeSuccessFingerprint(request, coroutine = false).match()
    val suspended = storyLikeSuccessFingerprint(request, coroutine = true).match()
    val release = callback.instructionMatches.first().methodReference
    if (suspended.instructionMatches[1].methodReference != release) {
        throw PatchException("Story like callbacks released different request types")
    }
    val callbacks = listOf(
        callback to callback.instructionMatches.first(),
        suspended to suspended.instructionMatches[1],
    )
    for ((result, call) in callbacks) {
        val (manager, like) = call.registers(2)
        result.method.queueInstructions(
            call.index,
            """
            iget-object t0, v$manager, $session
            invoke-static {t0, v$like}, $SUCCESS
            """.trimIndent(),
        )
    }
    // The same cleanup also runs after failed likes. Success consumes the request first.
    Fingerprint(
        definingClass = release.definingClass, name = release.name, returnType = "V",
        parameters = listOf(request.returnType), isStatic = false,
    ).method.queueInstructions(
        0,
        """
        iget-object t0, p0, $session
        invoke-static {t0, p1}, $FAILURE
        """.trimIndent(),
    )
}

private fun OptionalGhostModeHooks.addReplyHooks() {
    val dispatch = StoryReplyDispatchFingerprint.originalMethod
    val manager = dispatch.definingClass
    val mutation = dispatch.parameterTypes.single().toString()
    val session = publicField(manager, USER_SESSION_CLASS)
    val reply = storyReplyConstructorFingerprint().match()
    val replyClass = reply.originalClassDef
    val parent = replyClass.superclass ?: throw PatchException("Missing story reply parent")
    if (classDefBy(parent).superclass != mutation) {
        throw PatchException("Unexpected story reply mutation")
    }
    val media = reply.instructionMatches.last().fieldReference
    val data = publicField(replyClass.type, media.definingClass)
    val id = storyMediaIdFingerprint().instructionMatches
    val model = id[1].fieldReference
    val mediaId = id[2].fieldReference
    if (model.type != mediaId.definingClass) throw PatchException("Unexpected story media ID")

    val success = storyReplySuccessFingerprint(manager, mutation).match()
    val mutationId = success.instructionMatches[2].fieldReference
    // Text and quick emoji share one sender. Camera uploads can dispatch an empty
    // preliminary mutation, so only track senders that carry the actual reply.
    for (kind in listOf(null, "gif_sticker_reply", "store_sticker_reply", "voice_reply")) {
        val sender = storyReplyFingerprint(reply.originalMethod, dispatch, kind).match()
        val enqueue = sender.instructionMatches.last()
        val (owner, send) = enqueue.registers(2)
        sender.method.queueInstructions(
            enqueue.index,
            """
            iget-object t1, v$send, $data
            if-eqz t1, :piko_enqueue
            iget-object t1, t1, $media
            if-eqz t1, :piko_enqueue
            iget-object t1, t1, $model
            if-eqz t1, :piko_enqueue
            iget-object t1, t1, $mediaId
            iget-object t2, v$send, $mutationId
            iget-object t0, v$owner, $session
            invoke-static {t0, t1, t2}, $START
            """.trimIndent(),
            ExternalLabel("piko_enqueue", sender.method.getInstruction(enqueue.index)),
        )
    }

    // This runs once after the uploaded state is committed, independently of DM read receipts.
    val completed = success.instructionMatches[3]
    val (owner, sent) = completed.registers(4)
    if (success.instructionMatches[2].registers(2)[1] != sent) {
        throw PatchException("Unexpected completed story reply ID")
    }
    success.method.queueInstructions(
        completed.index,
        """
        iget-object t0, v$owner, $session
        iget-object t1, v$sent, $mutationId
        invoke-static {t0, t1}, $SUCCESS
        """.trimIndent(),
    )

    val failure = storyReplyFailureFingerprint(manager, mutation).match()
    failure.method.queueInstructions(
        failure.instructionMatches.last().index,
        """
        move-object/from16 t0, p1
        iget-object t0, t0, $session
        move-object/from16 t1, p2
        iget-object t1, t1, $mutationId
        invoke-static {t0, t1}, $FAILURE
        """.trimIndent(),
    )
    storyReplyCancelFingerprint(manager, mutation).method.queueInstructions(
        0,
        """
        iget-object t0, p0, $session
        iget-object t1, p1, $mutationId
        invoke-static {t0, t1}, $FAILURE
        """.trimIndent(),
    )
}
