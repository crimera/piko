package app.crimera.patches.newx.timeline

import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val FORCE_GLASS_SETTING = "newx.navigation.force_glass_navigation"
private const val FORCE_GLASS_METHOD =
    "Lapp/morphe/extension/newx/misc/ForceGlassNavigation;->choose(Z)Z"

@Suppress("unused")
val forceGlassNavigationPatch = patch(
    name = "Glass bottom bar toggle",
    description = "Switch between glass and regular bottom navigation.",
    default = false,
) {
    unsupportedOnMount(default = false)
    compatibleWith(Compatibility(name = "NewX", packageName = "com.twitter.android", apkFileType = ApkFileType.APKM,
        appIconColor = 0x000000, targets = listOf(AppTarget(version = "12.53.0-prod.01", minSdk = 32))))
    category("NewX patches")
    dependsOn(newXExtensionPatch)
    newXToggle(
        id = FORCE_GLASS_SETTING,
        category = Categories.NAVIGATION,
        strings = settingStrings("piko_newx_force_glass_navigation"),
        order = 60,
        defaultValue = true,
        rebootApp = true,
    )
    execute {
        val host = requireExactlyOne("NewX main bottom-bar presentation", Fingerprint(
            definingClass = "Lcom/x/main/e0;", name = "h", returnType = "V").scopedMatchAll()).method
        val code = host.instructions
        val glass = requireExactlyOne("NewX glass bottom-bar call", code.indices.filter { i ->
            val ref = code[i].getReference<MethodReference>()
            ref?.definingClass == "Lcom/x/ui/common/glass/c;" && ref.name == "f" && ref.returnType == "V"
        })
        val regular = requireExactlyOne("NewX regular bottom-bar call", code.indices.filter { i ->
            val ref = code[i].getReference<MethodReference>()
            ref?.definingClass == "Lcom/x/ui/common/i4;" && ref.name == "a" && ref.returnType == "V" && i > glass
        })
        val branch = requireExactlyOne("NewX bottom-bar renderer split", code.indices.filter { i ->
            val instruction = code[i] as? BuilderInstruction21t ?: return@filter false
            i in (glass - 150).coerceAtLeast(0) until glass && instruction.opcode == Opcode.IF_EQZ &&
                instruction.target.location.index in glass + 1..regular
        })
        val stockBranch = code[branch] as BuilderInstruction21t
        val gate = stockBranch.registerA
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
