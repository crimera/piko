package app.crimera.patches.newx.misc.profiletabs

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.toInstruction
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.MethodImplementationBuilder
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class ProfileTabPageBuilderTest {
    private val currentGates = listOf(
        "x_lite_profile_combined_posts_highlights_enabled",
        "x_lite_profile_reposts_tab_enabled",
        "x_lite_profile_all_posts_tab_enabled",
    )
    private val retiredGate = "x_lite_profile_photos_videos_tabs_enabled"

    @Test
    fun `1247 beta and 1248 prod resolve after the photos videos rollout is removed`() {
        // Exact three surviving literals in n.emit (beta) and o.emit (production), not class names.
        for (owner in listOf("Lfixture/MergedBeta;", "Lfixture/MergedProduction;")) {
            val builder = fixture(owner, currentGates)
            val partial = fixture("Lfixture/Decoy;", currentGates.take(2))
            assertSame(builder, resolveProfileTabPageBuilder(listOf(partial, builder)))
        }
    }

    @Test
    fun `1246 builder remains supported with both old media rollout flags`() {
        val builder = fixture("Lfixture/Legacy;", currentGates + listOf(
            "x_lite_profile_combined_photos_videos_enabled", retiredGate,
        ))
        assertSame(builder, resolveProfileTabPageBuilder(listOf(builder)))
    }

    @Test
    fun `every surviving semantic gate is required even when the retired gate remains`() {
        currentGates.forEach { missing ->
            val partial = fixture("Lfixture/Partial;", currentGates - missing + retiredGate)
            assertFailsWith<PatchException>(missing) { resolveProfileTabPageBuilder(listOf(partial)) }
        }
    }

    @Test
    fun `strings split across methods do not identify a page builder`() {
        assertFailsWith<PatchException> {
            resolveProfileTabPageBuilder(listOf(
                fixture("Lfixture/Split;", currentGates.take(2), "first"),
                fixture("Lfixture/Split;", currentGates.drop(2), "second"),
            ))
        }
    }

    @Test
    fun `duplicate builders remain ambiguous regardless of candidate order`() {
        val builders = listOf(fixture("Lfixture/One;", currentGates), fixture("Lfixture/Two;", currentGates))
        for (candidates in listOf(builders, builders.reversed())) {
            assertFailsWith<PatchException> { resolveProfileTabPageBuilder(candidates) }
        }
    }

    @Test
    fun `bodyless methods and substring lookalikes are rejected`() {
        val bodyless = ImmutableMethod("Lfixture/Interface;", "emit", emptyList(), "Ljava/lang/Object;",
            AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, emptySet(), emptySet(), null)
        val lookalike = fixture("Lfixture/Lookalike;", currentGates.map { it + "_other" })
        assertFailsWith<PatchException> { resolveProfileTabPageBuilder(listOf(bodyless, lookalike)) }
    }

    private fun fixture(owner: String, gates: List<String>, name: String = "emit"): Method = ImmutableMethod(
        owner, name,
        listOf("Ljava/lang/Object;", "Lkotlin/coroutines/Continuation;")
            .map { ImmutableMethodParameter(it, emptySet(), null) },
        "Ljava/lang/Object;", AccessFlags.PUBLIC.value, emptySet(), emptySet(),
        MethodImplementationBuilder(29).apply {
            gates.forEach { addInstruction("const-string v11, \"$it\"".toInstruction()) }
            addInstruction("filled-new-array/range {v16 .. v25}, [Lfixture/ProfilePage;".toInstruction())
            addInstruction("move-result-object v1".toInstruction())
            addInstruction("invoke-static {v1}, Lkotlin/collections/CollectionsKt;->listOfNotNull([Ljava/lang/Object;)Ljava/util/List;".toInstruction())
            addInstruction("move-result-object v1".toInstruction())
            addInstruction("new-instance v3, Lfixture/Consumer;".toInstruction())
            addInstruction("const/4 v7, 0x2".toInstruction())
            addInstruction("invoke-direct {v3, v1, v7}, Lfixture/Consumer;-><init>(Ljava/util/List;B)V".toInstruction())
            addInstruction("return-object v1".toInstruction())
        }.methodImplementation,
    )
}
