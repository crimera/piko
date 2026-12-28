/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.featureflags

import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.utils.setNewXFeatureFlag
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.returnEarly

/**
 * Shared by the external link and push notification routes: `true` opens the post itself, `false`
 * opens the home timeline with the post injected into it.
 */
private object PostInjectionOptOutFingerprint : Fingerprint(
    definingClass = "Lcom/x/postdetail/deeplink/",
    returnType = "Z",
    parameters = emptyList(),
    filters = listOf(string("android_home_timeline_status_injections_opt_out_setting_enabled")),
)

@Suppress("unused")
val newXQualityOfLifeFeatureFlagsPatch =
    patch(
        name = "NewX: Enable quality-of-life feature flags",
        description = "Enables profile Photos and Videos tabs and sharing post screenshots, and opens post links and " +
            "notifications in the post instead of the home timeline.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(featureFlagPatch)

        execute {
            setNewXFeatureFlag("x_lite_profile_photos_videos_tabs_enabled", enabled = true)
            setNewXFeatureFlag("x_lite_share_post_screenshot_enabled", enabled = true)
            setNewXFeatureFlag("grok_android_analyze_timelines_enabled", enabled = true)
            setNewXFeatureFlag("android_x_lite_persistent_bottom_nav_enabled", enabled = false)

            requireExactlyOne(
                "NewX post injection opt-out",
                PostInjectionOptOutFingerprint.scopedMatchAllOrNull().orEmpty(),
            ) { "${it.originalClassDef.type}->${it.originalMethod.name}" }.method.returnEarly(true)
        }
    }
