package app.crimera.patches.newx.timeline

import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.inlineactions.parameterRegister
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction21t
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val GLASS_POST = "Lapp/morphe/extension/newx/timeline/GlassPostChrome;"
private const val GLASS_HOST = "Lcom/x/ui/common/glass/c;"
private const val GLASS_VISIBILITY = "Lcom/x/ui/common/glass/h1;"
private const val COMPOSER = "Landroidx/compose/runtime/Composer;"
private const val ACTIVE_DESTINATION = "Lcom/x/main/api/landing/f1;"

/** One common route guard, whether Reverse, the glass-only option, or both are installed. */
internal val postBottomBarPolicyPatch = patch(default = false) {
    dependsOn(newXExtensionPatch)
    execute {
        val host = requireExactlyOne("NewX bottom navigation host", Fingerprint(
            definingClass = "Lcom/x/main/e0;", name = "h", returnType = "V",
        ).scopedMatchAll()).method
        val signature = host.parameterTypes.map(CharSequence::toString)
        // Main Tabs passes the last active navigation configuration, not the selected tab enum.
        if (signature.getOrNull(25) != ACTIVE_DESTINATION || signature.getOrNull(8) != "Z") {
            throw PatchException("NewX active screen or native bottom navigation policy shifted")
        }
        val route = host.parameterRegister(25)
        val originalHide = host.parameterRegister(8)
        val code = host.instructions
        val site = requireExactlyOne("NewX native glass bottom slot", code.indices.filter { i ->
            val ref = code[i].getReference<MethodReference>()
            code[i] is Instruction3rc && ref?.definingClass == GLASS_HOST && ref.name == "f" && ref.returnType == "V"
        })
        val call = code[site] as Instruction3rc
        val parameters = call.getReference<MethodReference>()?.parameterTypes?.map(CharSequence::toString)
            ?: throw PatchException("Missing NewX native glass bottom slot")
        if (parameters.getOrNull(3) != "Z" || parameters.takeLast(2) != listOf(COMPOSER, "I")) {
            throw PatchException("NewX glass Compose inputs changed")
        }
        fun register(index: Int) = call.startRegister + parameters.take(index).fold(0) { words, type ->
            words + if (type == "J" || type == "D") 2 else 1
        }
        requireExactlyOne("NewX native glass hard suppression", (site - 18 until site).filter { i ->
            val move = code.getOrNull(i) as? TwoRegisterInstruction ?: return@filter false
            move.opcode == Opcode.MOVE_FROM16 && move.registerA == register(3) && move.registerB == originalHide
        })
        val mainTabsComposer = register(parameters.lastIndex - 1)
        // Only wrap the glass call. Leave every regular-bar instruction untouched.
        host.insertHook(index = site + 1, relocateBranchTargets = false) {
            invokeStatic(methodReference("$GLASS_POST->end()V"))
        }
        host.insertHook(index = site, excludedRegisters = listOf(route, mainTabsComposer), relocateBranchTargets = false) {
            invokeStatic(methodReference("$GLASS_POST->begin(Ljava/lang/Object;Ljava/lang/Object;)V"), route, mainTabsComposer)
        }
        val glassMatch = requireExactlyOne("NewX remembered glass visibility owner", Fingerprint(
            definingClass = GLASS_HOST, name = "f", returnType = "V",
        ).scopedMatchAll())
        val glassOrig = glassMatch.method
        val glassCode = glassOrig.instructions
        val stockHard = glassOrig.parameterRegister(3)
        val castAt = requireExactlyOne("NewX remembered glass visibility state", glassCode.indices.filter { i ->
            glassCode[i].opcode == Opcode.CHECK_CAST && glassCode[i].getReference<TypeReference>()?.type == GLASS_VISIBILITY
        })
        val behavior = (glassCode[castAt] as OneRegisterInstruction).registerA
        val progressAt = requireExactlyOne("NewX glass's native animation progress", glassCode.indices.filter { i ->
            val ref = glassCode[i].getReference<FieldReference>()
            glassCode[i].opcode == Opcode.IGET_OBJECT && ref?.definingClass == "Landroidx/compose/animation/core/f;" &&
                ref.name == "d" && ref.type == "Landroidx/compose/animation/core/p;"
        })
        val progress = (glassCode[progressAt] as TwoRegisterInstruction).registerA
        val endpoint = requireExactlyOne("NewX glass structural hidden state", (progressAt + 1 until glassCode.size).filter { i ->
            val call = glassCode[i] as? Instruction3rc ?: return@filter false
            val ref = call.getReference<MethodReference>()
            call.startRegister == stockHard && call.registerCount == 1 && ref?.definingClass == "Ljava/lang/Boolean;" && ref.name == "valueOf"
        })
        val carrier = (endpoint - 1 downTo progressAt + 1).mapNotNull { i ->
            val move = glassCode[i] as? TwoRegisterInstruction ?: return@mapNotNull null
            move.registerA.takeIf { move.opcode == Opcode.MOVE_OBJECT_FROM16 && move.registerB == behavior }
        }.firstOrNull() ?: throw PatchException("NewX glass behavior carrier shifted")
        val addresses = glassCode.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        val branches = glassCode.indices.mapNotNull { i ->
            val branch = glassCode[i] as? Instruction21t ?: return@mapNotNull null
            if (i <= endpoint || branch.opcode != Opcode.IF_NEZ || branch.registerA != stockHard) return@mapNotNull null
            val destination = addresses.binarySearch(addresses[i] + branch.codeOffset)
            if (destination <= i || destination >= glassCode.size) throw PatchException("NewX glass slot branch moved")
            i to (destination - i)
        }
        if (branches.size != 4) throw PatchException("NewX glass slot has a different structural branch count")
        // Keep the original methods, original hard-hide argument and original Compose restart
        // capture. An added endpoint condition takes exactly the native hard-hide branch.
        for ((site, branchOffset) in branches.asReversed()) {
            glassOrig.insertHook(index = site, excludedRegisters = listOf(carrier), relocateBranchTargets = true) {
                val hidden = scratchRegister(RegisterLimit.BYTE)
                invokeStatic(methodReference("$GLASS_POST->removeAtRest(Ljava/lang/Object;)Z"), carrier)
                moveResult(hidden, "Z")
                ifNez(hidden, Target.AfterOriginal(branchOffset))
            }
        }
        val boxed = glassCode.getOrNull(endpoint + 1) as? OneRegisterInstruction
            ?: throw PatchException("NewX glass native hidden boxing moved")
        if (boxed.opcode != Opcode.MOVE_RESULT_OBJECT) throw PatchException("NewX glass native hidden box missing")
        glassOrig.insertHook(index = endpoint + 2, excludedRegisters = listOf(boxed.registerA, carrier), relocateBranchTargets = false) {
            invokeStatic(methodReference("$GLASS_POST->boxHardHide(Ljava/lang/Boolean;Ljava/lang/Object;)Ljava/lang/Boolean;"), boxed.registerA, carrier)
            moveResult(boxed.registerA, "Ljava/lang/Boolean;")
        }
        val composer = glassOrig.parameterRegister(glassOrig.parameterTypes.lastIndex - 1)
        glassOrig.insertHook(index = progressAt + 1, excludedRegisters = listOf(behavior, progress), relocateBranchTargets = false) {
            invokeStatic(methodReference("$GLASS_POST->captureProgress(Ljava/lang/Object;Ljava/lang/Object;)V"), behavior, progress)
        }
        glassOrig.insertHook(index = castAt + 1, excludedRegisters = listOf(behavior, composer), relocateBranchTargets = false) {
            invokeStatic(methodReference("$GLASS_POST->bind(Ljava/lang/Object;Ljava/lang/Object;)V"), behavior, composer)
        }

        val method = requireExactlyOne("NewX live glass animation's visibility", Fingerprint(
            definingClass = GLASS_VISIBILITY, name = "a", parameters = emptyList(), returnType = "Z",
        ).scopedMatchAll()).method
        if (method.instructions.count { it.opcode == Opcode.RETURN } != 2) throw PatchException("NewX native glass visibility return changed")
        val receiver = method.implementation!!.registerCount - 1
        method.insertHook(index = 0, excludedRegisters = listOf(receiver), relocateBranchTargets = false) {
            val hidden = scratchRegister(RegisterLimit.BYTE)
            invokeStatic(methodReference("$GLASS_POST->forcedHidden(Ljava/lang/Object;)Z"), receiver)
            moveResult(hidden, "Z")
            ifEqz(hidden, Target.Original)
            constInt(hidden, 0)
            returnValue(hidden)
        }
    }
}

@Suppress("unused")
val hideGlassBarOnPostPatch = patch(
    name = "Hide glass bottom bar in posts",
    description = "Hide the glass bottom bar while viewing a post.",
    default = false,
) {
    unsupportedOnMount(default = false)
    compatibleWith(Compatibility(
        name = "NewX", packageName = "com.twitter.android", apkFileType = ApkFileType.APKM,
        appIconColor = 0x000000, targets = listOf(AppTarget(version = "12.53.0-prod.01", minSdk = 32)),
    ))
    category("NewX patches")
    dependsOn(postBottomBarPolicyPatch)
    newXToggle(
        id = "newx.navigation.hide_glass_bar_on_post",
        category = Categories.NAVIGATION,
        strings = settingStrings("piko_newx_hide_glass_bar_on_post"),
        order = 66,
        defaultValue = false,
        rebootApp = true,
    )
}
