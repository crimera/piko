/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.theme

import app.crimera.patches.instagram.misc.extension.sharedExtensionPatch
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.patch

@Suppress("unused")
val themePatch =
    patch(
        name = "Theme",
        description = "On Android 12 and later, use Piko settings to customize Material You colors and toggle AMOLED",
        default = true,
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)

        val amoled by booleanOption(
            key = "amoled",
            default = false,
            title = "AMOLED (Android 9–11)",
            description = "Use a pure black background instead of the fixed Material You theme",
        )

        dependsOn(
            settingsPatch,
            sharedExtensionPatch,
        )

        execute {
            val originalApi31Base = captureApi31Base()

            remapSurfaceAndMediaColors()
            remapButtonAndLinkColors()
            retintButtonSelectors()
            preserveCreationButtonContrast()
            preserveLightClipsComposerContrast()
            preserveLightStoryBackground()
            preserveLightOverflowStampBackgrounds()
            applyLegacyTheme(amoled == true)
            writeSplashThemes()

            restoreApi31Base(
                snapshot = originalApi31Base,
            )
            writeMaterialYouOverlay(night = false)
            writeMaterialYouOverlay(night = false, whiteBackground = true)
            writeMaterialYouOverlay(night = true)
            writeAmoledOverlay(originalApi31Base)
            writeAmoledMaterialYouOverlay()
            writeSeedOverlays()

            enableSettings("theme")
            installComposePrismBlackRuntime(legacyAmoled = amoled == true)
            installSystemDefaultUiModeHook()
            installThemeLifecycleHooks()
            installNativeThemeModeSync()
        }
    }
