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
import app.morphe.patcher.checkCast
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.removeInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.util.indexOfFirstInstructionOrThrow
import app.morphe.util.indexOfFirstInstructionReversedOrThrow
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

private const val EXTENSION_CLASS = "$PATCHES_DESCRIPTOR/NativePip;"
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
                methods.add(
                    ImmutableMethod(
                        type,
                        "onUserLeaveHint",
                        emptyList(),
                        "V",
                        AccessFlags.PUBLIC.value,
                        null,
                        null,
                        MutableMethodImplementation(1),
                    ).toMutable().apply {
                        addInstructions(
                            0,
                            """
                                invoke-super { p0 }, $superclass->onUserLeaveHint()V
                                invoke-static { p0 }, $EXTENSION_CLASS->onUserLeaveHint(Landroid/app/Activity;)V
                                return-void
                            """,
                        )
                    },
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

            enableSettings("enableForcePip")
        }
    }
