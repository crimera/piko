/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.ghostMode

import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import java.util.logging.Logger

// A missing interaction target must leave anonymous viewing intact, without partial hooks.
internal class OptionalGhostModeHooks private constructor() {
    private val insertions = mutableListOf<() -> Unit>()

    fun MutableMethod.queueInstructions(index: Int, instructions: String, vararg labels: ExternalLabel) {
        insertions += { addInstructions(index, instructions, *labels) }
    }

    companion object {
        fun install(setting: String, resolve: OptionalGhostModeHooks.() -> Unit) {
            val hooks = try {
                OptionalGhostModeHooks().apply(resolve)
            } catch (exception: PatchException) {
                Logger.getLogger(OptionalGhostModeHooks::class.java.name)
                    .warning("Skipping $setting: ${exception.message}")
                return
            }

            hooks.insertions.forEach { it() }
            enableSettings(setting)
        }
    }
}
