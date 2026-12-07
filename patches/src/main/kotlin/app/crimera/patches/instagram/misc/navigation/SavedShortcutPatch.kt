/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.navigation

import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.FRAGMENT_ACTIVITY
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

private const val SAVED_EXTENSION = "$PATCHES_DESCRIPTOR/navigation/SavedShortcut;"
private const val VIEW_GROUP = "Landroid/view/ViewGroup;"

private object CreateTabButtonsFingerprint : Fingerprint(
    strings = listOf("InstagramMainActivity.createTabButtons"),
    filters = listOf(
        // Lays out the bar after the tab buttons are added; also called after the bar is rebuilt.
        methodCall(
            definingClass = "this",
            parameters = listOf(VIEW_GROUP),
            returnType = "V",
            opcode = Opcode.INVOKE_VIRTUAL,
        ),
    ),
)

private object SavedOpenerFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/urlhandlers/settings/SettingsUrlHandlerActivity;",
    strings = listOf("settings_saved"),
    filters = listOf(
        string("settings_saved"),
        // The opener the settings menu uses for Saved.
        methodCall(
            parameters = listOf(FRAGMENT_ACTIVITY, USER_SESSION_CLASS, "Z"),
            returnType = "V",
            opcode = Opcode.INVOKE_VIRTUAL,
            location = MatchAfterWithin(16),
        ),
    ),
)

private fun requirePublic(member: String, accessFlags: Int) {
    if (!AccessFlags.PUBLIC.isSet(accessFlags)) throw PatchException("$member is not public")
}

/** Replaces the extension stub [name] with [smali], run with [registers] registers (locals, then parameters). */
private fun replaceBridge(name: String, registers: Int, smali: String) {
    val stub = Fingerprint(definingClass = SAVED_EXTENSION, name = name).method
    val bridge = MutableMethod(
        ImmutableMethod(
            stub.definingClass, stub.name, stub.parameters, stub.returnType,
            stub.accessFlags, stub.annotations, stub.hiddenApiRestrictions,
            ImmutableMethodImplementation(registers, emptyList(), emptyList(), emptyList()),
        ),
    ).apply { addInstructions(0, smali) }
    mutableClassDefBy(SAVED_EXTENSION).methods.apply {
        remove(stub)
        add(bridge)
    }
}

// Its own patch, so an Instagram update that breaks a Saved anchor does not take down "Customize navigation bar".
@Suppress("unused")
val savedShortcutPatch =
    patch(
        name = "Saved shortcut in navigation bar",
        description = "Adds an option to show a button at the end of the bottom navigation bar that opens Saved",
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        dependsOn(settingsPatch)

        execute {
            val layoutCall = CreateTabButtonsFingerprint.match().instructionMatches.single().methodReference
            val layoutTabBar = Fingerprint(
                definingClass = layoutCall.definingClass,
                name = layoutCall.name,
                parameters = listOf(VIEW_GROUP),
                returnType = "V",
            ).method
            if (AccessFlags.STATIC.isSet(layoutTabBar.accessFlags)) {
                throw PatchException("Tab bar layout method is static")
            }

            // Main activity: the class that lays out the bar.
            val mainActivity = classDefBy(layoutCall.definingClass)
            requirePublic(mainActivity.type, mainActivity.accessFlags)
            val sessionField = mainActivity.fields.singleOrNull {
                it.type == USER_SESSION_CLASS && !AccessFlags.STATIC.isSet(it.accessFlags)
            } ?: throw PatchException("Expected one user session field in ${mainActivity.type}")
            requirePublic("User session field", sessionField.accessFlags)

            val openSaved = SavedOpenerFingerprint.match().instructionMatches.last().methodReference
            requirePublic(openSaved.definingClass, classDefBy(openSaved.definingClass).accessFlags)
            val openerMethod = Fingerprint(
                definingClass = openSaved.definingClass,
                name = openSaved.name,
                parameters = listOf(FRAGMENT_ACTIVITY, USER_SESSION_CLASS, "Z"),
                returnType = "V",
            ).originalMethod
            if (AccessFlags.STATIC.isSet(openerMethod.accessFlags)) throw PatchException("Saved opener is static")
            requirePublic("Saved opener", openerMethod.accessFlags)
            val openerConstructor = Fingerprint(
                definingClass = openSaved.definingClass,
                name = "<init>",
                parameters = emptyList(),
                returnType = "V",
            ).originalMethod
            requirePublic("Saved opener constructor", openerConstructor.accessFlags)

            // p0 = activity.
            replaceBridge(
                "activitySession",
                registers = 1,
                """
                    check-cast p0, ${mainActivity.type}
                    iget-object p0, p0, ${sessionField.definingClass}->${sessionField.name}:${sessionField.type}
                    return-object p0
                """,
            )
            // v0 = opener, v1 = false, p0 = activity, p1 = session.
            replaceBridge(
                "openSavedBridge",
                registers = 4,
                """
                    new-instance v0, ${openSaved.definingClass}
                    invoke-direct {v0}, ${openSaved.definingClass}-><init>()V
                    check-cast p0, $FRAGMENT_ACTIVITY
                    check-cast p1, $USER_SESSION_CLASS
                    const/4 v1, 0x0
                    invoke-virtual {v0, p0, p1, v1}, $openSaved
                    return-void
                """,
            )

            layoutTabBar.addInstructions(
                0,
                "invoke-static {p0, p1}, $SAVED_EXTENSION->onTabBarLaidOut(Landroid/app/Activity;$VIEW_GROUP)V",
            )
            enableSettings("navigationSavedShortcut")
        }
    }
