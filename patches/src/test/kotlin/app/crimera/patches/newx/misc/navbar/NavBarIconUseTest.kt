package app.crimera.patches.newx.misc.navbar

import app.morphe.patcher.patch.PatchException
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstructionOnSourcePaths
import app.morphe.patcher.util.smali.toInstruction
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderInstruction
import com.android.tools.smali.dexlib2.builder.MethodImplementationBuilder
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NavBarIconUseTest {
    private fun method(wrapped: Boolean, clobber: Boolean = false): Pair<ImmutableMethod, Int> {
        val lines = mutableListOf<String>()
        if (wrapped) lines += listOf(
            "invoke-static {v1, v2}, Lapp/morphe/extension/newx/misc/NavBarReplacement;->overrideIcon(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
            "move-result-object v0",
        )
        if (clobber) lines += "const/4 v0, 0x0"
        val use = lines.size
        lines += "invoke-static {v0}, Lfixture/Renderer;->render(Ljava/lang/Object;)V"
        lines += "return-void"
        val body = MethodImplementationBuilder(3).apply { lines.forEach { addInstruction(it.toInstruction()) } }
        return ImmutableMethod("Lfixture/Content;", "render", emptyList(), "V",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, emptySet(), emptySet(), body.methodImplementation) to use
    }

    @Test fun originalRendererUsesItsOwnIcon() {
        val (method, index) = method(false)
        assertEquals(index to 0, resolveNavBarIconUse(method, index, 0))
    }

    @Test fun alreadyPatchedRendererUsesTheProvenOriginalIconArgument() {
        val (method, index) = method(true)
        assertEquals(0 to 2, resolveNavBarIconUse(method, index, 0))
    }

    @Test fun clobberedWrapperResultFailsClosed() {
        val (method, index) = method(true, true)
        assertFailsWith<PatchException> { resolveNavBarIconUse(method, index, 0) }
    }

    @Test fun branchLocalClobberRejectsTheWrapperResultAtTheJoin() {
        val fixture = cfg("branchClobber")
        assertFailsWith<PatchException> { resolveNavBarIconUse(fixture.method, fixture.rendererIndex, 0) }
    }

    @Test fun bypassedOrUnreachableWrapperFailsClosed() {
        for (shape in listOf("bypass", "unreachable")) {
            val fixture = cfg(shape)
            assertFailsWith<PatchException>(shape) { resolveNavBarIconUse(fixture.method, fixture.rendererIndex, 0) }
        }
    }

    @Test fun wrapperIdentitySurvivesCheckCastAndCopiesOnBothBranches() {
        for (shape in listOf("cast", "branchAliases", "range")) {
            val fixture = cfg(shape)
            assertEquals(fixture.wrapperIndex to 2,
                resolveNavBarIconUse(fixture.method, fixture.rendererIndex, if (shape == "branchAliases") 4 else 0),
                shape)
        }
    }

    @Test fun mapperProofUsesTheOriginalArgumentBeforeTheWrapperNotTheClobberedRegisterAfterIt() {
        val fixture = cfg("reuseOriginal")
        val (useIndex, register) = resolveNavBarIconUse(fixture.method, fixture.rendererIndex, 0)
        assertEquals(fixture.wrapperIndex to 2, useIndex to register)
        assertEquals(true, fixture.method.provesValueFromInstructionOnSourcePaths(1, 2, useIndex, register))
        assertEquals(false, fixture.method.provesValueFromInstructionOnSourcePaths(1, 2, fixture.rendererIndex, 2))
    }

    @Test fun twoBranchLocalWrappersAreNotAnExactlyOneTransparentOrigin() {
        val fixture = cfg("twoWrappers")
        assertFailsWith<PatchException> { resolveNavBarIconUse(fixture.method, fixture.rendererIndex, 0) }
    }

    private data class Fixture(val method: Method, val wrapperIndex: Int, val rendererIndex: Int)

    private fun cfg(shape: String): Fixture {
        val body = MethodImplementationBuilder(5)
        var instructionCount = 0
        fun branch(instruction: BuilderInstruction) {
            body.addInstruction(instruction)
            instructionCount++
        }
        fun add(code: String) = branch(code.toInstruction())
        fun index() = instructionCount
        val wrapper = "Lapp/morphe/extension/newx/misc/NavBarReplacement;->overrideIcon(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"
        add("invoke-static {v1}, Lfixture/Icons;->icon(Ljava/lang/Object;)Ljava/lang/Object;")
        add("move-result-object v2")
        add("const/4 v0, 0x0")
        add("const/4 v3, 0x0")
        when (shape) {
            "bypass" -> branch(BuilderInstruction21t(Opcode.IF_EQZ, 3, body.getLabel("render")))
            "unreachable" -> branch(BuilderInstruction10t(Opcode.GOTO, body.getLabel("render")))
            "twoWrappers" -> branch(BuilderInstruction21t(Opcode.IF_EQZ, 3, body.getLabel("otherWrapper")))
        }
        val wrapperIndex = index()
        add(if (shape == "range") "invoke-static/range {v1 .. v2}, $wrapper" else "invoke-static {v1, v2}, $wrapper")
        add("move-result-object v0")
        when (shape) {
            "branchClobber" -> {
                branch(BuilderInstruction21t(Opcode.IF_EQZ, 3, body.getLabel("render")))
                add("const/4 v0, 0x0")
            }
            "cast" -> add("check-cast v0, Lfixture/Icon;")
            "branchAliases" -> {
                branch(BuilderInstruction21t(Opcode.IF_EQZ, 3, body.getLabel("alias")))
                add("move-object v4, v0")
                branch(BuilderInstruction10t(Opcode.GOTO, body.getLabel("render")))
                body.addLabel("alias")
                add("move-object/from16 v4, v0")
            }
            "reuseOriginal" -> add("const/4 v2, 0x0")
            "twoWrappers" -> {
                branch(BuilderInstruction10t(Opcode.GOTO, body.getLabel("render")))
                body.addLabel("otherWrapper")
                add("invoke-static {v1, v2}, $wrapper")
                add("move-result-object v0")
            }
        }
        body.addLabel("render")
        val rendererIndex = index()
        add("invoke-static {v" + (if (shape == "branchAliases") 4 else 0) + "}, Lfixture/Renderer;->render(Ljava/lang/Object;)V")
        add("return-void")
        val method = ImmutableMethod("Lfixture/Content;", "render", emptyList(), "V",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, emptySet(), emptySet(), body.methodImplementation)
        return Fixture(method, wrapperIndex, rendererIndex)
    }
}
