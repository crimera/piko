package app.crimera.patches.newx.misc.drawer

import app.crimera.patches.newx.misc.inlineactions.findLiveParameterRegister
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.MultiChoiceSettingDefinition
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.SettingsRegistrationState
import app.crimera.patches.settings.ToggleSettingDefinition
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.injectRead
import app.crimera.patches.newx.settings.newXCustomScreen
import app.crimera.patches.newx.settings.newXSettingsPatch
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.settings.pikoSettingsIconGetter
import app.crimera.patches.newx.settings.resolveSettingsIconField
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.settings.newXMultiChoice
import app.crimera.patches.newx.misc.navbar.NewXNavBarTabData
import app.crimera.patches.newx.misc.inlineactions.parameterRegister
import app.crimera.patches.newx.misc.inlineactions.provesParameterValue
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.newx.misc.navbar.NewXTabDataFingerprint
import app.crimera.patches.newx.misc.navbar.resolveNavBarItemContent
import app.crimera.patches.newx.models.resolveCurrentMethod
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.hasResourceId
import app.morphe.patcher.resource.resourceId
import app.crimera.patches.newx.misc.navbar.validateNewXNavBarTabData
import app.crimera.patches.newx.misc.navbar.resolveIconDrawables
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.COMPOSE_SETTINGS_HOOK_DESCRIPTOR
import app.crimera.patches.newx.utils.Constants.DRAWER_CATALOG_DESCRIPTOR
import app.crimera.patches.newx.utils.Constants.DRAWER_EDITOR_DESCRIPTOR
import app.crimera.patches.newx.utils.Constants.DRAWER_ITEM_FILTER_DESCRIPTOR
import app.crimera.patches.newx.utils.Constants.DRAWER_TAB_OPENER_DESCRIPTOR
import app.crimera.patches.newx.utils.Constants.PIKO_SETTINGS_ICON_DESCRIPTOR
import app.crimera.patches.newx.utils.Constants.SETTINGS_REGISTRY_DESCRIPTOR
import app.crimera.patches.common.hasComposeShape
import app.crimera.patches.common.parameterDescriptors
import app.crimera.bytecode.Block
import app.crimera.bytecode.Target
import app.crimera.bytecode.fieldReference
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.common.scopedMatchAllOrNull
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.util.cloneMutable
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.numberOfParameterRegisters
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml

private const val DRAWER_RESOURCE_ITEM_ID_PREFIX = "RESOURCE_NAME_"
private const val DRAWER_RESOURCE_TYPE = "string"
/** Skip target of the replaced `DrawerTabOpener` shortcut bodies: the component was never captured. */
private const val DRAWER_TAB_DONE_LABEL = "piko_drawer_tab_done"
private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
private const val FUNCTION1_DESCRIPTOR = "Lkotlin/jvm/functions/Function1;"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"

/**
 * Resolves the current APK's string entry names before the bytecode patch emits option IDs.
 * Resource IDs are intentionally not used as persisted identifiers: aapt2 is free to renumber
 * them on every app update.
 */
private object DrawerResourceNames {
    @Volatile
    private var namesById: Map<Int, String> = emptyMap()

    fun replace(names: Map<Int, String>) {
        namesById = names.toMap()
    }

    fun requireName(resourceId: Int): String =
        namesById[resourceId]
            ?: throw PatchException(
                "NewX drawer string resource has no entry name: " +
                    "0x${resourceId.toUInt().toString(16)}",
            )
}

/**
 * The resource mapping patch decodes resources.arsc to public.xml. Keep the reverse lookup in a
 * drawer-local table so the bytecode patch can turn discovered string IDs into stable names.
 */
private val drawerResourceNamesPatch =
    patch {

        execute {
            resourceXml("res/values/public.xml").use { publicXml ->
                val entries = linkedMapOf<Int, String>()
                publicXml.elements("public").forEach { element ->
                    if (element.attribute("type") != DRAWER_RESOURCE_TYPE) return@forEach

                    val idText = element.attribute("id").orEmpty()
                    val resourceId =
                        idText
                            .removePrefix("0x")
                            .toLongOrNull(16)
                            ?.takeIf { it in 1..0xffffffffL }
                            ?.toInt()
                            ?: throw PatchException(
                                "Invalid NewX drawer string resource id: $idText",
                            )
                    val entryName = element.attribute("name").orEmpty()
                    if (entryName.isBlank()) {
                        throw PatchException(
                            "NewX drawer string resource 0x${resourceId.toUInt().toString(16)} " +
                                "has no entry name",
                        )
                    }
                    val previousName = entries.put(resourceId, entryName)
                    if (previousName != null && previousName != entryName) {
                        throw PatchException(
                            "Duplicate NewX drawer string resource id " +
                                "0x${resourceId.toUInt().toString(16)}: " +
                                "$previousName and $entryName",
                        )
                    }
                }
                if (entries.isEmpty()) {
                    throw PatchException("NewX drawer resource table has no string entries")
                }
                DrawerResourceNames.replace(entries)
            }
        }
    }

/**
 * THEME PATH: sun/moon IconButton pinned to the drawer bottom (content-desc
 * drawer_display_settings, opens theme settings). Takes no title, so filter by stable ID.
 * Shares its parameter shape with the under-review badge renderer; the material3
 * IconButton call below is what distinguishes it. The material3 owner/param slots use
 * prefix/wildcard types because the IconButton class shifts between releases.
 */
private fun isDrawerThemeToggleShape(method: Method): Boolean =
    method.parameterDescriptors().hasComposeShape(
        required =
            listOf(
                COMPOSER_DESCRIPTOR,
                "Landroidx/compose/ui/Modifier;",
                FUNCTION0_DESCRIPTOR,
            ),
        first = "I",
    )

private val DRAWER_THEME_TOGGLE_FILTERS =
    listOf(
        methodCall(
            definingClass = "Landroidx/compose/material3/",
            parameters =
                listOf(
                    "Lkotlin/jvm/functions/Function0;",
                    "Landroidx/compose/ui/Modifier;",
                    "Z",
                    "L",
                    "L",
                    "Lkotlin/jvm/functions/Function2;",
                    "Landroidx/compose/runtime/Composer;",
                    "I",
                    "I",
                ),
            returnType = "V",
        ),
    )

/**
 * Resource ids of the Get/Open Grok titles. The Grok button composable loads one of them as a
 * constant on 12.41 and 12.43, and the parameter list of that composable changed in between (12.43
 * added a fifth parameter), so the ids are the anchor rather than the parameter shape.
 */
private fun grokTitleResourceIds(): Set<Int> =
    listOf("drawer_get_grok", "drawer_open_grok")
        .filter { hasResourceId(ResourceType.STRING, it) }
        .map { resourceId(ResourceType.STRING, it).toInt() }
        .toSet()

/** Whether [method] loads any of [resourceIds] as an integer constant. */
private fun Method.loadsAnyResourceId(resourceIds: Set<Int>): Boolean =
    resourceIds.isNotEmpty() && implementation?.instructions?.any { instruction ->
        instruction.opcode in NARROW_CONST_OPCODES &&
            (instruction as? NarrowLiteralInstruction)?.narrowLiteral?.let { it in resourceIds } == true
    } == true

private val NARROW_CONST_OPCODES = setOf(Opcode.CONST, Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST_HIGH16)

/** Void composable in [definingClass] scope that loads a Grok title id. */
private fun grokButtonFingerprint(definingClass: String): Fingerprint {
    val resourceIds = grokTitleResourceIds()
    return Fingerprint(
        definingClass = definingClass,
        returnType = "V",
        custom = { method, _ -> method.loadsAnyResourceId(resourceIds) },
    )
}

// Title-based filtering for rows that expose localized titles.
private fun MutableMethod.injectDrawerItemGuard(hiddenItems: MultiChoiceSettingDefinition) {
    val stringParamIndex =
        parameterTypes.indexOf("Ljava/lang/String;").takeIf { it >= 0 }
            ?: throw PatchException("NewX drawer item renderer does not have a String parameter: $this")
    val titleParameterRegister = parameterRegister(stringParamIndex)
    injectDrawerGuard(
        hiddenItems = hiddenItems,
        predicateMethod = "shouldHide",
        // The title is loaded from the parameter, so neither injected register may reuse it.
        readExcludedRegisters = listOf(titleParameterRegister),
        scratchExcludedRegisters = listOf(titleParameterRegister),
    ) { titleRegister ->
        move(titleRegister, titleParameterRegister, "Ljava/lang/String;")
    }
}

// ID-based filtering for title-less buttons (Grok, theme toggle).
private fun MutableMethod.injectFixedDrawerItemGuard(
    hiddenItems: MultiChoiceSettingDefinition,
    itemId: String,
) {
    injectDrawerGuard(
        hiddenItems = hiddenItems,
        predicateMethod = "shouldHideId",
        // The title is a literal, so no app register has to survive the read; the scratch
        // register below keeps the exclusion list of the lookup it replaces.
        readExcludedRegisters = emptyList(),
        scratchExcludedRegisters = (0 until numberOfParameterRegisters).toList(),
    ) { titleRegister ->
        constString(titleRegister, itemId)
    }
}

/**
 * Hides the rendered row when [predicateMethod] classifies it as hidden. The setting read and the
 * guard both sit in front of the renderer's first instruction; [titleLoader] loads the row title
 * into the scratch register the guard allocated for it.
 *
 * @param readExcludedRegisters registers the setting read must leave alone, because the guard
 *   still reads them.
 * @param scratchExcludedRegisters registers the guard's scratch register must avoid, in addition
 *   to the read's register and the registers the liveness search reports as free.
 */
private fun MutableMethod.injectDrawerGuard(
    hiddenItems: MultiChoiceSettingDefinition,
    predicateMethod: String,
    readExcludedRegisters: List<Int>,
    scratchExcludedRegisters: List<Int>,
    titleLoader: Block.(titleRegister: Int) -> Unit,
) {
    if (instructions.isEmpty()) {
        throw PatchException("NewX drawer item renderer has no instructions: $this")
    }
    val read =
        hiddenItems.injectRead(
            method = this,
            index = 0,
            excludedRegisters = readExcludedRegisters,
            registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
        )
    insertHook(
        index = read.nextIndex,
        // The read's set is live across the guard, so the scratch register must not reuse it.
        excludedRegisters = scratchExcludedRegisters + read.register,
        // The guard consumes the set the read block produced, so a branch that reaches the
        // original first instruction keeps jumping to it instead of into the guard.
        relocateBranchTargets = false,
    ) {
        val titleRegister = scratchRegister()
        titleLoader(titleRegister)
        invokeStatic(
            methodReference(
                "$DRAWER_ITEM_FILTER_DESCRIPTOR->$predicateMethod(Ljava/lang/String;Ljava/util/Set;)Z",
            ),
            titleRegister,
            read.register,
        )
        moveResult(titleRegister, "Z")
        ifEqz(titleRegister, Target.Original)
        returnVoid()
    }
}

private fun resourceDrawerOptionId(resourceId: Int): String =
    DRAWER_RESOURCE_ITEM_ID_PREFIX + DrawerResourceNames.requireName(resourceId)

// Catalog ids for the editor shortcuts. Mirrors DrawerEditorFragment.SHORTCUTS.
private const val DRAWER_SHORTCUT_PIKO = "DRAWER_SHORTCUT_PIKO"
private const val PIKO_SETTINGS_ICON_DRAWABLE_ID_DESCRIPTOR =
    "$PIKO_SETTINGS_ICON_DESCRIPTOR->getDrawableId()I"
private const val DRAWER_REGISTER_ITEM_DESCRIPTOR =
    "$DRAWER_CATALOG_DESCRIPTOR->registerItem(Ljava/lang/String;I)V"
private const val SETTINGS_REGISTER_CHOICE_OPTION_RESOURCE_DESCRIPTOR =
    "$SETTINGS_REGISTRY_DESCRIPTOR->registerChoiceOptionResource(Ljava/lang/String;Ljava/lang/String;IZ)V"
private const val DRAWER_SHORTCUT_MESSAGES = "DRAWER_SHORTCUT_MESSAGES"
private const val DRAWER_SHORTCUT_GROK = "DRAWER_SHORTCUT_GROK"
private const val DRAWER_SHORTCUT_NOTIFICATIONS = "DRAWER_SHORTCUT_NOTIFICATIONS"

private data class DrawerCatalogEntry(
    val optionId: String,
    val iconField: FieldReference?,
)

private fun injectDrawerCatalog(
    nativeEntries: List<DrawerCatalogEntry>,
    shortcutIcons: Map<String, FieldReference>,
) {
    val iconFields =
        (nativeEntries.mapNotNull { it.iconField } + shortcutIcons.values)
            .distinctBy(FieldReference::toString)
    val drawables = resolveIconDrawables(iconFields)
    SettingsRegistrationState.inject {
        nativeEntries.forEach { entry ->
            val drawable = entry.iconField?.let { drawables[it.toString()] } ?: 0
            emitDrawerCatalogEntry(entry.optionId, drawable)
        }
        shortcutIcons.forEach { (optionId, iconField) ->
            emitDrawerCatalogEntry(optionId, drawables.getValue(iconField.toString()))
        }
        // The Piko drawable is added by the patch, so its id only exists at runtime.
        constString(0, DRAWER_SHORTCUT_PIKO)
        invokeStatic(methodReference(PIKO_SETTINGS_ICON_DRAWABLE_ID_DESCRIPTOR))
        moveResult(1, "I")
        invokeStatic(methodReference(DRAWER_REGISTER_ITEM_DESCRIPTOR), 0, 1)
        listOf("GROK", "THEME_TOGGLE").forEach { optionId ->
            emitDrawerCatalogEntry(optionId, 0)
        }
    }
}

private fun Block.emitDrawerCatalogEntry(optionId: String, drawable: Int) {
    constString(0, optionId)
    constInt(1, drawable)
    invokeStatic(methodReference(DRAWER_REGISTER_ITEM_DESCRIPTOR), 0, 1)
}

private fun injectDynamicDrawerOptions(
    hiddenItems: MultiChoiceSettingDefinition,
    resourceIds: List<Int>,
) {
    if (resourceIds.isEmpty()) {
        throw PatchException("Expected at least one dynamic NewX drawer title resource")
    }
    SettingsRegistrationState.inject {
        resourceIds.distinct().forEach { resourceId ->
            constString(0, hiddenItems.id)
            constString(1, resourceDrawerOptionId(resourceId))
            constInt(2, resourceId)
            constInt(3, 0)
            invokeStatic(
                methodReference(SETTINGS_REGISTER_CHOICE_OPTION_RESOURCE_DESCRIPTOR),
                0,
                1,
                2,
                3,
            )
        }
    }
}

/**
 * ITEM-MODEL PATH. Hides rows by title in the titled renderers, lists the mapped item titles as
 * options, and registers the Piko settings row and the shortcut rows after the settings and Profile
 * item rows. Navigation, catalog and fixed-ID behaviors are shared with the title-row path.
 */
private fun applyItemModelDrawer(
    model: DrawerItemModel,
    hiddenItems: MultiChoiceSettingDefinition,
) {
    // HIDE: every renderer that receives a mapped item title.
    model.titledRenderers.forEach { renderer -> renderer.mutableMethod().injectDrawerItemGuard(hiddenItems) }

    // OPTIONS + CATALOG: titles loaded by the mapper, with the icon of the item that loads them.
    val titleIcons = linkedMapOf<Int, FieldReference?>()
    model.branches.forEach { branch ->
        (branch.titleResourceIds + branch.nestedTitleResourceIds).forEach { resourceId ->
            if (titleIcons[resourceId] == null) titleIcons[resourceId] = branch.iconField
        }
    }
    injectDynamicDrawerOptions(hiddenItems = hiddenItems, resourceIds = titleIcons.keys.toList())

    val tabDataMatch =
        requireExactlyOne(
            label = "NewX tabData builder",
            candidates = NewXTabDataFingerprint.scopedMatchAll(),
        )
    val tabData = validateNewXNavBarTabData(tabDataMatch)
    val tabIconFields = resolveNavBarItemContent(tabData).tabIconFields
    val messagesIcon = tabIconFields["DM"] ?: throw PatchException("NewX Messages tab icon was not resolved")
    val grokIcon = tabIconFields["GROK"] ?: throw PatchException("NewX Grok tab icon was not resolved")
    val notificationsIcon =
        tabIconFields["NOTIFICATIONS"] ?: throw PatchException("NewX Notifications tab icon was not resolved")
    injectDrawerCatalog(
        nativeEntries =
            titleIcons.map { (resourceId, iconField) ->
                DrawerCatalogEntry(
                    resourceDrawerOptionId(resourceId),
                    iconField?.takeIf { it.type.startsWith("Lcom/x/icons/") },
                )
            },
        shortcutIcons =
            mapOf(
                DRAWER_SHORTCUT_MESSAGES to messagesIcon,
                DRAWER_SHORTCUT_GROK to grokIcon,
                DRAWER_SHORTCUT_NOTIFICATIONS to notificationsIcon,
            ),
    )
    val tabNavigation = resolveItemDrawerTabNavigation(tabData, model)
    hookDrawerTabComponent(tabNavigation.componentClass)
    replaceDrawerTabOpenerBodies(tabNavigation)

    // ANCHORS: the settings item (resolved settings icon) and the Profile item.
    val iconType = resolveDrawerAnchorIconType(model)
    val settingsIconField = resolveSettingsIconField(iconType)
    model.requireUniqueIconBranch(settingsIconField, "the settings item")
    val profileIconField =
        model.uniqueIconFieldForTitle(
            resourceId(ResourceType.STRING, "drawer_profile_title").toInt(),
            "drawer_profile_title",
        )
    val pikoRow =
        DrawerRowContent(
            icon = DrawerRowIcon.Accessor(pikoSettingsIconGetter(iconType)),
            titleDescriptor = "$DRAWER_TAB_OPENER_DESCRIPTOR->getPikoSettingsTitle()Ljava/lang/String;",
            clickDescriptor = "$COMPOSE_SETTINGS_HOOK_DESCRIPTOR->getSettingsClickHandler()$FUNCTION0_DESCRIPTOR",
        )
    val shortcutRows =
        listOf(
            DrawerRowContent(
                icon = DrawerRowIcon.Field(messagesIcon),
                titleDescriptor = "$DRAWER_TAB_OPENER_DESCRIPTOR->getMessagesTitle()Ljava/lang/String;",
                clickDescriptor = "$DRAWER_TAB_OPENER_DESCRIPTOR->getMessagesClickHandler()$FUNCTION0_DESCRIPTOR",
            ),
            DrawerRowContent(
                icon = DrawerRowIcon.Field(grokIcon),
                titleDescriptor = "$DRAWER_TAB_OPENER_DESCRIPTOR->getGrokTitle()Ljava/lang/String;",
                clickDescriptor = "$DRAWER_TAB_OPENER_DESCRIPTOR->getGrokClickHandler()$FUNCTION0_DESCRIPTOR",
            ),
            DrawerRowContent(
                icon = DrawerRowIcon.Field(notificationsIcon),
                titleDescriptor = "$DRAWER_TAB_OPENER_DESCRIPTOR->getNotificationsTitle()Ljava/lang/String;",
                clickDescriptor =
                    "$DRAWER_TAB_OPENER_DESCRIPTOR->getNotificationsClickHandler()$FUNCTION0_DESCRIPTOR",
            ),
        )
    registerDrawerRowBlock(IconGatedRowBlock(settingsIconField, listOf(pikoRow), "piko_drawer_settings"))
    registerDrawerRowBlock(IconGatedRowBlock(profileIconField, shortcutRows, "piko_drawer_shortcuts"))

    // THEME PATH / GROK PATH: same title-less widgets as the title-row path, in the item owner class.
    val themeMatches =
        Fingerprint(
            definingClass = model.ownerClass,
            returnType = "V",
            custom = { method, _ -> isDrawerThemeToggleShape(method) },
            filters = DRAWER_THEME_TOGGLE_FILTERS,
        ).matchAllOrNull().orEmpty().distinctBy { it.originalMethod.toString() }
    requireAtMostOne(
        label = "NewX drawer theme toggle",
        candidates = themeMatches,
    )?.method?.injectFixedDrawerItemGuard(hiddenItems, "THEME_TOGGLE")
    val grokMatches =
        grokButtonFingerprint(definingClass = model.ownerClass).matchAllOrNull().orEmpty()
            .distinctBy { it.originalMethod.toString() }
    requireAtMostOne(
        label = "NewX drawer Grok button",
        candidates = grokMatches,
    )?.method?.injectFixedDrawerItemGuard(hiddenItems, "GROK")
}

private data class DrawerTabNavigation(
    val componentClass: String,
    val enumType: String,
    val tabChangeFunctionField: FieldReference,
    val closerField: FieldReference,
    val closerMethod: MethodReference,
    val closerArgField: FieldReference,
)

private val CASE_END_OPCODES = setOf(Opcode.RETURN_OBJECT, Opcode.RETURN_VOID, Opcode.THROW)

private val INVOKE_INTERFACE_OPCODES = listOf(Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE)

private val INVOKE_FUNCTION1_OPCODES = INVOKE_INTERFACE_OPCODES + listOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE)

/** Function1 itself, or (12.52+) the concrete lambda class R8 types the tab callback field as. */
private fun String.implementsFunction1(): Boolean =
    this == FUNCTION1_DESCRIPTOR ||
        classDefByOrNull(this)?.interfaces?.contains(FUNCTION1_DESCRIPTOR) == true

/** Item-model drawers dispatch Communities from the landing component's item handler. */
/**
 * The `main/api` event fields an invoke's [argument] register is proven to hold at [callIndex]:
 * each one is a static read whose value reaches the argument on every path.
 */
private fun Method.closeEventFields(callIndex: Int, argument: Int): List<FieldReference> {
    val code = implementation?.instructions?.toList().orEmpty()
    return code.take(callIndex).withIndex().mapNotNull { (index, instruction) ->
        if (instruction.opcode != Opcode.SGET_OBJECT) return@mapNotNull null
        val field = instruction.getReference<FieldReference>() ?: return@mapNotNull null
        val load = instruction as OneRegisterInstruction
        field.takeIf {
            field.type.startsWith("Lcom/x/main/api/") &&
                provesValueFromInstruction(index, load.registerA, callIndex, argument)
        }
    }
}

/**
 * The drawer-close call after the tab change: the first Object-argument invoke-interface past it
 * that receives a main/api event on every path. The event read proves the call, so the call is
 * located by data flow rather than by its distance from the tab change.
 */
private fun Method.closeEventCallIndex(tabChangeIndex: Int): Int {
    val code = implementation?.instructions?.toList().orEmpty()
    return code.indices.firstOrNull { index ->
        if (index <= tabChangeIndex || code[index].opcode !in INVOKE_INTERFACE_OPCODES) return@firstOrNull false
        val reference = code[index].getReference<MethodReference>() ?: return@firstOrNull false
        val registers = code[index].registersUsed
        reference.parameterTypes.map(CharSequence::toString) == listOf(OBJECT_DESCRIPTOR) &&
            reference.returnType == "V" && registers.size == 2 &&
            closeEventFields(index, registers[1]).isNotEmpty()
    } ?: throw PatchException("NewX drawer close call after the tab change is missing in $this")
}

private fun resolveItemDrawerTabNavigation(
    tabData: NewXNavBarTabData,
    model: DrawerItemModel,
): DrawerTabNavigation {
    val itemType = model.itemRenderer.parameterTypes[model.itemParameterIndex].toString()
    val communitiesTitle = resourceId(ResourceType.STRING, "drawer_communities_title").toInt()
    val communitiesItem = requireExactlyOne(
        "NewX drawer Communities item", model.branchesWithTitle(communitiesTitle),
    ).itemType
    val legacyMatches = Fingerprint(
        parameters = listOf(itemType),
        returnType = "V",
        isStatic = false,
        filters = listOf(
            fieldAccess(opcode = Opcode.SGET_OBJECT, definingClass = communitiesItem, type = communitiesItem),
            fieldAccess(opcode = Opcode.SGET_OBJECT, definingClass = tabData.navigationType, name = "COMMUNITIES"),
            methodCall(
                definingClass = FUNCTION1_DESCRIPTOR,
                name = "invoke",
                parameters = listOf(OBJECT_DESCRIPTOR),
                returnType = OBJECT_DESCRIPTOR,
                opcodes = INVOKE_INTERFACE_OPCODES,
            ),
        ),
    ).scopedMatchAllOrNull().orEmpty()
    val method: Method
    val enumRead: Int
    val tabChange: Int
    if (legacyMatches.isNotEmpty()) {
        val match = requireExactlyOne("NewX item drawer Communities navigation", legacyMatches)
        method = match.originalMethod
        enumRead = match.instructionMatches[1].index
        tabChange = match.instructionMatches[2].index
    } else {
        // 12.52+ moves the Communities branch into a no-argument component method called inside
        // the Communities item guard, and types the tab callback as its concrete Function1 class.
        val dispatchCandidates =
            Fingerprint(
                parameters = listOf(itemType),
                returnType = "V",
                isStatic = false,
                filters = listOf(
                    fieldAccess(opcode = Opcode.SGET_OBJECT, definingClass = communitiesItem, type = communitiesItem),
                ),
            ).scopedMatchAll().flatMap { candidate ->
                val dispatchMethod = candidate.originalMethod
                val dispatchCode = dispatchMethod.instructions.toList()
                val offsets = dispatchCode.runningFold(0) { acc, insn -> acc + insn.codeUnits }
                val indexAtOffset = offsets.dropLast(1).withIndex().associate { (i, off) -> off to i }
                val sgetIndex = candidate.instructionMatches[0].index
                val guardIndex =
                    (sgetIndex + 1 until dispatchCode.size).firstOrNull { index ->
                        val insn = dispatchCode[index]
                        insn.opcode == Opcode.IF_EQZ || insn.opcode == Opcode.IF_NE ||
                            insn.opcode in CASE_END_OPCODES
                    } ?: return@flatMap emptyList()
                val guard = dispatchCode[guardIndex]
                if (guard.opcode != Opcode.IF_EQZ && guard.opcode != Opcode.IF_NE) {
                    return@flatMap emptyList()
                }
                val guardOffset = (guard as? OffsetInstruction)?.codeOffset ?: return@flatMap emptyList()
                val branchEnd = indexAtOffset[offsets[guardIndex] + guardOffset] ?: return@flatMap emptyList()
                if (branchEnd <= guardIndex) return@flatMap emptyList()
                (guardIndex + 1 until branchEnd).mapNotNull { callIndex ->
                    val insn = dispatchCode[callIndex]
                    if (insn.opcode != Opcode.INVOKE_VIRTUAL && insn.opcode != Opcode.INVOKE_DIRECT) {
                        return@mapNotNull null
                    }
                    val callee = insn.getReference<MethodReference>() ?: return@mapNotNull null
                    if (callee.definingClass != dispatchMethod.definingClass ||
                        callee.parameterTypes.isNotEmpty() ||
                        callee.returnType != "V"
                    ) {
                        return@mapNotNull null
                    }
                    dispatchMethod to callee
                }
            }
        val (_, callee) = requireExactlyOne(
            "NewX item drawer Communities dispatch",
            dispatchCandidates,
        ) { (owner, target) -> "$owner -> $target" }
        method = callee.resolveCurrentMethod("NewX drawer Communities method")
        val calleeCode = method.instructions.toList()
        enumRead = requireExactlyOne(
            "NewX drawer Communities enum read in $method",
            calleeCode.withIndex().filter { (_, instruction) ->
                instruction.opcode == Opcode.SGET_OBJECT &&
                    instruction.getReference<FieldReference>()?.let {
                        it.definingClass == tabData.navigationType && it.name == "COMMUNITIES"
                    } == true
            },
        ).index
        tabChange = requireExactlyOne(
            "NewX drawer Communities tab callback in $method",
            calleeCode.withIndex().filter { (index, instruction) ->
                val reference = instruction.getReference<MethodReference>() ?: return@filter false
                index > enumRead &&
                    instruction.opcode in INVOKE_FUNCTION1_OPCODES &&
                    reference.name == "invoke" &&
                    reference.parameterTypes.map(CharSequence::toString) == listOf(OBJECT_DESCRIPTOR) &&
                    reference.returnType == OBJECT_DESCRIPTOR &&
                    reference.definingClass.implementsFunction1()
            },
        ).index
    }
    val code = method.instructions.toList()
    val close = method.closeEventCallIndex(tabChange)
    val (tabFunction, tabArgument) = code[tabChange].registersUsed
    val (closeReceiver, closeArgument) = code[close].registersUsed
    val enumRegister = (code[enumRead] as OneRegisterInstruction).registerA
    if (!method.provesValueFromInstruction(enumRead, enumRegister, tabChange, tabArgument)) {
        throw PatchException("NewX drawer Communities enum does not reach the tab callback in $method")
    }

    fun componentField(callIndex: Int, register: Int): FieldReference = requireExactlyOne(
        "NewX drawer component field used at $callIndex in $method",
        code.take(callIndex).withIndex().mapNotNull { (index, instruction) ->
            if (instruction.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
            val field = instruction.getReference<FieldReference>() ?: return@mapNotNull null
            val read = instruction as TwoRegisterInstruction
            field.takeIf {
                field.definingClass == method.definingClass &&
                    method.provesParameterValue(index, read.registerB, method.p0Register) &&
                    method.provesValueFromInstruction(index, read.registerA, callIndex, register)
            }
        },
    )

    val tabChangeField = componentField(tabChange, tabFunction)
    val closeField = componentField(close, closeReceiver)
    val closeMethod = code[close].getReference<MethodReference>()
        ?: throw PatchException("NewX drawer close call has no method reference in $method")
    val closeArgumentField = method.closeEventFields(close, closeArgument).let { fields ->
        requireExactlyOne("NewX drawer close event in $method", fields)
    }
    if (!tabChangeField.type.implementsFunction1() || closeField.type != closeMethod.definingClass) {
        throw PatchException("NewX item drawer tab-change or close receiver has changed type in $method")
    }
    return DrawerTabNavigation(
        componentClass = method.definingClass,
        enumType = tabData.navigationType,
        tabChangeFunctionField = tabChangeField,
        closerField = closeField,
        closerMethod = closeMethod,
        closerArgField = closeArgumentField,
    )
}

/** Captures the tab component after its constructor finishes so shortcuts can open tabs. */
private fun hookDrawerTabComponent(componentClass: String) {
    Fingerprint(
        definingClass = componentClass,
        name = "<init>",
        filters = listOf(
            methodCall(
                definingClass = classDefBy(componentClass).superclass!!,
                name = "<init>",
                opcodes = listOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE),
            ),
        ),
    ).matchAll().forEach { match ->
        val constructor = match.method
        val hookIndex = match.instructionMatches.first().index + 1
        val componentRegister = constructor.findLiveParameterRegister(hookIndex, constructor.p0Register)
            ?: throw PatchException("NewX landing component is not live after its super constructor: $constructor")
        constructor.insertHook(
            index = hookIndex,
            // Every path that reaches the end of the super call must capture the component. The
            // block only reads the component, so relocating a branch onto it cannot run with undefined state.
            relocateBranchTargets = true,
        ) {
            invokeStatic(
                methodReference("$DRAWER_TAB_OPENER_DESCRIPTOR->setComponent($OBJECT_DESCRIPTOR)V"),
                componentRegister,
            )
        }
    }
}

/** Replaces the shortcut bodies with direct tab-open plus drawer-close invokes. */
private fun replaceDrawerTabOpenerBodies(navigation: DrawerTabNavigation) {
    val openerClass = mutableClassDefBy(DRAWER_TAB_OPENER_DESCRIPTOR)
    replaceDrawerTabOpenerBody(openerClass, "openMessages", "DM", navigation)
    replaceDrawerTabOpenerBody(openerClass, "openGrok", "GROK", navigation)
    replaceDrawerTabOpenerBody(openerClass, "openNotifications", "NOTIFICATIONS", navigation)
    replaceDrawerCloserBody(openerClass, navigation)
}

private fun replaceDrawerCloserBody(
    openerClass: MutableClass,
    navigation: DrawerTabNavigation,
) {
    val original =
        Fingerprint(
            definingClass = DRAWER_TAB_OPENER_DESCRIPTOR,
            name = "closeDrawer",
            returnType = "V",
            parameters = emptyList(),
        ).match().method
    val expanded =
        original.cloneMutable(
            additionalRegisters = original.numberOfParameterRegisters + 3,
        )
    openerClass.methods.remove(original)
    openerClass.methods.add(expanded)
    val implementation =
        expanded.implementation
            ?: throw PatchException("DrawerTabOpener.closeDrawer has no implementation")
    while (implementation.instructions.isNotEmpty()) {
        implementation.removeInstruction(implementation.instructions.lastIndex)
    }
    expanded.insertHook(
        index = 0,
        relocateBranchTargets = false,
    ) {
        sget(1, fieldReference("$DRAWER_TAB_OPENER_DESCRIPTOR->component:$OBJECT_DESCRIPTOR"))
        ifEqz(1, Target.Local(DRAWER_TAB_DONE_LABEL))
        checkCast(1, navigation.componentClass)
        sget(0, navigation.closerArgField)
        iget(2, 1, navigation.closerField)
        invokeInterface(navigation.closerMethod, 2, 0)
        label(DRAWER_TAB_DONE_LABEL)
        returnVoid()
    }
}

private fun replaceDrawerTabOpenerBody(
    openerClass: MutableClass,
    name: String,
    enumEntry: String,
    navigation: DrawerTabNavigation,
) {
    val original =
        Fingerprint(
            definingClass = DRAWER_TAB_OPENER_DESCRIPTOR,
            name = name,
            returnType = "V",
            parameters = emptyList(),
        ).match().method
    val expanded =
        original.cloneMutable(
            additionalRegisters = original.numberOfParameterRegisters + 3,
        )
    openerClass.methods.remove(original)
    openerClass.methods.add(expanded)
    val implementation =
        expanded.implementation
            ?: throw PatchException("DrawerTabOpener.$name has no implementation")
    while (implementation.instructions.isNotEmpty()) {
        implementation.removeInstruction(implementation.instructions.lastIndex)
    }
    expanded.insertHook(
        // The body was emptied above, so index 0 sits at the end of the instruction list and no
        // branch label can be attached to it.
        index = 0,
        relocateBranchTargets = false,
    ) {
        sget(0, fieldReference("${navigation.enumType}->$enumEntry:${navigation.enumType}"))
        sget(1, fieldReference("$DRAWER_TAB_OPENER_DESCRIPTOR->component:$OBJECT_DESCRIPTOR"))
        ifEqz(1, Target.Local(DRAWER_TAB_DONE_LABEL))
        checkCast(1, navigation.componentClass)
        iget(2, 1, navigation.tabChangeFunctionField)
        invokeInterface(
            methodReference(
                "$FUNCTION1_DESCRIPTOR->invoke($OBJECT_DESCRIPTOR)$OBJECT_DESCRIPTOR",
            ),
            2,
            0,
        )
        sget(0, navigation.closerArgField)
        iget(2, 1, navigation.closerField)
        invokeInterface(navigation.closerMethod, 2, 0)
        label(DRAWER_TAB_DONE_LABEL)
        returnVoid()
    }
}

@Suppress("unused")
val customizeNewXDrawerPatch =
    patch(
        name = "NewX: Customize drawer items",
        description = "Lets you hide selected items from the NewX navigation drawer, and optionally add Messages and Grok shortcuts.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXSettingsPatch)
        dependsOn(drawerResourceNamesPatch)
        dependsOn(newXDrawerRowInjectionPatch)

        newXCustomScreen(
            id = "newx.drawer.editor",
            category = Categories.NAVIGATION,
            strings = settingStrings("piko_newx_drawer_editor_title", summary = "piko_newx_drawer_editor_summary"),
            order = 90,
            fragmentClassDescriptor = DRAWER_EDITOR_DESCRIPTOR,
            iconResourceName = "ic_vector_menu",
        )

        newXToggle(
            id = "newx.navigation.show_piko_settings_in_drawer",
            category = Categories.NAVIGATION,
            strings = settingStrings("piko_newx_show_piko_settings_in_drawer_title", summary = "piko_newx_show_piko_settings_in_drawer_summary"),
            order = 100,
            defaultValue = true,
            visible = false,
        )

        newXToggle(
            id = "newx.navigation.show_messages_in_drawer",
            category = Categories.NAVIGATION,
            strings = settingStrings("piko_newx_show_messages_in_drawer_title", summary = "piko_newx_show_messages_in_drawer_summary"),
            order = 110,
            defaultValue = false,
            visible = false,
        )

        newXToggle(
            id = "newx.navigation.show_grok_in_drawer",
            category = Categories.NAVIGATION,
            strings = settingStrings("piko_newx_show_grok_in_drawer_title", summary = "piko_newx_show_grok_in_drawer_summary"),
            order = 120,
            defaultValue = false,
            visible = false,
        )

        newXToggle(
            id = "newx.navigation.show_notifications_in_drawer",
            category = Categories.NAVIGATION,
            strings = settingStrings("piko_newx_show_notifications_in_drawer_title", summary = "piko_newx_show_notifications_in_drawer_summary"),
            order = 130,
            defaultValue = false,
            visible = false,
        )

        val hiddenItems =
            newXMultiChoice(
                id = "newx.content.hidden_drawer_items",
                category = Categories.NAVIGATION,
                strings = settingStrings("piko_newx_drawer_title", summary = "piko_newx_drawer_summary"),
                order = 200,
                defaultValue = emptySet(),
                visible = false,
                options =
                    listOf(
                        choice("GROK", "piko_newx_drawer_grok"),
                        choice("THEME_TOGGLE", "piko_newx_drawer_theme_toggle"),
                    ),
            )

        execute {
            applyItemModelDrawer(resolvedDrawerItemModel(), hiddenItems)
        }
    }
