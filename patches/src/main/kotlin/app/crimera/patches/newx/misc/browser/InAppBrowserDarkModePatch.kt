/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.browser

import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.IN_APP_BROWSER_DARK_MODE_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val IN_APP_BROWSER_SCOPE = "Lcom/x/linkpostdetail/"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
private const val CONTEXT_DESCRIPTOR = "Landroid/content/Context;"
private const val WEB_VIEW_DESCRIPTOR = "Landroid/webkit/WebView;"

private const val ON_WEB_VIEW_ACQUIRED_DESCRIPTOR =
    "$IN_APP_BROWSER_DARK_MODE_DESCRIPTOR->onWebViewAcquired($WEB_VIEW_DESCRIPTOR)V"
private const val ON_WEB_VIEW_RELEASED_DESCRIPTOR =
    "$IN_APP_BROWSER_DARK_MODE_DESCRIPTOR->onWebViewReleased($WEB_VIEW_DESCRIPTOR)V"

/** The in-app browser, which X calls the link post detail, takes its web view from X's pool. */
private object AcquireWebViewFingerprint : Fingerprint(
    definingClass = IN_APP_BROWSER_SCOPE,
    filters =
        listOf(
            methodCall(
                parameters = listOf(CONTEXT_DESCRIPTOR, STRING_DESCRIPTOR),
                returnType = WEB_VIEW_DESCRIPTOR,
                opcodes = listOf(Opcode.INVOKE_INTERFACE),
            ),
        ),
)

/** The browser returns its web view to the pool when it closes. */
private object ReleaseWebViewFingerprint : Fingerprint(
    definingClass = IN_APP_BROWSER_SCOPE,
    filters =
        listOf(
            methodCall(
                parameters = listOf(WEB_VIEW_DESCRIPTOR, STRING_DESCRIPTOR),
                returnType = "Z",
                opcodes = listOf(Opcode.INVOKE_INTERFACE),
            ),
        ),
)

@Suppress("unused")
val inAppBrowserDarkModePatch =
    patch(
        name = "NewX: In-app browser dark mode",
        description =
            "Shows pages in the NewX in-app browser in dark colors. " +
                "Adds a switch to the browser menu and the settings.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(inAppBrowserMenuPatch)

        newXSettings {
            category(Categories.LINKS) {
                toggle(
                    id = "newx.links.browser_dark_mode",
                    strings =
                        settingStrings(
                            "piko_newx_browser_dark_mode_title",
                            summary = "piko_newx_browser_dark_mode_summary",
                        ),
                    order = 540,
                    defaultValue = true,
                )
            }
        }

        execute {
            hookWebViewAcquisition()
            hookWebViewRelease()
            registerInAppBrowserMenuRow(
                InAppBrowserMenuRow(
                    label = "dark mode",
                    iconResourceName = "ic_vector_moon",
                    titleDescriptor = "$IN_APP_BROWSER_DARK_MODE_DESCRIPTOR->getMenuTitle()$STRING_DESCRIPTOR",
                    clickHandlerDescriptor =
                        "$IN_APP_BROWSER_DARK_MODE_DESCRIPTOR->" +
                            "getMenuClickHandler($FUNCTION0_DESCRIPTOR)$FUNCTION0_DESCRIPTOR",
                    order = 200,
                ),
            )
        }
    }

private fun hookWebViewAcquisition() {
    val match =
        requireExactlyOne("NewX in-app browser web view acquisition", AcquireWebViewFingerprint.scopedMatchAll())
    val method = match.method
    val resultIndex = match.instructionMatches.single().index + 1
    val result = method.instructions[resultIndex]
    if (result.opcode != Opcode.MOVE_RESULT_OBJECT) {
        throw PatchException("NewX in-app browser does not use the web view it takes from the pool")
    }

    method.insertHook(index = resultIndex + 1) {
        invokeStatic(
            methodReference(ON_WEB_VIEW_ACQUIRED_DESCRIPTOR),
            (result as OneRegisterInstruction).registerA,
        )
    }
}

private fun hookWebViewRelease() {
    val match =
        requireExactlyOne("NewX in-app browser web view release", ReleaseWebViewFingerprint.scopedMatchAll())
    val method = match.method
    val callIndex = match.instructionMatches.single().index
    val call =
        method.instructions[callIndex] as? FiveRegisterInstruction
            ?: throw PatchException("NewX in-app browser releases its web view with an unsupported call")

    method.insertHook(index = callIndex) {
        invokeStatic(methodReference(ON_WEB_VIEW_RELEASED_DESCRIPTOR), call.registerD)
    }
}
