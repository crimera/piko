package app.crimera.patches.newx.timeline

import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.misc.inlineactions.parameterRegister
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val BAR = "Lapp/morphe/extension/newx/timeline/CompactGlassBar;"
private const val MODIFIER = "Landroidx/compose/ui/Modifier;"

@Suppress("unused")
val compactGlassBottomBarPatch = patch(
    name = "NewX: Compact glass navigation bar",
    description = "Make the glass pill and its contents smaller.",
    default = false,
) {
    unsupportedOnMount(default = false)
    compatibleWith(COMPATIBILITY_NEW_X)
    category("NewX patches")
    dependsOn(newXExtensionPatch)
    newXToggle(
        id = "newx.experimental.compact_navigation_bar", category = Categories.NAVIGATION,
        strings = settingStrings(
            "piko_newx_compact_navigation_bar_title",
            summary = "piko_newx_compact_navigation_bar_summary",
        ),
        order = 67, defaultValue = false, rebootApp = true,
    )
    execute {
        // Scale the Modifier X builds for the pill itself. The renderer is the method that owns the
        // press label, and its one caller places it over the screen. The Modifier that the outer
        // glass host takes from the app wraps the whole screen, so it must stay untouched.
        val renderer = requireExactlyOne("NewX glass pill renderer", Fingerprint(
            definingClass = "Lcom/x/ui/common/glass/", filters = listOf(string("GlassBottomBarPress")),
        ).scopedMatchAll()).originalMethod
        val rendererParameters = renderer.parameterTypes.map(CharSequence::toString)
        fun MethodReference?.isPill() = this != null && definingClass == renderer.definingClass &&
            name == renderer.name && returnType == renderer.returnType &&
            parameterTypes.map(CharSequence::toString) == rendererParameters
        val host = requireExactlyOne("NewX glass pill host", Fingerprint(
            definingClass = renderer.definingClass, returnType = "V", custom = { method, _ ->
                method.implementation?.instructions?.any { it.getReference<MethodReference>().isPill() } == true
            },
        ).scopedMatchAll()).method
        val site = requireExactlyOne("NewX glass pill call", host.instructions.let { code ->
            code.indices.filter { code[it].getReference<MethodReference>().isPill() }
        })
        val call = host.instructions[site] as? Instruction3rc
            ?: throw PatchException("NewX glass pill call is not a range invoke")
        if ((call as Instruction).opcode != Opcode.INVOKE_STATIC_RANGE) {
            throw PatchException("NewX glass pill call is not static: ${(call as Instruction).opcode}")
        }
        val types = call.getReference<MethodReference>()!!.parameterTypes.map(CharSequence::toString)
        val index = requireExactlyOne("NewX glass pill Modifier argument", types.indices.filter { types[it] == MODIFIER })
        val modifier = call.startRegister + types.take(index).sumOf { if (it == "J" || it == "D") 2 else 1 as Int }

        // The argument must be a Modifier the host built, never the screen-wide one it was handed.
        val handedIn = host.parameterTypes.indices.filter { host.parameterTypes[it].toString() == MODIFIER }
            .map { host.parameterRegister(it) }.toSet()
        var source = modifier
        for (position in site - 1 downTo 0) {
            val instruction = host.instructions[position]
            if (!instruction.opcode.setsRegister() ||
                (instruction as? OneRegisterInstruction)?.registerA != source
            ) continue
            if (!instruction.opcode.name.startsWith("move-object")) {
                source = -1
                break
            }
            source = (instruction as TwoRegisterInstruction).registerB
        }
        if (source in handedIn) throw PatchException("NewX glass pill now takes the host's screen Modifier")

        // Modifier.scale(x, y): the draw helper with this shape that returns early at 1.0.
        val scales = mutableListOf<String>()
        classDefForEach { classDef ->
            if (classDef.type.startsWith("Landroidx/compose/ui/draw/")) classDef.methods.forEach {
                if (AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == MODIFIER &&
                    it.parameterTypes.map(CharSequence::toString) == listOf(MODIFIER, "F", "F") &&
                    // Returns early when both factors are 1.0.
                    it.implementation?.instructions?.any { code ->
                        (code as? NarrowLiteralInstruction)?.narrowLiteral == 1f.toRawBits()
                    } == true
                ) {
                    scales += "${it.definingClass}->${it.name}($MODIFIER" + "FF)$MODIFIER"
                }
            }
        }
        val scale = requireExactlyOne("Compose Modifier.scale", scales)

        mutableClassDefBy(BAR).methods.single { it.name == "scale" }.addInstructions(0, """
            check-cast p0, $MODIFIER
            invoke-static { p0, p1, p2 }, $scale
            move-result-object p0
            return-object p0
        """.trimIndent())
        host.addInstructions(site, """
            invoke-static/range { v$modifier .. v$modifier }, $BAR->compact(Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v$modifier
            check-cast v$modifier, $MODIFIER
        """.trimIndent())
    }
}
