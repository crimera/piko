/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.reels

import app.crimera.patches.instagram.misc.overflowMenuButton.reels.ClipsItemStateToStringFingerprint
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal class ReelStartPosition(val explicit: MethodReference, val paused: FieldReference, val stopped: FieldReference)

private fun trackDeferredReattach(prepare: MutableMethod, state: String, itemId: MethodReference) {
    val reattach = Fingerprint(
        parameters = listOf(state, prepare.parameterTypes[1].toString()), returnType = "Z",
        definingClass = ReelPlayerPrepare.originalClassDef.type,
        filters = listOf(string("out_of_playback_range")),
    ).originalMethod
    val code = prepare.implementation!!.instructions
    val call = code.indices.single { index ->
        val ref = code[index].getReference<MethodReference>()
        code[index].opcode == Opcode.INVOKE_INTERFACE && ref != null && ref.name == reattach.name &&
            ref.parameterTypes == reattach.parameterTypes && ref.returnType == reattach.returnType
    }
    val player = code[call].registersUsed.first()
    val listener = code[call - 1]
    val viewer = listener.registersUsed.last()
    val result = code[call + 1].registersUsed.single()
    val skip = code[call + 2] as BuilderOffsetInstruction
    val resumed = code[call + 3]
    val item = resumed.registersUsed.first()
    require(listener.opcode == Opcode.INVOKE_INTERFACE &&
        listener.getReference<MethodReference>().toString() == "Ljava/util/Set;->add(Ljava/lang/Object;)Z" &&
        code[call + 1].opcode == Opcode.MOVE_RESULT && skip.opcode == Opcode.IF_EQZ &&
        skip.registersUsed == listOf(result) &&
        resumed.opcode == Opcode.INVOKE_STATIC &&
        resumed.getReference<MethodReference>()?.parameterTypes?.first() == itemId.definingClass &&
        resumed.getReference<MethodReference>()?.parameterTypes?.get(3) == prepare.definingClass &&
        resumed.registersUsed[2] == player && resumed.registersUsed[3] == viewer &&
        listOf(viewer, player, item).all { it in 0..15 && it != result } &&
        setOf(viewer, player, item).size == 3) { "Unexpected deferred Reels reattach path" }
    // A retained player can start here while its reel is still offscreen.
    prepare.addInstruction(call + 3,
        "invoke-static {v$viewer, v$player, v$item}, $PATCHES_DESCRIPTOR/ReelsPlayback;->onPlayerReattached(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V")
}

internal fun patchReelsStartPosition(): ReelStartPosition {
    val config = "Lcom/instagram/clips/intf/ClipsViewerConfig;"
    val state = ClipsItemStateToStringFingerprint.originalClassDef.type
    val match = Fingerprint(
        returnType = "V",
        filters = listOf(
            string("ClipsVideoPlayerController.preparePlayer earlyPrepare="),
            // The manual pause path skips the last stop and both skip the default start.
            methodCall(definingClass = state, parameters = emptyList(), returnType = "Z"),
            opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
            opcode(Opcode.IF_EQZ, MatchAfterImmediately()),
            fieldAccess(definingClass = state, type = "Ljava/lang/Integer;", opcode = Opcode.IGET_OBJECT,
                location = MatchAfterImmediately()),
            opcode(Opcode.GOTO, MatchAfterImmediately()),
            fieldAccess(definingClass = state, type = "Ljava/lang/Integer;", opcode = Opcode.IGET_OBJECT,
                location = MatchAfterImmediately()),
            opcode(Opcode.IF_NEZ, MatchAfterImmediately()),
            methodCall(definingClass = "this", parameters = listOf("L"), returnType = "I",
                opcode = Opcode.INVOKE_DIRECT, location = MatchAfterImmediately()),
        ),
    ).match()
    val hits = match.instructionMatches
    val paused = hits[4].fieldReference
    val stop = hits[6].fieldReference
    fun target(index: Int) = match.method.getInstruction<BuilderOffsetInstruction>(hits[index].index).target.location.index
    require(paused != stop && hits[4].instruction.registersUsed == hits[6].instruction.registersUsed &&
        target(3) == hits[6].index && target(5) == target(7)
    ) { "Unexpected pause and stop positions in Reels player preparation" }

    val start = hits[8].methodReference
    val itemType = start.parameterTypes.single().toString()
    val defaults = Fingerprint(
        definingClass = start.definingClass, name = start.name, parameters = listOf(itemType), returnType = "I",
        filters = listOf(
            methodCall(definingClass = "this", parameters = listOf(itemType), returnType = "Z", opcode = Opcode.INVOKE_DIRECT),
            fieldAccess(type = config, opcode = Opcode.IGET_OBJECT),
            fieldAccess(definingClass = config, type = "Z", opcode = Opcode.IGET_BOOLEAN, location = MatchAfterImmediately()),
            fieldAccess(definingClass = config, type = "Ljava/lang/String;", opcode = Opcode.IGET_OBJECT),
            methodCall(definingClass = itemType, name = "getId", parameters = emptyList(), returnType = "Ljava/lang/String;"),
        ),
    ).instructionMatches
    val hasItemStart = defaults[0].methodReference
    val itemId = defaults[4].methodReference

    val explicit = addReelMethod(
        match.method.definingClass, "pikoHasExplicitReelStart", listOf(itemType), "Z", registers = 4,
        flags = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value or AccessFlags.SYNTHETIC.value,
        instructions = """
            invoke-direct {p0, p1}, $hasItemStart
            move-result v0
            if-nez v0, :yes
            iget-object v0, p0, ${defaults[1].fieldReference}
            iget-boolean v1, v0, ${defaults[2].fieldReference}
            if-eqz v1, :no
            iget-object v0, v0, ${defaults[3].fieldReference}
            if-eqz v0, :yes
            invoke-virtual {p1}, $itemId
            move-result-object v1
            invoke-virtual {v0, v1}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
            move-result v0
            return v0
            :no
            const/4 v0, 0x0
            return v0
            :yes
            const/4 v0, 0x1
            return v0
        """,
    )
    val (controller, item) = hits[8].instruction.registersUsed
    val stopped = hits[7].instruction.registersUsed.single()
    require(stopped == hits[6].instruction.registersUsed.first())
    match.method.apply {
        val index = hits[7].index
        addInstructions(index, """
            if-eqz v$stopped, :native
            invoke-static {v$controller, v$item, v$stopped}, $PATCHES_DESCRIPTOR/ReelsPlayback;->savedStopState(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Integer;)I
            move-result t0
            if-ltz t0, :native
            if-eqz t0, :discard
            invoke-virtual {v$controller, v$item}, $explicit
            move-result t0
            if-eqz t0, :native
            :discard
            const/4 v$stopped, 0x0
        """, ExternalLabel("native", getInstruction(index)))
    }
    markShortReelPrepare(match.method, explicit, stop, paused)
    trackDeferredReattach(match.method, state, itemId)
    return ReelStartPosition(explicit, paused, stop)
}
