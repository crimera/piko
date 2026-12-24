/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.reels

import app.crimera.patches.instagram.misc.hookFlags.hookFlagsPatch
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.patch.patch

@Suppress("unused")
val disableSpeedLockPatch = patch(
    name = "Disable 2x speed lock",
    description = "Adds an option to stop swiping while holding a video from keeping it at 2x speed. " +
        "Holding the video still plays it at 2x.",
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)
    dependsOn(settingsPatch, hookFlagsPatch)

    execute {
        // The extension turns off the lock flags in HookFlags.
        enableSettings("disableSpeedLock")
    }
}
