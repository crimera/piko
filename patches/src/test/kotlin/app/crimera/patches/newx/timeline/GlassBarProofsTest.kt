package app.crimera.patches.newx.timeline

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction12x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction23x
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import kotlin.test.Test
import kotlin.test.assertEquals

class GlassBarProofsTest {
    private val field = ImmutableFieldReference("LA;", "a", "J")

    @Test fun narrowResultInsideItsWideSourceStillReadsBothWords() {
        assertEquals(setOf(2, 3), ImmutableInstruction12x(Opcode.LONG_TO_INT, 3, 2).readRegisters())
        assertEquals(setOf(2, 3), ImmutableInstruction12x(Opcode.LONG_TO_INT, 2, 2).readRegisters())
    }

    @Test fun widthFollowsTheOperandRole() {
        assertEquals(setOf(2), ImmutableInstruction12x(Opcode.INT_TO_LONG, 0, 2).readRegisters())
        assertEquals(setOf(0, 1, 4), ImmutableInstruction12x(Opcode.SHL_LONG_2ADDR, 0, 4).readRegisters())
        assertEquals(setOf(0, 1, 4, 5), ImmutableInstruction12x(Opcode.ADD_LONG_2ADDR, 0, 4).readRegisters())
        assertEquals(setOf(2, 3, 5), ImmutableInstruction23x(Opcode.SHR_LONG, 0, 2, 5).readRegisters())
        assertEquals(setOf(2, 3, 5, 6), ImmutableInstruction23x(Opcode.CMP_LONG, 0, 2, 5).readRegisters())
        assertEquals(setOf(4), ImmutableInstruction22c(Opcode.IGET_WIDE, 0, 4, field).readRegisters())
        assertEquals(setOf(0, 1, 4), ImmutableInstruction22c(Opcode.IPUT_WIDE, 0, 4, field).readRegisters())
    }
}
