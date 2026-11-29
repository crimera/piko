package app.crimera.patches.newx.settings

import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.models.fieldForToStringLabel
import app.crimera.patches.newx.utils.Constants.COMPOSE_SETTINGS_HOOK_DESCRIPTOR
import app.morphe.patcher.Fingerprint
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.common.valueReachesRegister
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.literal
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.toInstruction
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MethodImplementationBuilder
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val STRING_RESOURCE_NAME = "settings_additional_resources_item_title"
private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val INTENT_DESCRIPTOR = "Landroid/content/Intent;"
private const val ICONS_SCOPE = "Lcom/x/icons/"
private const val NAVIGATE_TO_INTENT_LABEL = "NavigateToIntent(intent="
private const val SETTINGS_LIST_SECTION_TITLE_LABEL = "SettingsListSection(title="
private const val SETTINGS_LIST_ITEM_TITLE_LABEL = "SettingsListItem(title="
private const val SETTINGS_LIST_ITEM_ICON_LABEL = ", icon="
private const val SETTINGS_LIST_ITEM_ON_CLICK_LABEL = ", onClick="
private const val SETTINGS_LIST_ITEM_TARGET_LABEL = ", navigationTarget="
private const val APPEND_PIKO_SETTINGS_ROW_NAME = "appendPikoSettingsRow"
private const val OBJECT_GET_CLASS_DESCRIPTOR = "$OBJECT_DESCRIPTOR->getClass()Ljava/lang/Class;"
private const val INTRINSICS_CHECK_NOT_NULL_PARAM_DESCRIPTOR =
    "Lkotlin/jvm/internal/Intrinsics;->checkNotNullParameter(Ljava/lang/Object;Ljava/lang/String;)V"

private val GET_SETTINGS_TITLE_RES_ID_DESCRIPTOR =
    "$COMPOSE_SETTINGS_HOOK_DESCRIPTOR->getSettingsTitleResId()I"
private val GET_SETTINGS_CLICK_HANDLER_DESCRIPTOR =
    "$COMPOSE_SETTINGS_HOOK_DESCRIPTOR->getSettingsClickHandler()$FUNCTION0_DESCRIPTOR"
private val GET_SETTINGS_INTENT_DESCRIPTOR =
    "$COMPOSE_SETTINGS_HOOK_DESCRIPTOR->getSettingsIntent()$INTENT_DESCRIPTOR"
private val APPEND_ROW_DESCRIPTOR =
    "$COMPOSE_SETTINGS_HOOK_DESCRIPTOR->appendRow($LIST_DESCRIPTOR$OBJECT_DESCRIPTOR)$LIST_DESCRIPTOR"

/**
 * Settings rows of the redesigned (12.33 alpha.02+) root screen are data models, not calls to the
 * basic row renderer: `title`/`subtitle` are resource-backed text models, `icon` is the app icon
 * type, and a tap runs the model's `Function0` before falling back to its navigation destination.
 *
 * Resolves the root list builder from the "Additional resources" title (an `(I)V` text-model
 * construction followed by the row model construction), derives the row model's real constructor
 * from its parameter roles, and returns it. Returns null when the target has no such builder
 * (older releases build the root list through the legacy row model that the renderer hook covers).
 */
internal data class SettingsRowModelTarget(
    val builderMethod: MethodReference,
    val rowConstructorIndex: Int,
    val rowRegister: Int,
    val method: MethodReference,
    val titleBaseType: String,
    val titleType: String,
    val titleConstructor: MethodReference,
) {
    override fun toString(): String = "$builderMethod -> $method"
}

internal data class SettingsRowModelFullConstructor(
    val constructor: MethodReference,
    val titleParameterIndex: Int,
    val iconParameterIndex: Int,
    val clickParameterIndex: Int,
    val targetParameterIndex: Int,
    val targetInterfaceType: String,
)

internal data class SettingsSectionListHookSite(
    val sectionInitIndex: Int,
    val listRegister: Int,
)

private data class InvokedRowConstructor(
    val index: Int,
    val rowRegister: Int,
    val reference: MethodReference,
    val titleParameterIndex: Int,
)

internal fun resolveSettingsRowModelTarget(): SettingsRowModelTarget? {
    val titleResourceId = resourceId(ResourceType.STRING, STRING_RESOURCE_NAME)
    val builders =
        Fingerprint(
            // R8 can merge this builder outside the settings package; the resource index scopes it.
            filters = listOf(literal(titleResourceId)),
        ).scopedMatchAllOrNull().orEmpty()

    val targets =
        builders.mapNotNull { match ->
            resolveSettingsRowModelTargetInMethod(match.method, match.instructionMatches.single().index) {
                classDefByOrNull(it)
            }
        }
    val distinctTargets = targets.distinctBy { target -> target.method.toString() }
    // Legacy SettingsListItem coexists without an `opensTray: Z` flag on 12.45+/12.46+ APKs and
    // is handled separately; prefer the redesigned `Z`-backed model when both are present.
    val resolvedTargets =
        if (distinctTargets.size > 1) {
            distinctTargets.filter { target ->
                target.method.parameterTypes.any { it.toString() == "Z" }
            }
        } else {
            distinctTargets
        }
    return requireAtMostOne(
        label = "NewX settings row model target",
        candidates = resolvedTargets,
    )
}

internal fun resolveSettingsRowModelTargetInMethod(
    method: Method,
    literalIndex: Int,
    classDefinition: (String) -> ClassDef?,
): SettingsRowModelTarget? {
    val instructions = method.instructions.toList()
    val literalRegister = instructions[literalIndex].registersUsed.single()
    val titleConstructorIndex = requireAtMostOne(
        "NewX settings resource-backed title constructor in $method",
        instructions.indices.filter { index ->
            if (index <= literalIndex) return@filter false
            val instruction = instructions[index]
            val reference = instruction.getReference<MethodReference>() ?: return@filter false
            instruction.opcode in setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE) &&
                reference.name == "<init>" &&
                reference.parameterTypes.map(CharSequence::toString) == listOf("I") &&
                instruction.registersUsed.getOrNull(1)?.let { argument ->
                    instructions.valueReachesRegister(literalIndex, literalRegister, index, argument)
                } == true
        },
    ) ?: return null
    val titleConstructor = instructions[titleConstructorIndex].getReference<MethodReference>()!!
    val titleRegister = instructions[titleConstructorIndex].registersUsed.first()

    val invokedConstructors =
        instructions
            .mapIndexedNotNull { index, instruction ->
                if (index <= titleConstructorIndex ||
                    (instruction.opcode != Opcode.INVOKE_DIRECT &&
                        instruction.opcode != Opcode.INVOKE_DIRECT_RANGE)
                ) {
                    return@mapIndexedNotNull null
                }
                val reference = instruction.getReference<MethodReference>() ?: return@mapIndexedNotNull null
                if (reference.name != "<init>" ||
                    reference.definingClass == titleConstructor.definingClass ||
                    reference.parameterTypes.any { it.toString() == "J" || it.toString() == "D" }
                ) {
                    return@mapIndexedNotNull null
                }
                val used = instruction.registersUsed
                val titleParamIndices =
                    reference.parameterTypes.indices.filter { paramIndex ->
                        used.getOrNull(1 + paramIndex)?.let { argument ->
                            instructions.valueReachesRegister(titleConstructorIndex, titleRegister, index, argument)
                        } == true
                    }
                val titleParamIndex =
                    requireAtMostOne(
                        label = "NewX settings title parameter index in $reference",
                        candidates = titleParamIndices,
                    ) ?: return@mapIndexedNotNull null
                InvokedRowConstructor(
                    index = index,
                    rowRegister = used.first(),
                    reference = reference,
                    titleParameterIndex = titleParamIndex,
                )
            }.distinctBy { candidate -> candidate.reference.toString() }

    val titleClass =
        classDefinition(titleConstructor.definingClass) ?: return null
    val titleBaseType = titleClass.superclass ?: return null
    // The builder calls the Kotlin default-argument constructor (trailing mask `I`) or the
    // full one; the layout is judged on the parameters without the mask.
    val models =
        invokedConstructors.filter { candidate ->
            val parameters = candidate.reference.parameterTypes.map(CharSequence::toString)
            val stripped = if (parameters.lastOrNull() == "I") parameters.dropLast(1) else parameters
            isSettingsRowModelConstructor(
                parameters = stripped,
                titleBaseType = titleBaseType,
                titleParameterIndex = candidate.titleParameterIndex,
            )
        }
    requireAtMostOne(
        label = "NewX settings row model constructor in $method",
        candidates = models,
        describe = { candidate -> candidate.reference.toString() },
    )?.let { candidate ->
        return SettingsRowModelTarget(
            builderMethod =
                ImmutableMethodReference(
                    method.definingClass,
                    method.name,
                    method.parameterTypes.map(CharSequence::toString),
                    method.returnType,
                ),
            rowConstructorIndex = candidate.index,
            rowRegister = candidate.rowRegister,
            method = candidate.reference,
            titleBaseType = titleBaseType,
            titleType = titleClass.type,
            titleConstructor =
                ImmutableMethodReference(
                    titleConstructor.definingClass,
                    titleConstructor.name,
                    titleConstructor.parameterTypes,
                    titleConstructor.returnType,
                ),
        )
    }
    return null
}

/**
 * Semantic presence contract of the row model constructor: a title parameter of [titleBaseType] at
 * [titleParameterIndex], a unique app icon type, and a unique click `Function0`, with no
 * double-word arguments or unstripped trailing default-mask `I`.
 */
private fun isSettingsRowModelConstructor(
    parameters: List<CharSequence>,
    titleBaseType: String,
    titleParameterIndex: Int,
): Boolean {
    val descriptors = parameters.map(CharSequence::toString)
    if (descriptors.any { it == "J" || it == "D" }) return false
    if (descriptors.lastOrNull() == "I") return false
    if (descriptors.getOrNull(titleParameterIndex) != titleBaseType) return false
    if (descriptors.count { it.startsWith(ICONS_SCOPE) } != 1) return false
    if (descriptors.count { it == FUNCTION0_DESCRIPTOR } != 1) return false
    val iconIndex = descriptors.indexOfFirst { it.startsWith(ICONS_SCOPE) }
    val clickIndex = descriptors.indexOf(FUNCTION0_DESCRIPTOR)
    return titleParameterIndex != iconIndex && titleParameterIndex != clickIndex && iconIndex != clickIndex
}

/**
 * Resolves the full (non-default-mask) `SettingsListItem` constructor and maps its semantic slots
 * (`title`, `icon`, `onClick`, `navigationTarget`) via `toString()` field writes, failing closed if
 * any unpopulated constructor parameter has an unconditional null check.
 */
internal fun resolveRowModelFullConstructor(
    rowClass: ClassDef,
    titleBaseType: String,
): SettingsRowModelFullConstructor {
    val toStringMethod =
        requireExactlyOne(
            label = "NewX settings row model toString method on ${rowClass.type}",
            candidates =
                rowClass.methods.filter { method ->
                    method.name == "toString" &&
                        method.parameterTypes.isEmpty() &&
                        method.returnType == "Ljava/lang/String;"
                },
        )
    val titleField = toStringMethod.fieldForToStringLabel(SETTINGS_LIST_ITEM_TITLE_LABEL)
    if (titleField.type != titleBaseType) {
        throw PatchException(
            "NewX settings row model title field ${titleField.definingClass}->${titleField.name} " +
                "has type ${titleField.type}, expected $titleBaseType",
        )
    }
    val iconField = toStringMethod.fieldForToStringLabel(SETTINGS_LIST_ITEM_ICON_LABEL)
    val clickField = toStringMethod.fieldForToStringLabel(SETTINGS_LIST_ITEM_ON_CLICK_LABEL)
    val targetField = toStringMethod.fieldForToStringLabel(SETTINGS_LIST_ITEM_TARGET_LABEL)

    val fullConstructors =
        rowClass.methods.mapNotNull { method ->
            if (method.name != "<init>" || method.returnType != "V") return@mapNotNull null
            val parameters = method.parameterTypes.map(CharSequence::toString)
            if (parameters.lastOrNull() == "I") return@mapNotNull null
            if (parameters.any { it == "J" || it == "D" }) return@mapNotNull null
            method to parameters
        }
    val (constructor, parameters) =
        requireExactlyOne(
            label = "NewX settings row model full constructor for ${rowClass.type}",
            candidates = fullConstructors,
            describe = { (method, _) -> method.toString() },
        )
    if (parameters.size + 4 > 255) {
        throw PatchException(
            "NewX settings row model full constructor $constructor exceeds helper register limit",
        )
    }

    val instructions = constructor.instructions.toList()
    val thisRegister = constructor.p0Register
    val paramStart = thisRegister + 1

    fun resolveFieldParameterIndex(field: FieldReference, role: String): Int {
        val writeIndex =
            requireExactlyOne(
                label = "NewX settings row model $role write in $constructor",
                candidates =
                    instructions.indices.filter { index ->
                        val instruction = instructions[index]
                        if (instruction.opcode != Opcode.IPUT_OBJECT) return@filter false
                        val reference = instruction.getReference<FieldReference>() ?: return@filter false
                        val twoReg = instruction as TwoRegisterInstruction
                        twoReg.registerB == thisRegister &&
                            reference.definingClass == rowClass.type &&
                            reference.name == field.name &&
                            reference.type == field.type
                    },
            )
        val writtenRegister = (instructions[writeIndex] as TwoRegisterInstruction).registerA
        return requireExactlyOne(
            label = "NewX settings row model $role source parameter in $constructor",
            candidates =
                parameters.indices.filter { paramIndex ->
                    instructions.valueReachesRegister(-1, paramStart + paramIndex, writeIndex, writtenRegister)
                },
        )
    }

    val titleParamIndex = resolveFieldParameterIndex(titleField, "title")
    val iconParamIndex = resolveFieldParameterIndex(iconField, "icon")
    val clickParamIndex = resolveFieldParameterIndex(clickField, "onClick")
    val targetParamIndex = resolveFieldParameterIndex(targetField, "navigationTarget")
    val populatedIndices = setOf(titleParamIndex, iconParamIndex, clickParamIndex, targetParamIndex)

    instructions.forEachIndexed { index, instruction ->
        val reference = instruction.getReference<MethodReference>() ?: return@forEachIndexed
        val isNullCheck =
            (instruction.opcode in setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE) &&
                reference.toString() == OBJECT_GET_CLASS_DESCRIPTOR) ||
                (instruction.opcode in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE) &&
                    reference.toString() == INTRINSICS_CHECK_NOT_NULL_PARAM_DESCRIPTOR)
        if (!isNullCheck) return@forEachIndexed
        val checkedRegister = instruction.registersUsed.first()
        parameters.indices.forEach { paramIndex ->
            if (paramIndex !in populatedIndices &&
                instructions.valueReachesRegister(-1, paramStart + paramIndex, index, checkedRegister)
            ) {
                throw PatchException(
                    "NewX settings row model constructor $constructor requires non-null parameter " +
                        "$paramIndex (${parameters[paramIndex]}) which appendPikoSettingsRow leaves null",
                )
            }
        }
    }

    return SettingsRowModelFullConstructor(
        constructor =
            ImmutableMethodReference(
                constructor.definingClass,
                constructor.name,
                parameters,
                constructor.returnType,
            ),
        titleParameterIndex = titleParamIndex,
        iconParameterIndex = iconParamIndex,
        clickParameterIndex = clickParamIndex,
        targetParameterIndex = targetParamIndex,
        targetInterfaceType = targetField.type,
    )
}

/**
 * Selects the redesigned `NavigateToIntent(Intent)` model implementing [targetInterfaceType],
 * excluding legacy navigation models.
 */
internal fun resolveNavigateToIntentConstructor(
    toStringMethods: Collection<Method>,
    targetInterfaceType: String,
    classDefinition: (String) -> ClassDef?,
): MethodReference {
    val classes =
        toStringMethods
            .mapNotNull { method -> classDefinition(method.definingClass) }
            .filter { classDef -> classDef.interfaces.any { it == targetInterfaceType } }
            .distinctBy(ClassDef::getType)
    val navigateToIntentClass =
        requireExactlyOne(
            label = "NewX settings NavigateToIntent class for $targetInterfaceType",
            candidates = classes,
            describe = { it.type },
        )
    val constructor =
        requireExactlyOne(
            label = "NewX settings NavigateToIntent constructor",
            candidates =
                navigateToIntentClass.methods.filter { method ->
                    method.name == "<init>" &&
                        method.returnType == "V" &&
                        method.parameterTypes.map(CharSequence::toString) == listOf(INTENT_DESCRIPTOR)
                },
        )
    return ImmutableMethodReference(
        constructor.definingClass,
        constructor.name,
        constructor.parameterTypes,
        constructor.returnType,
    )
}

/**
 * Locates the `SettingsListSection.<init>` call and its `List` items register that receives the
 * "Additional resources" row model inside the root Settings list builder.
 */
internal fun resolveSettingsSectionListHookSite(
    builderMethod: Method,
    sectionTypes: Set<String>,
    rowConstructorIndex: Int,
    rowRegister: Int,
): SettingsSectionListHookSite {
    val instructions = builderMethod.instructions.toList()
    val sites =
        instructions.mapIndexedNotNull { index, instruction ->
            if (index <= rowConstructorIndex ||
                instruction.opcode !in setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE)
            ) {
                return@mapIndexedNotNull null
            }
            val reference = instruction.getReference<MethodReference>() ?: return@mapIndexedNotNull null
            if (reference.name != "<init>" || reference.definingClass !in sectionTypes) {
                return@mapIndexedNotNull null
            }
            val parameters = reference.parameterTypes.map(CharSequence::toString)
            val listParameterIndex =
                requireExactlyOne(
                    label = "NewX SettingsListSection items list parameter in $reference",
                    candidates = parameters.indices.filter { paramIndex -> parameters[paramIndex] == LIST_DESCRIPTOR },
                )
            val usedRegisters = instruction.registersUsed
            val listRegister = usedRegisters[1 + listParameterIndex]
            if (usedRegisters.count { it == listRegister } != 1) {
                throw PatchException(
                    "NewX SettingsListSection items register v$listRegister is aliased in $reference",
                )
            }
            if (!rowReachesSectionList(instructions, rowConstructorIndex, rowRegister, index, listRegister)) {
                return@mapIndexedNotNull null
            }
            SettingsSectionListHookSite(
                sectionInitIndex = index,
                listRegister = listRegister,
            )
        }
    return requireExactlyOne(
        label = "NewX root SettingsListSection constructor call containing Additional resources in $builderMethod",
        candidates = sites,
    )
}

private fun rowReachesSectionList(
    instructions: List<Instruction>,
    rowConstructorIndex: Int,
    rowRegister: Int,
    sectionInitIndex: Int,
    listRegister: Int,
): Boolean {
    fun arrayReachesSectionList(arrayOriginIndex: Int, arrayRegister: Int): Boolean =
        (arrayOriginIndex + 1 until sectionInitIndex).any { callIndex ->
            val call = instructions[callIndex]
            if (call.opcode !in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)) return@any false
            val ref = call.getReference<MethodReference>() ?: return@any false
            if (ref.returnType != LIST_DESCRIPTOR) return@any false
            val moveIndex = callIndex + 1
            if (moveIndex >= sectionInitIndex || instructions[moveIndex].opcode != Opcode.MOVE_RESULT_OBJECT) {
                return@any false
            }
            val listArgReaches =
                call.registersUsed.any { argReg ->
                    instructions.valueReachesRegister(arrayOriginIndex, arrayRegister, callIndex, argReg)
                }
            if (!listArgReaches) return@any false
            val producedListRegister = instructions[moveIndex].registersUsed.first()
            instructions.valueReachesRegister(moveIndex, producedListRegister, sectionInitIndex, listRegister)
        }

    for (index in rowConstructorIndex + 1 until sectionInitIndex) {
        val instruction = instructions[index]
        when (instruction.opcode) {
            Opcode.FILLED_NEW_ARRAY, Opcode.FILLED_NEW_ARRAY_RANGE -> {
                val moveIndex = index + 1
                if (moveIndex < sectionInitIndex &&
                    instructions[moveIndex].opcode == Opcode.MOVE_RESULT_OBJECT &&
                    instruction.registersUsed.any { opReg ->
                        instructions.valueReachesRegister(rowConstructorIndex, rowRegister, index, opReg)
                    }
                ) {
                    val arrayRegister = instructions[moveIndex].registersUsed.first()
                    if (arrayReachesSectionList(moveIndex, arrayRegister)) return true
                }
            }

            Opcode.APUT_OBJECT -> {
                val used = instruction.registersUsed
                if (used.size >= 2 &&
                    instructions.valueReachesRegister(rowConstructorIndex, rowRegister, index, used[0]) &&
                    arrayReachesSectionList(index, used[1])
                ) {
                    return true
                }
            }

            Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE,
            Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE,
            -> {
                val reference = instruction.getReference<MethodReference>()
                val used = instruction.registersUsed
                if (reference != null &&
                    reference.name == "add" &&
                    reference.parameterTypes.map(CharSequence::toString) == listOf(OBJECT_DESCRIPTOR) &&
                    reference.returnType == "Z" &&
                    used.size >= 2 &&
                    instructions.valueReachesRegister(rowConstructorIndex, rowRegister, index, used[1]) &&
                    instructions.valueReachesRegister(index, used[0], sectionInitIndex, listRegister)
                ) {
                    return true
                }
            }

            else -> Unit
        }
    }
    return false
}

private fun toStringMatches(label: String): List<app.morphe.patcher.Match> =
    Fingerprint(
        name = "toString",
        returnType = "Ljava/lang/String;",
        parameters = emptyList(),
        filters = listOf(string(label)),
    ).matchAllOrNull().orEmpty()

/**
 * Appends a separate Piko Settings row to the redesigned root Settings section list so the stock
 * "Additional resources" row remains visible and searchable alongside Piko Settings.
 */
internal fun patchSettingsRowModel(
    target: SettingsRowModelTarget,
    pikoIcon: (iconType: String) -> MethodReference,
) {
    val rowClass =
        classDefByOrNull(target.method.definingClass)
            ?: throw PatchException("NewX settings row model class was not found: ${target.method.definingClass}")
    val fullCtor = resolveRowModelFullConstructor(rowClass = rowClass, titleBaseType = target.titleBaseType)
    val navigateToIntentCtor =
        resolveNavigateToIntentConstructor(
            toStringMethods = toStringMatches(NAVIGATE_TO_INTENT_LABEL).map { it.method },
            targetInterfaceType = fullCtor.targetInterfaceType,
        ) { type ->
            classDefByOrNull(type)
        }
    val sectionTypes = toStringMatches(SETTINGS_LIST_SECTION_TITLE_LABEL).mapTo(mutableSetOf()) { it.classDef.type }
    val builderMethod =
        requireExactlyOne(
            label = "NewX root settings list builder ${target.builderMethod}",
            candidates =
                mutableClassDefBy(target.builderMethod.definingClass).methods.filter { method ->
                    method.name == target.builderMethod.name &&
                        method.parameterTypes == target.builderMethod.parameterTypes &&
                        method.returnType == target.builderMethod.returnType
                },
        )
    val hookSite =
        resolveSettingsSectionListHookSite(
            builderMethod = builderMethod,
            sectionTypes = sectionTypes,
            rowConstructorIndex = target.rowConstructorIndex,
            rowRegister = target.rowRegister,
        )
    val iconGetter = pikoIcon(fullCtor.constructor.parameterTypes[fullCtor.iconParameterIndex].toString())
    val appendHelper =
        createAppendPikoSettingsRowHelper(
            rowTarget = target,
            fullCtor = fullCtor,
            navigateToIntentCtor = navigateToIntentCtor,
            iconGetter = iconGetter,
        )
    builderMethod.insertHook(index = hookSite.sectionInitIndex, relocateBranchTargets = true) {
        invokeStatic(appendHelper, hookSite.listRegister)
        moveResult(hookSite.listRegister, LIST_DESCRIPTOR)
    }
}

private fun createAppendPikoSettingsRowHelper(
    rowTarget: SettingsRowModelTarget,
    fullCtor: SettingsRowModelFullConstructor,
    navigateToIntentCtor: MethodReference,
    iconGetter: MethodReference,
): MethodReference {
    val owner = mutableClassDefBy(COMPOSE_SETTINGS_HOOK_DESCRIPTOR)
    requireAtMostOne(
        label = "NewX append Piko settings row helper",
        candidates =
            owner.methods.filter { method ->
                method.name == APPEND_PIKO_SETTINGS_ROW_NAME &&
                    method.parameterTypes.map(CharSequence::toString) == listOf(LIST_DESCRIPTOR)
            },
    )?.let { existing ->
        return existing
    }

    val paramCount = fullCtor.constructor.parameterTypes.size
    // v0/v1 are 4-bit scratch registers, v2 is the row receiver, v3..(2 + paramCount) are ctor args.
    val rowReceiverReg = 2
    val firstArgReg = 3
    val listParamReg = firstArgReg + paramCount
    val registerCount = listParamReg + 1

    val placeholder =
        MethodImplementationBuilder(registerCount).apply {
            addInstruction("return-void".toInstruction())
        }.methodImplementation
    val helper =
        MutableMethod(
            ImmutableMethod(
                owner.type,
                APPEND_PIKO_SETTINGS_ROW_NAME,
                listOf(ImmutableMethodParameter(LIST_DESCRIPTOR, emptySet(), null)),
                LIST_DESCRIPTOR,
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.SYNTHETIC.value,
                emptySet(),
                emptySet(),
                placeholder,
            ),
        )
    owner.methods.add(helper)
    val implementation =
        helper.implementation
            ?: throw PatchException("NewX append Piko settings row helper has no implementation")
    implementation.removeInstruction(implementation.instructions.lastIndex)
    helper.insertHook(index = 0, relocateBranchTargets = false) {
        newInstance(rowReceiverReg, fullCtor.constructor.definingClass)
        for (index in 0 until paramCount) {
            val reg = firstArgReg + index
            when (index) {
                fullCtor.titleParameterIndex -> {
                    newInstance(0, rowTarget.titleType)
                    invokeStatic(methodReference(GET_SETTINGS_TITLE_RES_ID_DESCRIPTOR))
                    moveResult(1, "I")
                    invokeDirect(rowTarget.titleConstructor, 0, 1)
                    move(reg, 0, rowTarget.titleType)
                }

                fullCtor.iconParameterIndex -> {
                    invokeStatic(iconGetter)
                    moveResult(reg, iconGetter.returnType)
                }

                fullCtor.clickParameterIndex -> {
                    invokeStatic(methodReference(GET_SETTINGS_CLICK_HANDLER_DESCRIPTOR))
                    moveResult(reg, FUNCTION0_DESCRIPTOR)
                }

                fullCtor.targetParameterIndex -> {
                    invokeStatic(methodReference(GET_SETTINGS_INTENT_DESCRIPTOR))
                    moveResult(1, INTENT_DESCRIPTOR)
                    newInstance(0, navigateToIntentCtor.definingClass)
                    invokeDirect(navigateToIntentCtor, 0, 1)
                    move(reg, 0, navigateToIntentCtor.definingClass)
                }

                else -> {
                    constInt(reg, 0)
                }
            }
        }
        invokeDirect(fullCtor.constructor, *IntArray(paramCount + 1) { rowReceiverReg + it })
        // Copy incoming list to 4-bit v1 because invokeStatic encodes 4-bit argument registers.
        move(1, listParamReg, LIST_DESCRIPTOR)
        invokeStatic(methodReference(APPEND_ROW_DESCRIPTOR), 1, rowReceiverReg)
        moveResult(0, LIST_DESCRIPTOR)
        returnObject(0)
    }
    return helper
}
