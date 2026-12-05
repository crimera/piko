/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.download

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags

internal fun <T> requireOne(
    label: String,
    candidates: Collection<T>,
    describe: (T) -> Any? = { it },
): T =
    candidates.singleOrNull()
        ?: throw PatchException(
            "Expected one $label, found ${candidates.size}: ${candidates.joinToString { describe(it).toString() }}",
        )

internal fun MutableMethod.parameterRegister(descriptor: String): Int {
    val index = parameterTypes.indexOfFirst { it.toString() == descriptor }
    if (index < 0) throw PatchException("Method $this has no $descriptor parameter")
    return p0Register + (if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1) +
        parameterTypes.take(index).sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
}

internal fun MutableMethod.parameterBlock(): List<Int> =
    (p0Register until (implementation?.registerCount ?: 0)).toList()

/**
 * Reserves [count] distinct registers that are dead at [index] and no higher than [maximum]
 * (15 for 4-bit operands, 255 for 8-bit ones).
 */
internal fun MutableMethod.reserveFreeRegisters(
    index: Int,
    count: Int,
    maximum: Int,
    excluded: Collection<Int> = parameterBlock(),
): List<Int> {
    val skipped = excluded.toMutableList()
    val reserved = mutableListOf<Int>()
    while (reserved.size < count) {
        val register =
            try {
                findFreeRegister(index, skipped)
            } catch (_: IllegalArgumentException) {
                throw PatchException("Only ${reserved.size} of $count free registers <= v$maximum at index $index of $this")
            }
        skipped += register
        if (register <= maximum) reserved += register
    }
    return reserved
}

// Use move-object/16 to copy objects from high-numbered argument registers into scratch registers.
internal fun moveObject(
    destination: Int,
    source: Int,
) = "move-object/16 v$destination, v$source"
