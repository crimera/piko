package app.crimera.patches.newx.settings

import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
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
import app.morphe.patcher.fieldAccess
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
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val STRING_RESOURCE_NAME = "settings_additional_resources_item_title"
private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
private const val FUNCTION0_INVOKE_DESCRIPTOR = "$FUNCTION0_DESCRIPTOR->invoke()Ljava/lang/Object;"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val ARRAY_LIST_DESCRIPTOR = "Ljava/util/ArrayList;"
private const val INTENT_DESCRIPTOR = "Landroid/content/Intent;"
private const val ICONS_SCOPE = "Lcom/x/icons/"
private const val NAVIGATE_TO_INTENT_LABEL = "NavigateToIntent(intent="
private const val SETTINGS_LIST_SECTION_TITLE_LABEL = "SettingsListSection(title="
private const val SEARCHABLE_SETTINGS_ITEM_TITLE_LABEL = "SearchableSettingsItem(title="
private const val SEARCHABLE_SETTINGS_ITEM_TARGET_LABEL = ", target="
private const val RESULT_CLICKED_ITEM_LABEL = "ResultClicked(item="
private const val APPEND_PIKO_SETTINGS_ROW_NAME = "appendPikoSettingsRow"

private val GET_SETTINGS_TITLE_RES_ID_DESCRIPTOR =
    "$COMPOSE_SETTINGS_HOOK_DESCRIPTOR->getSettingsTitleResId()I"
private val GET_SETTINGS_CLICK_HANDLER_DESCRIPTOR =
    "$COMPOSE_SETTINGS_HOOK_DESCRIPTOR->getSettingsClickHandler()$FUNCTION0_DESCRIPTOR"
private val GET_SETTINGS_INTENT_DESCRIPTOR =
    "$COMPOSE_SETTINGS_HOOK_DESCRIPTOR->getSettingsIntent()$INTENT_DESCRIPTOR"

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
internal class SettingsRowModelTarget(
    val builderMethod: MethodReference,
    val method: MethodReference,
    val titleBaseType: String,
    val titleType: String,
    val titleResourceField: FieldReference,
    val titleConstructor: MethodReference,
    val iconParameterIndex: Int,
    val clickParameterIndex: Int,
    /** Kotlin default-argument mask parameter, or -1 when the constructor has none. */
    val maskParameterIndex: Int,
)

internal data class SettingsRowModelFullConstructor(
    val constructor: MethodReference,
    val iconParameterIndex: Int,
    val clickParameterIndex: Int,
    val targetParameterIndex: Int,
)

internal data class SettingsSectionListHookSite(
    val sectionInitIndex: Int,
    val listRegister: Int,
)

internal data class SearchableSettingsItemFields(
    val itemType: String,
    val titleField: FieldReference,
    val targetField: FieldReference,
)

internal data class SettingsSearchClickTarget(
    val method: MethodReference,
    val itemReadIndex: Int,
    val itemRegister: Int,
    val itemTitleField: FieldReference,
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
    return requireAtMostOne(
        label = "NewX settings row model target",
        candidates = targets.distinctBy { target -> target.method.toString() },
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
                instruction.getReference<MethodReference>()?.takeIf { reference ->
                    index > titleConstructorIndex &&
                    (instruction.opcode == Opcode.INVOKE_DIRECT ||
                        instruction.opcode == Opcode.INVOKE_DIRECT_RANGE) &&
                        reference.name == "<init>" &&
                        reference.definingClass != titleConstructor.definingClass &&
                        instruction.registersUsed.getOrNull(1)?.let { argument ->
                            instructions.valueReachesRegister(titleConstructorIndex, titleRegister, index, argument)
                        } == true
                }
            }.distinctBy(MethodReference::toString)

    val titleClass =
        classDefinition(titleConstructor.definingClass) ?: return null
    val titleBaseType = titleClass.superclass ?: return null
    // The builder calls the Kotlin default-argument constructor (trailing mask `I`) or the
    // full one; the layout is judged on the parameters without the mask.
    val models =
        invokedConstructors.mapNotNull { reference ->
            val parameters = reference.parameterTypes.map(CharSequence::toString)
            val maskIndex = if (parameters.lastOrNull() == "I") parameters.lastIndex else -1
            val layout =
                rowModelLayout(
                    if (maskIndex >= 0) parameters.dropLast(1) else parameters,
                    titleBaseType,
                ) ?: return@mapNotNull null
            Triple(reference, layout, maskIndex)
        }
    requireAtMostOne(
        label = "NewX settings row model constructor in $method",
        candidates = models,
        describe = { (reference, _, _) -> reference.toString() },
    )?.let { (constructor, layout, maskIndex) ->
        val titleResourceField =
            requireExactlyOne(
                label = "NewX settings text-model resource field",
                candidates =
                    titleClass.fields.filter { field ->
                        field.type == "I" && !AccessFlags.STATIC.isSet(field.accessFlags)
                    },
            )
        return SettingsRowModelTarget(
            builderMethod =
                ImmutableMethodReference(
                    method.definingClass,
                    method.name,
                    method.parameterTypes.map(CharSequence::toString),
                    method.returnType,
                ),
            method = constructor,
            titleBaseType = titleBaseType,
            titleType = titleClass.type,
            titleResourceField =
                ImmutableFieldReference(titleClass.type, titleResourceField.name, "I"),
            titleConstructor =
                ImmutableMethodReference(
                    titleConstructor.definingClass,
                    titleConstructor.name,
                    titleConstructor.parameterTypes,
                    titleConstructor.returnType,
                ),
            iconParameterIndex = layout.iconIndex,
            clickParameterIndex = layout.clickIndex,
            maskParameterIndex = maskIndex,
        )
    }
    return null
}

private data class RowModelLayout(
    val iconIndex: Int,
    val clickIndex: Int,
)

/**
 * Semantic roles of the row model constructor: a title and a subtitle of the same text-model base
 * type, the app icon type, an "is selected"-style flag and the click `Function0`. Trailing
 * destination/menu parameters and Kotlin default-mask ints are not part of the contract.
 */
private fun rowModelLayout(
    parameters: List<CharSequence>,
    titleBaseType: String,
): RowModelLayout? {
    val descriptors = parameters.map(CharSequence::toString)
    if (descriptors.any { it == "J" || it == "D" }) return null
    if (descriptors.size < 6 || descriptors.take(2) != listOf(titleBaseType, titleBaseType)) return null
    if (descriptors.takeLast(1) == listOf("I")) return null
    val iconIndex = descriptors.indexOfFirst { it.startsWith(ICONS_SCOPE) }
    if (iconIndex != 2) return null
    val flagIndex = descriptors.indexOf("Z")
    val clickIndex = descriptors.indexOf(FUNCTION0_DESCRIPTOR)
    if (flagIndex < 0 || clickIndex < flagIndex) return null
    if (descriptors.count { it == FUNCTION0_DESCRIPTOR } != 1) return null
    return RowModelLayout(iconIndex, clickIndex)
}

/**
 * Resolves the full (non-default-mask) `SettingsListItem` constructor along with its icon, click,
 * and navigation-target parameter indices.
 */
internal fun resolveRowModelFullConstructor(
    rowClass: ClassDef,
    titleBaseType: String,
    targetInterfaceType: String,
): SettingsRowModelFullConstructor {
    val fullConstructors =
        rowClass.methods.mapNotNull { method ->
            if (method.name != "<init>" || method.returnType != "V") return@mapNotNull null
            val parameters = method.parameterTypes.map(CharSequence::toString)
            if (parameters.lastOrNull() == "I") return@mapNotNull null
            val layout = rowModelLayout(parameters, titleBaseType) ?: return@mapNotNull null
            Triple(method, parameters, layout)
        }
    val (constructor, parameters, layout) =
        requireExactlyOne(
            label = "NewX settings row model full constructor for ${rowClass.type}",
            candidates = fullConstructors,
            describe = { (method, _, _) -> method.toString() },
        )
    val targetParameterIndex =
        requireExactlyOne(
            label = "NewX settings row model navigation target parameter",
            candidates = parameters.indices.filter { index -> parameters[index] == targetInterfaceType },
        )
    if (parameters.size + 2 > 15) {
        throw PatchException(
            "NewX settings row model full constructor ${constructor} exceeds 4-bit register limit",
        )
    }
    return SettingsRowModelFullConstructor(
        constructor =
            ImmutableMethodReference(
                constructor.definingClass,
                constructor.name,
                parameters,
                constructor.returnType,
            ),
        iconParameterIndex = layout.iconIndex,
        clickParameterIndex = layout.clickIndex,
        targetParameterIndex = targetParameterIndex,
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
 * Locates the root `SettingsListSection.<init>` call and its `List` items register inside the
 * root Settings list builder.
 */
internal fun resolveSettingsSectionListHookSite(
    builderMethod: Method,
    sectionTypes: Set<String>,
): SettingsSectionListHookSite {
    val instructions = builderMethod.instructions.toList()
    val sites =
        instructions.mapIndexedNotNull { index, instruction ->
            if (instruction.opcode !in setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE)) {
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
            SettingsSectionListHookSite(
                sectionInitIndex = index,
                listRegister = listRegister,
            )
        }
    return requireExactlyOne(
        label = "NewX root SettingsListSection constructor call in $builderMethod",
        candidates = sites,
    )
}

/**
 * Appends a separate Piko Settings row to the redesigned root Settings section list so the stock
 * "Additional resources" row remains visible and searchable alongside Piko Settings.
 */
internal fun patchSettingsRowModel(
    target: SettingsRowModelTarget,
    pikoIcon: (iconType: String) -> MethodReference,
) {
    val searchableItem = resolveSearchableSettingsItemFromBytecode(target)
    val rowClass =
        classDefByOrNull(target.method.definingClass)
            ?: throw PatchException("NewX settings row model class was not found: ${target.method.definingClass}")
    val fullCtor =
        resolveRowModelFullConstructor(
            rowClass = rowClass,
            titleBaseType = target.titleBaseType,
            targetInterfaceType = searchableItem.targetField.type,
        )
    val navigateToIntentMethods =
        Fingerprint(
            name = "toString",
            returnType = "Ljava/lang/String;",
            parameters = emptyList(),
            filters = listOf(string(NAVIGATE_TO_INTENT_LABEL)),
        ).matchAllOrNull().orEmpty().map { it.method }
    val navigateToIntentCtor =
        resolveNavigateToIntentConstructor(
            toStringMethods = navigateToIntentMethods,
            targetInterfaceType = searchableItem.targetField.type,
        ) { type ->
            classDefByOrNull(type)
        }
    val sectionTypes =
        Fingerprint(
            name = "toString",
            returnType = "Ljava/lang/String;",
            parameters = emptyList(),
            filters = listOf(string(SETTINGS_LIST_SECTION_TITLE_LABEL)),
        ).matchAllOrNull().orEmpty().mapTo(mutableSetOf()) { it.classDef.type }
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
    val hookSite = resolveSettingsSectionListHookSite(builderMethod, sectionTypes)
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
    val registerCount = paramCount + 3
    val scratch = paramCount + 1
    val listParamReg = paramCount + 2
    if (scratch > 15) {
        throw PatchException("NewX append Piko settings row helper scratch register v$scratch exceeds 4-bit limit")
    }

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
        newInstance(0, fullCtor.constructor.definingClass)
        for (index in 0 until paramCount) {
            val reg = index + 1
            when (index) {
                0 -> {
                    newInstance(reg, rowTarget.titleType)
                    invokeStatic(methodReference(GET_SETTINGS_TITLE_RES_ID_DESCRIPTOR))
                    moveResult(scratch, "I")
                    invokeDirect(rowTarget.titleConstructor, reg, scratch)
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
                    moveResult(scratch, INTENT_DESCRIPTOR)
                    newInstance(reg, navigateToIntentCtor.definingClass)
                    invokeDirect(navigateToIntentCtor, reg, scratch)
                }

                else -> {
                    constInt(reg, 0)
                }
            }
        }
        invokeDirect(fullCtor.constructor, *IntArray(paramCount + 1) { it })
        // Copy incoming list to 4-bit v2 because ArrayList.<init>(Collection) is invoked non-range.
        move(2, listParamReg, LIST_DESCRIPTOR)
        newInstance(1, ARRAY_LIST_DESCRIPTOR)
        invokeDirect(methodReference("$ARRAY_LIST_DESCRIPTOR-><init>(Ljava/util/Collection;)V"), 1, 2)
        invokeVirtual(methodReference("$ARRAY_LIST_DESCRIPTOR->add(Ljava/lang/Object;)Z"), 1, 0)
        returnObject(1)
    }
    return helper
}

private fun resolveSearchableSettingsItemFromBytecode(rowTarget: SettingsRowModelTarget): SearchableSettingsItemFields {
    val searchableMethods =
        Fingerprint(
            name = "toString",
            returnType = "Ljava/lang/String;",
            parameters = emptyList(),
            filters = listOf(string(SEARCHABLE_SETTINGS_ITEM_TITLE_LABEL)),
        ).matchAllOrNull().orEmpty().map { it.method }
    return resolveSearchableSettingsItem(
        toStringMethods = searchableMethods,
        titleBaseType = rowTarget.titleBaseType,
        rowModelParameterTypes = rowTarget.method.parameterTypes.mapTo(mutableSetOf()) { it.toString() },
    )
}

/**
 * Selects the redesigned `SearchableSettingsItem` model whose `title` and `target` field types
 * match the row model contract, excluding the legacy settings search item model.
 */
internal fun resolveSearchableSettingsItem(
    toStringMethods: Collection<Method>,
    titleBaseType: String,
    rowModelParameterTypes: Set<String>,
): SearchableSettingsItemFields {
    val candidates =
        toStringMethods.mapNotNull { method ->
            val titleField = method.fieldForToStringLabel(SEARCHABLE_SETTINGS_ITEM_TITLE_LABEL)
            val targetField = method.fieldForToStringLabel(SEARCHABLE_SETTINGS_ITEM_TARGET_LABEL)
            if (titleField.type != titleBaseType || targetField.type !in rowModelParameterTypes) {
                return@mapNotNull null
            }
            SearchableSettingsItemFields(
                itemType = method.definingClass,
                titleField =
                    ImmutableFieldReference(
                        titleField.definingClass,
                        titleField.name,
                        titleField.type,
                    ),
                targetField =
                    ImmutableFieldReference(
                        targetField.definingClass,
                        targetField.name,
                        targetField.type,
                    ),
            )
        }
    return requireExactlyOne(
        label = "NewX searchable settings item model",
        candidates = candidates,
    )
}

/**
 * Selects the redesigned search `ResultClicked(item=...)` event field carrying the resolved
 * `SearchableSettingsItem`, excluding legacy search events.
 */
internal fun resolveResultClickedItemField(
    toStringMethods: Collection<Method>,
    searchableItemType: String,
): FieldReference {
    val candidates =
        toStringMethods.mapNotNull { method ->
            val itemField = method.fieldForToStringLabel(RESULT_CLICKED_ITEM_LABEL)
            if (itemField.type != searchableItemType) return@mapNotNull null
            ImmutableFieldReference(itemField.definingClass, itemField.name, itemField.type)
        }
    return requireExactlyOne(
        label = "NewX settings search ResultClicked item field",
        candidates = candidates,
    )
}

/**
 * Locates the unique external `V`-returning click handler read of `ResultClicked.item` so search
 * result taps can be intercepted before navigating to the fallback destination.
 */
internal fun resolveSettingsSearchClickTargetInMethods(
    methods: Collection<Method>,
    resultClickedItemField: FieldReference,
    searchableItemTitleField: FieldReference,
): SettingsSearchClickTarget {
    val immutableTitleField =
        ImmutableFieldReference(
            searchableItemTitleField.definingClass,
            searchableItemTitleField.name,
            searchableItemTitleField.type,
        )
    val candidates =
        methods.flatMap { method ->
            if (method.definingClass == resultClickedItemField.definingClass || method.returnType != "V") {
                return@flatMap emptyList()
            }
            val instructions = method.instructions.toList()
            instructions.mapIndexedNotNull { index, instruction ->
                if (instruction.opcode != Opcode.IGET_OBJECT || index + 1 >= instructions.size) {
                    return@mapIndexedNotNull null
                }
                val reference = instruction.getReference<FieldReference>() ?: return@mapIndexedNotNull null
                if (reference.definingClass != resultClickedItemField.definingClass ||
                    reference.name != resultClickedItemField.name ||
                    reference.type != resultClickedItemField.type
                ) {
                    return@mapIndexedNotNull null
                }
                SettingsSearchClickTarget(
                    method =
                        ImmutableMethodReference(
                            method.definingClass,
                            method.name,
                            method.parameterTypes.map(CharSequence::toString),
                            method.returnType,
                        ),
                    itemReadIndex = index,
                    itemRegister = (instruction as OneRegisterInstruction).registerA,
                    itemTitleField = immutableTitleField,
                )
            }
        }
    return requireExactlyOne(
        label = "NewX settings search result click handler",
        candidates = candidates,
    )
}

internal fun resolveSettingsSearchClickTarget(rowTarget: SettingsRowModelTarget): SettingsSearchClickTarget {
    val searchableItem = resolveSearchableSettingsItemFromBytecode(rowTarget)

    val resultClickedMethods =
        Fingerprint(
            name = "toString",
            returnType = "Ljava/lang/String;",
            parameters = emptyList(),
            filters = listOf(string(RESULT_CLICKED_ITEM_LABEL)),
        ).matchAllOrNull().orEmpty().map { it.method }
    val resultClickedItemField =
        resolveResultClickedItemField(
            toStringMethods = resultClickedMethods,
            searchableItemType = searchableItem.itemType,
        )

    val handlerMethods =
        Fingerprint(
            returnType = "V",
            filters =
                listOf(
                    fieldAccess(
                        opcode = Opcode.IGET_OBJECT,
                        definingClass = resultClickedItemField.definingClass,
                        name = resultClickedItemField.name,
                        type = resultClickedItemField.type,
                    ),
                ),
        ).matchAllOrNull().orEmpty().map { it.method }
    return resolveSettingsSearchClickTargetInMethods(
        methods = handlerMethods,
        resultClickedItemField = resultClickedItemField,
        searchableItemTitleField = searchableItem.titleField,
    )
}

/**
 * Intercepts taps on Piko Settings inside the redesigned Settings Search handler before it
 * navigates to `SearchableSettingsItem.target` ("Additional resources").
 */
internal fun patchSettingsSearchClick(
    rowTarget: SettingsRowModelTarget,
    searchTarget: SettingsSearchClickTarget,
) {
    val mutable =
        requireExactlyOne(
            label = "NewX settings search click handler ${searchTarget.method}",
            candidates =
                mutableClassDefBy(searchTarget.method.definingClass).methods.filter { method ->
                    method.name == searchTarget.method.name &&
                        method.parameterTypes == searchTarget.method.parameterTypes &&
                        method.returnType == searchTarget.method.returnType
                },
        )
    mutable.insertHook(index = searchTarget.itemReadIndex + 1, relocateBranchTargets = false) {
        val scratch = scratchRegister(RegisterLimit.FOUR_BIT)
        val expected = scratchRegister(RegisterLimit.FOUR_BIT)
        val itemReg =
            if (searchTarget.itemRegister <= 15) {
                searchTarget.itemRegister
            } else {
                move(scratch, searchTarget.itemRegister, searchTarget.itemTitleField.definingClass)
                scratch
            }
        iget(scratch, itemReg, searchTarget.itemTitleField)
        instanceOf(expected, scratch, rowTarget.titleType)
        ifEqz(expected, Target.Original)
        checkCast(scratch, rowTarget.titleType)
        iget(scratch, scratch, rowTarget.titleResourceField)
        invokeStatic(methodReference(GET_SETTINGS_TITLE_RES_ID_DESCRIPTOR))
        moveResult(expected, "I")
        ifNe(scratch, expected, Target.Original)
        invokeStatic(methodReference(GET_SETTINGS_CLICK_HANDLER_DESCRIPTOR))
        moveResult(scratch, FUNCTION0_DESCRIPTOR)
        invokeInterface(methodReference(FUNCTION0_INVOKE_DESCRIPTOR), scratch)
        returnVoid()
    }
}
