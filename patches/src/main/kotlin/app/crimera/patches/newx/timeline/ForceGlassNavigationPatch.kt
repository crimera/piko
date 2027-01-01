package app.crimera.patches.newx.timeline

import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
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
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val FORCE_GLASS_SETTING = "newx.experimental.force_glass_navigation"
private const val FORCE_GLASS_METHOD =
    "Lapp/morphe/extension/newx/misc/ForceGlassNavigation;->choose(Z)Z"

@Suppress("unused")
val forceGlassNavigationPatch = patch(
    name = "NewX: Glass bottom bar toggle",
    description = "Switch between glass and regular bottom navigation.",
    default = false,
) {
    unsupportedOnMount(default = false)
    compatibleWith(COMPATIBILITY_NEW_X)
    category("NewX patches")
    dependsOn(newXExtensionPatch)
    newXToggle(
        id = FORCE_GLASS_SETTING,
        category = Categories.NAVIGATION,
        strings = settingStrings(
            "piko_newx_force_glass_navigation_title",
            summary = "piko_newx_force_glass_navigation_summary",
        ),
        order = 60,
        defaultValue = true,
        rebootApp = true,
    )
    execute {
        // The glass renderer keeps its press label; R8 renames the rest, so match by shape.
        val glassHost = requireExactlyOne("NewX glass bottom-bar renderer", Fingerprint(
            definingClass = "Lcom/x/ui/common/glass/", filters = listOf(string("GlassBottomBarPress")),
        ).scopedMatchAll()).originalMethod.definingClass
        fun MethodReference?.isGlassBar() = this != null && definingClass == glassHost && returnType == "V" &&
            parameterTypes.firstOrNull()?.toString() == "Lkotlin/jvm/functions/Function3;"
        val host = requireExactlyOne("NewX main bottom-bar presentation", Fingerprint(
            definingClass = "Lcom/x/main/", returnType = "V", custom = { method, _ ->
                method.implementation?.instructions?.any { it.getReference<MethodReference>().isGlassBar() } == true
            },
        ).scopedMatchAll()).method
        val code = host.instructions
        val glass = requireExactlyOne("NewX glass bottom-bar call", code.indices.filter { i ->
            code[i].getReference<MethodReference>().isGlassBar()
        })
        val regular = requireExactlyOne("NewX regular bottom-bar call", code.indices.filter { i ->
            val ref = code[i].getReference<MethodReference>() ?: return@filter false
            val types = ref.parameterTypes.map(CharSequence::toString)
            i > glass && ref.definingClass.startsWith("Lcom/x/ui/common/") && ref.returnType == "V" &&
                types.size == 11 && types[1].startsWith("Ldev/chrisbanes/haze/") &&
                types[3] == "Landroidx/compose/ui/Modifier;" && types[9] == "Landroidx/compose/runtime/Composer;"
        })
        val branch = requireExactlyOne("NewX bottom-bar renderer split", code.indices.filter { i ->
            val instruction = code[i] as? BuilderInstruction21t ?: return@filter false
            i in (glass - 150).coerceAtLeast(0) until glass && instruction.opcode == Opcode.IF_EQZ &&
                instruction.target.location.index in glass + 1..regular
        })
        val stockBranch = code[branch] as BuilderInstruction21t
        val gate = stockBranch.registerA
        // With no handlers, the only paths out of either side are the ordinary ones checked below.
        if (host.implementation!!.tryBlocks.isNotEmpty()) {
            throw PatchException("NewX bottom-bar presentation has exception handlers: $host")
        }
        // The branch must be the split itself: one side always draws glass, the other always the regular bar.
        val flow = RegisterFlow(host)
        if (!flow.leadsOnlyTo(branch + 1, glass, regular) ||
            !flow.leadsOnlyTo(stockBranch.target.location.index, regular, glass) ||
            !flow.alwaysReaches(branch + 1, glass) ||
            !flow.alwaysReaches(stockBranch.target.location.index, regular)
        ) {
            throw PatchException("NewX bottom-bar branch does not split glass from regular: $host")
        }
        // And it must test a boolean, from a parameter, a field or a call that says so.
        val booleanParameters = host.parameterTypes.indices.filter { host.parameterTypes[it].toString() == "Z" }
            .map { host.parameterRegister(it) }.toSet()
        val origins = flow.sources(branch, gate)
        if (origins.isEmpty() || !origins.all { (at, register) ->
                when {
                    at < 0 -> register in booleanParameters
                    flow.code[at].opcode == Opcode.IGET_BOOLEAN || flow.code[at].opcode == Opcode.SGET_BOOLEAN -> true
                    flow.code[at].opcode == Opcode.MOVE_RESULT ->
                        flow.code[at - 1].getReference<MethodReference>()?.returnType == "Z"
                    else -> false
                }
            }
        ) {
            throw PatchException("NewX bottom-bar split does not test a boolean: $origins in $host")
        }
        // Change only the renderer decision, not other uses of Landing's glass or layout flags.
        var decisionRegister = -1
        val chooser = host.insertHook(index = branch, excludedRegisters = listOf(gate), relocateBranchTargets = true) {
            decisionRegister = scratchRegister(RegisterLimit.BYTE)
            invokeStatic(methodReference(FORCE_GLASS_METHOD), gate)
            moveResult(decisionRegister, "Z")
        }
        // The Compose restart callback captures the original parameter later in this method.
        // Route only this branch through the new value and leave the captured parameter intact.
        host.replaceInstruction(chooser.lastIndex + 1, BuilderInstruction21t(Opcode.IF_EQZ, decisionRegister, stockBranch.target))
    }
}
