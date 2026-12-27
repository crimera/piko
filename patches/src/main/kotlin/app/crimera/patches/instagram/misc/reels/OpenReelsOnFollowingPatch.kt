/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.reels

import app.crimera.patches.common.parameterRegisterStart
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PREF_CALL_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val VIEWER_SOURCE = "Lcom/instagram/clips/intf/ClipsViewerSource;"

// Some accounts get Latest instead of Following. Use the same check as the Reels menu.
private fun latestReplacesFollowing(): MethodReference {
    val latest = Fingerprint(
        name = "<clinit>",
        filters = listOf(
            string("FOR_YOU"),
            string("FOLLOWING"),
            string("LATEST"),
            fieldAccess(definingClass = "this", opcode = Opcode.SPUT_OBJECT),
        ),
    ).instructionMatches.last().fieldReference

    return Fingerprint(
        isStatic = true,
        parameters = listOf(VIEWER_SOURCE, USER_SESSION_CLASS, "Z", "Z"),
        returnType = "Ljava/util/List;",
        filters = listOf(
            methodCall(parameters = listOf(USER_SESSION_CLASS), returnType = "Z", opcode = Opcode.INVOKE_STATIC),
            opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
            opcode(Opcode.IF_EQZ, MatchAfterImmediately()),
            fieldAccess(reference = latest, opcode = Opcode.SGET_OBJECT, location = MatchAfterImmediately()),
        ),
    ).instructionMatches.first().methodReference
}

@Suppress("unused")
val openReelsOnFollowingPatch = patch(
    name = "Open Reels on Following",
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)
    dependsOn(settingsPatch)

    execute {
        val useLatest = latestReplacesFollowing()
        val selection = Fingerprint(
            isStatic = true,
            parameters = listOf(USER_SESSION_CLASS),
            returnType = "Z",
            filters = listOf(
                string("is_following_selected"),
                methodCall(
                    name = "getBoolean", parameters = listOf("Ljava/lang/String;", "Z"),
                    returnType = "Z", location = MatchAfterImmediately(),
                ),
            ),
        ).method
        require(parameterRegisterStart(selection) > 0) { "No local register for Reels selection" }

        // Both the dropdown and the tabbed viewer use this decision before creating the feed.
        // Leave Instagram's saved selection and subsequent manual switches alone.
        selection.addInstructions(
            0,
            """
            $PREF_CALL_DESCRIPTOR->openReelsOnFollowing()Z
            move-result v0
            if-eqz v0, :original
            invoke-static/range {p0 .. p0}, $useLatest
            move-result v0
            if-nez v0, :original
            const/4 v0, 0x1
            return v0
            """.trimIndent(),
            ExternalLabel("original", selection.getInstruction(0)),
        )
        enableSettings("openReelsOnFollowing")
    }
}
