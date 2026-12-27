/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.browser

import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.ApkScoped
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.settings.resolveNewXIconField
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.literal
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
private const val ICON_SCOPE = "Lcom/x/icons/"
private const val MENU_ROW_SCOPE = "Lcom/x/ui/common/ports/menu/"

/** The row that opens the page in an external browser. Every menu of the in-app browser has it. */
private const val ANCHOR_ROW_LABEL = "link_post_detail_open_in_browser"

/** The label is loaded, the click handler remembered and the row drawn within one straight run. */
private const val MENU_ROW_WINDOW = 48

/** One row that a patch adds to the menu of X's in-app browser. */
internal data class InAppBrowserMenuRow(
    val label: String,
    val iconResourceName: String,
    /** A static method without parameters that returns the title. */
    val titleDescriptor: String,
    /** A static method that takes the click handler of the row above and returns the row's own. */
    val clickHandlerDescriptor: String,
    val order: Int,
)

private val menuRows = ApkScoped { mutableListOf<InAppBrowserMenuRow>() }

/** Call from the execute block of a patch that depends on [inAppBrowserMenuPatch]. */
internal fun registerInAppBrowserMenuRow(row: InAppBrowserMenuRow) {
    menuRows.get() += row
}

private object InAppBrowserMenuFingerprint : Fingerprint(
    filters = listOf(literal({ resourceId(ResourceType.STRING, ANCHOR_ROW_LABEL) })),
)

/** Adds the rows of all patches at once, because each row reuses the arguments of the one above. */
internal val inAppBrowserMenuPatch =
    patch(default = false) {
        execute { menuRows.get().clear() }

        finalize {
            val rows = menuRows.get().sortedBy(InAppBrowserMenuRow::order)
            if (rows.isEmpty()) return@finalize

            InAppBrowserMenuFingerprint
                .scopedMatchAll()
                .distinctBy { match -> match.originalMethod.toString() }
                .forEach { match -> match.method.addMenuRows(rows) }
        }
    }

/** Adds [rows] after each "open in browser" row of this menu. */
private fun MutableMethod.addMenuRows(rows: List<InAppBrowserMenuRow>) {
    val labelId = resourceId(ResourceType.STRING, ANCHOR_ROW_LABEL).toInt()
    val labelIndices =
        instructions.withIndex().filter { (_, instruction) ->
            (instruction as? NarrowLiteralInstruction)?.narrowLiteral == labelId
        }.map { it.index }

    // Last first, so that the earlier indices stay valid.
    labelIndices.asReversed().forEach { index -> addMenuRowsAfter(index, rows) }
}

private fun MutableMethod.addMenuRowsAfter(labelIndex: Int, rows: List<InAppBrowserMenuRow>) {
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

    // The new rows reuse the arguments of the row above them, so nothing after may still read them.
    val registerCount = implementation!!.registerCount
    listOf(title, click, icon).forEach { register ->
        runCatching { findFreeRegister(insertIndex, (0 until registerCount) - register) }.getOrElse {
            throw PatchException("NewX in-app browser menu still uses v$register after its row in $this")
        }
    }

    val iconFields =
        rows.map { added -> resolveNewXIconField(types[iconParameter], added.iconResourceName, added.label) }
    // A path that skips the row above, if there is one, must skip these rows as well.
    insertHook(index = insertIndex, relocateBranchTargets = false) {
        rows.zip(iconFields).forEach { (added, iconField) ->
            invokeStatic(methodReference(added.clickHandlerDescriptor), click)
            moveResult(click, FUNCTION0_DESCRIPTOR)
            invokeStatic(methodReference(added.titleDescriptor))
            moveResult(title, STRING_DESCRIPTOR)
            sget(icon, iconField)
            invokeStatic(row, *IntArray(call.registerCount) { call.startRegister + it })
        }
    }
}
