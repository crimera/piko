package app.crimera.patches.newx.timeline

import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.misc.inlineactions.argumentRegister
import app.crimera.patches.newx.misc.inlineactions.parameterRegister
import app.crimera.patches.newx.models.fieldForToStringLabel
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.SettingsRegistrationState
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val POLICY = "Lapp/morphe/extension/newx/timeline/PostBottomBarPolicy;"
private const val COMPOSER = "Landroidx/compose/runtime/Composer;"

/** Widths of the registers taken by the parameters before [index]. */
private fun List<String>.wordsBefore(index: Int) = take(index).sumOf { if (it == "J" || it == "D") 2 else 1 as Int }

@Suppress("unused")
val hideGlassBarOnPostPatch = patch(
    name = "NewX: Hide glass bottom bar in posts",
    description = "Hide the glass bottom bar while viewing a post.",
    default = false,
) {
    unsupportedOnMount(default = false)
    compatibleWith(COMPATIBILITY_NEW_X)
    category("NewX patches")
    dependsOn(newXExtensionPatch)
    newXToggle(
        id = "newx.experimental.hide_glass_bar_on_post",
        category = Categories.NAVIGATION,
        strings = settingStrings(
            "piko_newx_hide_glass_bar_on_post_title",
            summary = "piko_newx_hide_glass_bar_on_post_summary",
        ),
        order = 66,
        defaultValue = false,
        rebootApp = true,
    )

    execute {
        // R8 renames these classes on every build; the strings they carry stay.
        fun typeWith(label: String, text: String, filter: (ClassDef) -> Boolean = { true }) = requireExactlyOne(
            label,
            Fingerprint(definingClass = "Lcom/x/", filters = listOf(string(text)),
                custom = { _, classDef -> filter(classDef) }).scopedMatchAll(),
        ).originalMethod.definingClass

        val glassHost = typeWith("NewX glass bottom-bar renderer", "GlassBottomBarPress")
        val activeScreen = typeWith("NewX active screen", "SideColumnScreen(destination=")
        val postDestination = typeWith("NewX post destination", "https://x.com/i/status/") {
            it.type.startsWith("Lcom/x/navigation/") && AccessFlags.ABSTRACT.isSet(it.accessFlags)
        }
        val destinationField = requireExactlyOne("NewX active screen description", classDefBy(activeScreen)
            .methods.filter { it.name == "toString" && it.parameterTypes.isEmpty() })
            .fieldForToStringLabel("SideColumnScreen(destination=").name

        // The runtime test is isInstance on the abstract post destination, so know what that covers:
        // exactly the two final routes that open one post.
        val postRoutes = mutableListOf<ClassDef>()
        classDefForEach { if (it.superclass == postDestination) postRoutes += it }
        val routeLabels = listOf("FromId(postId=", "FromPostResult(")
        // Each label has to name its own class, so the two routes are two distinct subclasses.
        val labelled = routeLabels.map { label ->
            postRoutes.singleOrNull { route ->
                route.methods.filter { it.name == "toString" && it.parameterTypes.isEmpty() }.any { method ->
                    method.implementation?.instructions?.any {
                        it.getReference<StringReference>()?.string?.contains(label) == true
                    } == true
                }
            }
        }
        val coversOpenedPostsOnly = postRoutes.size == routeLabels.size &&
            postRoutes.all { AccessFlags.FINAL.isSet(it.accessFlags) } &&
            labelled.filterNotNull().distinct().size == routeLabels.size
        if (!coversOpenedPostsOnly) {
            throw PatchException("NewX post destination has unexpected routes: ${postRoutes.map { it.type }}")
        }

        fun MethodReference?.isGlassBar() = this != null && definingClass == glassHost && returnType == "V" &&
            parameterTypes.firstOrNull()?.toString() == "Lkotlin/jvm/functions/Function3;"
        val host = requireExactlyOne("NewX bottom navigation host", Fingerprint(
            definingClass = "Lcom/x/main/", returnType = "V", custom = { method, _ ->
                method.implementation?.instructions?.any { it.getReference<MethodReference>().isGlassBar() } == true
            },
        ).scopedMatchAll()).method
        val signature = host.parameterTypes.map(CharSequence::toString)
        // Main tabs passes the screen that is currently on top, not the selected tab.
        val screen = host.parameterRegister(requireExactlyOne("NewX active screen parameter",
            signature.indices.filter { signature[it] == activeScreen }))
        val flags = signature.indices.filter { signature[it] == "Z" }.map { host.parameterRegister(it) }.toSet()

        // The glass bar's fourth argument is one of the host's own flags: whether the bar is hidden.
        val code = host.instructions
        val flow = RegisterFlow(host)
        val site = requireExactlyOne("NewX glass bottom-bar call", code.indices.filter { index ->
            val call = code[index] as? Instruction3rc ?: return@filter false
            val reference = call.getReference<MethodReference>()
            if (reference == null || !reference.isGlassBar()) return@filter false
            val parameters = reference.parameterTypes.map(CharSequence::toString)
            if (parameters.getOrNull(3) != "Z" || parameters.takeLast(2) != listOf(COMPOSER, "I")) return@filter false
            val argument = call.startRegister + parameters.wordsBefore(3)
            // Whatever path leads here, the argument is one and the same untouched flag parameter.
            val sources = flow.sources(index, argument)
            sources.size == 1 && sources.single().let { (at, register) -> at == -1 && register in flags }
        })
        val call = code[site] as Instruction3rc
        val parameters = call.getReference<MethodReference>()!!.parameterTypes.map(CharSequence::toString)
        val hidden = call.startRegister + parameters.wordsBefore(3)
        val changed = call.startRegister + parameters.wordsBefore(parameters.lastIndex)
        if (code[site].opcode != Opcode.INVOKE_STATIC_RANGE) {
            throw PatchException("NewX glass bottom-bar call is not static: ${code[site].opcode}")
        }
        if (flow.sources(site, screen) != setOf(-1 to screen)) {
            throw PatchException("NewX active screen parameter is overwritten before the glass bar: $host")
        }
        // Leaving a post has to run this host again. It compares the screen it was given with the
        // last one, so a different screen cannot be skipped.
        val compared = code.indices.any { index ->
            val reference = code[index].getReference<MethodReference>() ?: return@any false
            code[index].opcode == Opcode.INVOKE_VIRTUAL && reference.returnType == "Z" &&
                reference.definingClass.startsWith("Landroidx/compose/runtime/") &&
                reference.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;") &&
                flow.sources(index, code[index].argumentRegister(reference, 0)!!) == setOf(-1 to screen)
        }
        if (!compared) {
            throw PatchException("NewX bottom navigation host does not recompose on a screen change: $host")
        }
        // Both arguments are replaced in place, so nothing after the call may still read them.
        if (!flow.isDeadAfter(site, hidden) || !flow.isDeadAfter(site, changed)) {
            throw PatchException("NewX glass bottom-bar argument registers are read again: $host")
        }

        // Only this call's copy of the flag changes. The host's own parameter stays stock.
        host.insertHook(index = site, excludedRegisters = listOf(screen, hidden, changed), relocateBranchTargets = true) {
            invokeStatic(methodReference("$POLICY->noteScreen(Ljava/lang/Object;)V"), screen)
            invokeStatic(methodReference("$POLICY->hidden(Z)Z"), hidden)
            moveResult(hidden, "Z")
            invokeStatic(methodReference("$POLICY->recheckHidden(I)I"), changed)
            moveResult(changed, "I")
        }

        SettingsRegistrationState.inject {
            val first = scratchRegister(RegisterLimit.FOUR_BIT)
            val second = scratchRegister(RegisterLimit.FOUR_BIT)
            val third = scratchRegister(RegisterLimit.FOUR_BIT)
            constClass(first, activeScreen)
            constString(second, destinationField)
            constClass(third, postDestination)
            invokeStatic(
                methodReference("$POLICY->registerPostRoute(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/Class;)V"),
                first, second, third,
            )
        }
    }
}
