/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.appIcon

import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.literal
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.returnEarly
import com.android.tools.smali.dexlib2.AccessFlags

/**
 * The MobileConfig check behind the feed config's `isCannesIconEnabled` flag.
 *
 * Instagram's teen ("Cannes") app icons are already in the APK: six
 * `cannes_*_icon` drawables and a picker sheet that pins a home-screen
 * shortcut with the chosen icon. Tapping the Instagram logo in the feed
 * header only opens that sheet when this flag is on, and the flag's
 * MobileConfig is only turned on for teen accounts. The picker itself
 * lists every icon unconditionally, so forcing this check on is enough.
 */
private object CannesIconEnabledFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf(USER_SESSION_CLASS),
    filters = listOf(
        // MobileConfig parameter for the Cannes icon flag.
        literal(0x810e3200004eedL),
    ),
)

@Suppress("unused")
val unlockTeenAppIconsPatch =
    patch(
        name = "Unlock teen app icons",
        description = "Unlocks the teen account app icons (flame, floral, kpop, metal, neon and slime). " +
            "Tap the Instagram logo at the top of the feed to pick one.",
        default = true,
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)

        execute {
            CannesIconEnabledFingerprint.method.returnEarly(true)
        }
    }
