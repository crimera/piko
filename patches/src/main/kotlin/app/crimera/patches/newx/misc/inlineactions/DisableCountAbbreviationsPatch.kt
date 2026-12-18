/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.inlineactions

import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.misc.drawer.requireRegistersDeadAt
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.SETTINGS_REGISTRY_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference

private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val RESOURCES_DESCRIPTOR = "Landroid/content/res/Resources;"

private val countAbbreviationFormatterFingerprint =
    Fingerprint(
        returnType = STRING_DESCRIPTOR,
        parameters = listOf("J", RESOURCES_DESCRIPTOR),
        filters = listOf(string("numberFormat")),
    )

@Suppress("unused")
val newXDisableCountAbbreviationsPatch =
    patch(
        name = "NewX: Disable count abbreviations",
        description = "Shows exact numbers instead of abbreviated counts such as 1K on NewX counters.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        val disableCountAbbreviations =
            newXToggle(
                id = "newx.appearance.disable_count_abbreviations",
                category = Categories.APPEARANCE,
                strings = settingStrings("piko_newx_disable_count_abbreviations"),
                order = 110,
                defaultValue = false,
            )

        execute {
            val matches = countAbbreviationFormatterFingerprint.matchAllOrNull().orEmpty()
            if (matches.isEmpty()) {
                throw PatchException("NewX count abbreviation formatter method not found")
            }

            val getBooleanRef =
                ImmutableMethodReference(
                    SETTINGS_REGISTRY_DESCRIPTOR,
                    "getBooleanOrDefault",
                    listOf(STRING_DESCRIPTOR),
                    "Z",
                )

            matches.forEach { match ->
                val method = match.method
                val impl =
                    method.implementation
                        ?: throw PatchException("NewX count formatter has no implementation: $method")
                val insns = impl.instructions
                val cmpIndex =
                    requireExactlyOne(
                        "NewX count formatter cmp-long in $method",
                        insns.indices.filter { insns[it].opcode == Opcode.CMP_LONG },
                    ) { "$method @ $it" }

                val cmpReg = (insns[cmpIndex] as OneRegisterInstruction).registerA
                val searchEnd = minOf(insns.lastIndex, cmpIndex + 3)
                val branchIndex =
                    requireExactlyOne(
                        "NewX count formatter if-ltz after cmp-long in $method",
                        ((cmpIndex + 1)..searchEnd).filter { idx ->
                            val insn = insns[idx]
                            insn is BuilderInstruction21t &&
                                insn.opcode == Opcode.IF_LTZ &&
                                insn.registerA == cmpReg
                        },
                    ) { "$method @ $it" }
                val branchInsn = insns[branchIndex] as BuilderInstruction21t
                val condReg = branchInsn.registerA
                if (condReg > 15) {
                    throw PatchException("Expected low register for if-ltz in $method, got v$condReg")
                }
                method.requireRegistersDeadAt(
                    index = branchIndex + 1,
                    registers = listOf(condReg),
                    label = "NewX count abbreviation formatter",
                )

                val exactFormatTarget = branchInsn.target
                impl.addInstruction(
                    branchIndex + 1,
                    BuilderInstruction21c(
                        Opcode.CONST_STRING,
                        condReg,
                        ImmutableStringReference(disableCountAbbreviations.id),
                    ),
                )
                impl.addInstruction(
                    branchIndex + 2,
                    BuilderInstruction35c(
                        Opcode.INVOKE_STATIC,
                        1,
                        condReg,
                        0,
                        0,
                        0,
                        0,
                        getBooleanRef,
                    ),
                )
                impl.addInstruction(
                    branchIndex + 3,
                    BuilderInstruction11x(Opcode.MOVE_RESULT, condReg),
                )
                impl.addInstruction(
                    branchIndex + 4,
                    BuilderInstruction21t(Opcode.IF_NEZ, condReg, exactFormatTarget),
                )
            }
        }
    }
