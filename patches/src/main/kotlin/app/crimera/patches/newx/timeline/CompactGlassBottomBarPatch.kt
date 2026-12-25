package app.crimera.patches.newx.timeline

import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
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
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.value.FloatEncodedValue
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val HOST = "Lcom/x/ui/common/glass/c;"
private const val SURFACE = "Lcom/x/ui/common/glass/n0;"
private const val MOD = "Landroidx/compose/ui/Modifier;"
private const val COMPOSER = "Landroidx/compose/runtime/Composer;"
private const val FUNCTION = "Lkotlin/jvm/functions/Function1;"
private const val BRIDGE = "Lapp/morphe/extension/newx/timeline/CompactGlassPaint;"

@Suppress("unused")
val compactGlassBottomBarPatch = patch(
    name = "Compact glass navigation bar",
    description = "Make the glass pill shorter.",
    default = false,
) {
    unsupportedOnMount(default = false)
    compatibleWith(Compatibility(
        name = "NewX", packageName = "com.twitter.android", apkFileType = ApkFileType.APKM,
        appIconColor = 0x000000, targets = listOf(AppTarget(version = "12.53.0-prod.01", minSdk = 32)),
    ))
    category("NewX patches")
    dependsOn(newXExtensionPatch, compactGlassIndicatorPaintPatch)
    newXToggle(
        id = "newx.navigation.compact_navigation_bar", category = Categories.NAVIGATION,
        strings = settingStrings("piko_newx_compact_navigation_bar"),
        order = 67, defaultValue = false, rebootApp = true,
    )
    execute {
        val shell = requireExactlyOne("NewX native glass pill paint", Fingerprint(
            definingClass = HOST, name = "c", returnType = "V",
        ).scopedMatchAll())
        for ((name, stock) in listOf("a" to 56f, "b" to 62f, "c" to 4f)) {
            requireExactlyOne("NewX stock glass dimension $name", shell.classDef.staticFields.filter {
                it.name == name && it.type == "F" && (it.initialValue as? FloatEncodedValue)?.value == stock
            })
        }
        val method = shell.method
        val callSite = requireExactlyOne("NewX native glass background", method.instructions.indices.filter { i ->
            val ref = method.instructions[i].getReference<MethodReference>()
            ref?.definingClass == SURFACE && ref.name == "c" && ref.returnType == MOD
        })
        val materialize = "Landroidx/compose/ui/a;->d($COMPOSER$MOD)$MOD"
        val controls = requireExactlyOne("NewX native glass button row", (callSite + 1 until method.instructions.size).filter { i ->
            val ref = method.instructions[i].getReference<MethodReference>()
            ref?.definingClass == HOST && ref.name == "g" && method.instructions[i] is Instruction3rc
        })
        val height = requireExactlyOne("NewX outer glass shell height", (0 until callSite).filter { i ->
            method.instructions[i].getReference<MethodReference>()?.toString() ==
                "Landroidx/compose/foundation/layout/v3;->k(FFI$MOD)$MOD"
        })
        val result = method.instructions[height + 1] as? OneRegisterInstruction
            ?: throw PatchException("NewX outer glass shell modifier missing")
        val dst = result.registerA
        val outer = requireExactlyOne("NewX outer glass shell materializer", (height + 2..height + 18).filter { i ->
            val call = method.instructions.getOrNull(i) as? Instruction35c ?: return@filter false
            call.getReference<MethodReference>()?.toString() == materialize && call.registerD == dst
        })
        val composer = (method.instructions[outer] as Instruction35c).registerC
        val nativeOverlay = requireExactlyOne("NewX native glass shell sibling", (outer + 1 until callSite).filter { i ->
            val ref = method.instructions[i].getReference<MethodReference>()
            ref?.definingClass == HOST && ref.name == "e"
        })
        if (result.opcode != Opcode.MOVE_RESULT_OBJECT || dst != 0 || composer != 9 ||
            !(height < outer && outer < nativeOverlay && nativeOverlay < callSite && callSite < controls)) {
            throw PatchException("NewX outer glass shell boundary shifted")
        }
        installSplitBackdrop(shell.classDef, method, callSite, controls, composer)
        method.insertHook(outer, excludedRegisters = listOf(dst, composer), relocateBranchTargets = false) {
            val layer = scratchRegister(RegisterLimit.FOUR_BIT)
            val paint = scratchRegister(RegisterLimit.FOUR_BIT)
            invokeStatic(methodReference("$BRIDGE->centeredLayer(Ljava/lang/Object;)$FUNCTION"), composer)
            moveResult(layer, FUNCTION)
            ifEqz(layer, Target.Original)
            invokeStatic(methodReference("$BRIDGE->smallerPaint(Ljava/lang/Object;)$FUNCTION"), composer)
            moveResult(paint, FUNCTION)
            ifEqz(paint, Target.Original)
            // The old 0.88 interactive transform stays; X's painted width stays at 0.82.
            // Anchor vertical paint to the original bottom without moving the touch nodes.
            invokeStatic(methodReference("Landroidx/compose/ui/graphics/n0;->u($MOD$FUNCTION)$MOD"), dst, layer)
            moveResult(dst, MOD)
            invokeStatic(methodReference("Landroidx/compose/ui/draw/j;->f($MOD$FUNCTION)$MOD"), dst, paint)
            moveResult(dst, MOD)
        }
        val row = requireExactlyOne("NewX native glass glyph container", Fingerprint(
            definingClass = HOST, name = "g", returnType = "V",
        ).scopedMatchAll()).method
        val paintBoundary = requireExactlyOne("NewX glass glyph-only modifier boundary", row.instructions.indices.filter { i ->
            row.instructions[i].getReference<MethodReference>()?.toString() ==
                "$HOST->x($MOD" + "ZLkotlin/jvm/functions/Function0;)$MOD"
        })
        val iconModifier = row.instructions.getOrNull(paintBoundary + 1) as? OneRegisterInstruction
        val iconContent = requireExactlyOne("NewX native per-item glyph content", (paintBoundary + 2..paintBoundary + 75).filter { i ->
            row.instructions.getOrNull(i)?.getReference<MethodReference>()?.toString() ==
                "Landroidx/compose/runtime/internal/g;->invoke(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"
        })
        val item = row.instructions.getOrNull(iconContent - 1) as? TwoRegisterInstruction
        if (iconModifier?.opcode != Opcode.MOVE_RESULT_OBJECT || iconModifier.registerA != 0 ||
            item?.opcode != Opcode.MOVE_OBJECT_FROM16 || item.registerA != 3 || item.registerB != 23) {
            throw PatchException("Native glass glyph-only registers moved")
        }
        row.insertHook(paintBoundary + 2, excludedRegisters = listOf(0, 23), relocateBranchTargets = false) {
            val paint = scratchRegister(RegisterLimit.FOUR_BIT)
            move(paint, 23, "Ljava/lang/Object;")
            invokeStatic(methodReference("$BRIDGE->glyphPaint(Ljava/lang/Object;)$FUNCTION"), paint)
            moveResult(paint, FUNCTION)
            ifEqz(paint, Target.Original)
            // Ordinary icons need inverse Y scaling. Compose has its own two-color art.
            invokeStatic(methodReference("Landroidx/compose/ui/draw/j;->f($MOD$FUNCTION)$MOD"), 0, paint)
            moveResult(0, MOD)
        }
    }
}

private const val R0 = "Landroidx/compose/runtime/r0;"
private const val OBJ = "Ljava/lang/Object;"
private const val TRANSITION = "Landroidx/compose/animation/core/p;"
private const val SELECTED = "Lcom/x/navigation/cf;"
private const val SHAPE = "Landroidx/compose/ui/graphics/h1;"
private const val EMPTY_MOD_TYPE = "Landroidx/compose/ui/q;"
private const val EMPTY_MOD = "$EMPTY_MOD_TYPE->a:$EMPTY_MOD_TYPE"
private const val FN0 = "Lkotlin/jvm/functions/Function0;"
private const val FN2 = "Lkotlin/jvm/functions/Function2;"
private const val SLOT = "Landroidx/compose/runtime/saveable/m;"

private fun installSplitBackdrop(host: MutableClass, shell: MutableMethod, nativePaint: Int, row: Int, composer: Int) {
    val body = shell.instructions
    val call = body[nativePaint] as? Instruction3rc
        ?: throw PatchException("NewX glass backdrop is not a range call")
    val native = call.getReference<MethodReference>() ?: throw PatchException("NewX glass backdrop reference missing")
    val params = native.parameterTypes.map(CharSequence::toString)
    val setup = "Landroidx/compose/ui/draw/j;->b($MOD$SHAPE)$MOD"
    val nullSlot = requireExactlyOne("NewX absent optional backdrop draw", (nativePaint - 12 until nativePaint).filter { i ->
        val inst = body[i]
        inst.opcode == Opcode.CONST_16 && (inst as? OneRegisterInstruction)?.registerA == 17 &&
            (inst as? NarrowLiteralInstruction)?.narrowLiteral == 0
    })
    val indicator = requireExactlyOne("NewX separate glass indicator", (nativePaint + 1 until row).filter { i ->
        body[i].getReference<MethodReference>()?.let { it.definingClass == HOST && it.name == "d" } == true
    })
    val closeRef = "$R0->u(Z)V"
    fun closesNodeAt(index: Int): Boolean = body.getOrNull(index)?.let {
        it.getReference<MethodReference>()?.toString() == closeRef &&
            it.registersUsed == listOf(composer, 1)
    } == true
    // The close immediately after the indicator ends the accessory Box. The row is
    // still a child of the Column. Close our wrapper only after that Column ends.
    val restoreComposer = body.getOrNull(row + 1) as? TwoRegisterInstruction
    val columnClose = row + 2
    val impl = shell.implementation ?: throw PatchException("NewX glass shell missing implementation")
    val frameFlag = 28
    val frameStart = impl.registerCount - shell.parameterTypes.size
    val transition = frameStart + 1
    val selected = frameStart + 13
    val result = body[nativePaint + 1] as? OneRegisterInstruction
    if (call.opcode != Opcode.INVOKE_STATIC_RANGE || call.startRegister != 16 || call.registerCount != 12 ||
        params.size != 12 || params[0] != MOD || params[1] != FUNCTION || params[9] != COMPOSER ||
        result?.opcode != Opcode.MOVE_RESULT_OBJECT || result.registerA != 3 ||
        shell.parameterTypes.getOrNull(1)?.toString() != TRANSITION ||
        shell.parameterTypes.getOrNull(13)?.toString() != SELECTED || transition != 37 || selected != 49 ||
        (nullSlot + 1 until nativePaint).any { 17 in body[it].registersUsed } ||
        !closesNodeAt(indicator + 1) ||
        restoreComposer?.opcode != Opcode.MOVE_OBJECT_FROM16 ||
        restoreComposer.registerA != composer || restoreComposer.registerB != 16 ||
        !closesNodeAt(columnClose) || !closesNodeAt(columnClose + 1) ||
        body.getOrNull(columnClose + 2)?.opcode != Opcode.GOTO ||
        (nativePaint until body.size).any { frameFlag in body[it].registersUsed } ||
        (nativePaint + 1..nativePaint + 5).none { body[it].opcode == Opcode.SGET_OBJECT &&
            (body[it] as? OneRegisterInstruction)?.registerA == 4 }
    ) throw PatchException("NewX independent glass backdrop boundaries moved")

    val helpers = mutableListOf<MutableMethod>()
    fun helper(name: String, types: List<String>, returnType: String, locals: Int, smali: String): String {
        val definition = MutableMethod(ImmutableMethod(HOST, name,
            types.map { ImmutableMethodParameter(it, emptySet(), null) }, returnType,
            AccessFlags.PRIVATE.value or AccessFlags.STATIC.value or AccessFlags.SYNTHETIC.value,
            emptySet(), emptySet(), MutableMethodImplementation(types.size + locals)))
        definition.addInstructions(0, smali.trimIndent())
        helpers.add(definition)
        return "$HOST->$name(${types.joinToString("")})$returnType"
    }
    val box = helper("pikoGlassBackdropBox", listOf(MOD, R0, "Z"), "V", 5, """
        sget-object v0, Landroidx/compose/ui/b;->a:Landroidx/compose/ui/i;
        invoke-static {v0, p2}, Landroidx/compose/foundation/layout/u;->c(Landroidx/compose/ui/d;Z)Landroidx/compose/ui/layout/e1;
        move-result-object v0
        iget-wide v1, p1, $R0->U:J
        invoke-static {v1, v2}, Ljava/lang/Long;->hashCode(J)I
        move-result v1
        invoke-virtual {p1}, $R0->o()Landroidx/compose/runtime/internal/l;
        move-result-object v2
        invoke-static {p1, p0}, Landroidx/compose/ui/a;->d($COMPOSER$MOD)$MOD
        move-result-object v3
        invoke-virtual {p1}, $R0->r0()V
        iget-boolean v4, p1, $R0->T:Z
        if-eqz v4, :reuse
        sget-object v4, Landroidx/compose/ui/node/i0;->U:Landroidx/compose/material3/ub;
        invoke-virtual {p1, v4}, $R0->n($FN0)V
        goto :update
        :reuse
        invoke-virtual {p1}, $R0->B0()V
        :update
        sget-object v4, Landroidx/compose/ui/node/e;->f:$SLOT
        invoke-static {p1, v0, v4}, Landroidx/compose/runtime/i;->I($COMPOSER$OBJ$FN2)V
        sget-object v4, Landroidx/compose/ui/node/e;->e:$SLOT
        invoke-static {p1, v2, v4}, Landroidx/compose/runtime/i;->I($COMPOSER$OBJ$FN2)V
        sget-object v4, Landroidx/compose/ui/node/e;->i:$SLOT
        invoke-static {v1, p1, v4, p1}, Lads_mobile_sdk/cj;->u(I$R0$SLOT$R0)V
        sget-object v4, Landroidx/compose/ui/node/e;->c:$SLOT
        invoke-static {p1, v3, v4}, Landroidx/compose/runtime/i;->I($COMPOSER$OBJ$FN2)V
        return-void
    """)
    val open = helper("pikoGlassBackdropOpen", params, MOD, 4, """
        move-object/from16 v0, p9
        check-cast v0, $R0
        if-eqz p1, :combined
        const v1, 0x39109cb2
        invoke-virtual {v0, v1}, $R0->n0(I)V
        # The unscaled wrapper takes the Column's exact size and carries the existing cutout once.
        const/4 v1, 1
        invoke-static {p0, v0, v1}, $box
        sget-object v1, Landroidx/compose/foundation/layout/z;->a:Landroidx/compose/foundation/layout/z;
        sget-object v2, $EMPTY_MOD
        invoke-virtual {v1, v2}, Landroidx/compose/foundation/layout/z;->b($MOD)$MOD
        move-result-object v1
        # Before the renderer's own native shadow/clip, so the backdrop clip scales with it.
        invoke-static {v1, p1}, Landroidx/compose/ui/draw/j;->f($MOD$FUNCTION)$MOD
        move-result-object p0
        const/4 p1, 0
        invoke-static/range {p0 .. p11}, $native
        move-result-object v1
        const/4 v2, 0
        invoke-static {v1, v0, v2}, $box
        const/4 v2, 1
        invoke-virtual {v0, v2}, $closeRef
        # The original Column keeps its baseline rounded clip and both stock children.
        sget-object v1, $EMPTY_MOD
        invoke-static {v1, p6}, $setup
        move-result-object v1
        return-object v1
        :combined
        const v1, 0x39109cb3
        invoke-virtual {v0, v1}, $R0->n0(I)V
        invoke-static/range {p0 .. p11}, $native
        move-result-object v1
        return-object v1
    """)
    val end = helper("pikoGlassBackdropClose", listOf(R0, FUNCTION), "V", 1, """
        if-eqz p1, :group
        const/4 v0, 1
        invoke-virtual {p0, v0}, $closeRef
        :group
        const/4 v0, 0
        invoke-virtual {p0, v0}, $closeRef
        return-void
    """)
    // Detached edits can resolve the writer-facing view before helpers are added.
    // Make all three definitions visible to both lookups and the DEX writer.
    val indexed = host.methods
    val direct = host.directMethods
    if (host.type != HOST || helpers.distinct().size != 3 ||
        helpers.any { it in indexed || it in direct || it in host.virtualMethods }
    ) throw PatchException("NewX glass backdrop helpers already exist or moved")
    helpers.forEach { helper ->
        if (!indexed.add(helper) || !direct.add(helper) ||
            indexed.count { it === helper } != 1 || direct.count { it === helper } != 1
        ) throw PatchException("NewX glass backdrop helper is not registered for DEX emission")
    }
    shell.addInstructions(columnClose + 1, """
        move-object/from16 v2, v$frameFlag
        invoke-static {v$composer, v2}, $end
    """.trimIndent())
    impl.replaceInstruction(nativePaint, BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE, call.startRegister,
        call.registerCount, ImmutableMethodReference(HOST, "pikoGlassBackdropOpen", params, MOD)))
    check(open == "$HOST->pikoGlassBackdropOpen(${params.joinToString("")})$MOD")
    shell.addInstructions(nativePaint, """
        move-object/from16 v3, v$transition
        move-object/from16 v4, v$selected
        invoke-static {v$composer, v3, v4}, $BRIDGE->splitBackdropPaint($OBJ$OBJ$OBJ)$FUNCTION
        move-result-object v$frameFlag
        move-object/from16 v17, v$frameFlag
    """.trimIndent())
}
