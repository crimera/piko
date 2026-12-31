package app.crimera.patches.newx.misc.drawer

import app.crimera.patches.newx.misc.inlineactions.nextUseOf
import com.android.tools.smali.dexlib2.iface.ClassDef
import app.crimera.patches.common.scopedMatchAllOrNull
import app.morphe.patcher.literal
import app.morphe.patcher.Fingerprint
import app.crimera.patches.common.destinationRegisterOrNull
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.misc.inlineactions.parameterRegister
import app.crimera.patches.newx.misc.inlineactions.provesParameterValue
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstructionOnSourcePaths
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstructions
import app.crimera.patches.newx.models.resolveMutableMethodOwner
import app.crimera.patches.newx.models.resolveNewXIconDescriptor
import app.crimera.patches.newx.models.toSmaliDescriptor
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Format
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
private const val INTRINSICS_ARE_EQUAL =
    "Lkotlin/jvm/internal/Intrinsics;->areEqual(Ljava/lang/Object;Ljava/lang/Object;)Z"
private const val PROFILE_TITLE_RESOURCE = "drawer_profile_title"
private const val SETTINGS_TITLE_RESOURCE = "drawer_settings_title"

/** One item class dispatched by the title and icon mappers. */
internal data class DrawerItemBranch(
    val itemType: String,
    /** String resources the title mapper loads directly for this item. */
    val titleResourceIds: List<Int>,
    /** String resources loaded through a nested mapper (the item wraps another model). */
    val nestedTitleResourceIds: List<Int>,
    /** Static icon field returned by the icon mapper, or null for icon-less/dynamic icons. */
    val iconField: FieldReference?,
)

/** A call to a single-title, single-icon, single-click renderer whose icon is an item's icon. */
internal data class DrawerItemRowCall(
    val method: MethodReference,
    /** Ordinal of this call among calls to [renderer] in [method]; stable across insertions. */
    val rendererCallOrdinal: Int,
    val renderer: MethodReference,
)

internal data class DrawerItemModel(
    val ownerClass: String,
    val iconType: String,
    val branches: List<DrawerItemBranch>,
    /** Per-item renderer of the menu list: receives the item, the mapped title, and the click. */
    val itemRenderer: MethodReference,
    val itemParameterIndex: Int,
    val clickParameterIndex: Int,
    /** Renderers that receive a mapped item title as their only String parameter. */
    val titledRenderers: List<MethodReference>,
    /** Title/icon/click renderer calls whose icon is the icon mapper's result. */
    val anchorRowCalls: List<DrawerItemRowCall>,
) {
    /** All item branches that load [resourceId] directly. */
    fun branchesWithTitle(resourceId: Int): List<DrawerItemBranch> =
        branches.filter { resourceId in it.titleResourceIds }

    fun branchesWithNestedTitle(resourceId: Int): List<DrawerItemBranch> =
        branches.filter { resourceId in it.nestedTitleResourceIds }

    /** The icon field of the single item whose title mapper branch loads [resourceId]. */
    fun uniqueIconFieldForTitle(resourceId: Int, label: String): FieldReference {
        val branch =
            branchesWithTitle(resourceId).singleOrNull()
                ?: throw PatchException(
                    "Expected one NewX drawer item for $label, found " +
                        branchesWithTitle(resourceId).joinToString { it.itemType },
                )
        val iconField =
            branch.iconField
                ?: throw PatchException("NewX drawer item ${branch.itemType} for $label has no static icon")
        requireUniqueIconBranch(iconField, label)
        return iconField
    }

    /** Runtime icon gating is only sound when exactly one item maps to the icon field. */
    fun requireUniqueIconBranch(iconField: FieldReference, label: String) {
        val owners = branches.filter { it.iconField?.toString() == iconField.toString() }
        if (owners.size != 1) {
            throw PatchException(
                "NewX drawer icon $iconField for $label must belong to exactly one item, found " +
                    owners.joinToString { it.itemType }.ifEmpty { "none" },
            )
        }
    }
}

/** Resolves the drawer item model and fails closed when no item title mapper is present. */
internal fun requireDrawerItemModel(): DrawerItemModel {
    val profileTitleId = resourceId(ResourceType.STRING, PROFILE_TITLE_RESOURCE).toInt()
    val settingsTitleId = resourceId(ResourceType.STRING, SETTINGS_TITLE_RESOURCE).toInt()
    val iconType = resolveNewXIconDescriptor()
    // The title mapper names the package that holds the drawer composables in this release.
    val titleMapper =
        requireExactlyOne(
            "NewX drawer item title mapper",
            Fingerprint(
                returnType = STRING_DESCRIPTOR,
                filters = listOf(literal(profileTitleId)),
                // The large-screen rail also titles Profile, but only the drawer has a settings item.
                custom = { method, _ ->
                    method.isDrawerTitleMapper() && method.code().any { it.narrowLiteralOrNull() == settingsTitleId }
                },
            ).scopedMatchAllOrNull().orEmpty(),
        ) { it.originalMethod.toSmaliDescriptor() }
    val drawerScope = titleMapper.originalClassDef.type.substringBeforeLast('/') + "/"
    val drawerClasses = buildList { classDefForEach { if (it.type.startsWith(drawerScope)) add(it) } }
    return resolveDrawerItemModel(iconType, drawerScope, drawerClasses, titleMapper.originalMethod, profileTitleId)
}

private fun Method.isDrawerTitleMapper(): Boolean =
    isStaticMethod() &&
        parameterDescriptors().count { it == COMPOSER_DESCRIPTOR } == 1

private fun resolveDrawerItemModel(
    iconType: String,
    drawerScope: String,
    drawerClasses: List<com.android.tools.smali.dexlib2.iface.ClassDef>,
    titleMapper: Method,
    profileTitleId: Int,
): DrawerItemModel {
    val stringNamespace = profileTitleId ushr 16
    val drawerMethods = drawerClasses.flatMap { classDef -> classDef.methods.map { classDef to it } }
    val methodsByDescriptor = drawerMethods.map { it.second }.associateBy { it.toSmaliDescriptor() }

    val ownerClassDef = drawerClasses.single { it.type == titleMapper.definingClass }
    val titleItemIndex =
        titleMapper.dispatchedItemParameterIndex()
            ?: throw PatchException("NewX drawer item title mapper dispatches on no item: ${titleMapper.toSmaliDescriptor()}")
    val itemBaseType = titleMapper.parameterDescriptors()[titleItemIndex]

    val iconMappers =
        ownerClassDef.methods.filter { method ->
            method.isStaticMethod() &&
                method.returnType == iconType &&
                method.parameterDescriptors().count { it == itemBaseType } == 1
        }
    val iconMapper = requireExactlyOne("NewX drawer item icon mapper in ${ownerClassDef.type}", iconMappers)

    val iconItemIndex = iconMapper.parameterDescriptors().indexOf(itemBaseType)

    val titleBranches = parseItemBranches(titleMapper, titleItemIndex)
    val iconBranches = parseItemBranches(iconMapper, iconItemIndex)
    val nestedMappers =
        ownerClassDef.methods.filter { method ->
            method.isStaticMethod() &&
                method.returnType == STRING_DESCRIPTOR &&
                method.parameterTypes.any { it.toString() == COMPOSER_DESCRIPTOR } &&
                method.toSmaliDescriptor() != titleMapper.toSmaliDescriptor()
        }.associateBy { it.toSmaliDescriptor() }

    val itemTypes = (titleBranches.keys + iconBranches.keys).distinct()
    val branches =
        itemTypes.map { itemType ->
            val titleCode = titleBranches[itemType].orEmpty()
            val direct =
                titleCode.mapNotNull { it.narrowLiteralOrNull() }
                    .filter { it ushr 16 == stringNamespace }
                    .distinct()
            val nested =
                titleCode.mapNotNull { instruction ->
                    if (!instruction.isStaticInvoke()) return@mapNotNull null
                    nestedMappers[instruction.getReference<MethodReference>()?.toSmaliDescriptor()]
                }.flatMap { nestedMapper ->
                    nestedMapper.code().mapNotNull { it.narrowLiteralOrNull() }
                        .filter { it ushr 16 == stringNamespace }
                }.distinct()
            val icons =
                iconBranches[itemType].orEmpty().mapNotNull { instruction ->
                    if (instruction.opcode != Opcode.SGET_OBJECT) return@mapNotNull null
                    instruction.getReference<FieldReference>()
                        ?.takeIf { it.type == iconType }
                }.distinctBy(FieldReference::toString)
            if (icons.size > 1) {
                throw PatchException(
                    "NewX drawer item $itemType maps to several icons: ${icons.joinToString()}",
                )
            }
            DrawerItemBranch(itemType, direct, nested, icons.singleOrNull())
        }
    if (branches.none { profileTitleId in it.titleResourceIds }) {
        throw PatchException("NewX drawer item title mapper has no branch loading $PROFILE_TITLE_RESOURCE")
    }

    val titleMapperRef = titleMapper.toImmutableReference()
    val iconMapperRef = iconMapper.toImmutableReference()

    // TITLED RENDERERS: every static call that receives the mapped title as a String argument.
    val titledCalls =
        drawerMethods.flatMap { (_, method) ->
            val layout = CodeLayout(method.code())
            val code = layout.instructions
            code.indices.flatMap { index ->
                val instruction = code[index]
                if (!instruction.isStaticInvoke()) return@flatMap emptyList()
                if (instruction.getReference<MethodReference>()?.toSmaliDescriptor() != titleMapperRef.toSmaliDescriptor()) {
                    return@flatMap emptyList()
                }
                val result = code.getOrNull(index + 1)
                    ?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction
                    ?: return@flatMap emptyList()
                layout.forwardStringArgumentCallees(method, index + 1, result.registerA)
            }
        }.distinctBy { it.toSmaliDescriptor() }
            .filter { callee ->
                callee.definingClass.startsWith(drawerScope) &&
                    callee.returnType == "V" &&
                    callee.parameterTypes.count { it.toString() == STRING_DESCRIPTOR } == 1
            }
    if (titledCalls.isEmpty()) {
        throw PatchException("NewX drawer item title mapper result reaches no row renderer")
    }

    // ITEM RENDERER: forwards one parameter to the icon mapper and its title to a row renderer.
    data class ItemRendererCandidate(
        val method: MethodReference,
        val itemParameterIndex: Int,
        val clickParameterIndex: Int,
        val innerRenderers: List<MethodReference>,
    )
    val itemRendererCandidates =
        titledCalls.mapNotNull { callee ->
            val method = methodsByDescriptor[callee.toSmaliDescriptor()] ?: return@mapNotNull null
            val layout = CodeLayout(method.code())
            val code = layout.instructions
            val titleParameterIndex = callee.parameterDescriptorList().indexOf(STRING_DESCRIPTOR)
            val itemParameterIndices =
                code.indices.mapNotNull { index ->
                    val instruction = code[index]
                    if (!instruction.isStaticInvoke()) return@mapNotNull null
                    if (instruction.getReference<MethodReference>()?.toSmaliDescriptor() != iconMapperRef.toSmaliDescriptor()) {
                        return@mapNotNull null
                    }
                    val itemRegister = instruction.argumentRegisters(iconMapperRef)?.get(iconItemIndex)
                        ?: return@mapNotNull null
                    val source = layout.traceObjectSource(index, itemRegister, method)
                    (source as? ObjectSource.Parameter)?.index
                }.distinct()
            val itemParameterIndex =
                requireAtMostOne("NewX drawer item parameter for $callee", itemParameterIndices) ?: return@mapNotNull null

            val innerCalls =
                code.indices.mapNotNull { index ->
                    val instruction = code[index]
                    if (!instruction.isStaticInvoke()) return@mapNotNull null
                    val renderer = instruction.getReference<MethodReference>() ?: return@mapNotNull null
                    if (!renderer.definingClass.startsWith(drawerScope) || renderer.returnType != "V") {
                        return@mapNotNull null
                    }
                    val rendererParameters = renderer.parameterDescriptorList()
                    val titleSlot = rendererParameters.indexOf(STRING_DESCRIPTOR)
                    if (titleSlot < 0 || rendererParameters.count { it == STRING_DESCRIPTOR } != 1) {
                        return@mapNotNull null
                    }
                    val argumentRegisters = instruction.argumentRegisters(renderer) ?: return@mapNotNull null
                    val titleSource =
                        layout.traceObjectSource(index, argumentRegisters[titleSlot], method)
                    if ((titleSource as? ObjectSource.Parameter)?.index != titleParameterIndex) {
                        return@mapNotNull null
                    }
                    Triple(index, renderer, argumentRegisters)
                }
            if (innerCalls.isEmpty()) return@mapNotNull null
            val clickParameterIndices =
                innerCalls.mapNotNull { (index, renderer, argumentRegisters) ->
                    val rendererParameters = renderer.parameterDescriptorList()
                    val clickSlot = rendererParameters.indexOf(FUNCTION0_DESCRIPTOR)
                    if (clickSlot < 0 || rendererParameters.count { it == FUNCTION0_DESCRIPTOR } != 1) {
                        return@mapNotNull null
                    }
                    (layout.traceObjectSource(index, argumentRegisters[clickSlot], method) as? ObjectSource.Parameter)
                        ?.index
                }.distinct()
            val clickParameterIndex =
                requireAtMostOne("NewX drawer click parameter for $callee", clickParameterIndices) ?: return@mapNotNull null
            ItemRendererCandidate(
                method = callee,
                itemParameterIndex = itemParameterIndex,
                clickParameterIndex = clickParameterIndex,
                innerRenderers = innerCalls.map { it.second }.distinctBy { it.toSmaliDescriptor() },
            )
        }
    val itemRenderer =
        itemRendererCandidates.singleOrNull()
            ?: throw PatchException(
                "Expected one NewX drawer item renderer, found " +
                    itemRendererCandidates.joinToString { it.method.toSmaliDescriptor() }.ifEmpty { "none" } +
                    "; titled renderers: " + titledCalls.joinToString { it.toSmaliDescriptor() },
            )
    if (callerParameterType(itemRenderer.method, itemRenderer.itemParameterIndex)
            .let { it == STRING_DESCRIPTOR || it == FUNCTION0_DESCRIPTOR || it == COMPOSER_DESCRIPTOR }
    ) {
        throw PatchException("NewX drawer item renderer item parameter has an unexpected type: ${itemRenderer.method}")
    }
    if (callerParameterType(itemRenderer.method, itemRenderer.clickParameterIndex) != FUNCTION0_DESCRIPTOR) {
        throw PatchException("NewX drawer item renderer click parameter is not a Function0: ${itemRenderer.method}")
    }

    // The item renderer itself is not guarded: navigation captures its click at entry, and its
    // inner row renderers receive the same title and are guarded instead.
    val titledRenderers =
        (titledCalls.filter { it.toSmaliDescriptor() != itemRenderer.method.toSmaliDescriptor() } + itemRenderer.innerRenderers)
            .distinctBy { it.toSmaliDescriptor() }

    // ANCHOR ROWS: title/icon/click renderer calls whose icon is the icon mapper's result.
    val iconMapperDescriptor = iconMapperRef.toSmaliDescriptor()
    val unanchoredIconMapperMethods = mutableListOf<String>()
    val anchorRowCalls =
        drawerMethods.flatMap { (_, method) ->
            val layout = CodeLayout(method.code())
            val code = layout.instructions
            val ordinals = mutableMapOf<String, Int>()
            var callsIconMapper = false
            var hasSnapshotRowRangeCall = false
            val methodAnchors =
                code.indices.mapNotNull { index ->
                    val instruction = code[index]
                    if (!instruction.isStaticInvoke()) return@mapNotNull null
                    val renderer = instruction.getReference<MethodReference>() ?: return@mapNotNull null
                    if (renderer.toSmaliDescriptor() == iconMapperDescriptor) {
                        callsIconMapper = true
                    }
                    val ordinal = ordinals.getOrDefault(renderer.toSmaliDescriptor(), 0)
                    ordinals[renderer.toSmaliDescriptor()] = ordinal + 1
                    if (!renderer.isSnapshotRowRenderer(iconType)) return@mapNotNull null
                    if (instruction !is Instruction3rc || instruction.registerCount != renderer.parameterTypes.size) {
                        return@mapNotNull null
                    }
                    hasSnapshotRowRangeCall = true
                    val iconSlot = renderer.parameterDescriptorList().indexOf(iconType)
                    val source = layout.traceObjectSource(index, instruction.startRegister + iconSlot, method)
                    val sourceCall = (source as? ObjectSource.Result)?.let { code[it.invokeIndex] }
                        ?: return@mapNotNull null
                    if (sourceCall.getReference<MethodReference>()?.toSmaliDescriptor() != iconMapperDescriptor) {
                        return@mapNotNull null
                    }
                    DrawerItemRowCall(method.toImmutableReference(), ordinal, renderer.toImmutableReference())
                }
            if (callsIconMapper && hasSnapshotRowRangeCall && methodAnchors.isEmpty()) {
                unanchoredIconMapperMethods += method.toSmaliDescriptor()
            }
            methodAnchors
        }
    if (unanchoredIconMapperMethods.isNotEmpty()) {
        throw PatchException(
            "NewX drawer method(s) call item icon mapper $iconMapperDescriptor and a snapshot row renderer " +
                "without a proven anchor row: ${unanchoredIconMapperMethods.joinToString()}",
        )
    }
    if (anchorRowCalls.isEmpty()) {
        throw PatchException("NewX drawer has no title/icon/click row fed by the item icon mapper")
    }

    return DrawerItemModel(
        ownerClass = ownerClassDef.type,
        iconType = iconType,
        branches = branches,
        itemRenderer = itemRenderer.method.toImmutableReference(),
        itemParameterIndex = itemRenderer.itemParameterIndex,
        clickParameterIndex = itemRenderer.clickParameterIndex,
        titledRenderers = titledRenderers.map { it.toImmutableReference() },
        anchorRowCalls = anchorRowCalls,
    )
}

/** Resolves the mutable method for a reference resolved from read-only class definitions. */
internal fun MethodReference.mutableMethod(): MutableMethod =
    resolveMutableMethodOwner("mutable NewX drawer method ${toSmaliDescriptor()}").second

/** Index of the [DrawerItemRowCall] in the current (possibly already patched) instructions. */
internal fun MutableMethod.currentIndexOf(call: DrawerItemRowCall): Int {
    val indices =
        instructions.withIndex().filter { (_, instruction) ->
            instruction.isStaticInvoke() &&
                instruction.getReference<MethodReference>()?.toSmaliDescriptor() == call.renderer.toSmaliDescriptor()
        }.map { it.index }
    return indices.getOrNull(call.rendererCallOrdinal)
        ?: throw PatchException("NewX drawer anchor row call disappeared: ${call.method.toSmaliDescriptor()}")
}

/** Class name as returned by Class.getName() for a type descriptor. */
internal fun String.toJavaClassName(): String = removePrefix("L").removeSuffix(";").replace('/', '.')

/** Single title, icon, click and Composer renderer without wide parameters. */
internal fun MethodReference.isSnapshotRowRenderer(iconType: String): Boolean {
    val parameters = parameterTypes.map(CharSequence::toString)
    return returnType == "V" &&
        parameters.count { it == STRING_DESCRIPTOR } == 1 &&
        parameters.count { it == iconType } == 1 &&
        parameters.count { it == FUNCTION0_DESCRIPTOR } == 1 &&
        parameters.count { it == COMPOSER_DESCRIPTOR } == 1 &&
        parameters.none { it == "J" || it == "D" }
}

private sealed interface ObjectSource {
    data class Parameter(val index: Int) : ObjectSource
    data class Result(val invokeIndex: Int) : ObjectSource
    data object Other : ObjectSource
}

private fun Method.isStaticMethod(): Boolean = AccessFlags.STATIC.isSet(accessFlags)

/**
 * The one reference parameter a mapper dispatches on by class or singleton, or null when it dispatches
 * on none. Position, arity and other reference parameters (a Modifier, a lambda) are not part of the
 * contract: Compose lowering adds and drops them across releases.
 */
private fun Method.dispatchedItemParameterIndex(): Int? {
    val parameters = parameterDescriptors()
    val layout = CodeLayout(code())
    return requireAtMostOne(
        "NewX drawer item parameter in ${toSmaliDescriptor()}",
        parameters.indices.filter { index ->
            parameters[index].startsWith("L") &&
                parameters[index] != COMPOSER_DESCRIPTOR &&
                itemBranchStarts(this, layout, index).isNotEmpty()
        },
    ) { "$it: ${parameters[it]}" }
}

private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

private fun MethodReference.toImmutableReference(): MethodReference =
    ImmutableMethodReference(definingClass, name, parameterTypes.map(CharSequence::toString), returnType)

/** Parameter descriptors as Strings; dexlib2 exposes them as CharSequence, which `==` does not match. */
private fun MethodReference.parameterDescriptorList(): List<String> = parameterTypes.map(CharSequence::toString)

private fun MethodReference.parameterIndices(type: String): List<Int> =
    parameterDescriptorList().indices.filter { parameterDescriptorList()[it] == type }

private fun callerParameterType(method: MethodReference, index: Int): String =
    method.parameterTypes[index].toString()

private fun Instruction.isStaticInvoke(): Boolean =
    opcode == Opcode.INVOKE_STATIC || opcode == Opcode.INVOKE_STATIC_RANGE

private fun Instruction.narrowLiteralOrNull(): Int? =
    when (opcode) {
        Opcode.CONST, Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST_HIGH16 ->
            (this as? NarrowLiteralInstruction)?.narrowLiteral
        else -> null
    }

/** Argument registers per parameter slot; null if a wide parameter makes the mapping ambiguous. */
private fun Instruction.argumentRegisters(reference: MethodReference): List<Int>? {
    if (reference.parameterTypes.any { it.toString() == "J" || it.toString() == "D" }) return null
    val registers = registersUsed
    return registers.takeIf { it.size == reference.parameterTypes.size }
}

private fun Instruction.writtenRegisters(): List<Int> {
    val destination = destinationRegisterOrNull() ?: return emptyList()
    return if (opcode.setsWideRegister()) listOf(destination, destination + 1) else listOf(destination)
}

/** A method's instructions with each code-unit address, built once so branch lookups are O(1). */
private class CodeLayout(val instructions: List<Instruction>) {
    private val addresses = IntArray(instructions.size)
    private val indexByAddress = HashMap<Int, Int>(instructions.size * 2)

    init {
        var address = 0
        instructions.forEachIndexed { index, instruction ->
            addresses[index] = address
            indexByAddress.putIfAbsent(address, index)
            address += instruction.codeUnits
        }
    }

    /** Index of the instruction an offset branch at [index] jumps to, or null for non-branches. */
    fun branchTargetIndex(index: Int): Int? {
        val instruction = instructions[index] as? OffsetInstruction ?: return null
        return indexByAddress[addresses[index] + instruction.codeOffset]
    }
}

/**
 * Static callees that receive the value produced at [originIndex] (held in [register]) as a String
 * argument. Each candidate is proven with source-path provenance, so every branch edge is followed:
 * a null or skip check between the mapper result and the renderer does not hide the callee, while
 * any path that overwrites the value stops it from being attributed.
 */
private fun CodeLayout.forwardStringArgumentCallees(
    method: Method,
    originIndex: Int,
    register: Int,
): List<MethodReference> =
    instructions.indices.mapNotNull { index ->
        val instruction = instructions[index]
        if (!instruction.isStaticInvoke()) return@mapNotNull null
        val reference = instruction.getReference<MethodReference>() ?: return@mapNotNull null
        val arguments = instruction.argumentRegisters(reference) ?: return@mapNotNull null
        val receivesValue =
            reference.parameterIndices(STRING_DESCRIPTOR).any { slot ->
                method.provesValueFromInstructionOnSourcePaths(originIndex, register, index, arguments[slot])
            }
        reference.takeIf { receivesValue }
    }

/**
 * Proves which source [register] at [callIndex] holds on every path from method entry: a method
 * parameter, or the result of one invoke. Object moves and check-casts are followed by the
 * provenance dataflow, so branches and interleaved copies do not hide the source.
 *
 * A `move-result-object r` whose `if-nez r` skips a static fallback `sget-object r` (the null
 * fallback) is accepted by shape: the non-null path carries the invoke result, the null path the
 * fallback singleton, and no later write to [register] is reachable from the join.
 */
private fun CodeLayout.traceObjectSource(callIndex: Int, register: Int, method: Method): ObjectSource {
    val implementation = method.implementation ?: return ObjectSource.Other
    val parameterWidths = method.parameterDescriptors().map { if (it == "J" || it == "D") 2 else 1 }
    val parameterSources = mutableListOf<Int>()
    var parameterRegister = implementation.registerCount - parameterWidths.sum()
    parameterWidths.forEachIndexed { parameterIndex, width ->
        if (method.provesParameterValue(callIndex, register, parameterRegister)) parameterSources += parameterIndex
        parameterRegister += width
    }
    if (parameterSources.size == 1) return ObjectSource.Parameter(parameterSources.single())

    val resultSources =
        instructions.indices.mapNotNull { moveIndex ->
            val move = instructions[moveIndex]
            if (move.opcode != Opcode.MOVE_RESULT_OBJECT || moveIndex == 0) return@mapNotNull null
            val invokeIndex = moveIndex - 1
            if (instructions[invokeIndex].getReference<MethodReference>() == null) return@mapNotNull null
            val origin = (move as OneRegisterInstruction).registerA
            val direct = method.provesValueFromInstruction(moveIndex, origin, callIndex, register)
            if (direct || isNullFallbackOf(moveIndex, origin, callIndex, register, method)) invokeIndex else null
        }.distinct()
    val invokeIndex = requireAtMostOne("NewX drawer item object source at $callIndex in $method", resultSources)
    return invokeIndex?.let(ObjectSource::Result) ?: ObjectSource.Other
}

/** `move-result-object r` at [moveIndex], `if-nez r` to the join, and `sget-object r` fallback. */
private fun CodeLayout.isNullFallbackOf(
    moveIndex: Int,
    register: Int,
    callIndex: Int,
    targetRegister: Int,
    method: Method,
): Boolean {
    val nullCheckIndex = method.nextUseOf(register, moveIndex) ?: return false
    val nullCheck = instructions[nullCheckIndex]
    if (nullCheck.opcode != Opcode.IF_NEZ) return false
    val joinIndex = branchTargetIndex(nullCheckIndex) ?: return false
    // The null arm only loads the fallback before it joins.
    val fallbackIndex =
        (nullCheckIndex + 1 until joinIndex).singleOrNull { instructions[it].destinationRegisterOrNull() != null } ?: return false
    val fallback = instructions[fallbackIndex]
    val isShape =
        (nullCheckIndex + 1 until joinIndex).none { instructions[it] is OffsetInstruction } &&
            fallback.opcode == Opcode.SGET_OBJECT &&
            (fallback as OneRegisterInstruction).registerA == register &&
            fallback.getReference<FieldReference>() != null
    // The result and its fallback are one value: tracing from the fallback alone loses it in a loop,
    // where the next pass reaches the join through the result again (12.45.1 footer rows).
    return isShape &&
        method.provesValueFromInstructions(listOf(moveIndex, fallbackIndex), register, callIndex, targetRegister)
}

/**
 * Item class -> branch start indices for the parameter at [itemParameterIndex]. Each dispatch is either
 * `sget-object X->f:X` + Intrinsics.areEqual(item, X) or `instance-of item, X`, followed by
 * if-eqz (branch falls through) or if-nez (branch jumps).
 */
private fun itemBranchStarts(mapper: Method, layout: CodeLayout, itemParameterIndex: Int): Map<String, List<Int>> {
    val code = layout.instructions
    if (code.isEmpty()) return emptyMap()
    val itemRegister = mapper.parameterRegister(itemParameterIndex)
    val starts = linkedMapOf<String, MutableList<Int>>()
    code.indices.forEach { index ->
        val instruction = code[index]
        val dispatch: Pair<String, Int> =
            when (instruction.opcode) {
                // instance-of vB, item, X
                Opcode.INSTANCE_OF -> {
                    val check = instruction as TwoRegisterInstruction
                    // The item may reach the check through moves; prove it rather than match its register.
                    if (!mapper.provesParameterValue(index, check.registerB, itemRegister)) return@forEach
                    val type = instruction.getReference<TypeReference>()?.type ?: return@forEach
                    type to check.registerA
                }
                // sget-object vS, X->f:X ; invoke-static {item, vS}, Intrinsics.areEqual ; move-result vB
                Opcode.INVOKE_STATIC -> {
                    if (instruction.getReference<MethodReference>()?.toSmaliDescriptor() != INTRINSICS_ARE_EQUAL) return@forEach
                    val operands = instruction.registersUsed
                    val itemOperands = operands.filter { mapper.provesParameterValue(index, it, itemRegister) }
                    if (operands.size != 2 || itemOperands.size != 1) return@forEach
                    val singletonRegister = operands.single { it != itemOperands.single() }
                    // The singleton must be the only static-field write that reaches the comparison on every path.
                    val writers =
                        code.indices.filter { previous ->
                            val candidate = code[previous]
                            candidate.opcode == Opcode.SGET_OBJECT &&
                                mapper.provesValueFromInstruction(
                                    previous,
                                    (candidate as OneRegisterInstruction).registerA,
                                    index,
                                    singletonRegister,
                                )
                        }
                    val field =
                        writers.singleOrNull()?.let { code[it].getReference<FieldReference>() }
                            ?.takeIf { it.definingClass == it.type }
                            ?: return@forEach
                    val result = code.getOrNull(index + 1)
                        ?.takeIf { it.opcode == Opcode.MOVE_RESULT } as? OneRegisterInstruction
                        ?: return@forEach
                    field.type to result.registerA
                }
                else -> return@forEach
            }
        val (itemType, conditionRegister) = dispatch
        // The compiler may hoist unrelated constants between the test and its branch.
        val conditionIndex =
            ((index + 1)..minOf(index + 4, code.lastIndex)).firstOrNull { candidate ->
                val condition = code[candidate]
                (condition.opcode == Opcode.IF_EQZ || condition.opcode == Opcode.IF_NEZ) &&
                    (condition as OneRegisterInstruction).registerA == conditionRegister
            } ?: return@forEach
        val interrupted =
            ((index + 1) until conditionIndex).any { between ->
                val candidate = code[between]
                val isResult = candidate.opcode == Opcode.MOVE_RESULT && between == index + 1
                !isResult && (conditionRegister in candidate.writtenRegisters() ||
                    candidate is OffsetInstruction || candidate.getReference<MethodReference>() != null)
            }
        if (interrupted) return@forEach
        val start =
            when (code[conditionIndex].opcode) {
                Opcode.IF_EQZ -> conditionIndex + 1
                else -> layout.branchTargetIndex(conditionIndex) ?: return@forEach
            }
        starts.getOrPut(itemType) { mutableListOf() } += start
    }
    return starts
}

/**
 * Splits a mapper into item class -> reachable branch instructions. Branch bodies are walked along
 * every edge until a return or throw.
 */
private fun parseItemBranches(mapper: Method, itemParameterIndex: Int): Map<String, List<Instruction>> {
    val layout = CodeLayout(mapper.code())
    val code = layout.instructions
    return itemBranchStarts(mapper, layout, itemParameterIndex).mapValues { (_, branchStarts) ->
        val reachable = sortedSetOf<Int>()
        val pending = ArrayDeque(branchStarts)
        while (pending.isNotEmpty()) {
            val index = pending.removeFirst()
            if (index !in code.indices || !reachable.add(index)) continue
            val instruction = code[index]
            val opcode = instruction.opcode
            when {
                opcode == Opcode.GOTO || opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32 ->
                    layout.branchTargetIndex(index)?.let(pending::add)
                opcode.format == Format.Format21t || opcode.format == Format.Format22t -> {
                    pending += index + 1
                    layout.branchTargetIndex(index)?.let(pending::add)
                }
                instruction is OffsetInstruction ->
                    throw PatchException("Unsupported NewX drawer item mapper branch $opcode in $mapper")
                opcode.canContinue() -> pending += index + 1
            }
        }
        reachable.map(code::get)
    }
}
