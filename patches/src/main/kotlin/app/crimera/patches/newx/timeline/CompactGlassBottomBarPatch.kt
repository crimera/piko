package app.crimera.patches.newx.timeline

import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.newx.misc.inlineactions.argumentRegister
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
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
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val BAR = "Lapp/morphe/extension/newx/timeline/CompactGlassBar;"
private const val MODIFIER = "Landroidx/compose/ui/Modifier;"

private fun Method.isModifierScale(): Boolean {
    val code = implementation?.instructions?.toList() ?: return false
    if (code.none { (it as? NarrowLiteralInstruction)?.narrowLiteral == 1f.toRawBits() }) return false
    val calls = code.indices.filter { code[it].opcode.name.startsWith("invoke") }
    val call = calls.singleOrNull() ?: return false
    val layer = code[call].getReference<MethodReference>() ?: return false
    if (code[call].opcode != Opcode.INVOKE_STATIC_RANGE && code[call].opcode != Opcode.INVOKE_STATIC) return false
    if (!layer.definingClass.startsWith("Landroidx/compose/ui/graphics/") || layer.returnType != MODIFIER) return false
    if (layer.parameterTypes.take(3).map(CharSequence::toString) != listOf(MODIFIER, "F", "F")) return false
    val flow = RegisterFlow(this)
    val own = (0..2).map { parameterRegister(it) }
    if ((0..2).any { flow.sources(call, code[call].argumentRegister(layer, it)!!) != setOf(-1 to own[it]) }) return false
    // Both axes are compared with 1.0 ...
    fun isOne(index: Int, register: Int) = flow.sources(index, register).let { sources ->
        sources.isNotEmpty() && sources.all { (at, _) ->
            at >= 0 && (code[at] as? NarrowLiteralInstruction)?.narrowLiteral == 1f.toRawBits()
        }
    }
    val compared = code.indices.filter { code[it].opcode.name.startsWith("cmp") }.mapNotNull { index ->
        val compare = code[index] as ThreeRegisterInstruction
        (1..2).singleOrNull { axis ->
            flow.sources(index, compare.registerB) == setOf(-1 to own[axis]) && isOne(index, compare.registerC)
        }
    }
    if (compared.sorted() != listOf(1, 2)) return false
    // ... and it returns either its input or exactly what the layer call made.
    val returned = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }.map { end ->
        flow.sources(end, (code[end] as OneRegisterInstruction).registerA).singleOrNull()
    }
    return returned.size == 2 && (-1 to own[0]) in returned && returned.any { it?.first == call + 1 }
}

/** The empty Modifier is the one whose then(other) is just other. */
private fun ClassDef.isEmptyModifier(): Boolean {
    if (!AccessFlags.FINAL.isSet(accessFlags) || MODIFIER !in interfaces) return false
    val then = methods.filter {
        it.returnType == MODIFIER && it.parameterTypes.map(CharSequence::toString) == listOf(MODIFIER)
    }
    // And whose foldIn(initial, operation) is just initial: it holds no elements.
    val foldIn = methods.filter {
        it.returnType == "Ljava/lang/Object;" && it.parameterTypes.map(CharSequence::toString) ==
            listOf("Ljava/lang/Object;", "Lkotlin/jvm/functions/Function2;")
    }
    fun Method.returnsRegisterFromEnd(fromEnd: Int): Boolean {
        val implementation = implementation ?: return false
        val only = implementation.instructions.singleOrNull()
        return only?.opcode == Opcode.RETURN_OBJECT &&
            (only as OneRegisterInstruction).registerA == implementation.registerCount - fromEnd
    }
    return then.isNotEmpty() && then.all { it.returnsRegisterFromEnd(1) } &&
        foldIn.isNotEmpty() && foldIn.all { it.returnsRegisterFromEnd(2) }
}

/**
 * The renderer has to hand its own Modifier to one factory, materialize that result before any
 * other, and set it on the node: the pill's outermost layout node.
 */
private fun requireAppliedToPill(renderer: Method) {
    val flow = RegisterFlow(renderer)
    val code = flow.code
    val own = renderer.parameterRegister(requireExactlyOne("NewX glass pill renderer Modifier",
        renderer.parameterTypes.indices.filter { renderer.parameterTypes[it].toString() == MODIFIER }))
    fun call(index: Int) = code[index].getReference<MethodReference>()
    fun takes(index: Int, parameter: Int, origin: Int): Boolean {
        val register = code[index].argumentRegister(call(index)!!, parameter) ?: return false
        val sources = flow.sources(index, register)
        return sources.isNotEmpty() && sources.all { it.first == origin && (origin >= 0 || it.second == own) }
    }
    val statics = code.indices.filter {
        code[it].opcode == Opcode.INVOKE_STATIC || code[it].opcode == Opcode.INVOKE_STATIC_RANGE
    }
    val factory = requireExactlyOne("NewX glass pill Modifier factory", statics.filter { index ->
        val reference = call(index)!!
        reference.returnType == MODIFIER && reference.parameterTypes.indices.any {
            reference.parameterTypes[it].toString() == MODIFIER && takes(index, it, -1)
        }
    })
    val materialize = statics.firstOrNull { index ->
        val reference = call(index)!!
        reference.returnType == MODIFIER && reference.parameterTypes.map(CharSequence::toString) ==
            listOf("Landroidx/compose/runtime/Composer;", MODIFIER)
    }
    if (materialize == null || !takes(materialize, 1, factory + 1)) {
        throw PatchException("NewX glass pill renderer does not materialize its Modifier first: $renderer")
    }
    val applied = statics.any { index ->
        val reference = call(index)!!
        reference.definingClass.startsWith("Landroidx/compose/runtime/") && reference.returnType == "V" &&
            reference.parameterTypes.map(CharSequence::toString) == listOf(
                "Landroidx/compose/runtime/Composer;", "Ljava/lang/Object;", "Lkotlin/jvm/functions/Function2;",
            ) && takes(index, 1, materialize + 1)
    }
    if (!applied) throw PatchException("NewX glass pill Modifier is not set on a node: $renderer")
}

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
        requireAppliedToPill(renderer)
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
        if (host.instructions[site].opcode != Opcode.INVOKE_STATIC_RANGE) {
            throw PatchException("NewX glass pill call is not static: ${host.instructions[site].opcode}")
        }
        val types = call.getReference<MethodReference>()!!.parameterTypes.map(CharSequence::toString)
        val index = requireExactlyOne("NewX glass pill Modifier argument", types.indices.filter { types[it] == MODIFIER })
        val modifier = call.startRegister + types.take(index).sumOf { if (it == "J" || it == "D") 2 else 1 as Int }

        // Every Modifier in the chain that reaches the pill has to start at Compose's empty Modifier,
        // and no factory along the way may be handed the host's own (screen) Modifier.
        val screenModifiers = host.parameterTypes.indices
            .filter { host.parameterTypes[it].toString() == MODIFIER }
            .map { host.parameterRegister(it) }.toSet()
        val flow = RegisterFlow(host)
        val proved = hashSetOf<Pair<Int, Int>>()
        fun requireBuiltHere(index: Int, register: Int) {
            if (!proved.add(index to register)) return
            flow.sources(index, register).forEach { (at, _) ->
                if (at < 0) throw PatchException("NewX glass pill Modifier can come from outside the host: $host")
                val source = flow.code[at]
                val field = source.getReference<FieldReference>()
                if (source.opcode == Opcode.SGET_OBJECT && field != null && field.type == field.definingClass &&
                    classDefByOrNull(field.type)?.isEmptyModifier() == true
                ) {
                    return@forEach
                }
                if (source.opcode != Opcode.MOVE_RESULT_OBJECT) {
                    throw PatchException("NewX glass pill Modifier has an unknown origin: ${source.opcode} in $host")
                }
                val invoke = flow.code[at - 1]
                val built = invoke.getReference<MethodReference>()
                    ?: throw PatchException("NewX glass pill Modifier result has no call: $host")
                val isStatic = invoke.opcode == Opcode.INVOKE_STATIC || invoke.opcode == Opcode.INVOKE_STATIC_RANGE
                if (invoke.registersUsed.any { used ->
                        flow.sources(at - 1, used).any { (from, origin) -> from < 0 && origin in screenModifiers }
                    }
                ) {
                    throw PatchException("NewX glass pill factory is handed the screen Modifier: $built")
                }
                // A call on a layout scope (BoxScope.align) has a receiver that is not part of the chain.
                val onModifier = !isStatic && (built.definingClass == MODIFIER ||
                    classDefByOrNull(built.definingClass)?.interfaces?.contains(MODIFIER) == true)
                val inputs = built.parameterTypes.indices
                    .filter { built.parameterTypes[it].toString() == MODIFIER }
                    .map { invoke.argumentRegister(built, it)!! } +
                    if (onModifier) listOf(invoke.registersUsed.first()) else emptyList()
                if (inputs.isEmpty()) throw PatchException("NewX glass pill Modifier comes from an unknown factory: $built")
                inputs.forEach { requireBuiltHere(at - 1, it) }
            }
        }
        requireBuiltHere(site, modifier)
        // The register is overwritten, so nothing later may still expect the unscaled value.
        if (modifier > 255 || !flow.isDeadAfter(site, modifier)) {
            throw PatchException("NewX glass pill Modifier register v$modifier cannot be replaced safely")
        }

        // Modifier.scale(x, y): public, hands back its input at 1.0, otherwise forwards the same
        // three values to a graphics layer and returns that Modifier.
        val scales = mutableListOf<String>()
        classDefForEach { classDef ->
            if (classDef.type.startsWith("Landroidx/compose/ui/draw/") &&
                AccessFlags.PUBLIC.isSet(classDef.accessFlags)
            ) {
                classDef.methods.filter {
                    AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags) &&
                        it.returnType == MODIFIER &&
                        it.parameterTypes.map(CharSequence::toString) == listOf(MODIFIER, "F", "F") &&
                        it.isModifierScale()
                }.forEach { scales += "${it.definingClass}->${it.name}($MODIFIER" + "FF)$MODIFIER" }
            }
        }
        val scale = requireExactlyOne("Compose Modifier.scale", scales)

        mutableClassDefBy(BAR).methods.single { it.name == "scale" }.addInstructions(0, """
            check-cast p0, $MODIFIER
            invoke-static { p0, p1, p2 }, $scale
            move-result-object p0
            return-object p0
        """.trimIndent())
        // Branches that target the call must run the scale too.
        host.insertHook(index = site, excludedRegisters = listOf(modifier), relocateBranchTargets = true) {
            invokeStatic(methodReference("$BAR->compact(Ljava/lang/Object;)Ljava/lang/Object;"), modifier)
            moveResult(modifier, "Ljava/lang/Object;")
            checkCast(modifier, MODIFIER)
        }
    }
}
