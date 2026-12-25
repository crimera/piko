package app.crimera.patches.newx.misc.videospeed

import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXSingleChoice
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.injectRead
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PERSISTENT = "Lcom/x/media/playback/settings/persistent/"
private val speeds = listOf("X_5", "X1", "X1_25", "X1_5", "X2", "X2_5", "X3")

private object VideoDefaultsFingerprint : Fingerprint(
    definingClass = PERSISTENT,
    name = "<init>",
    filters = listOf(
        string("persistent_video_settings_playback_speed"),
        string("persistent_video_settings_speed_before_lock"),
    ),
)

// The full-screen viewer initializes its own speed independently of the video tab.
private object MediaViewerFingerprint : Fingerprint(
    definingClass = "Lcom/x/media/",
    name = "<init>",
    custom = { method, _ ->
        method.parameterTypes.any { it.startsWith("Lcom/x/media/playback/timedisplay/") } &&
            method.instructions.any {
                it.getReference<MethodReference>()?.definingClass?.startsWith("Lcom/x/ui/immersive/chrome/") == true
            }
    },
)

private object PlayerConfigurationFingerprint : Fingerprint(
    definingClass = "Lcom/x/media/playback/",
    name = "toString",
    filters = listOf(string("PlayerConfiguration(videoScale="), string(", playbackSpeed=")),
)

// Match the two inline post players without changing calls, live streams, messages or ads.
private object InlineVideoFingerprint : Fingerprint(
    definingClass = "Lcom/x/media/playback/ui/",
    returnType = "V",
    custom = { method, _ ->
        val args = method.parameterTypes
        args.firstOrNull()?.startsWith("Lcom/x/models/") == true &&
            args.any { it.startsWith("Lcom/x/media/playback/scribing/") } &&
            args.contains("Landroidx/compose/runtime/Composer;")
    },
)

@Suppress("unused")
val newXVideoSpeedPatch = patch(
    name = "NewX: Default video speed",
    description = "Override the initial playback speed for videos.",
) {
    unsupportedOnMount()
    compatibleWith(COMPATIBILITY_NEW_X)
    category("NewX patches")

    val speed = newXSingleChoice(
        id = "newx.post_actions_media.default_video_speed",
        category = Categories.POST_ACTIONS_MEDIA,
        strings = settingStrings("piko_newx_video_speed"),
        order = 155,
        defaultValue = "system",
        rebootApp = true,
        options = listOf(choice("system", "piko_newx_video_speed_system")) +
            speeds.map { choice(it, "piko_newx_video_speed_${it.lowercase()}") },
    )

    execute {
        val method = requireExactlyOne("NewX video defaults", VideoDefaultsFingerprint.scopedMatchAll()).method
        val body = method.instructions
        // Override the initial value only. Keep manual speed changes and press-and-hold behavior intact.
        val index = requireExactlyOne(
            "NewX initial video settings constructor",
            body.indices.filter { i ->
                val instruction = body[i]
                if (instruction.opcode != Opcode.INVOKE_DIRECT_RANGE) return@filter false
                val call = instruction.getReference<MethodReference>() ?: return@filter false
                val args = call.parameterTypes.map(CharSequence::toString)
                call.definingClass.startsWith(PERSISTENT) && call.name == "<init>" &&
                    args.size == 8 && args.take(4).all { it == "Z" } &&
                    args[4].startsWith(PERSISTENT) && args[4] == args[5] &&
                    args[6].startsWith(PERSISTENT) && args.last() == "I"
            },
        )
        val init = body[index]
        val speedType = init.getReference<MethodReference>()?.parameterTypes?.get(4)?.toString()
            ?: throw PatchException("NewX video settings lost the speed parameter")
        val speedRegister = (init as RegisterRangeInstruction).startRegister + 5
        val enum = classDefByOrNull(speedType)
        if (enum?.superclass != "Ljava/lang/Enum;" ||
            !enum.fields.filter { it.type == speedType }.map { it.name }.containsAll(speeds)
        ) {
            throw PatchException("NewX video speed options changed: $speedType")
        }
        // Reuse the nullable parser for both stored speeds. Unknown values fall back to the original speed.
        val parser = requireExactlyOne(
            "NewX playback speed parser",
            body.take(index).mapNotNull { instruction ->
                if (instruction.opcode !in listOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)) {
                    return@mapNotNull null
                }
                instruction.getReference<MethodReference>()?.takeIf {
                    it.returnType == speedType && it.parameterTypes == listOf("Ljava/lang/String;") &&
                        it.name != "valueOf"
                }
            }.distinct(),
        )
        val valueGetter = requireExactlyOne(
            "NewX numeric video speed",
            enum.methods.filter { it.name == "getFloatValue" && it.returnType == "F" && it.parameterTypes.isEmpty() },
        )
        val config = requireExactlyOne(
            "NewX player configuration",
            PlayerConfigurationFingerprint.scopedMatchAll(),
        ).originalMethod.definingClass
        val inlineCalls = InlineVideoFingerprint.scopedMatchAll().mapNotNull { match ->
            val calls = match.originalMethod.instructions.toList().withIndex().filter { (_, instruction) ->
                if (instruction.opcode != Opcode.INVOKE_DIRECT_RANGE) return@filter false
                val call = instruction.getReference<MethodReference>() ?: return@filter false
                call.definingClass == config && call.name == "<init>" &&
                    call.parameterTypes.take(4).map(CharSequence::toString).let {
                        it.size == 4 && it[1] == "Landroidx/compose/ui/layout/r;" && it[2] == "J" && it[3] == "F"
                    } && call.parameterTypes.last() == "I"
            }
            if (calls.isEmpty()) return@mapNotNull null
            match.method to requireExactlyOne("NewX inline player initialization", calls).index
        }
        if (inlineCalls.size != 2) {
            throw PatchException("Expected two NewX inline video initializers, found ${inlineCalls.size}")
        }
        for ((renderer, callIndex) in inlineCalls) {
            val instructions = renderer.instructions
            val call = instructions[callIndex] as RegisterRangeInstruction
            // The long before the speed takes two registers. Clear only the fourth parameter’s default bit.
            val rate = call.startRegister + 5
            val mask = call.startRegister + call.registerCount - 1
            val maskLoad = requireExactlyOne(
                "NewX default video speed mask",
                instructions.take(callIndex).takeLast(call.registerCount).filter {
                    it.opcode in listOf(Opcode.CONST, Opcode.CONST_16, Opcode.CONST_HIGH16) &&
                        (it as OneRegisterInstruction).registerA == mask
                },
            )
            val flags = (maskLoad as NarrowLiteralInstruction).narrowLiteral
            val defaultSpeedBit = 1 shl 3
            if (flags and defaultSpeedBit == 0) throw PatchException("Missing NewX default video speed bit")
            val selection = speed.injectRead(
                renderer,
                callIndex,
                excludedRegisters = (call.startRegister..mask).toList(),
            )
            renderer.insertHook(index = selection.nextIndex, relocateBranchTargets = false) {
                invokeStatic(parser, selection.register)
                moveResult(selection.register, speedType)
                ifEqz(selection.register, Target.Original)
                invokeVirtual(valueGetter, selection.register)
                moveResult(rate, "F")
                constInt(mask, flags and defaultSpeedBit.inv())
            }
        }

        val viewer = requireExactlyOne("NewX media viewer", MediaViewerFingerprint.scopedMatchAll()).method
        val initSpeed = requireExactlyOne(
            "NewX media viewer initial rate",
            viewer.instructions.withIndex().filter { (_, insn) ->
                val field = insn.getReference<FieldReference>()
                insn.opcode == Opcode.SGET_OBJECT && field?.definingClass == speedType &&
                    field.name == "X1" && field.type == speedType
            },
        )
        val initialRate = (initSpeed.value as OneRegisterInstruction).registerA
        val viewerRead = speed.injectRead(viewer, initSpeed.index + 1, excludedRegisters = listOf(initialRate))
        viewer.insertHook(index = viewerRead.nextIndex, relocateBranchTargets = false) {
            invokeStatic(parser, viewerRead.register)
            moveResult(viewerRead.register, speedType)
            ifEqz(viewerRead.register, Target.Original)
            move(initialRate, viewerRead.register, speedType)
        }

        val read = speed.injectRead(method, index, excludedRegisters = listOf(speedRegister))
        method.insertHook(index = read.nextIndex, relocateBranchTargets = false) {
            invokeStatic(parser, read.register)
            moveResult(read.register, speedType)
            ifEqz(read.register, Target.Original)
            move(speedRegister, read.register, speedType)
        }
    }
}
