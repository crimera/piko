/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.audiofocus

import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val AUDIO_MANAGER_DESCRIPTOR = "Landroid/media/AudioManager;"
private const val EXTENSION_SCOPE = "Lapp/morphe/extension/"

// AudioManager.AUDIOFOCUS_REQUEST_GRANTED, the value requestAudioFocus and
// abandonAudioFocus return when the request succeeds.
private const val AUDIO_FOCUS_REQUEST_GRANTED = 1

private val AUDIO_FOCUS_METHODS =
    setOf("requestAudioFocus", "abandonAudioFocus", "abandonAudioFocusRequest")

private val INVOKE_OPCODES =
    setOf(
        Opcode.INVOKE_VIRTUAL,
        Opcode.INVOKE_VIRTUAL_RANGE,
        Opcode.INVOKE_SUPER,
        Opcode.INVOKE_SUPER_RANGE,
        Opcode.INVOKE_DIRECT,
        Opcode.INVOKE_DIRECT_RANGE,
        Opcode.INVOKE_STATIC,
        Opcode.INVOKE_STATIC_RANGE,
        Opcode.INVOKE_INTERFACE,
        Opcode.INVOKE_INTERFACE_RANGE,
    )

private data class AudioFocusCallSite(
    val classType: String,
    val methodName: String,
    val parameterTypes: List<String>,
    val returnType: String,
    val index: Int,
    val resultRegister: Int?,
)

/**
 * During a VoIP call (for example Google Meet) the call app holds audio focus, so when a video is
 * unmuted the player's requestAudioFocus call is refused and playback pauses. Muted videos never
 * request focus, which is why they keep playing.
 *
 * This patch rewrites every AudioManager.requestAudioFocus/abandonAudioFocus call in the app to
 * report success without ever registering with the system. Playback then continues with sound
 * during calls, and no audio-focus-loss callback can pause or duck it later. The trade-off is the
 * same one Facebook makes: X audio also plays over other apps instead of ducking for them.
 */
@Suppress("unused")
val newXIgnoreAudioFocusPatch =
    patch(
        name = "NewX: Ignore audio focus",
        description =
            "Keeps videos playing with sound during calls and over other apps by never " +
                "requesting audio focus.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        execute {
            val callSites = mutableListOf<AudioFocusCallSite>()
            classDefForEach { classDef ->
                if (classDef.type.startsWith(EXTENSION_SCOPE)) return@classDefForEach
                classDef.methods.forEach { method ->
                    val implementation = method.implementation ?: return@forEach
                    val instructions = implementation.instructions.toList()
                    instructions.forEachIndexed { index, instruction ->
                        // Opcode.name is the dexlib2 mnemonic ("invoke-virtual"), not the
                        // enum constant name, so compare opcodes directly.
                        if (instruction.opcode !in INVOKE_OPCODES) return@forEachIndexed
                        val reference =
                            instruction.getReference<MethodReference>()
                                ?: return@forEachIndexed
                        if (
                            reference.definingClass != AUDIO_MANAGER_DESCRIPTOR ||
                                reference.name !in AUDIO_FOCUS_METHODS ||
                                reference.returnType != "I"
                        ) {
                            return@forEachIndexed
                        }
                        val next = instructions.getOrNull(index + 1)
                        val resultRegister =
                            if (next?.opcode == Opcode.MOVE_RESULT) {
                                (next as OneRegisterInstruction).registerA
                            } else {
                                null
                            }
                        callSites +=
                            AudioFocusCallSite(
                                classType = classDef.type,
                                methodName = method.name,
                                parameterTypes = method.parameterTypes.map { it.toString() },
                                returnType = method.returnType,
                                index = index,
                                resultRegister = resultRegister,
                            )
                    }
                }
            }

            if (callSites.isEmpty()) {
                throw PatchException(
                    "No AudioManager audio focus call sites found in NewX; " +
                        "the ignore audio focus patch cannot be applied",
                )
            }

            // Rewrite from the last call site backwards so earlier indices stay valid.
            callSites
                .groupBy { Triple(it.classType, it.methodName, it.parameterTypes) }
                .forEach { (key, sites) ->
                    val (classType, methodName, parameterTypes) = key
                    val mutableClass = mutableClassDefBy(classType)
                    val mutableMethod =
                        mutableClass.methods.singleOrNull { method ->
                            method.name == methodName &&
                                method.parameterTypes.map { it.toString() } == parameterTypes &&
                                method.returnType == sites.first().returnType
                        }
                            ?: throw PatchException(
                                "Audio focus call site method not found in mutable class: " +
                                    "$classType->$methodName$parameterTypes",
                            )
                    sites.sortedByDescending { it.index }.forEach { site ->
                        if (site.resultRegister != null) {
                            mutableMethod.replaceInstruction(site.index + 1, "nop")
                            mutableMethod.replaceInstruction(
                                site.index,
                                "const/16 v${site.resultRegister}, " +
                                    "0x${AUDIO_FOCUS_REQUEST_GRANTED.toString(16)}",
                            )
                        } else {
                            mutableMethod.replaceInstruction(site.index, "nop")
                        }
                    }
                }
        }
    }
