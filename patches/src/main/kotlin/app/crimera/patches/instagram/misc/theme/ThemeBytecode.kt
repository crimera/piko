/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.theme

import app.crimera.patches.common.parameterRegisterStart
import app.crimera.patches.instagram.misc.extension.hooks.instagramInitHook
import app.crimera.patches.instagram.misc.settings.IgFragmentActivityOnCreate
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.util.indexOfFirstInstructionOrThrow
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

internal const val FUNCTION1_DESCRIPTOR = "Lkotlin/jvm/functions/Function1;"
internal const val STRING_DESCRIPTOR = "Ljava/lang/String;"
internal const val LIST_DESCRIPTOR = "Ljava/util/List;"
internal const val COLLECTION_DESCRIPTOR = "Ljava/util/Collection;"
internal const val RADIO_GROUP_LISTENER_DESCRIPTOR =
    "Landroid/widget/RadioGroup\$OnCheckedChangeListener;"

internal fun legacyNativeThemeListenerInvocation(
    listenerRegister: Int,
    packedIdsRegister: Int,
): String =
    "invoke-static {v$listenerRegister, v$packedIdsRegister}, " +
        "Lapp/morphe/extension/instagram/theme/MaterialYouTheme;->" +
        "wrapLegacyNativeThemeListener(" +
        "Landroid/widget/RadioGroup\$OnCheckedChangeListener;I)" +
        "Landroid/widget/RadioGroup\$OnCheckedChangeListener;"

internal fun systemUiModeCacheResolutionInvocation(
    resultRegister: Int,
): String =
    "invoke-static {v$resultRegister}, " +
        "Lapp/morphe/extension/instagram/theme/MaterialYouTheme;->" +
        "resolveSystemUiModeCache(I)I"

internal fun installThemeLifecycleHooks() {
    instagramInitHook.fingerprint.method.apply {
        val invokeSuperIndex = indexOfFirstInstructionOrThrow(Opcode.INVOKE_SUPER)
        val contextRegister = getInstruction(invokeSuperIndex).registersUsed.first()

        addInstruction(
            invokeSuperIndex + 1,
            """
            invoke-static {v$contextRegister}, Lapp/morphe/extension/instagram/theme/MaterialYouTheme;->initialize(Landroid/content/Context;)V
            """.trimIndent(),
        )
    }

    IgFragmentActivityOnCreate.method.addInstruction(
        0,
        """
        invoke-static {p0}, Lapp/morphe/extension/instagram/theme/MaterialYouTheme;->applyToActivity(Landroid/app/Activity;)V
        """.trimIndent(),
    )

    SplashScreenExitFingerprint.method.addInstruction(
        0,
        """
        invoke-static {p1}, Lapp/morphe/extension/instagram/theme/MaterialYouTheme;->applyToSplashScreenView(Landroid/view/View;)V
        """.trimIndent(),
    )

    installSplashThemeHook()
}

private fun installSplashThemeHook() {
    val themeClass = "Lapp/morphe/extension/instagram/theme/MaterialYouTheme;"
    val matches = SplashScreenThemeFingerprint.instructionMatches
    val style = matches[1]
    val setter = matches[2]
    val variant = matches.last()
    val (styleRegister, enumRegister) = style.instruction.registersUsed
    val setterRegisters = setter.instruction.registersUsed
    check(
        setterRegisters.size == 2 && setterRegisters[1] == styleRegister &&
            variant.fieldReference.definingClass == style.fieldReference.definingClass &&
            variant.instruction.registersUsed[1] == enumRegister && enumRegister != styleRegister
    ) {
        "Expected splash style and preference value from the same enum instance"
    }
    SplashScreenThemeFingerprint.method.addInstructions(
        setter.index,
        """
        iget t0, v$enumRegister, ${variant.fieldReference}
        invoke-static {v$styleRegister, t0}, $themeClass->resolveSplashThemeId(II)I
        move-result v$styleRegister
        """.trimIndent(),
    )

    // Instagram skips the setter when the selected animation is already saved.
    val preferences = SplashScreenPreferencesFingerprint.instructionMatches
    val factory = preferences.first().methodReference
    val open = preferences[1].methodReference
    val read = preferences.last().methodReference
    check(factory.returnType == open.definingClass) { "Unexpected splash preference factory" }
    val reader = mutableClassDefBy(themeClass).methods.single {
        it.name == "readSplashVariant" &&
            it.parameterTypes.map(CharSequence::toString) == listOf("Landroid/content/Context;") &&
            it.returnType == "I"
    }
    reader.addInstructions(
        0,
        """
        invoke-static {p0}, $factory
        move-result-object t0
        const-string/jumbo t1, "ig_system_pulse_splash"
        invoke-virtual {t0, t1}, $open
        move-result-object t0
        const-string/jumbo t1, "theme"
        const/4 t2, 0x0
        invoke-virtual {t0, t1, t2}, $read
        move-result t0
        return t0
        """.trimIndent(),
    )
}

internal fun installSystemDefaultUiModeHook() {
    CurrentSystemUiModeFingerprint.let {
        val returnMatch = it.instructionMatches.last()
        val resultRegister = returnMatch.getInstruction<OneRegisterInstruction>().registerA
        if (resultRegister !in 0..0xf) {
            throw PatchException(
                "Current system ui mode result register is not 4-bit: v$resultRegister",
            )
        }

        it.method.addInstructions(
            returnMatch.index,
            """
            ${systemUiModeCacheResolutionInvocation(resultRegister)}
            move-result v$resultRegister
            """.trimIndent(),
        )
    }
}

internal fun installNativeThemeModeSync() {
    installComposeNativeThemeModeSync()
    installLegacyNativeThemeModeSync()
}
