/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.utils

import app.crimera.patches.instagram.misc.settings.HookFlagsLoadFingerprint
import app.crimera.patches.instagram.misc.settings.SettingsStatusLoadFingerprint
import app.crimera.patches.instagram.utils.Constants.LOAD_FLAGS_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.SSTS_DESCRIPTOR
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionFilter
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.Match
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

fun enableSettings(functionName: String) {
    // The injected call is a string, so the compiler cannot catch a renamed extension method.
    SettingsStatusLoadFingerprint.classDef.methods.singleOrNull {
        it.name == functionName && it.parameterTypes.isEmpty() && it.returnType == "V" &&
            AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: throw PatchException("Expected public static void SettingsStatus.$functionName()")

    SettingsStatusLoadFingerprint.method.addInstruction(
        0,
        SSTS_DESCRIPTOR.format(functionName),
    )
}

fun addFlags(functionName: String) {
    HookFlagsLoadFingerprint.method.addInstruction(
        0,
        LOAD_FLAGS_DESCRIPTOR.format(functionName),
    )
}

/**
 * Type referenced by a matched instruction such as a check-cast or new-instance.
 */
internal val Match.InstructionMatch.typeReference: String
    get() = instruction.getReference<TypeReference>()!!.type

internal fun storyComponentType(label: String) = Fingerprint(
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(
        string(label),
        opcode(Opcode.RETURN_OBJECT, location = MatchAfterImmediately()),
    ),
).originalClassDef.type

internal fun storyBindingFingerprint(component: String, filters: List<InstructionFilter>) = Fingerprint(
    definingClass = component,
    parameters = listOf("Ljava/lang/Object;"),
    returnType = "V",
    filters = filters,
)
