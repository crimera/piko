package app.crimera.patches.newx.timeline

import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.util.ResourceGroup
import app.morphe.util.copyResources
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

internal const val CURRENT_COMPOSE_ICON = "Lcom/x/icons/a;->x9:Lcom/x/icons/b;"
internal const val COMPOSE_ICON_TYPE = "Lcom/x/icons/b;"
internal const val COMPOSE_ICON_SELECT = "Lapp/morphe/extension/newx/timeline/ClassicComposeIcon;->select(Ljava/lang/Object;)Ljava/lang/Object;"

private val classicComposeQuillResourcePatch = patch {
    execute {
        copyResources("newx/compose", ResourceGroup("drawable", "piko_ic_vector_classic_compose.xml"))
    }
}

@Suppress("unused")
val classicComposeQuillPatch = patch(
    name = "Classic quill icon",
    description = "Use the classic quill icon for the new-post button.",
    default = false,
) {
    unsupportedOnMount(default = false)
    compatibleWith(Compatibility(name = "NewX", packageName = "com.twitter.android", apkFileType = ApkFileType.APKM,
        appIconColor = 0x000000, targets = listOf(AppTarget(version = "12.53.0-prod.01", minSdk = 32))))
    category("NewX patches")
    dependsOn(newXExtensionPatch, classicComposeQuillResourcePatch)
    newXToggle(id = "newx.appearance.classic_compose_quill", category = Categories.APPEARANCE,
        strings = settingStrings("piko_newx_classic_compose_quill"), order = 40, defaultValue = true,
        rebootApp = true)

    execute {
        // The stock composer has a full floating path and a simple floating path. Scope the
        // substitution to those call sites, not the common plus icon's static field.
        val sites = listOf("Lcom/google/firebase/b;" to "e", "Lai/x/grok/bots/cards/a40;" to "invoke")
        for ((definingClass, methodName) in sites) {
            val match = requireExactlyOne("NewX compose icon at $definingClass->$methodName",
                Fingerprint(definingClass = definingClass, name = methodName,
                    filters = listOf(fieldAccess(opcode = Opcode.SGET_OBJECT, definingClass = "Lcom/x/icons/a;",
                        name = "x9", type = COMPOSE_ICON_TYPE))).scopedMatchAll())
            val index = requireExactlyOne("NewX compose icon field", match.instructionMatches).index
            val register = (match.method.instructions[index] as? OneRegisterInstruction)?.registerA
                ?: throw PatchException("NewX compose icon register missing")
            match.method.insertHook(index = index + 1, relocateBranchTargets = false) {
                invokeStatic(methodReference(COMPOSE_ICON_SELECT), register)
                moveResult(register, COMPOSE_ICON_TYPE)
                checkCast(register, COMPOSE_ICON_TYPE)
            }
        }
    }
}
