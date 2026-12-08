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
    private val repoClass = "Lcom/x/featureswitches/FeatureSwitchesRepositoryImpl;"
    private val booleanAccessor = FeatureSwitchAccessor(
        typeName = "Boolean",
        parameterTypes = listOf("Ljava/lang/String;", "Z"),
        returnType = "Z",
        extensionMethod = "resolveBoolean",
    )

    @Test
    fun `resolves both server-backed and local peek accessors`() {
        val lookup = privateLookupFixture()
        val getBoolean = booleanAccessorFixture("getBoolean", mode = 1)
        val peekBoolean = booleanAccessorFixture("peekBoolean", mode = 0)

        val resolved = resolveAccessorMethods(
            methods = listOf(lookup, getBoolean, peekBoolean),
            accessor = booleanAccessor,
            lookupMethod = lookup,
        )

        assertEquals(listOf("getBoolean", "peekBoolean"), resolved.map { it.name })
    }

    @Test
    fun `still succeeds when no local peek accessor is present`() {
        val lookup = privateLookupFixture()
        val getBoolean = booleanAccessorFixture("getBoolean", mode = 1)

        val resolved = resolveAccessorMethods(
            methods = listOf(lookup, getBoolean),
            accessor = booleanAccessor,
            lookupMethod = lookup,
        )

        assertEquals(listOf("getBoolean"), resolved.map { it.name })
    }

    @Test
    fun `fails when multiple local peek accessors match`() {
        val lookup = privateLookupFixture()
        val getBoolean = booleanAccessorFixture("getBoolean", mode = 1)
        val peekA = booleanAccessorFixture("peekBooleanA", mode = 0)
        val peekB = booleanAccessorFixture("peekBooleanB", mode = 0)

        assertFailsWith<PatchException> {
            resolveAccessorMethods(
                methods = listOf(lookup, getBoolean, peekA, peekB),
                accessor = booleanAccessor,
                lookupMethod = lookup,
            )
        }
    }

    private fun privateLookupFixture(): MutableMethod {
        val impl = MethodImplementationBuilder(4)
        impl.addInstruction("const/4 v0, 0x0".toInstruction())
        impl.addInstruction("return-object v0".toInstruction())
        return MutableMethod(
            ImmutableMethod(
                repoClass,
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

    private fun booleanAccessorFixture(name: String, mode: Int): MutableMethod {
        val impl = MethodImplementationBuilder(5)
        impl.addInstruction("const/4 v0, 0x$mode".toInstruction())
        impl.addInstruction(
            "invoke-direct {v2, v3, v0}, $repoClass->getFeatureSwitchValue(Ljava/lang/String;Z)Ljava/lang/Object;"
                .toInstruction(),
        )
        impl.addInstruction("move-result-object v0".toInstruction())
        impl.addInstruction("return v4".toInstruction())
        return MutableMethod(
            ImmutableMethod(
                repoClass,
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
