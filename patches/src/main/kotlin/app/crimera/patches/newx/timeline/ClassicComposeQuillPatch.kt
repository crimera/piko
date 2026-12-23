package app.crimera.patches.newx.timeline

import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.settings.resolveNewXIconField
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.literal
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.registersUsed
import app.morphe.util.ResourceGroup
import app.morphe.util.copyResources
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val SELECT_ICON =
    "Lapp/morphe/extension/newx/timeline/ClassicComposeIcon;->select(Ljava/lang/Object;)Ljava/lang/Object;"

/** The floating new-post button: labelled as one, and takes the composer button's own state. */
private object FloatingComposeButtonFingerprint : Fingerprint(
    returnType = "V",
    filters = listOf(literal({ resourceId(ResourceType.STRING, "tweet_fab_item") })),
    custom = { method, _ -> method.parameterTypes.any { it.startsWith("Lcom/x/composer/fab/") } },
)

private val classicComposeQuillResourcePatch = patch {
    execute {
        copyResources("newx/compose", ResourceGroup("drawable", "piko_ic_vector_classic_compose.xml"))
    }
}

@Suppress("unused")
val classicComposeQuillPatch = patch(
    name = "NewX: Classic quill icon",
    description = "Use the classic quill icon on the floating new-post button.",
    default = false,
) {
    unsupportedOnMount(default = false)
    compatibleWith(COMPATIBILITY_NEW_X)
    category("NewX patches")
    dependsOn(newXExtensionPatch, classicComposeQuillResourcePatch)
    newXToggle(
        id = "newx.appearance.classic_compose_quill",
        category = Categories.APPEARANCE,
        strings = settingStrings(
            "piko_newx_classic_compose_quill_title",
            summary = "piko_newx_classic_compose_quill_summary",
        ),
        order = 40,
        defaultValue = true,
        rebootApp = true,
    )

    execute {
        val plus = resolveNewXIconField(drawableName = "ic_vector_plus", label = "compose")
        // The extension builds the replacement through this constructor.
        if (classDefBy(plus.type).methods.none {
                it.name == "<init>" && AccessFlags.PUBLIC.isSet(it.accessFlags) &&
                    it.parameterTypes.map(CharSequence::toString) == listOf("I")
            }
        ) {
            throw PatchException("NewX icon type no longer has a public drawable id constructor: ${plus.type}")
        }
        val button = requireExactlyOne(
            "NewX floating compose button",
            FloatingComposeButtonFingerprint.scopedMatchAll(),
        ).method
        val code = button.instructions.toList()

        val load = requireExactlyOne(
            "NewX floating compose button plus icon",
            code.indices.filter { code[it].getReference<FieldReference>()?.toString() == plus.toString() },
        )
        val loaded = (code[load] as OneRegisterInstruction).registerA
        // The one composable call that draws that value, on every path that reaches it.
        val (draw, argument) = requireExactlyOne(
            "NewX floating compose button icon call",
            code.indices.mapNotNull { index ->
                val call = code[index].getReference<MethodReference>() ?: return@mapNotNull null
                if (!code[index].opcode.name.startsWith("invoke-static")) return@mapNotNull null
                val parameters = call.parameterTypes.map(CharSequence::toString)
                val icon = parameters.indexOf(plus.type)
                if (icon < 0 || icon != parameters.lastIndexOf(plus.type)) return@mapNotNull null
                // Longs and doubles before the icon take two registers each.
                val offset = parameters.take(icon).sumOf { if (it == "J" || it == "D") 2 else 1 }
                val register = when (val instruction = code[index]) {
                    is RegisterRangeInstruction -> instruction.startRegister + offset
                    else -> instruction.registersUsed[offset]
                }
                if (!button.provesValueFromInstruction(load, loaded, index, register)) return@mapNotNull null
                index to register
            },
        )

        // Only the argument of that call changes. The shared plus icon stays stock elsewhere.
        button.insertHook(index = draw, relocateBranchTargets = true) {
            invokeStatic(methodReference(SELECT_ICON), argument)
            moveResult(argument, plus.type)
            checkCast(argument, plus.type)
        }
    }
}
