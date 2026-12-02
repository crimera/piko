/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * Ported from HushGram (https://github.com/SysAdminDoc/HushGram).
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.crimera.patches.instagram.misc.reels.origin

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val FEED_OPENING = "$REEL_ORIGIN->openingFromFeed(Ljava/lang/Object;)V"

internal const val FEED_HEADER = "media_username"
internal const val POST_AUTHOR = "Lcom/instagram/user/model/User;"
internal const val AUTHOR_LOOKUPS = "Lcom/instagram/feed/media/MediaExtKt;"
internal const val FEED_PROFILE_OPEN = "DefaultMediaHeaderViewBinderDelegateImpl.gotoUserProfile"

internal class FeedHeaderTap(val type: String, val name: String, val parameters: List<String>, val read: Int, val register: Int)
internal class FeedProfileOpen(val type: String, val name: String, val parameters: List<String>, val media: Int)

private fun refuseTap(why: String): Nothing = throw PatchException("$REEL_ORIGIN_PATCH: $why")

internal fun BytecodePatchContext.findFeedHeaderTaps(): List<FeedHeaderTap> {
    val methods = classesLoadingString(FEED_HEADER).flatMap { it.methods }.filter { loadsString(it, FEED_HEADER) }
    val taps = methods.mapNotNull { method ->
        val code = method.implementation?.instructions?.toList() ?: return@mapNotNull null
        val reads = headerReads(code)
        if (reads.isEmpty()) return@mapNotNull null
        val where = "${method.definingClass}->${method.name}"
        val (read, register) = reads.singleOrNull() ?: refuseTap("$where reads a post's media for its header ${reads.size} times, not once")
        if (read + 1 !in code.indices) refuseTap("$where ends on its read of the post's media")
        if (read + 1 in method.jumpTargets()) refuseTap("something in $where jumps to just past its read of the post's media")
        FeedHeaderTap(method.definingClass, method.name, method.parameterTypes.map(Any::toString), read, register)
    }
    if (taps.isEmpty()) refuseTap("no method loading $FEED_HEADER reads a post's $MEDIA it looks its $POST_AUTHOR up by")
    requireFeedOpening()
    return taps
}

private fun BytecodePatchContext.requireFeedOpening() {
    classDefByOrNull(REEL_ORIGIN)?.methods?.singleOrNull {
        it.name == "openingFromFeed" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;") &&
            AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuseTap("extension has no public static openingFromFeed(Ljava/lang/Object;)V")
}

internal fun BytecodePatchContext.findFeedHeaderTapsOrWarn(): List<FeedHeaderTap> = try {
    findFeedHeaderTaps()
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. $REEL_ORIGIN_PATCH goes in for reels opened from Reels alone.")
    emptyList()
}

internal fun BytecodePatchContext.hookFeedHeaderTap(tap: FeedHeaderTap) {
    val method = mutableClassDefBy(tap.type).methods.single {
        it.name == tap.name && it.parameterTypes.map(Any::toString) == tap.parameters
    }
    val code = method.implementation?.instructions?.toList() ?: refuseTap("${tap.type}->${tap.name} has no body")
    val (read, register) = headerReads(code).singleOrNull()
        ?: refuseTap("${tap.type}->${tap.name} no longer reads the post's media once")
    if (read + 1 in method.jumpTargets()) refuseTap("something in ${tap.type}->${tap.name} jumps to just past its read of the post's media")
    method.addInstructions(read + 1, "invoke-static/range { v$register .. v$register }, $FEED_OPENING")
}

internal fun BytecodePatchContext.findFeedProfileOpens(): List<FeedProfileOpen> {
    val methods = classesLoadingString(FEED_PROFILE_OPEN).flatMap { it.methods }.filter { loadsString(it, FEED_PROFILE_OPEN) }
    if (methods.isEmpty()) refuseTap("no method loads $FEED_PROFILE_OPEN")
    val opens = methods.map { method ->
        val where = "${method.definingClass}->${method.name}"
        val types = method.parameterTypes.map(Any::toString)
        val media = types.withIndex().filter { it.value == MEDIA }
        val at = media.singleOrNull()?.index ?: refuseTap("$where takes ${media.size} of $MEDIA, not one")
        val first = if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1
        val register = first + types.take(at).sumOf { if (it == "J" || it == "D") 2 else 1 }
        FeedProfileOpen(method.definingClass, method.name, types, register)
    }
    requireFeedOpening()
    return opens
}

internal fun BytecodePatchContext.findFeedProfileOpensOrWarn(): List<FeedProfileOpen> = try {
    findFeedProfileOpens()
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. $REEL_ORIGIN_PATCH goes in without the feed's name taps.")
    emptyList()
}

internal fun BytecodePatchContext.hookFeedProfileOpen(open: FeedProfileOpen) {
    val method = mutableClassDefBy(open.type).methods.single {
        it.name == open.name && it.parameterTypes.map(Any::toString) == open.parameters
    }
    method.addInstructions(0, "invoke-static/range { p${open.media} .. p${open.media} }, $FEED_OPENING")
}

private fun headerReads(code: List<Instruction>): List<Pair<Int, Int>> = code.indices.mapNotNull { at ->
    val call = code[at].lookup()?.takeIf { it.returnType == POST_AUTHOR } ?: return@mapNotNull null
    mediaArgument(code[at], call)?.let { mediaSource(code, at, it) }
}.distinct()

private tailrec fun mediaSource(code: List<Instruction>, at: Int, register: Int): Pair<Int, Int>? {
    val writer = (at - 1 downTo 0).firstOrNull { code[it].opcode.setsRegister() && code[it].namedRegisters().firstOrNull() == register }
        ?: return null
    val written = code[writer]
    if (written.opcode == Opcode.IGET_OBJECT) {
        return if (((written as ReferenceInstruction).reference as FieldReference).type == MEDIA) writer to register else null
    }
    if (written.opcode != Opcode.MOVE_RESULT_OBJECT || writer == 0) return null
    val step = code[writer - 1].lookup()?.takeIf { it.returnType == MEDIA } ?: return null
    val handed = mediaArgument(code[writer - 1], step) ?: return null
    return mediaSource(code, writer - 1, handed)
}

private fun Instruction.lookup(): MethodReference? {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return null
    return ((this as ReferenceInstruction).reference as? MethodReference)?.takeIf { it.definingClass == AUTHOR_LOOKUPS }
}

private fun mediaArgument(instruction: Instruction, call: MethodReference): Int? {
    val types = call.parameterTypes.map(Any::toString)
    val at = types.indexOf(MEDIA).takeIf { it >= 0 && types.lastIndexOf(MEDIA) == it } ?: return null
    return instruction.namedRegisters().getOrNull(types.take(at).sumOf { if (it == "J" || it == "D") 2 else 1 })
}
