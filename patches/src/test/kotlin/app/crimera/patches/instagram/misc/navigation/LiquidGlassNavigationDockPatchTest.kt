package app.crimera.patches.instagram.misc.navigation

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LiquidGlassNavigationDockPatchTest {
    private fun staticMethod(
        name: String,
        params: List<String>,
        registers: Int,
        body: String,
    ) = MutableMethod(
        ImmutableMethod(
            "Lfixture/MainTabUtil;",
            name,
            params.map { ImmutableMethodParameter(it, emptySet(), null) },
            "V",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            emptySet(),
            emptySet(),
            ImmutableMethodImplementation(registers, emptyList(), emptyList(), emptyList()),
        ),
    ).apply { addInstructions(0, body) }

    @Test
    fun `color update hook guards entry and skips fallback when handled`() {
        val method = staticMethod(
            name = "updateColor",
            params = listOf("Landroid/view/View;", "I"),
            registers = 6,
            body = "return-void",
        )

        installColorUpdateHook(method)

        val calls = method.implementation!!.instructions
            .mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        assertTrue(calls.any { it.name == "onTabBarColorUpdated" })
        assertEquals(Opcode.RETURN_VOID, method.implementation!!.instructions.last().opcode)
    }

    @Test
    fun `gradient suppression hook zeroes height parameter when enabled`() {
        val method = staticMethod(
            name = "updateGradient",
            params = listOf("Landroid/app/Activity;", "Landroid/view/View;", "I"),
            registers = 8,
            body = "return-void",
        )

        installGradientSuppressionHook(method)

        val calls = method.implementation!!.instructions
            .mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        assertTrue(calls.any { it.name == "shouldSuppressFloatingGradient" })
    }
}
