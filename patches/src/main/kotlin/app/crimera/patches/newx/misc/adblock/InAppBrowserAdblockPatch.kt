package app.crimera.patches.newx.misc.adblock

import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.settings.resolveNewXIconField
import app.crimera.patches.newx.utils.Constants.ADBLOCK_FRAGMENT_DESCRIPTOR
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.IN_APP_BROWSER_ADBLOCK_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.customScreen
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
private const val WEB_VIEW_DESCRIPTOR = "Landroid/webkit/WebView;"
private const val WEB_VIEW_CLIENT_DESCRIPTOR = "Landroid/webkit/WebViewClient;"
private const val ICON_SCOPE = "Lcom/x/icons/"
private const val MENU_ROW_SCOPE = "Lcom/x/ui/common/ports/menu/"

private const val SET_WEB_VIEW_CLIENT_DESCRIPTOR =
    "$IN_APP_BROWSER_ADBLOCK_DESCRIPTOR->" +
        "setWebViewClient($WEB_VIEW_DESCRIPTOR$WEB_VIEW_CLIENT_DESCRIPTOR)V"
private const val GET_MENU_TITLE_DESCRIPTOR =
    "$IN_APP_BROWSER_ADBLOCK_DESCRIPTOR->getMenuTitle()$STRING_DESCRIPTOR"
private const val GET_MENU_CLICK_HANDLER_DESCRIPTOR =
    "$IN_APP_BROWSER_ADBLOCK_DESCRIPTOR->" +
        "getMenuClickHandler($FUNCTION0_DESCRIPTOR)$FUNCTION0_DESCRIPTOR"

/** The row that opens the page in an external browser. Every menu of the in-app browser has it. */
private const val ANCHOR_ROW_LABEL = "link_post_detail_open_in_browser"

/** The label is loaded, the click handler remembered and the row drawn within one straight run. */
private const val MENU_ROW_WINDOW = 48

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

private object InAppBrowserMenuFingerprint : Fingerprint(
    filters = listOf(literal({ resourceId(ResourceType.STRING, ANCHOR_ROW_LABEL) })),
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
            wrapWebViewClient()

            val menuMatches =
                InAppBrowserMenuFingerprint
                    .scopedMatchAll()
                    .distinctBy { match -> match.originalMethod.toString() }
            menuMatches.forEach { match -> match.method.addMenuRows() }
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

/** Adds the ad blocker row after each "open in browser" row of this menu. */
private fun MutableMethod.addMenuRows() {
    val labelId = resourceId(ResourceType.STRING, ANCHOR_ROW_LABEL).toInt()
    val labelIndices =
        instructions.withIndex().filter { (_, instruction) ->
            (instruction as? NarrowLiteralInstruction)?.narrowLiteral == labelId
        }.map { it.index }

    // Last first, so that the earlier indices stay valid.
    labelIndices.asReversed().forEach(::addMenuRow)
}

private fun MutableMethod.addMenuRow(labelIndex: Int) {
    val rowIndex =
        (labelIndex + 1..minOf(labelIndex + MENU_ROW_WINDOW, instructions.lastIndex)).firstOrNull { index ->
            instructions[index].opcode == Opcode.INVOKE_STATIC_RANGE &&
                instructions[index].getReference<MethodReference>()?.definingClass?.startsWith(MENU_ROW_SCOPE) == true
        } ?: throw PatchException("NewX in-app browser menu row was not found after its label in $this")
    val row = instructions[rowIndex].getReference<MethodReference>()!!
    val call = instructions[rowIndex] as RegisterRangeInstruction
    val types = row.parameterTypes.map(CharSequence::toString)
    val insertIndex = rowIndex + 1

    fun registerOf(parameter: Int) =
        call.startRegister + types.take(parameter).sumOf { type -> if (type == "J" || type == "D") 2L else 1L }.toInt()

    // The title is the first string; a later one is an optional badge.
    val titleParameter = types.indexOf(STRING_DESCRIPTOR)
    val clickParameter = types.indexOf(FUNCTION0_DESCRIPTOR)
    val iconParameter = types.indexOfFirst { type -> type.startsWith(ICON_SCOPE) }
    if (titleParameter < 0 || clickParameter < 0 || iconParameter < 0 || row.returnType != "V") {
        throw PatchException("NewX in-app browser menu row has an unsupported parameter layout: $row")
    }
    val title = registerOf(titleParameter)
    val click = registerOf(clickParameter)
    val icon = registerOf(iconParameter)

    // The new row reuses the arguments of the row above it, so nothing after may still read them.
    val registerCount = implementation!!.registerCount
    listOf(title, click, icon).forEach { register ->
        runCatching { findFreeRegister(insertIndex, (0 until registerCount) - register) }.getOrElse {
            throw PatchException("NewX in-app browser menu still uses v$register after its row in $this")
        }
    }

    val iconField = resolveNewXIconField(types[iconParameter], "ic_vector_shield_check", "ad blocker")
    // A path that skips the row above, if there is one, must skip this row as well.
    insertHook(index = insertIndex, relocateBranchTargets = false) {
        invokeStatic(methodReference(GET_MENU_CLICK_HANDLER_DESCRIPTOR), click)
        moveResult(click, FUNCTION0_DESCRIPTOR)
        invokeStatic(methodReference(GET_MENU_TITLE_DESCRIPTOR))
        moveResult(title, STRING_DESCRIPTOR)
        sget(icon, iconField)
        invokeStatic(row, *IntArray(call.registerCount) { call.startRegister + it })
    }
}
