package app.crimera.patches.newx.misc.adblock

import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.browser.InAppBrowserMenuRow
import app.crimera.patches.newx.misc.browser.inAppBrowserMenuPatch
import app.crimera.patches.newx.misc.browser.registerInAppBrowserMenuRow
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.ADBLOCK_FRAGMENT_DESCRIPTOR
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.IN_APP_BROWSER_ADBLOCK_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.customScreen
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.util.inputStreamFromBundledResource
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction

private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
private const val WEB_VIEW_DESCRIPTOR = "Landroid/webkit/WebView;"
private const val WEB_VIEW_CLIENT_DESCRIPTOR = "Landroid/webkit/WebViewClient;"

private const val SET_WEB_VIEW_CLIENT_DESCRIPTOR =
    "$IN_APP_BROWSER_ADBLOCK_DESCRIPTOR->" +
        "setWebViewClient($WEB_VIEW_DESCRIPTOR$WEB_VIEW_CLIENT_DESCRIPTOR)V"
private const val GET_MENU_TITLE_DESCRIPTOR =
    "$IN_APP_BROWSER_ADBLOCK_DESCRIPTOR->getMenuTitle()$STRING_DESCRIPTOR"
private const val GET_MENU_CLICK_HANDLER_DESCRIPTOR =
    "$IN_APP_BROWSER_ADBLOCK_DESCRIPTOR->" +
        "getMenuClickHandler($FUNCTION0_DESCRIPTOR)$FUNCTION0_DESCRIPTOR"

/** The in-app browser, which X calls the link post detail, owns the only client set in its package. */
private object InAppBrowserWebViewClientFingerprint : Fingerprint(
    definingClass = "Lcom/x/linkpostdetail/",
    filters =
        listOf(
            methodCall(
                definingClass = WEB_VIEW_DESCRIPTOR,
                name = "setWebViewClient",
                parameters = listOf(WEB_VIEW_CLIENT_DESCRIPTOR),
                returnType = "V",
            ),
        ),
)

@Suppress("unused")
val inAppBrowserAdblockPatch =
    patch(
        name = "NewX: In-app browser ad blocker",
        description =
            "Blocks ads and trackers in the NewX in-app browser with uBlock Origin's filter lists. " +
                "Adds a switch to the browser menu and settings for filter lists and custom lists.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(inAppBrowserMenuPatch)

        newXSettings {
            category(Categories.LINKS) {
                customScreen(
                    id = "newx.links.adblock",
                    strings = settingStrings("piko_newx_adblock_title", summary = "piko_newx_adblock_summary"),
                    order = 530,
                    fragmentClassDescriptor = ADBLOCK_FRAGMENT_DESCRIPTOR,
                    iconResourceName = "ic_vector_shield_check",
                )
            }
        }

        execute {
            copyAdblockResources()
            wrapWebViewClient()
            registerInAppBrowserMenuRow(
                InAppBrowserMenuRow(
                    label = "ad blocker",
                    iconResourceName = "ic_vector_shield_check",
                    titleDescriptor = GET_MENU_TITLE_DESCRIPTOR,
                    clickHandlerDescriptor = GET_MENU_CLICK_HANDLER_DESCRIPTOR,
                    order = 100,
                ),
            )
        }
    }

/** The extension reads uBlock Origin's scriptlets and stand-in files from this asset. */
private fun copyAdblockResources() {
    val resources =
        inputStreamFromBundledResource("newx/adblock", "resources.json")
            ?: throw PatchException("Missing resources of the NewX in-app browser ad blocker")
    resources.use { input ->
        val asset = resourceFile("assets/piko/adblock_resources.json", copy = false)
        asset.parentFile.mkdirs()
        asset.outputStream().use { input.copyTo(it) }
    }
}

private fun wrapWebViewClient() {
    val match =
        requireExactlyOne(
            label = "NewX in-app browser WebViewClient",
            candidates = InAppBrowserWebViewClientFingerprint.scopedMatchAll(),
        )
    val method = match.method
    val callIndex = match.instructionMatches.single().index
    val call =
        method.instructions[callIndex] as? FiveRegisterInstruction
            ?: throw PatchException("NewX in-app browser sets its WebViewClient with an unsupported call")

    method.replaceInstruction(
        callIndex,
        "invoke-static { v${call.registerC}, v${call.registerD} }, $SET_WEB_VIEW_CLIENT_DESCRIPTOR",
    )
}
