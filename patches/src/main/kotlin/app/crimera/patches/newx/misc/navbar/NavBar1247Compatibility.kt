package app.crimera.patches.newx.misc.navbar

import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.misc.drawer.DrawerItemBranch
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal fun navBarRendererParameterLayouts(tabDataType: String): List<List<String>> = listOf(
    listOf(ICONS_DESCRIPTOR_PREFIX, STRING_DESCRIPTOR, tabDataType, COMPOSER_DESCRIPTOR, "I"),
    listOf(ICONS_DESCRIPTOR_PREFIX, STRING_DESCRIPTOR, tabDataType, "J", COMPOSER_DESCRIPTOR, "I"),
)

internal fun resolveBookmarksDrawerBranch(
    branches: List<DrawerItemBranch>,
    bookmarksTitle: Int,
    historyTitle: Int,
    isBookmarksType: (String) -> Boolean,
): DrawerItemBranch {
    val direct = branches.filter { bookmarksTitle in it.titleResourceIds }
    if (direct.isNotEmpty()) return requireExactlyOne("NewX Bookmarks drawer item", direct)
    // 12.47 labels the native Bookmarks singleton with the History resource. Preserve both
    // existing editor IDs only when the actual dispatched item's identity proves that alias.
    return requireExactlyOne("NewX History-labelled Bookmarks item", branches.filter {
        historyTitle in it.titleResourceIds && isBookmarksType(it.itemType)
    })
}

internal fun isNativeBookmarksItem(method: Method): Boolean {
    if (method.name != "toString" || method.parameterTypes.isNotEmpty() || method.returnType != STRING_DESCRIPTOR) return false
    val code = method.implementation?.instructions?.toList() ?: return false
    if (code.size != 2 || code[0].opcode !in setOf(Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO) ||
        code[1].opcode != Opcode.RETURN_OBJECT || code[0].getReference<StringReference>()?.string != "Bookmarks"
    ) return false
    return (code[0] as OneRegisterInstruction).registerA == (code[1] as OneRegisterInstruction).registerA
}
