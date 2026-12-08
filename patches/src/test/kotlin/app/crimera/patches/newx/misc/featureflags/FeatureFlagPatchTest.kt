package app.crimera.patches.newx.misc.featureflags

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.toInstruction
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.HiddenApiRestriction
import com.android.tools.smali.dexlib2.builder.MethodImplementationBuilder
import com.android.tools.smali.dexlib2.immutable.ImmutableAnnotation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FeatureFlagPatchTest {
    private companion object {
        const val REPO_CLASS = "Lcom/x/featureswitches/FeatureSwitchesRepositoryImpl;"
        const val LOOKUP_REFERENCE = "$REPO_CLASS->getFeatureSwitchValue(Ljava/lang/String;Z)Ljava/lang/Object;"
    }

    private val booleanAccessor = FeatureSwitchAccessor(
        typeName = "Boolean",
        parameterTypes = listOf("Ljava/lang/String;", "Z"),
        returnType = "Z",
        extensionMethod = "resolveBoolean",
    )

    @Test
    fun `requires one server-backed accessor and at most one local peek accessor`() {
        val lookup = privateLookupFixture()
        val getBoolean = booleanAccessorFixture("getBoolean", mode = 1)
        val peekBoolean = booleanAccessorFixture("peekBoolean", mode = 0)

        fun resolve(vararg methods: MutableMethod) =
            resolveAccessorMethods(listOf(lookup, *methods), booleanAccessor, lookup).map { it.name }

        assertEquals(listOf("getBoolean", "peekBoolean"), resolve(getBoolean, peekBoolean))
        assertEquals(listOf("getBoolean"), resolve(getBoolean))
        assertFailsWith<PatchException> {
            resolve(getBoolean, peekBoolean, booleanAccessorFixture("peekBooleanB", mode = 0))
        }
    }

    @Test
    fun `proves the mode literal and receiver arguments by provenance, not adjacency`() {
        val lookup = privateLookupFixture()
        val getBoolean = booleanAccessorFixture("getBoolean", mode = 1)
        // R8 may schedule an unrelated instruction or a hoisted parameter copy between the literal and the call.
        val nonAdjacentPeek = booleanAccessorFixture(
            "peekBoolean",
            "const/4 v0, 0x0",
            "move-object v1, v3",
            "invoke-direct {v2, v1, v0}, $LOOKUP_REFERENCE",
        )
        // The literal is overwritten by the caller's default before the call, so the mode is unproven.
        val clobberedPeek = booleanAccessorFixture(
            "peekBooleanClobbered",
            "const/4 v0, 0x0",
            "move v0, v4",
            "invoke-direct {v2, v3, v0}, $LOOKUP_REFERENCE",
        )

        val resolved = resolveAccessorMethods(
            methods = listOf(lookup, getBoolean, nonAdjacentPeek, clobberedPeek),
            accessor = booleanAccessor,
            lookupMethod = lookup,
        )

        assertEquals(listOf("getBoolean", "peekBoolean"), resolved.map { it.name })
    }

    private fun privateLookupFixture(): MutableMethod {
        val impl = MethodImplementationBuilder(4)
        impl.addInstruction("const/4 v0, 0x0".toInstruction())
        impl.addInstruction("return-object v0".toInstruction())
        return MutableMethod(
            ImmutableMethod(
                REPO_CLASS,
                "getFeatureSwitchValue",
                listOf(ImmutableMethodParameter("Ljava/lang/String;", emptySet(), null), ImmutableMethodParameter("Z", emptySet(), null)),
                "Ljava/lang/Object;",
                AccessFlags.PRIVATE.value,
                emptySet<ImmutableAnnotation>(),
                emptySet<HiddenApiRestriction>(),
                impl.methodImplementation,
            ),
        )
    }

    private fun booleanAccessorFixture(name: String, mode: Int): MutableMethod =
        booleanAccessorFixture(name, "const/4 v0, 0x$mode", "invoke-direct {v2, v3, v0}, $LOOKUP_REFERENCE")

    private fun booleanAccessorFixture(name: String, vararg body: String): MutableMethod {
        val impl = MethodImplementationBuilder(5)
        body.forEach { impl.addInstruction(it.toInstruction()) }
        impl.addInstruction("move-result-object v0".toInstruction())
        impl.addInstruction("return v4".toInstruction())
        return MutableMethod(
            ImmutableMethod(
                REPO_CLASS,
                name,
                listOf(ImmutableMethodParameter("Ljava/lang/String;", emptySet(), null), ImmutableMethodParameter("Z", emptySet(), null)),
                "Z",
                AccessFlags.PUBLIC.value,
                emptySet<ImmutableAnnotation>(),
                emptySet<HiddenApiRestriction>(),
                impl.methodImplementation,
            ),
        )
    }
}
