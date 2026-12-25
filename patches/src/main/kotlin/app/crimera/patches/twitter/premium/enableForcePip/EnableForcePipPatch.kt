/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.twitter.premium.enableForcePip

import app.crimera.patches.twitter.misc.settings.settingsPatch
import app.crimera.patches.twitter.utils.Constants.COMPATIBILITY_X
import app.crimera.patches.twitter.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.twitter.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.checkCast
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.removeInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.extensions.InstructionExtensions.instructionsOrNull
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addMethod
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.util.indexOfFirstInstructionOrThrow
import app.morphe.util.indexOfFirstInstructionReversedOrThrow
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val EXTENSION_CLASS = "$PATCHES_DESCRIPTOR/NativePip;"
private const val SCREEN_OFF_CLASS = "$PATCHES_DESCRIPTOR/ScreenOffPlayback;"
private const val NATIVE_PIP_FLAG = "android_immersive_media_player_native_pip_enabled"

/** Provides either the native PiP controller or a stub that supports nothing. */
private object NativePipProviderFingerprint : Fingerprint(
    strings = listOf("impl", "unsupported", NATIVE_PIP_FLAG),
)

/** Handles the PiP button: native PiP, or X's own floating window. */
private object PipButtonFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object",
    strings = listOf(NATIVE_PIP_FLAG),
)

private object PipParamsFingerprint : Fingerprint(
    definingClass = "/immersive/ui/nativepip/",
    returnType = "Landroid/app/PictureInPictureParams;",
    filters =
        listOf(
            // Builder.setAutoEnterEnabled() behind a helper for older Android versions.
            methodCall(parameters = listOf("Landroid/app/PictureInPictureParams\$Builder;", "Z"), returnType = "V"),
        ),
)

private const val PLAYER_ACTIVITY_CLASS =
    "Lcom/twitter/explore/immersivemediaplayer/ui/activity/ImmersiveMediaPlayerActivity;"

private const val CHROME_BINDER_CLASS =
    "Lcom/twitter/explore/immersive/ui/chrome/ImmersiveChromeViewDelegateBinder;"

/**
 * Conditions deciding whether the player's buttons and post text (the "chrome") react to an event.
 * Each lambda casts the event, then the captured binder, and compares the screen orientation.
 */
private class ChromeFilterFingerprint(
    eventType: String,
) : Fingerprint(
        definingClass = "/immersive/ui/chrome/",
        returnType = "Ljava/lang/Object;",
        filters =
            listOf(
                checkCast(eventType),
                checkCast(CHROME_BINDER_CLASS),
                methodCall(definingClass = "Landroid/content/res/Resources;", name = "getConfiguration"),
            ),
    )

/** Entering or leaving PiP. */
private val chromePipEventFingerprint = ChromeFilterFingerprint("Lcom/twitter/app/common/inject/view/")

/** The chrome becoming visible or hidden, for example when playback starts. */
private val chromeVisibilityFingerprint = ChromeFilterFingerprint("Ljava/lang/Boolean;")

/**
 * Both methods check the feature flag and then the Premium subscription.
 * The flag string is the anchor, because the button handler shares its method with unrelated lambdas.
 */
private fun MutableMethod.forceNativePipChecks() {
    var index =
        indexOfFirstInstructionOrThrow {
            getReference<StringReference>()?.string == NATIVE_PIP_FLAG
        }

    repeat(2) {
        index = indexOfFirstInstructionOrThrow(index, Opcode.MOVE_RESULT)
        val register = getInstruction<OneRegisterInstruction>(index).registerA
        addInstructions(
            index + 1,
            """
                invoke-static { v$register }, $EXTENSION_CLASS->isEnabled(Z)Z
                move-result v$register
            """,
        )
        index += 3
    }
}

/** Shows or hides the chrome after the orientation changes. */
private object ChromeOrientationFingerprint : Fingerprint(
    definingClass = "/immersive/ui/chrome/",
    returnType = "Ljava/lang/Object;",
    filters =
        listOf(
            fieldAccess(definingClass = "Landroid/content/res/Configuration;", name = "orientation"),
            fieldAccess(type = CHROME_BINDER_CLASS),
            methodCall(parameters = listOf("Z", "Z"), returnType = "V"),
        ),
)

/** Closes the player when its PiP window is hidden. */
private object ClosePipFingerprint : Fingerprint(
    definingClass = "/immersive/ui/nativepip/",
    returnType = "Ljava/lang/Object;",
    filters =
        listOf(
            fieldAccess(name = "ON_HIDE"),
            methodCall(definingClass = "Lcom/twitter/app/common/activity/", returnType = "V"),
        ),
)

/** Creates a button for the PiP window. */
private object PipActionFingerprint : Fingerprint(
    definingClass = "/immersive/ui/nativepip/",
    returnType = "Landroid/app/RemoteAction;",
    filters = listOf(methodCall(definingClass = "Landroid/app/PendingIntent;", name = "getBroadcast")),
)

private object EnterPipFingerprint : Fingerprint(
    definingClass = "/immersive/ui/nativepip/",
    filters = listOf(methodCall(definingClass = "Landroid/app/Activity;", name = "enterPictureInPictureMode")),
)

/** Stores the progress of the video in the player. */
private object ProgressFingerprint : Fingerprint(
    definingClass = "/immersive/ui/videoplayer/",
    returnType = "V",
    filters = listOf(fieldAccess(opcode = Opcode.IPUT_OBJECT, type = PROGRESS_CLASS)),
)

/** Skips 10 seconds back or forward. */
private class SkipFingerprint(
    operation: Opcode,
) : Fingerprint(
        definingClass = "/immersive/ui/videoplayer/",
        filters = listOf(literal(10000), opcode(operation, location = MatchAfterImmediately())),
    )

private val skipFingerprints = listOf(Opcode.SUB_LONG_2ADDR, Opcode.ADD_LONG_2ADDR).map(::SkipFingerprint)

/** Saves the position of the video when the player is hidden. */
private object SavePositionFingerprint : Fingerprint(
    definingClass = "/immersive/ui/videoplayer/",
    filters =
        listOf(
            fieldAccess(opcode = Opcode.IGET_OBJECT, type = PROGRESS_CLASS),
            methodCall(definingClass = "Ljava/lang/Long;", name = "valueOf"),
            opcode(Opcode.MOVE_RESULT_OBJECT, location = MatchAfterImmediately()),
            fieldAccess(opcode = Opcode.IPUT_OBJECT, type = "Ljava/lang/Long;"),
        ),
)

private const val PROGRESS_CLASS = "Lcom/twitter/media/av/model/i;"

private const val AUTOPLAY_CLASS = "Lcom/twitter/media/av/autoplay/"

/** Starts the visible videos of a list. */
private object StartVideosFingerprint : Fingerprint(
    definingClass = AUTOPLAY_CLASS,
    returnType = "V",
    parameters = listOf(),
    filters =
        listOf(
            opcode(Opcode.CONST_4),
            fieldAccess(opcode = Opcode.IPUT_BOOLEAN, type = "Z", location = MatchAfterImmediately()),
            fieldAccess(
                opcode = Opcode.IGET_OBJECT,
                type = "Landroid/view/ViewGroup;",
                location = MatchAfterImmediately(),
            ),
        ),
)

/** Stops the player when the app goes to the background, unless its configuration allows playing there. */
private object AppInBackgroundFingerprint : Fingerprint(
    definingClass = "Lcom/twitter/media/av/player/",
    returnType = "V",
    parameters = listOf("Ljava/lang/Object;"),
    filters =
        listOf(
            methodCall(name = "booleanValue"),
            opcode(Opcode.MOVE_RESULT, location = MatchAfterImmediately()),
            fieldAccess(name = "HARD"),
        ),
)

/** Remembers whether the video was playing, then pauses it because the app is hidden. */
private object VideoHiddenFingerprint : Fingerprint(
    definingClass = AUTOPLAY_CLASS,
    returnType = "V",
    parameters = listOf(),
    filters =
        listOf(
            methodCall(definingClass = "Lcom/twitter/media/av/player/", parameters = listOf(), returnType = "Z"),
            fieldAccess(opcode = Opcode.IPUT_BOOLEAN),
            methodCall(definingClass = "Lcom/twitter/media/av/player/", parameters = listOf()),
        ),
)

/** Stores whether the app is in multi-window mode and informs listeners. */
private object MultiWindowFingerprint : Fingerprint(
    definingClass = "Lcom/twitter/util/app/",
    returnType = "V",
    parameters = listOf("Z"),
    filters =
        listOf(
            opcode(Opcode.IF_EQ),
            methodCall(opcode = Opcode.INVOKE_INTERFACE, parameters = listOf("Z"), returnType = "V"),
            fieldAccess(opcode = Opcode.IPUT_BOOLEAN),
        ),
)

private const val PLAYBACK_SERVICE_CLASS =
    "Lcom/twitter/media/av/player/mediaplayer/mediasession/AVPlaybackService;"

/** Skips the method if the hook returns true for the view. */
private fun MutableMethod.returnEarlyIf(
    hook: String,
    viewField: FieldReference,
) = addInstructionsWithLabels(
    0,
    """
        iget-object v0, p0, $viewField
        invoke-static { v0 }, $SCREEN_OFF_CLASS->$hook(Landroid/view/View;)Z
        move-result v0
        if-eqz v0, :original
        return-void
    """,
    ExternalLabel("original", getInstruction(0)),
)

/** Makes a chrome filter return a fixed value while the app is in PiP. */
private fun Fingerprint.returnInPip(value: Boolean) {
    val trackerField =
        classDefBy(CHROME_BINDER_CLASS).fields.single { it.type.startsWith("Lcom/twitter/util/app/") }
    val isInPipField = classDefBy(trackerField.type).instanceFields.single { it.type == "Z" }

    val index = instructionMatches[1].index
    method.apply {
        val binderRegister = getInstruction<OneRegisterInstruction>(index).registerA
        val freeRegister = findFreeRegister(index + 1, binderRegister)

        addInstructionsWithLabels(
            index + 1,
            """
                iget-object v$freeRegister, v$binderRegister, $trackerField
                iget-boolean v$freeRegister, v$freeRegister, $isInPipField
                if-eqz v$freeRegister, :not_in_pip
                sget-object v$freeRegister, Ljava/lang/Boolean;->${if (value) "TRUE" else "FALSE"}:Ljava/lang/Boolean;
                return-object v$freeRegister
            """,
            ExternalLabel("not_in_pip", getInstruction(index + 1)),
        )
    }
}

@Suppress("unused")
val enableForcePipPatch =
    patch(
        name = "Enable PiP mode automatically",
        description = "Uses Android's picture-in-picture instead of X's floating window, and enters it when you leave the app",
    ) {
        compatibleWith(COMPATIBILITY_X)
        category("Old patches")
        dependsOn(settingsPatch)

        execute {
            NativePipProviderFingerprint.method.forceNativePipChecks()
            PipButtonFingerprint.method.forceNativePipChecks()

            // Before Android 14, entering PiP automatically breaks activities that share their task with others.
            val autoEnterIndex = PipParamsFingerprint.instructionMatches.first().index
            PipParamsFingerprint.method.apply {
                val call = getInstruction<FiveRegisterInstruction>(autoEnterIndex)
                replaceInstruction(
                    autoEnterIndex,
                    "invoke-static { v${call.registerC}, v${call.registerD} }, " +
                        "$EXTENSION_CLASS->setAutoEnter(Landroid/app/PictureInPictureParams\$Builder;Z)V",
                )
            }
            mutableClassDefBy(PLAYER_ACTIVITY_CLASS).apply {
                addMethod(
                    name = "onUserLeaveHint",
                    smali = """
                        invoke-super { p0 }, $superclass->onUserLeaveHint()V
                        invoke-static { p0 }, $EXTENSION_CLASS->onUserLeaveHint(Landroid/app/Activity;)V
                        return-void
                    """,
                )
                methods.single { it.name == "onCreate" }.addInstruction(
                    0,
                    "invoke-static { p0 }, $SCREEN_OFF_CLASS->onPlayerCreate(Landroid/app/Activity;)V",
                )
            }

            // The buttons in the PiP window don't work on Android 17.
            PipActionFingerprint.method.apply {
                val index = PipActionFingerprint.instructionMatches.first().index
                val call = getInstruction<FiveRegisterInstruction>(index)
                replaceInstruction(
                    index,
                    "invoke-static { v${call.registerC}, v${call.registerD}, v${call.registerE}, v${call.registerF} }, " +
                        "$EXTENSION_CLASS->getControlBroadcast(" +
                        "Landroid/content/Context;ILandroid/content/Intent;I)Landroid/app/PendingIntent;",
                )
            }

            // Android throws if the aspect ratio is outside the range it supports.
            PipParamsFingerprint.method.apply {
                instructions
                    .filter { it.getReference<MethodReference>()?.name == "setAspectRatio" }
                    .map { it.location.index }
                    .sortedDescending()
                    .forEach { index ->
                        val register = getInstruction<FiveRegisterInstruction>(index).registerD
                        addInstructions(
                            index,
                            """
                                invoke-static { v$register }, $EXTENSION_CLASS->clampAspectRatio(Landroid/util/Rational;)Landroid/util/Rational;
                                move-result-object v$register
                            """,
                        )
                    }
            }

            // A landscape video on a portrait screen gives a landscape PiP window, which X mistakes for a rotation.
            // It ignores that PiP started, then shows its landscape chrome on top of the PiP window.
            chromePipEventFingerprint.returnInPip(true)
            chromeVisibilityFingerprint.returnInPip(false)

            // The chrome for the other orientation hides itself last, together with the top bar that both share.
            // That left the player without a top bar when returning from PiP.
            ChromeOrientationFingerprint.method.apply {
                val index = indexOfFirstInstructionReversedOrThrow(Opcode.INVOKE_VIRTUAL)
                val chromeRegister = getInstruction<FiveRegisterInstruction>(index).registerC
                val chromeClass = getInstruction(index).getReference<MethodReference>()!!.definingClass
                val viewsField = classDefBy(chromeClass).instanceFields.single { it.type == "Ljava/util/List;" }

                removeInstruction(index)
                addInstructions(
                    index,
                    """
                        iget-object v$chromeRegister, v$chromeRegister, $viewsField
                        invoke-static { v$chromeRegister }, $EXTENSION_CLASS->hideOtherOrientation(Ljava/util/List;)V
                    """,
                )
            }

            // Keep playing when the screen turns off.
            ClosePipFingerprint.method.apply {
                val index = ClosePipFingerprint.instructionMatches.last().index
                val register = getInstruction<FiveRegisterInstruction>(index).registerC
                val freeRegister = findFreeRegister(index, register)
                addInstructionsWithLabels(
                    index,
                    """
                        invoke-static { }, $SCREEN_OFF_CLASS->keepPlayerOpen()Z
                        move-result v$freeRegister
                        if-nez v$freeRegister, :keep_open
                    """,
                    ExternalLabel("keep_open", getInstruction(index + 1)),
                )
            }

            AppInBackgroundFingerprint.method.apply {
                val index = AppInBackgroundFingerprint.instructionMatches[1].index
                val register = getInstruction<OneRegisterInstruction>(index).registerA
                addInstructions(
                    index + 1,
                    """
                        invoke-static { v$register }, $SCREEN_OFF_CLASS->isInForeground(Z)Z
                        move-result v$register
                    """,
                )
            }

            MultiWindowFingerprint.method.addInstructions(
                0,
                """
                    invoke-static { p1 }, $SCREEN_OFF_CLASS->isInMultiWindow(Z)Z
                    move-result p1
                """,
            )

            VideoHiddenFingerprint.classDef.apply {
                val viewField =
                    classDefBy(superclass!!).instanceFields.single { it.type == "Landroid/view/ViewGroup;" }
                val wasPlayingField = VideoHiddenFingerprint.instructionMatches[1].getInstruction<Instruction>()
                    .getReference<FieldReference>()!!
                val shownMethod =
                    methods.single { method ->
                        method.returnType == "V" && method.parameterTypes.isEmpty() &&
                            method.instructionsOrNull?.any {
                                it.opcode == Opcode.IGET_BOOLEAN && it.getReference<FieldReference>() == wasPlayingField
                            } == true
                    }

                VideoHiddenFingerprint.method.returnEarlyIf("ignoreStop", viewField)
                shownMethod.returnEarlyIf("ignoreStart", viewField)
            }

            StartVideosFingerprint.classDef.apply {
                val listField = StartVideosFingerprint.instructionMatches.last().getInstruction<Instruction>()
                    .getReference<FieldReference>()!!
                val stoppedField = StartVideosFingerprint.instructionMatches[1].getInstruction<Instruction>()
                    .getReference<FieldReference>()!!

                // Sets the "stopped" field to true first.
                val stopMethod =
                    methods.single { method ->
                        method.returnType == "V" && method.parameterTypes.isEmpty() &&
                            method.instructionsOrNull?.elementAtOrNull(1)?.getReference<FieldReference>() == stoppedField &&
                            method != StartVideosFingerprint.method
                    }

                stopMethod.returnEarlyIf("ignoreStop", listField)
                StartVideosFingerprint.method.returnEarlyIf("ignoreStart", listField)
            }

            mutableClassDefBy(PROGRESS_CLASS).apply {
                val (position, duration) = instanceFields.filter { it.type == "J" }

                addMethod(
                    name = "reportProgress",
                    smali = """
                        iget-wide v0, p0, $position
                        iget-wide v2, p0, $duration
                        invoke-static { v0, v1, v2, v3 }, $SCREEN_OFF_CLASS->onProgress(JJ)V
                        return-void
                    """,
                )
            }
            ProgressFingerprint.method.apply {
                val index = ProgressFingerprint.instructionMatches.first().index
                val register = getInstruction<TwoRegisterInstruction>(index).registerA
                addInstruction(index + 1, "invoke-virtual { v$register }, $PROGRESS_CLASS->reportProgress()V")
            }

            skipFingerprints.forEach { fingerprint ->
                val index = fingerprint.instructionMatches.last().index
                fingerprint.method.apply {
                    val register = getInstruction<TwoRegisterInstruction>(index).registerA
                    addInstructions(
                        index + 1,
                        """
                            invoke-static { v$register, v${register + 1} }, $SCREEN_OFF_CLASS->getSkipTarget(J)J
                            move-result-wide v$register
                        """,
                    )
                }
            }

            SavePositionFingerprint.method.apply {
                val index = SavePositionFingerprint.instructionMatches[2].index
                val register = getInstruction<OneRegisterInstruction>(index).registerA
                addInstructions(
                    index + 1,
                    """
                        invoke-static { v$register }, $SCREEN_OFF_CLASS->getPositionToRestore(Ljava/lang/Long;)Ljava/lang/Long;
                        move-result-object v$register
                    """,
                )
            }

            EnterPipFingerprint.method.apply {
                val index = EnterPipFingerprint.instructionMatches.first().index
                val call = getInstruction<FiveRegisterInstruction>(index)
                replaceInstruction(
                    index,
                    "invoke-static { v${call.registerC}, v${call.registerD} }, $SCREEN_OFF_CLASS->" +
                        "enterPip(Landroid/app/Activity;Landroid/app/PictureInPictureParams;)Z",
                )
            }

            mutableClassDefBy(PLAYBACK_SERVICE_CLASS).addMethod(
                name = "onStartCommand",
                parameters = listOf("Landroid/content/Intent;", "I", "I"),
                returnType = "I",
                smali = """
                    invoke-static { p0, p1 }, $SCREEN_OFF_CLASS->onServiceCommand(Landroid/app/Service;Landroid/content/Intent;)Z
                    move-result v0
                    if-eqz v0, :original
                    const/4 v0, 0x2
                    return v0
                    :original
                    invoke-super { p0, p1, p2, p3 }, Landroid/app/Service;->onStartCommand(Landroid/content/Intent;II)I
                    move-result v0
                    return v0
                """,
            )

            enableSettings("enableForcePip")
        }
    }
