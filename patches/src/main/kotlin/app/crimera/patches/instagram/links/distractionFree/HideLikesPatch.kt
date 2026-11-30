/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.links.distractionFree

import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PREF_CALL_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.PREF_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.crimera.patches.instagram.utils.storyComponentType
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.checkCast
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resourceLiteral
import app.morphe.patcher.string
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction

private const val HIDE_REEL_LIKES = "$PREF_CALL_DESCRIPTOR->hideReelLikes()Z"

@Suppress("unused")
val hideLikesPatch = patch(
    name = "Hide like buttons",
    description = "Hides like buttons on posts, reels and stories",
) {
    dependsOn(settingsPatch)
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    execute {
        hideFeedLikes()
        hideReelLikes()
        hideStoryLikes()
        enableSettings("hideLikes")
    }
}

private fun hideReelLikes() {
    // Each reel layout omits null children from the action bar.
    val function = "Lkotlin/jvm/functions/Function1;"
    val count = Fingerprint(
        parameters = listOf("L", "L", "L", function, "J", "J"),
        returnType = "L",
        filters = listOf(string("ufi_count"), resourceLiteral(ResourceType.ID, "like_count", location = MatchAfterImmediately())),
    ).method
    val button = Fingerprint(
        definingClass = count.definingClass,
        parameters = listOf(count.parameterTypes[1].toString(), function, function, function, "J", "J", "Z"),
        returnType = "L",
        filters = listOf(fieldAccess(type = "Lcom/instagram/clips/intf/ClipsViewerSource;", opcode = Opcode.IGET_OBJECT)),
    ).method
    count.returnHiddenLikeState(HIDE_REEL_LIKES)
    button.returnHiddenLikeState(HIDE_REEL_LIKES)

    // Reject the liked-by row during selection so Instagram can pick the next
    // social context or display the timestamp on its own.
    val likedBy = Fingerprint(
        name = "<clinit>",
        filters = listOf(
            string("EFFECT_USED_BY_FRIENDS"),
            string("liked_by"),
            string("LIKED_BY", location = MatchAfterImmediately()),
            methodCall(name = "<init>", parameters = listOf("Ljava/lang/String;", "I", "Ljava/lang/String;")),
            fieldAccess(opcode = Opcode.SPUT_OBJECT, location = MatchAfterImmediately()),
        ),
    ).instructionMatches.last().fieldReference
    val selector = Fingerprint(
        parameters = listOf(USER_SESSION_CLASS, "Lcom/instagram/feed/media/Media;", "L", "Ljava/lang/String;", "Ljava/lang/String;"),
        returnType = "L",
        filters = listOf(
            string("mutual_follower"),
            fieldAccess(reference = likedBy, opcode = Opcode.SGET_OBJECT),
            opcode(Opcode.IF_NE, location = MatchAfterImmediately()),
            // When the server supplies no candidates, the same selector can synthesize a liked-by row.
            opcode(Opcode.IF_EQZ),
            fieldAccess(reference = likedBy, opcode = Opcode.SGET_OBJECT, location = MatchAfterImmediately()),
            opcode(Opcode.NEW_INSTANCE, location = MatchAfterImmediately()),
        ),
    ).match()
    val method = selector.method
    for (gate in listOf(selector.instructionMatches[3], selector.instructionMatches[2])) {
        val reject = method.getInstruction<BuilderOffsetInstruction>(gate.index).target.location.index
        // The tested candidate (or fallback eligibility result) is consumed by
        // this branch. Both successors overwrite it before its next read.
        val scratch = gate.instruction.registersUsed.first()
        method.addInstructionsWithLabels(
            gate.index + 1,
            """
            $HIDE_REEL_LIKES
            move-result v$scratch
            if-nez v$scratch, :reject
            """.trimIndent(),
            ExternalLabel("reject", method.getInstruction(reject)),
        )
    }
}

internal fun MutableMethod.returnHiddenLikeState(preferenceCall: String) {
    val returnOpcode = when {
        returnType == "Z" -> "return"
        returnType.startsWith("L") -> "return-object"
        else -> throw PatchException("Unexpected like state type: $returnType")
    }
    val scratch = findFreeRegister(0)
    addInstructionsWithLabels(
        0,
        """
        $preferenceCall
        move-result v$scratch
        if-eqz v$scratch, :original
        const/4 v$scratch, 0x0
        $returnOpcode v$scratch
        """.trimIndent(),
        ExternalLabel("original", getInstruction(0)),
    )
}

private fun hideStoryLikes() {
    // The regular toolbar reserves a fixed-width slot around the like icon.
    val toolbar = Fingerprint(
        name = "<init>",
        filters = listOf(
            resourceLiteral(ResourceType.ID, "toolbar_like_container"),
            methodCall(smali = "Landroid/view/View;->requireViewById(I)Landroid/view/View;", location = MatchAfterImmediately()),
            opcode(Opcode.MOVE_RESULT_OBJECT, location = MatchAfterImmediately()),
        ),
    ).match()
    val container = toolbar.instructionMatches.last()
    val view = container.instruction.registersUsed.single()
    toolbar.method.addInstructions(
        container.index + 1,
        "invoke-static/range {v$view .. v$view}, $PREF_DESCRIPTOR->hideStoryLikeContainer(Landroid/view/View;)V",
    )

    val component = storyComponentType("StoryLikeButtonViewComponent")
    val regular = Fingerprint(
        parameters = listOf("Ljava/lang/Object;", "Ljava/lang/Object;"),
        returnType = "V",
        filters = listOf(
            checkCast(component),
            fieldAccess(type = "Z", opcode = Opcode.IGET_BOOLEAN),
            opcode(Opcode.IF_EQZ, location = MatchAfterImmediately()),
            fieldAccess(type = "Z", opcode = Opcode.IGET_BOOLEAN, location = MatchAfterImmediately()),
            opcode(Opcode.IF_EQZ, location = MatchAfterImmediately()),
            methodCall(
                definingClass = component,
                opcode = Opcode.INVOKE_STATIC,
                parameters = listOf("Lcom/instagram/ui/widget/bouncyufibutton/IgBouncyUfiButtonImageView;", component),
                returnType = "V",
                location = MatchAfterImmediately(),
            ),
        ),
    ).match()
    val sponsoredBinder = Fingerprint(
        name = "<init>",
        filters = listOf(string("SponsoredStoriesLikeButtonBinder#bindView")),
    ).originalMethod.definingClass
    val sponsored = Fingerprint(
        parameters = List(3) { "Ljava/lang/Object;" },
        returnType = "V",
        filters = listOf(
            checkCast(sponsoredBinder),
            opcode(Opcode.INSTANCE_OF),
            fieldAccess(definingClass = sponsoredBinder, opcode = Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
            opcode(Opcode.IF_EQZ, location = MatchAfterImmediately()),
            opcode(Opcode.CONST_4, location = MatchAfterImmediately()),
            methodCall(name = "setVisibility", parameters = listOf("I"), returnType = "V", location = MatchAfterImmediately()),
        ),
    ).match()

    for ((binding, branch) in listOf(regular to regular.instructionMatches[2], sponsored to sponsored.instructionMatches[3])) {
        val visible = branch.instruction.registersUsed.single()
        if (binding.instructionMatches[1].instruction.registersUsed.first() != visible) {
            throw PatchException("Unexpected story like visibility branch")
        }
        binding.method.addInstructions(
            branch.index,
            """
            invoke-static {v$visible}, $PREF_DESCRIPTOR->showStoryLikeButton(Z)Z
            move-result v$visible
            """.trimIndent(),
        )
    }
}
