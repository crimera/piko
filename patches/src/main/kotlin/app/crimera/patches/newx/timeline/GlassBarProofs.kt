package app.crimera.patches.newx.timeline

import app.crimera.patches.newx.misc.inlineactions.FlowEdge
import app.crimera.patches.newx.misc.inlineactions.controlFlowEdges
import app.crimera.patches.newx.misc.inlineactions.destinationRegisterOrNull
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

/**
 * The registers an instruction reads, operand by operand, including the upper half of wide ones.
 * A destination that is also a source (LONG_TO_INT into its own upper word) stays a read.
 */
internal fun Instruction.readRegisters(): Set<Int> {
    // Invokes and filled-new-array list every register, both halves of wide arguments included.
    if (this is FiveRegisterInstruction || this is RegisterRangeInstruction) return registersUsed.toSet()
    // dexlib2 opcode names are the smali ones, lower case.
    val name = opcode.name
    val twoAddress = name.endsWith("2addr")
    val destinationOnly = opcode.setsRegister() && opcode != Opcode.CHECK_CAST && !twoAddress
    val wideOperands = when {
        "get" in name || name.startsWith("const") || name.startsWith("int-to-") || name.startsWith("float-to-") -> false
        else -> "wide" in name || "long" in name || "double" in name
    }
    val read = linkedSetOf<Int>()
    fun add(register: Int, wide: Boolean) {
        read += register
        if (wide) read += register + 1
    }
    if (this is OneRegisterInstruction && !destinationOnly) add(registerA, wideOperands)
    // A wide put stores a wide A; its object and index operands are single registers.
    val wideRest = wideOperands && "put" !in name
    val shift = name.startsWith("shl-") || name.startsWith("shr-") || name.startsWith("ushr-")
    if (this is TwoRegisterInstruction) add(registerB, wideRest && !(shift && twoAddress))
    if (this is ThreeRegisterInstruction) add(registerC, wideRest && !shift)
    return read
}

/** Register flow of one method, for proving what a hook reads and overwrites. */
internal class RegisterFlow(private val method: Method) {
    val code: List<Instruction>
    private val successors: List<List<FlowEdge>>

    /** Each predecessor, and whether it left by throwing, which means its own write never happened. */
    private val predecessors: List<MutableList<Pair<Int, Boolean>>>

    init {
        val implementation = method.implementation ?: throw PatchException("No code to analyse: $method")
        code = implementation.instructions.toList()
        successors = code.controlFlowEdges(implementation.tryBlocks)
            ?: throw PatchException("Cannot decode control flow: $method")
        predecessors = List(code.size) { mutableListOf<Pair<Int, Boolean>>() }
        successors.forEachIndexed { from, edges -> edges.forEach { predecessors[it.target] += from to it.exceptional } }
    }

    private fun Instruction.writes(register: Int): Boolean {
        if (opcode == Opcode.CHECK_CAST) return false
        val destination = destinationRegisterOrNull() ?: return false
        return destination == register || (opcode.setsWideRegister() && destination + 1 == register)
    }

    /** Where the value [register] holds at [index] was written, through moves. -1 is the method entry. */
    fun sources(index: Int, register: Int): Set<Pair<Int, Int>> {
        val found = linkedSetOf<Pair<Int, Int>>()
        val seen = hashSetOf<Pair<Int, Int>>()
        val pending = ArrayDeque(listOf(index to register))
        while (pending.isNotEmpty()) {
            val (at, wanted) = pending.removeLast()
            if (!seen.add(at to wanted)) continue
            if (at == 0) found += -1 to wanted
            for ((previous, thrown) in predecessors[at]) {
                val instruction = code[previous]
                when {
                    thrown || !instruction.writes(wanted) -> pending += previous to wanted
                    instruction.opcode.name.startsWith("move") && !instruction.opcode.name.startsWith("move-result") &&
                        !instruction.opcode.setsWideRegister() &&
                        instruction is TwoRegisterInstruction -> pending += previous to instruction.registerB
                    else -> found += previous to wanted
                }
            }
        }
        return found
    }

    /** True when nothing after [index] reads [register] before writing it again. */
    fun isDeadAfter(index: Int, register: Int): Boolean {
        val seen = hashSetOf<Int>()
        // Code inserted at [index] runs under any try block that starts, covers or ends there,
        // so those handlers count as well as everything the original instruction can reach.
        val pending = ArrayDeque(successors[index].map { it.target } + handlersTouching(index))
        while (pending.isNotEmpty()) {
            val at = pending.removeLast()
            if (!seen.add(at)) continue
            val instruction = code[at]
            if (register in instruction.readRegisters()) return false
            // A write that throws never happened, so the handler still sees the old value.
            val overwritten = instruction.writes(register)
            successors[at].filter { it.exceptional || !overwritten }.forEach { pending.add(it.target) }
        }
        return true
    }

    private fun handlersTouching(index: Int): List<Int> {
        val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        val site = addresses[index]
        return method.implementation!!.tryBlocks
            .filter { site in it.startCodeAddress..it.startCodeAddress + it.codeUnitCount }
            .flatMap { block -> block.exceptionHandlers.map { addresses.indexOf(it.handlerCodeAddress) } }
    }

    /** True when no ordinary path from [start] leaves the method without passing [wanted]. */
    fun alwaysReaches(start: Int, wanted: Int): Boolean {
        val seen = hashSetOf<Int>()
        val pending = ArrayDeque(listOf(start))
        while (pending.isNotEmpty()) {
            val at = pending.removeLast()
            if (at == wanted || !seen.add(at)) continue
            val next = successors[at].filter { !it.exceptional }
            if (next.isEmpty()) return false
            next.forEach { pending.add(it.target) }
        }
        return true
    }

    /** True when the ordinary paths from [start] reach [wanted] and never [unwanted]. */
    fun leadsOnlyTo(start: Int, wanted: Int, unwanted: Int): Boolean {
        val seen = hashSetOf<Int>()
        val pending = ArrayDeque(listOf(start))
        while (pending.isNotEmpty()) {
            val at = pending.removeLast()
            if (seen.add(at)) successors[at].filter { !it.exceptional }.forEach { pending.add(it.target) }
        }
        return wanted in seen && unwanted !in seen
    }
}
