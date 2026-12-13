/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.hookFlags

import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.HOOK_FLAGS_DESCRIPTOR
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

internal fun hookFlagChecks(
    overrideCheck: String,
    parameters: List<String>,
    returnType: String,
    specifier: Int,
    handler: String,
    onOverride: String,
) {
    // Both the delegating reader and the backing reader check overrides. The delegating
    // reader only reaches its private __fbt_null__ helper after finding a native override.
    val readers = Fingerprint(
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
        parameters = parameters,
        returnType = returnType,
        filters = listOf(
            methodCall(name = overrideCheck, parameters = listOf("J"), returnType = "Z", opcode = Opcode.INVOKE_INTERFACE),
        ),
    ).matchAll(2..2)
    if (readers[0].originalClassDef.type == readers[1].originalClassDef.type) {
        throw PatchException("Expected two MobileConfig readers for $overrideCheck")
    }
    for (reader in readers) {
        val method = reader.method
        val registers = reader.instructionMatches.single().instruction.registersUsed
        val low = method.p0Register + specifier
        if (method.p0Register < 2 || registers.size != 3 || registers[1] != low || registers[2] != low + 1) {
            throw PatchException("Unexpected MobileConfig specifier registers in $method")
        }
        method.addInstructions(
            0,
            """
            invoke-static/range {p$specifier .. p${specifier + 1}}, $HOOK_FLAGS_DESCRIPTOR->$handler
            move-result-object v0
            if-eqz v0, :original
            $onOverride
            """.trimIndent(),
            ExternalLabel("original", method.getInstruction(0)),
        )
    }
}

@Suppress("unused")
val hookFlagsPatch =
    patch(
        description = "Hooks flag check to override default flag value",
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)

        execute {
            hookFlagChecks(
                overrideCheck = "hasBoolOverrideForParam",
                parameters = listOf("L", "J", "Z"),
                returnType = "Z",
                specifier = 2,
                handler = "handleBoolFlags(J)Ljava/lang/Boolean;",
                onOverride = """
                    invoke-virtual {v0}, Ljava/lang/Boolean;->booleanValue()Z
                    move-result v0
                    return v0
                """.trimIndent(),
            )
            hookFlagChecks(
                overrideCheck = "hasIntOverrideForParam",
                parameters = listOf("L", "J", "J"),
                returnType = "J",
                specifier = 2,
                handler = "handleLongFlags(J)Ljava/lang/Long;",
                onOverride = """
                    invoke-virtual {v0}, Ljava/lang/Long;->longValue()J
                    move-result-wide v0
                    return-wide v0
                """.trimIndent(),
            )
        }
    }
