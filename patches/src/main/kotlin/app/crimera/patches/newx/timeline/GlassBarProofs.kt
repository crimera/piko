package app.crimera.patches.newx.timeline

import app.crimera.patches.newx.misc.inlineactions.FlowEdge
import app.crimera.patches.newx.misc.inlineactions.controlFlowEdges
import app.crimera.patches.newx.misc.inlineactions.destinationRegisterOrNull
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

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

    private fun Instruction.reads(register: Int): Boolean {
        val used = registersUsed.toMutableList()
        // Invokes list both halves of a wide argument. Other wide opcodes name only the lower one,
        // so count their upper half as read too. This can only refuse more.
        if (!opcode.name.startsWith("invoke") && listOf("WIDE", "LONG", "DOUBLE").any { it in opcode.name }) {
            used += registersUsed.map { it + 1 }
        }
        val overwrites = opcode.setsRegister() && opcode != Opcode.CHECK_CAST && !opcode.name.endsWith("2addr")
        if (overwrites) destinationRegisterOrNull()?.let { used.remove(it) }
        return register in used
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
            if (instruction.reads(register)) return false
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
