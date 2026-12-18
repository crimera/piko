/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.stories.loopStory

import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.misc.stories.disableStoryFlipping.StoryFlippingMethodFingerprint
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PREF_CALL_DESCRIPTOR
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val REEL_VIEWER_FRAGMENT = "Linstagram/features/stories/fragment/ReelViewerFragment;"
private const val REEL_ITEM = "Lcom/instagram/model/reels/ReelItem;"

private object PhotoStoryRestartFingerprint : Fingerprint(
    returnType = "V",
    definingClass = REEL_VIEWER_FRAGMENT,
    accessFlags = listOf(AccessFlags.PRIVATE, AccessFlags.FINAL),
    parameters = listOf(REEL_ITEM),
    filters = listOf(
        // Photo story restart block.
        fieldAccess(definingClass = "this", name = "photoTimerController", opcode = Opcode.IGET_OBJECT),
        opcode(Opcode.CONST_4, MatchAfterImmediately()),
        opcode(Opcode.IF_EQZ, MatchAfterImmediately()),
        fieldAccess(type = "Ljava/lang/Object;", opcode = Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
        methodCall(smali = "Ljava/lang/Object;->equals(Ljava/lang/Object;)Z", location = MatchAfterImmediately()),
        opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
        opcode(Opcode.CONST_4, MatchAfterImmediately()),
        opcode(Opcode.IF_NE, MatchAfterImmediately()),
        methodCall(
            definingClass = "this", parameters = listOf(REEL_ITEM), returnType = "V",
            opcode = Opcode.INVOKE_DIRECT, location = MatchAfterImmediately(),
        ),
    ),
)

private object StoryVideoPlayerInitFingerprint : Fingerprint(
    definingClass = REEL_VIEWER_FRAGMENT,
    name = "onViewCreated",
    filters = listOf(
        methodCall(opcode = Opcode.INVOKE_STATIC, parameters = listOf("Landroid/content/Context;", "Lcom/instagram/common/session/UserSession;", "L", "L", "L"), returnType = "L"),
        opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
        opcode(Opcode.MOVE_OBJECT_FROM16, MatchAfterImmediately()),
        fieldAccess(definingClass = "this", name = "mVideoPlayer", opcode = Opcode.IPUT_OBJECT, location = MatchAfterImmediately()),
    ),
)

/**
 * Relative seek method of the concrete story video player, which seeks with the absolute seek helper.
 */
private fun storyRelativeSeekFingerprint(playerType: String, reelItemType: String) = Fingerprint(
    definingClass = playerType,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("I"),
    returnType = "V",
    filters = listOf(
        fieldAccess(definingClass = "this", type = reelItemType, opcode = Opcode.IGET_OBJECT),
        methodCall(
            definingClass = "this",
            parameters = listOf(playerType, "I"),
            returnType = "V",
            opcode = Opcode.INVOKE_STATIC,
        ),
    ),
)

private fun storyRelativeDirectSeekFingerprint(playerType: String) = Fingerprint(
    definingClass = playerType,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("I"),
    returnType = "V",
    filters = listOf(
        // Relative seek adds the current position before calling the absolute seek helper.
        opcode(Opcode.ADD_INT_2ADDR),
        // Absolute seek helper.
        methodCall(
            definingClass = "this",
            parameters = listOf("I"),
            returnType = "V",
            opcode = Opcode.INVOKE_DIRECT,
        ),
    ),
)

@Suppress("unused")
val loopStoryPatch =
    patch(
        name = "Loop story",
        description = "Replay the current story when it ends",
    ) {
        dependsOn(settingsPatch)

        compatibleWith(COMPATIBILITY_INSTAGRAM)

        execute {
            val init = StoryVideoPlayerInitFingerprint.instructionMatches
            val playerField = init.last().fieldReference
            val factory = init.first().methodReference
            if (factory.returnType != playerField.type) throw PatchException("Unexpected story player factory result")
            val playerTypes = classDefBy(factory.definingClass).methods.single { it == factory }.implementation!!.instructions
                    .mapNotNull { it.getReference<MethodReference>() }
                    .filter { it.name == "<init>" }
                    .map { it.definingClass }
                    .distinct()
                    .filter { classDefByOrNull(it)?.interfaces?.contains(playerField.type) == true }
            if (playerTypes.isEmpty()) throw PatchException("No story video player implementations")

            val photoRestart = PhotoStoryRestartFingerprint.originalMethod
            StoryFlippingMethodFingerprint.method.apply {
                val fragmentRegister = 3
                val reelItemRegister = 4
                val reelItemType = REEL_ITEM

                val resume = classDefBy(playerField.type).methods.singleOrNull {
                    it.parameterTypes == listOf("Ljava/lang/String;", "Z") && it.returnType == "V"
                } ?: throw PatchException("Expected one story video resume method")
                val videoRestart = playerTypes.mapIndexed { index, playerType ->
                    val legacySeek = storyRelativeSeekFingerprint(playerType, reelItemType).matchOrNull()
                    val currentItem = legacySeek?.instructionMatches?.first()?.fieldReference
                        ?: classDefBy(playerType).fields.singleOrNull {
                            it.type == reelItemType && AccessFlags.PUBLIC.isSet(it.accessFlags) &&
                                !AccessFlags.STATIC.isSet(it.accessFlags)
                        } ?: throw PatchException("Expected one public current video story field")
                    if (classDefBy(playerType).fields.none {
                            it.toString() == currentItem.toString() && AccessFlags.PUBLIC.isSet(it.accessFlags)
                        }
                    ) throw PatchException("Current video story field is not public")
                    var seekGuard = ""
                    val absoluteSeek = legacySeek?.instructionMatches?.last()?.methodReference ?: run {
                        val relativeSeek = storyRelativeDirectSeekFingerprint(playerType)
                        val seekHelper = relativeSeek.instructionMatches.last().methodReference
                        // Some players reject special story types before seeking.
                        val helper = classDefBy(playerType).methods.single { it == seekHelper }
                        val seekRestrictions = (relativeSeek.originalMethod.implementation!!.instructions + helper.implementation!!.instructions)
                            .filter { instruction -> instruction.opcode == Opcode.INVOKE_VIRTUAL }
                            .mapNotNull { instruction -> instruction.getReference<MethodReference>() }
                            .filter { method ->
                                method.definingClass == reelItemType && method.parameterTypes.isEmpty() &&
                                    method.returnType == "Z"
                            }.distinct()
                        if (seekRestrictions.size > 1) throw PatchException("Ambiguous story seek restriction")
                        seekGuard = seekRestrictions.singleOrNull()?.let { restriction ->
                            """
                            invoke-virtual {v$reelItemRegister}, $restriction
                            move-result v1
                            if-nez v1, :piko
                            """.trimIndent()
                        }.orEmpty()
                        Fingerprint(
                            definingClass = playerType,
                            accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
                            parameters = listOf("I"),
                            returnType = "V",
                            filters = listOf(methodCall(reference = seekHelper)),
                            custom = { method, _ -> method.name != relativeSeek.originalMethod.name }
                        ).originalMethod
                    }
                    val seekOpcode = if (legacySeek != null) "invoke-static" else "invoke-virtual"

                    """
                    instance-of v1, v0, $playerType
                    if-eqz v1, :piko_next_player_$index
                    check-cast v0, $playerType
                    iget-object v1, v0, $currentItem
                    invoke-virtual {v$reelItemRegister, v1}, Ljava/lang/Object;->equals(Ljava/lang/Object;)Z
                    move-result v1
                    if-eqz v1, :piko_photo
                    $seekGuard
                    const/4 v1, 0x0
                    $seekOpcode {v0, v1}, $absoluteSeek
                    const-string v1, "resume"
                    const/4 v2, 0x0
                    invoke-interface {v0, v1, v2}, $resume
                    goto :piko_photo
                    :piko_next_player_$index
                    """.trimIndent()
                }.joinToString("\n")

                if (p0Register <= reelItemRegister) throw PatchException("Insufficient story restart registers")
                addInstructions(
                    0,
                    """
                    ${PREF_CALL_DESCRIPTOR}->loopStory()Z
                    move-result v0
                    if-eqz v0, :piko
                    move-object/from16 v$fragmentRegister, p0
                    move-object/from16 v$reelItemRegister, p1
                    iget-object v0, v$fragmentRegister, $playerField
                    if-eqz v0, :piko_photo
                    $videoRestart
                    goto :piko
                    :piko_photo
                    invoke-direct/range {p0 .. p1}, $photoRestart
                    return-void
                    """.trimIndent(),
                    ExternalLabel("piko", getInstruction(0)),
                )
            }
            enableSettings("loopStory")
        }
    }
