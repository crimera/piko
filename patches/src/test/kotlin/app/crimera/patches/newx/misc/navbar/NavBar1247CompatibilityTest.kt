package app.crimera.patches.newx.misc.navbar

import app.crimera.patches.newx.misc.drawer.DrawerItemBranch
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.toInstruction
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.MethodImplementationBuilder
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NavBar1247CompatibilityTest {
    @Test fun preservesLegacyAndAddsExactlyTheWideColorRenderer() {
        val base = listOf(ICONS_DESCRIPTOR_PREFIX, STRING_DESCRIPTOR, "Lfixture/TabData;", COMPOSER_DESCRIPTOR, "I")
        val colored = base.take(3) + "J" + base.drop(3)
        assertTrue(base in navBarRendererParameterLayouts("Lfixture/TabData;"))
        assertTrue(colored in navBarRendererParameterLayouts("Lfixture/TabData;"))
        assertEquals(2, navBarRendererParameterLayouts("Lfixture/TabData;").size)
    }

    @Test fun directBookmarksTitleStillWinsOverHistoryAlias() {
        val direct = branch("Lfixture/Direct;", 10)
        assertEquals(direct, resolveBookmarksDrawerBranch(listOf(direct, branch("Lfixture/Bookmarks;", 20)), 10, 20) { true })
    }

    @Test fun historyLabelAliasesOnlyProvenNativeBookmarksIdentity() {
        val bookmark = branch("Lfixture/Bookmarks;", 20)
        assertEquals(bookmark, resolveBookmarksDrawerBranch(listOf(bookmark), 10, 20) { it == bookmark.itemType })
        assertFailsWith<PatchException> { resolveBookmarksDrawerBranch(listOf(bookmark), 10, 20) { false } }
        assertFailsWith<PatchException> {
            resolveBookmarksDrawerBranch(listOf(bookmark, branch("Lfixture/Other;", 20)), 10, 20) { true }
        }
    }

    @Test fun identityRequiresExactReturnedBookmarksLiteral() {
        fun marker(text: String, returned: Int) = ImmutableMethod("Lfixture/Renamed;", "toString", emptyList(),
            STRING_DESCRIPTOR, AccessFlags.PUBLIC.value, emptySet(), emptySet(),
            MethodImplementationBuilder(2).apply {
                addInstruction("const-string v0, \"$text\"".toInstruction())
                addInstruction("return-object v$returned".toInstruction())
            }.methodImplementation)
        assertTrue(isNativeBookmarksItem(marker("Bookmarks", 0)))
        assertEquals(false, isNativeBookmarksItem(marker("History", 0)))
        assertEquals(false, isNativeBookmarksItem(marker("Bookmarks", 1)))
    }

    private fun branch(type: String, title: Int) = DrawerItemBranch(type, listOf(title), emptyList(), null)
}
