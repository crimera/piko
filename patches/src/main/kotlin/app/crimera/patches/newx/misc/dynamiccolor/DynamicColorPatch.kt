package app.crimera.patches.newx.misc.dynamiccolor

import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.isObjectDescriptor
import app.crimera.patches.newx.misc.inlineactions.findLiveParameterRegister
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.models.resolveNewXIconDescriptor
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.Groups
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.group
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.singleChoice
import app.crimera.patches.settings.toggle
import app.crimera.patches.newx.models.resolvedNewXInlineActionModels
import app.crimera.patches.newx.misc.inlineactions.argumentRegister
import app.crimera.patches.newx.misc.inlineactions.capturedInlineActionRendererCandidates
import app.crimera.patches.newx.misc.inlineactions.destinationRegisterOrNull
import app.crimera.patches.newx.misc.inlineactions.hasOnlyFallThroughInto
import app.crimera.patches.newx.misc.inlineactions.normalControlFlowSuccessors
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstructionOnSourcePaths
import app.crimera.patches.newx.misc.inlineactions.resolveCapturedInlineActionEntryRenderer
import app.crimera.patches.newx.models.newXInlineActionModelResolutionPatch
import app.crimera.patches.newx.models.resolveMutableMethodOwner
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXTENSION_PACKAGE
import app.crimera.patches.common.OBJECT_MOVE_OPCODES
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.INTEGER_MOVE_OPCODES
import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Block
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.resolveIntegerLiteralOnCurrentPath
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.common.scopedMatchAllOrNull
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.string
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.util.cloneMutable
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.numberOfParameterRegisters
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction22t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderSwitchElement
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PALETTE_CONSTRUCTOR_PARAMETERS = "ZJJJJJJJJJJJJJJJJJ"

// 12.52 dropped the leading isLight flag together with the DIM variant.
private const val PALETTE_CONSTRUCTOR_PARAMETERS_WITHOUT_IS_LIGHT = "JJJJJJJJJJJJJJJJJ"
private const val PALETTE_COLOR_COUNT = 17
private const val ACCENT_TONE_COUNT = 13
private const val COLOR_SCALE_COUNT = 10
private const val REQUIRED_FACTORY_REGISTER_COUNT = 37
private const val ACCENT_SETTINGS_SCRATCH_REGISTER_COUNT = 3
private const val ACCENT_SETTINGS_SNAPSHOT_INSTRUCTION_COUNT = 2
private const val PALETTE_CONSTRUCTOR_REGISTER_COUNT = 36
private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
private const val DYNAMIC_COLOR_PALETTE_DESCRIPTOR =
    "$EXTENSION_PACKAGE/theme/DynamicColorPalette;"
private const val INLINE_ACTION_TINT_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->inlineActionTint(J)J"
private const val INLINE_ACTION_CONTENT_TINT_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->inlineActionContentTint(J)J"
private const val INLINE_ACTION_ACTIVE_TINT_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->inlineActionActiveTint(J)J"
private const val INLINE_LIKE_ANIMATION_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->inlineLikeAnimation(Z)Z"
private const val XDS_CHROME_BACKGROUND_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->xdsChromeBackground(J)J"
private const val XDS_FOREGROUND_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->xdsForeground(IZJ)J"
private const val XDS_SCHEME_BACKGROUND_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->xdsSchemeBackground(ZJ)J"
private const val MEDIA_TEXT_COLOR_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->mediaTextColor(J)J"
private const val MEDIA_ICON_TINT_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->mediaIconTint(J)J"
private const val MEDIA_ICON_DEFAULTS_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->mediaIconDefaults(I)I"
/**
 * Tint position in the shared icon composable. Compose assigns `$default` bits by parameter position,
 * and `DynamicColorPalette.ICON_DEFAULT_TINT_BIT` clears `1 shl 3`, so the two must stay in sync.
 */
private const val ICON_TINT_PARAMETER_INDEX = 3
// The media Follow pill is a shared ports button composable.
private const val PORTS_BUTTON_PACKAGE = "Lcom/x/ui/common/ports/buttons/"
private const val USER_ROW_PACKAGE = "Lcom/x/ui/common/user/"
private const val MATERIAL3_PACKAGE = "Landroidx/compose/material3/"
private const val MEDIA_VIEWER_CHROME_PACKAGE = "Lcom/x/ui/immersive/chrome/"
private const val MEDIA_PLAYBACK_PACKAGE = "Lcom/x/media/"
private const val RICH_TEXT_PACKAGE = "Lcom/x/ui/common/text/"
private const val TEXT_STYLE_PACKAGE = "Landroidx/compose/ui/text/"
private const val PALETTE_IS_ENABLED_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->isEnabled()Z"
private const val PALETTE_USE_MATERIAL_BACKGROUND_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->useMaterialBackground()Z"
private const val PALETTE_USE_DIM_THEME_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->useDimTheme()Z"
private const val PALETTE_USE_DEFAULT_THEME_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->useDefaultTheme()Z"

/**
 * The high-contrast dark style. Base surfaces drop to pure black; the elevated surfaces keep
 * NewX's own LIGHTS_OUT family, so popups, dialogs, sheets, and glass panels stay visible
 * against the black background instead of disappearing into it.
 */
private val CONTRAST_BACKGROUND_COLORS = mapOf(
    7 to 0xFF00000000000000UL.toLong(),
    8 to 0x8000000000000000UL.toLong(),
    9 to 0xFF12131400000000UL.toLong(),
    13 to 0xCC24242400000000UL.toLong(),
    15 to 0xFF00000000000000UL.toLong(),
)

/**
 * The Dim dark style: the classic Twitter dim surfaces, taken from NewX's own DIM palette. NewX
 * routes both "Dim" and "Lights out" to the LIGHTS_OUT factory, so the blue DIM palette is
 * unreachable and dark mode shows the near-black LIGHTS_OUT surfaces instead. These values
 * restore the old dim look for the shared dark palette.
 */
private val DIM_BACKGROUND_COLORS = mapOf(
    7 to 0xFF15202B00000000UL.toLong(),
    8 to 0xBF15202B00000000UL.toLong(),
    9 to 0xFF10192200000000UL.toLong(),
    13 to 0xCC15202B00000000UL.toLong(),
    15 to 0xFF15202B00000000UL.toLong(),
)

private const val THEME_DEFAULT = "default"
private const val THEME_MATERIAL = "material"
private const val THEME_CONTRAST = "contrast"
private const val THEME_DIM = "dim"

private enum class PaletteKind(
    val helperMethod: String,
    val isLight: Boolean,
    val themeVariantFieldName: String,
) {
    STANDARD("light", true, "STANDARD"),
    DIM("dark", false, "DIM"),
    LIGHTS_OUT("lightsOut", false, "LIGHTS_OUT"),
}

private data class ResolvedFactory(
    val kind: PaletteKind,
    val method: MutableMethod,
    val paletteAllocation: PaletteAllocation,
)

private data class ExpandedAccentConstructor(
    val method: MutableMethod,
    val scratchRegisterStart: Int,
)

private data class PaletteAllocation(
    val index: Int,
    val branchEndIndex: Int,
)

private data class PaletteConstructorContract(
    val primaryReference: String,
    val defaultArgumentReferences: Set<String>,
    val hasIsLight: Boolean = true,
) {
    val acceptedReferences: Set<String> = defaultArgumentReferences + primaryReference

    /** Offset of the first color argument from the receiver register. */
    val firstColorOffset: Int get() = if (hasIsLight) 2 else 1
    val registerCount: Int get() = PALETTE_CONSTRUCTOR_REGISTER_COUNT - if (hasIsLight) 0 else 1
}

private data class PaletteConstructor(
    val index: Int,
    val instruction: RegisterRangeInstruction,
    val reference: String,
    val usesDefaultArguments: Boolean,
    val firstColorOffset: Int,
)

private data class FactoryAllocation(
    val descriptor: String,
    val selector: Int,
)

private data class ResolvedLottieRenderer(
    val index: Int,
    val instruction: Instruction,
    val method: MutableMethod,
)

@Suppress("unused")
val dynamicColorPatch =
    patch(
        name = "NewX: Theme",
        description =
            "Chooses between the original NewX colors and the Material You, high-contrast, " +
                "and Dim themes.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXInlineActionModelResolutionPatch)

        newXSettings {
            category(Categories.APPEARANCE) {
                group(Groups.THEME) {
                    singleChoice(
                        id = "newx.theme.dark_style",
                        strings = settingStrings("piko_newx_theme_title", summary = "piko_newx_theme_summary"),
                        order = 100,
                        defaultValue = THEME_CONTRAST,
                        rebootApp = true,
                        options =
                            listOf(
                                choice(THEME_DEFAULT, "piko_newx_theme_default"),
                                choice(THEME_MATERIAL, "piko_newx_theme_material"),
                                choice(THEME_CONTRAST, "piko_newx_theme_contrast"),
                                choice(THEME_DIM, "piko_newx_theme_dim"),
                            ),
                    )
                    toggle(
                        id = "newx.theme.dynamic_like",
                        strings = settingStrings("piko_newx_dynamic_color_like_title", summary = "piko_newx_dynamic_color_like_summary"),
                        order = 200,
                        defaultValue = false,
                        rebootApp = true,
                    )
                }
            }
        }

        execute {
            val providerMatches =
                HorizonThemePaletteProviderFingerprint.scopedMatchAll()
            val provider =
                requireExactlyOne(
                    "NewX Horizon theme palette provider",
                    providerMatches.filter { match -> paletteConstructors(match.originalMethod.returnType).isNotEmpty() },
                ).method
            val paletteDescriptor = provider.returnType
            if (!paletteDescriptor.startsWith("L")) {
                throw PatchException(
                    "NewX Horizon theme palette provider does not return an object: $provider",
                )
            }

            val constructorContract = resolvePaletteConstructorReference(paletteDescriptor)
            val paletteKinds = provider.resolvePaletteKinds()
            val cacheFieldsByKind = provider.resolvePaletteCacheFields(paletteDescriptor, paletteKinds)
            val cacheFieldDescriptors = cacheFieldsByKind.values.map(FieldReference::toString).toSet()
            val factories =
                paletteKinds.map { kind ->
                    resolveFactory(
                        kind,
                        cacheFieldsByKind.getValue(kind),
                        cacheFieldDescriptors,
                        paletteDescriptor,
                        constructorContract,
                    )
                }

            if (factories.map { it.method to it.paletteAllocation.index }.distinct().size !=
                paletteKinds.size
            ) {
                throw PatchException(
                    "Expected ${paletteKinds.size} distinct NewX palette factory branches, found " +
                        factories.joinToString(),
                )
            }

            factories
                .groupBy(ResolvedFactory::method)
                .values
                .forEach { methodFactories ->
                    methodFactories.sortedByDescending { it.paletteAllocation.index }
                        .forEach { factory ->
                            factory.method.injectDynamicPalette(
                                allocation = factory.paletteAllocation,
                                kind = factory.kind,
                                paletteDescriptor = paletteDescriptor,
                                constructorContract = constructorContract,
                            )
                        }
                }

            patchDynamicAccentPalettes()
            patchInlineActionTints()
            patchTabTints(paletteDescriptor)
            val (xdsSchemeConstructor, chromeBackgroundField) = patchXdsChromeBackground()
            patchXdsForegroundColors(xdsSchemeConstructor, chromeBackgroundField)
            patchMediaViewerTextColors()
        }
    }

private fun paletteConstructors(paletteDescriptor: String): List<Method> =
    classDefByOrNull(paletteDescriptor)?.methods?.filter { method ->
        method.name == "<init>" && method.returnType == "V" &&
            method.parameterTypes.joinToString("") in
            setOf(PALETTE_CONSTRUCTOR_PARAMETERS, PALETTE_CONSTRUCTOR_PARAMETERS_WITHOUT_IS_LIGHT)
    }.orEmpty()

private fun resolvePaletteConstructorReference(paletteDescriptor: String): PaletteConstructorContract {
    val paletteClass = mutableClassDefBy(paletteDescriptor)
    val constructors = paletteConstructors(paletteDescriptor)
    val primary = requireExactlyOne("NewX Horizon palette constructor", constructors)
    val primaryReference = primary.toString()
    val hasIsLight = primary.parameterTypes.firstOrNull()?.toString() == "Z"
    val defaultArgumentConstructors = paletteClass.methods.filter { method ->
        method.defaultPaletteConstructorRejection(primaryReference) == null
    }
    val defaultArgumentConstructor = requireAtMostOne(
        "NewX Horizon default-argument palette constructor",
        defaultArgumentConstructors,
    )
    return PaletteConstructorContract(
        primaryReference = primaryReference,
        defaultArgumentReferences = setOfNotNull(defaultArgumentConstructor?.toString()),
        hasIsLight = hasIsLight,
    )
}

/** A Kotlin default-argument constructor is accepted only when its bytecode forwards known colors. */
private fun Method.defaultPaletteConstructorRejection(primaryReference: String): String? {
    val expectedParameters = "Z" + "J".repeat(PALETTE_COLOR_COUNT - 1) + "I"
    if (name != "<init>" || returnType != "V" || AccessFlags.STATIC.isSet(accessFlags) ||
        parameterTypes.joinToString("") != expectedParameters
    ) return "unexpected constructor signature $this"
    val methodImplementation = implementation ?: return "constructor has no implementation: $this"
    val code = methodImplementation.instructions.toList()
    val calls = code.indices.filter { index ->
        code[index].getReference<MethodReference>()?.toString() == primaryReference &&
            code[index].opcode in setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE)
    }
    val callIndex = requireAtMostOne("NewX primary palette delegation in $this", calls)
        ?: return "expected one primary delegation, found none in $this"
    val call = code[callIndex]
    val range = call as? RegisterRangeInstruction ?: return "primary delegation is not range-based in $this"
    if (range.registerCount != PALETTE_CONSTRUCTOR_REGISTER_COUNT) {
        return "primary delegation has ${range.registerCount} registers in $this"
    }
    val parameterStart = methodImplementation.registerCount - parameterTypes.sumOf { parameter ->
        if (parameter.toString() in setOf("J", "D")) 2 else 1
    } - 1
    val origins = paletteParameterOriginsAt(callIndex)
        ?: return "unproven control flow before primary delegation in $this"
    if (origins[range.startRegister] != setOf(parameterStart)) {
        return "primary delegation does not receive this in $this"
    }
    if (origins[range.startRegister + 1] != setOf(parameterStart + 1)) {
        return "primary delegation does not forward isLight in $this"
    }

    fun forwardedWideColorFailure(token: Int): String? {
        val destination = range.startRegister + 2 + token * 2
        val source = parameterStart + 2 + token * 2
        if (origins[destination] != setOf(source) || origins[destination + 1] != setOf(source + 1)) {
            return "token $token is not forwarded from v$source in $this"
        }
        return null
    }

    listOf(7, 8, 9, 13).forEach { token ->
        forwardedWideColorFailure(token)?.let { return it }
    }

    val defaultedColorDestination = range.startRegister + 2 + 15 * 2
    val defaultedColorSources = origins[defaultedColorDestination]
    val expectedDefaultSources = setOf(parameterStart + 2 + 7 * 2, parameterStart + 2 + 15 * 2)
    if (defaultedColorSources.isEmpty() || !expectedDefaultSources.containsAll(defaultedColorSources) ||
        origins[defaultedColorDestination + 1] != defaultedColorSources.map { it + 1 }.toSet()
    ) {
        return "defaulted token 15 sources $defaultedColorSources, expected $expectedDefaultSources in $this"
    }
    return null
}

/** May-origins at the delegation edge; unknown writes poison the proof on every reachable path. */
private fun Method.paletteParameterOriginsAt(targetIndex: Int): List<Set<Int>>? {
    val body = implementation ?: return null
    if (body.tryBlocks.isNotEmpty()) return null
    val code = body.instructions.toList()
    val successorTable = normalControlFlowSuccessors() ?: return null
    val incoming = arrayOfNulls<List<Set<Int>>>(code.size)
    val parameterStart = body.registerCount - numberOfParameterRegisters
    incoming[0] = List(body.registerCount) { register ->
        setOf(if (register >= parameterStart) register else -1)
    }
    val pending = java.util.ArrayDeque<Int>()
    pending.add(0)
    val narrowMoves = INTEGER_MOVE_OPCODES + OBJECT_MOVE_OPCODES
    while (pending.isNotEmpty()) {
        val index = pending.removeFirst()
        if (index == targetIndex) continue
        val instruction = code[index]
        if (instruction.opcode in setOf(Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH) ||
            instruction.opcode.format.isPayloadFormat
        ) return null
        val before = incoming[index] ?: return null
        val after = before.toMutableList()
        if (instruction.opcode.setsRegister() && instruction.opcode != Opcode.CHECK_CAST) {
            val destination = instruction.destinationRegisterOrNull() ?: return null
            val move = instruction as? TwoRegisterInstruction
            after[destination] = if (instruction.opcode in narrowMoves || instruction.opcode in WIDE_MOVE_OPCODES) {
                before[move?.registerB ?: return null]
            } else setOf(-1)
            if (instruction.opcode.setsWideRegister()) {
                after[destination + 1] = if (instruction.opcode in WIDE_MOVE_OPCODES) {
                    before[(move?.registerB ?: return null) + 1]
                } else setOf(-1)
            }
        }
        for (successor in successorTable[index]) {
            if (successor !in code.indices) return null
            val previous = incoming[successor]
            val merged = if (previous == null) after else previous.indices.map { previous[it] + after[it] }
            if (merged != previous) {
                incoming[successor] = merged
                pending.add(successor)
            }
        }
    }
    return incoming.getOrNull(targetIndex)
}

/**
 * The palette kinds the provider's theme-variant enum still declares. 12.52 removed DIM (the app
 * already routed "Dim" to the LIGHTS_OUT factory), leaving STANDARD and LIGHTS_OUT; the Piko "dim"
 * style keeps working because it rewrites the backgrounds of every remaining dark factory.
 */
private fun MutableMethod.resolvePaletteKinds(): List<PaletteKind> {
    val themeVariantType = parameterTypes.firstOrNull()?.toString()
        ?: throw PatchException("NewX Horizon theme palette provider has no theme-variant parameter: $this")
    val themeVariantClass = mutableClassDefBy(themeVariantType)
    val enumFieldNames = themeVariantClass.fields
        .filter { field -> AccessFlags.STATIC.isSet(field.accessFlags) && field.type == themeVariantType }
        .map { field -> field.name }
        .toSet()
    val kinds = PaletteKind.values().filter { kind -> kind.themeVariantFieldName in enumFieldNames }
    if (PaletteKind.STANDARD !in kinds || PaletteKind.LIGHTS_OUT !in kinds) {
        throw PatchException("NewX theme variants are missing STANDARD or LIGHTS_OUT: $enumFieldNames")
    }
    return kinds
}

private fun MutableMethod.resolvePaletteCacheFields(
    paletteDescriptor: String,
    paletteKinds: List<PaletteKind>,
): Map<PaletteKind, FieldReference> {
    val fieldsByKind =
        resolveThemeVariantBranchStarts(paletteKinds).mapValues { (_, branchStart) ->
            paletteCacheFieldAt(branchStart, paletteDescriptor)
        }
    val cacheFields = fieldsByKind.values.toList()
    if (cacheFields.distinctBy(FieldReference::toString).size != paletteKinds.size) {
        throw PatchException("NewX theme variants do not resolve distinct caches: $fieldsByKind")
    }
    if (cacheFields.map { field -> field.definingClass }.distinct().size != 1) {
        throw PatchException("NewX Horizon palette caches must share one holder: $fieldsByKind")
    }
    return fieldsByKind
}

/** First instruction of each theme variant's branch in a provider that switches on the variant. */
private fun MutableMethod.resolveThemeVariantBranchStarts(
    paletteKinds: List<PaletteKind>,
): Map<PaletteKind, Int> {
    val mappingArrayFields =
        instructions.mapNotNull { instruction ->
            if (instruction.opcode != Opcode.SGET_OBJECT) return@mapNotNull null
            instruction.getReference<FieldReference>()?.takeIf { field -> field.type == "[I" }
        }.distinctBy(FieldReference::toString)
    val mappingArrayField =
        requireExactlyOne("NewX theme-variant mapping array", mappingArrayFields)
    val selectorByKind = resolveThemeVariantSelectors(mappingArrayField, paletteKinds)
    val selectorRegister =
        instructions.singleOrNull { instruction -> instruction.opcode == Opcode.AGET }
            ?.let { instruction -> (instruction as? ThreeRegisterInstruction)?.registerA }
            ?: throw PatchException("Expected one NewX theme-variant selector read: $this")

    val branchStartBySelector = mutableMapOf<Int, Int>()
    instructions.withIndex().forEach { (index, instruction) ->
        if (instruction.opcode != Opcode.IF_EQ && instruction.opcode != Opcode.IF_NE) return@forEach
        val branch = instruction as? BuilderInstruction22t
            ?: throw PatchException("NewX theme-variant branch is not mutable: $instruction")
        val literalRegister = when (selectorRegister) {
            branch.registerA -> branch.registerB
            branch.registerB -> branch.registerA
            else -> return@forEach
        }
        val selector = instructions.resolveLatestLiteral(index, literalRegister) ?: return@forEach
        if (selector !in selectorByKind.values) return@forEach
        val branchStart =
            if (instruction.opcode == Opcode.IF_EQ) branch.target.location.index else index + 1
        if (branchStartBySelector.put(selector, branchStart) != null) {
            throw PatchException("Duplicate NewX theme-variant branch for selector $selector: $this")
        }
    }

    return selectorByKind.mapValues { (_, selector) ->
        branchStartBySelector[selector]
            ?: throw PatchException("NewX theme-variant branch $selector was not found: $this")
    }
}

private fun resolveThemeVariantSelectors(
    mappingArrayField: FieldReference,
    paletteKinds: List<PaletteKind>,
): Map<PaletteKind, Int> {
    val initializer =
        mutableClassDefBy(mappingArrayField.definingClass).methods.singleOrNull { method ->
            method.name == "<clinit>" && method.parameterTypes.isEmpty() && method.returnType == "V"
        } ?: throw PatchException(
            "NewX theme-variant mapping holder has no class initializer: " +
                mappingArrayField.definingClass,
        )
    val instructions = initializer.instructions.toList()
    val mappingStores = instructions.withIndex().filter { indexed ->
        indexed.value.opcode == Opcode.SPUT_OBJECT &&
            indexed.value.getReference<FieldReference>()?.toString() == mappingArrayField.toString()
    }
    val mappingStore =
        requireExactlyOne("NewX theme-variant mapping-array store", mappingStores)
    val mappingArrayRegister =
        (mappingStore.value as? OneRegisterInstruction)?.registerA
            ?: throw PatchException(
                "NewX theme-variant mapping-array store has no source register: " +
                    mappingStore,
            )
    val themeVariantFieldNames = paletteKinds.map(PaletteKind::themeVariantFieldName).toSet()

    return paletteKinds.associateWith { kind ->
        val enumReads = instructions.withIndex().filter { indexed ->
            indexed.value.opcode == Opcode.SGET_OBJECT &&
                indexed.value.getReference<FieldReference>()?.name == kind.themeVariantFieldName
        }
        val enumRead =
            requireExactlyOne("NewX ${kind.name} theme-variant enum read", enumReads)
        val enumRegister =
            (enumRead.value as? OneRegisterInstruction)?.registerA
                ?: throw PatchException("NewX ${kind.name} enum read has no destination register: $enumRead")
        val blockEnd = instructions.withIndex()
            .firstOrNull { indexed ->
                indexed.index > enumRead.index &&
                    indexed.value.opcode == Opcode.SGET_OBJECT &&
                    indexed.value.getReference<FieldReference>()?.name in themeVariantFieldNames
            }?.index ?: mappingStore.index
        if (blockEnd <= enumRead.index) {
            throw PatchException("NewX ${kind.name} enum read has no bounded mapping block: $initializer")
        }

        val ordinalCandidates = instructions.withIndex().filter { indexed ->
            indexed.index in (enumRead.index + 1) until blockEnd &&
                indexed.value.opcode == Opcode.INVOKE_VIRTUAL &&
                indexed.value.getReference<MethodReference>()?.let { reference ->
                    reference.definingClass == "Ljava/lang/Enum;" &&
                        reference.name == "ordinal" &&
                        reference.parameterTypes.isEmpty() &&
                        reference.returnType == "I"
                } == true &&
                indexed.value.registersUsed == listOf(enumRegister) &&
                instructions.getOrNull(indexed.index + 1)?.opcode == Opcode.MOVE_RESULT
        }
        val ordinal =
            requireExactlyOne("NewX ${kind.name} enum ordinal read", ordinalCandidates)
        val ordinalResultRegister =
            (instructions[ordinal.index + 1] as? OneRegisterInstruction)?.registerA
                ?: throw PatchException(
                    "NewX ${kind.name} enum ordinal has no result register: $ordinal",
                )

        val arrayStoreCandidates = instructions.withIndex().filter { indexed ->
            indexed.index in (ordinal.index + 2) until blockEnd &&
                indexed.value.opcode == Opcode.APUT &&
                (indexed.value as? ThreeRegisterInstruction)?.let { store ->
                    store.registerB == mappingArrayRegister &&
                        store.registerC == ordinalResultRegister
                } == true
        }
        val arrayStore =
            requireExactlyOne("NewX ${kind.name} selector store", arrayStoreCandidates)
        val valueRegister =
            (arrayStore.value as? ThreeRegisterInstruction)?.registerA
                ?: throw PatchException("NewX ${kind.name} selector store has no value register")
        val selectorLiterals = instructions.withIndex().filter { indexed ->
            val instruction = indexed.value
            val oneRegister = instruction as? OneRegisterInstruction
            val literal = instruction as? NarrowLiteralInstruction
            indexed.index in (ordinal.index + 2) until arrayStore.index &&
                oneRegister != null &&
                literal != null &&
                oneRegister.registerA == valueRegister
        }
        (requireExactlyOne("NewX ${kind.name} selector literal", selectorLiterals).value as NarrowLiteralInstruction)
            .narrowLiteral
    }.also { selectorsByKind ->
        val selectors = selectorsByKind.values
        if (selectors.size != paletteKinds.size || selectors.toSet().size != selectors.size) {
            throw PatchException("NewX theme-variant selectors are not distinct: $selectorsByKind")
        }
    }
}

private fun List<com.android.tools.smali.dexlib2.iface.instruction.Instruction>.resolveLatestLiteral(
    beforeIndex: Int,
    register: Int,
): Int? =
    take(beforeIndex).asReversed().firstNotNullOfOrNull { instruction ->
        if (instruction !is OneRegisterInstruction || instruction !is NarrowLiteralInstruction) {
            return@firstNotNullOfOrNull null
        }
        instruction.narrowLiteral.takeIf { instruction.registerA == register }
    }

private fun MutableMethod.paletteCacheFieldAt(
    index: Int,
    paletteDescriptor: String,
): FieldReference {
    val sequence = instructions.drop(index).take(4)
    if (sequence.size != 4 ||
        sequence[0].opcode != Opcode.SGET_OBJECT ||
        sequence[1].opcode != Opcode.INVOKE_VIRTUAL ||
        sequence[2].opcode != Opcode.MOVE_RESULT_OBJECT ||
        sequence[3].opcode != Opcode.CHECK_CAST ||
        sequence[3].getReference<TypeReference>()?.type != paletteDescriptor
    ) {
        throw PatchException("NewX palette cache branch has an unexpected shape at $index: $this")
    }
    return sequence[0].getReference<FieldReference>()
        ?: throw PatchException("NewX palette cache field is missing at $index: $this")
}

private fun resolveFactory(
    kind: PaletteKind,
    cacheField: FieldReference,
    cacheFieldDescriptors: Set<String>,
    paletteDescriptor: String,
    constructorContract: PaletteConstructorContract,
): ResolvedFactory {
    val holder = mutableClassDefBy(cacheField.definingClass)
    val initializer =
        holder.methods.singleOrNull { method ->
            method.name == "<clinit>" && method.parameterTypes.isEmpty() && method.returnType == "V"
        } ?: throw PatchException("NewX palette cache holder has no class initializer: $holder")
    val stores =
        initializer.instructions.withIndex().filter { indexed ->
            indexed.value.opcode == Opcode.SPUT_OBJECT &&
                indexed.value.getReference<FieldReference>()?.toString() == cacheField.toString()
        }
    val store = requireExactlyOne("NewX $kind palette cache store", stores)
    val storeIndex = store.index
    val instructions = initializer.instructions.toList()
    val cacheStores = instructions.withIndex().filter { indexed ->
        indexed.value.opcode == Opcode.SPUT_OBJECT &&
            indexed.value.getReference<FieldReference>()?.toString() in cacheFieldDescriptors
    }
    if (cacheStores.size != cacheFieldDescriptors.size) {
        throw PatchException(
            "Expected ${cacheFieldDescriptors.size} NewX palette cache stores, found " +
                "${cacheStores.size}: ${cacheStores.joinToString()}",
        )
    }
    val previousStoreIndex = cacheStores.map { it.index }.filter { it < storeIndex }.maxOrNull() ?: -1
    val storeRegister =
        (store.value as? OneRegisterInstruction)?.registerA
            ?: throw PatchException("NewX $kind palette cache store has no source register: $store")
    val factoryCandidates = instructions.withIndex().mapNotNull { allocation ->
        if (allocation.index !in (previousStoreIndex + 1) until storeIndex ||
            allocation.value.opcode != Opcode.NEW_INSTANCE
        ) {
            return@mapNotNull null
        }
        val factoryDescriptor = allocation.value.getReference<TypeReference>()?.type
            ?: return@mapNotNull null
        val factoryClass = classDefByOrNull(factoryDescriptor) ?: return@mapNotNull null
        if (FUNCTION0_DESCRIPTOR !in factoryClass.interfaces) return@mapNotNull null
        val invokes = factoryClass.methods.filter { method ->
            method.name == "invoke" &&
                method.parameterTypes.isEmpty() &&
                method.returnType == "Ljava/lang/Object;"
        }
        if (invokes.size != 1) return@mapNotNull null
        val allocationRegister = (allocation.value as? OneRegisterInstruction)?.registerA
            ?: return@mapNotNull null
        val integralConstructors = factoryClass.methods.filter { method ->
            method.name == "<init>" && method.returnType == "V" &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0].toString() in setOf("I", "B", "S")
        }
        if (integralConstructors.isEmpty()) return@mapNotNull null
        val factoryConstructor = requireExactlyOne(
            "NewX Function0 factory integral-selector constructor in $factoryDescriptor",
            integralConstructors,
        )
        val factoryConstructorReference = factoryConstructor.toString()
        val constructors = instructions.withIndex().filter { constructor ->
            constructor.index > allocation.index &&
                constructor.index < storeIndex &&
                constructor.value.getReference<MethodReference>()?.toString() ==
                    factoryConstructorReference &&
                constructor.value.registersUsed.firstOrNull() == allocationRegister
        }
        if (constructors.size != 1) return@mapNotNull null
        val constructor = constructors[0]
        val constructorArgs = constructor.value.registersUsed
        if (constructorArgs.size != 2) return@mapNotNull null
        val selectorLiterals = instructions.withIndex().filter { literal ->
            val instruction = literal.value
            val oneRegister = instruction as? OneRegisterInstruction
            val narrowLiteral = instruction as? NarrowLiteralInstruction
            literal.index in (allocation.index + 1) until constructor.index &&
                oneRegister != null &&
                narrowLiteral != null &&
                oneRegister.registerA == constructorArgs[1]
        }
        if (selectorLiterals.size != 1) return@mapNotNull null
        if (!initializer.factoryResultFeedsStore(
                allocationIndex = allocation.index,
                constructorIndex = constructor.index,
                storeIndex = storeIndex,
                storeRegister = storeRegister,
                allocationRegister = allocationRegister,
                cacheFieldType = cacheField.type,
            )
        ) {
            return@mapNotNull null
        }
        FactoryAllocation(
            descriptor = factoryDescriptor,
            selector = (selectorLiterals[0].value as NarrowLiteralInstruction).narrowLiteral,
        )
    }
    val factoryAllocation =
        requireExactlyOne("NewX $kind Function0 cache allocation", factoryCandidates)
    val factoryDescriptor = factoryAllocation.descriptor
    val factorySelector = factoryAllocation.selector

    val invoke = requireExactlyOne(
        "NewX $kind Function0.invoke()",
        mutableClassDefBy(factoryDescriptor).methods.filter { method ->
            method.name == "invoke" &&
                method.parameterTypes.isEmpty() &&
                method.returnType == "Ljava/lang/Object;"
        },
    )
    val paletteAllocation = invoke.resolvePaletteAllocationIndex(
        factorySelector = factorySelector,
        paletteDescriptor = paletteDescriptor,
        kind = kind,
        constructorContract = constructorContract,
    )
    // Without the isLight flag the branch kind is proven by the theme-variant mapping alone.
    if (!constructorContract.hasIsLight) return ResolvedFactory(kind, invoke, paletteAllocation)
    val isLight = invoke.resolvePaletteIsLight(paletteAllocation, constructorContract)
    if (isLight != kind.isLight) {
        throw PatchException(
            "NewX ${kind.name} palette branch has unexpected isLight=$isLight: $invoke",
        )
    }
    return ResolvedFactory(kind, invoke, paletteAllocation)
}

/**
 * True when exactly one consumer receives the factory allocated at [allocationIndex] and its result
 * reaches [storeIndex] in [storeRegister]. Both links are CFG provenance, not literal register or
 * adjacency checks: moves, check-casts and unrelated instructions between them are tolerated.
 */
private fun MutableMethod.factoryResultFeedsStore(
    allocationIndex: Int,
    constructorIndex: Int,
    storeIndex: Int,
    storeRegister: Int,
    allocationRegister: Int,
    cacheFieldType: String,
): Boolean {
    val consumers = instructions.withIndex().filter { indexed ->
        indexed.index > constructorIndex &&
            indexed.index < storeIndex &&
            indexed.value.getReference<MethodReference>()?.let { reference ->
                val functionParameter = reference.parameterTypes.indexOf(FUNCTION0_DESCRIPTOR)
                if (functionParameter < 0) return@let false
                val registers = indexed.value.registersUsed
                when (indexed.value.opcode) {
                    Opcode.INVOKE_STATIC,
                    Opcode.INVOKE_STATIC_RANGE,
                    -> {
                        val factoryArgument = registers.getOrNull(functionParameter) ?: return@let false
                        reference.returnType.startsWith("L") &&
                            provesValueFromInstruction(allocationIndex, allocationRegister, indexed.index, factoryArgument) &&
                            instructions.getOrNull(indexed.index + 1)?.let { result ->
                                result.opcode == Opcode.MOVE_RESULT_OBJECT &&
                                    provesValueFromInstruction(
                                        indexed.index + 1,
                                        (result as OneRegisterInstruction).registerA,
                                        storeIndex,
                                        storeRegister,
                                    )
                            } == true
                    }
                    Opcode.INVOKE_DIRECT,
                    Opcode.INVOKE_DIRECT_RANGE,
                    -> {
                        // Register 0 is the receiver; the Lazy implementation can take auxiliary arguments after its factory.
                        val factoryArgument = registers.getOrNull(1) ?: return@let false
                        val receiver = registers.firstOrNull() ?: return@let false
                        reference.name == "<init>" &&
                            reference.returnType == "V" &&
                            reference.definingClass == cacheFieldType &&
                            functionParameter == 0 &&
                            provesValueFromInstruction(allocationIndex, allocationRegister, indexed.index, factoryArgument) &&
                            cacheObjectReachesStore(indexed.index, receiver, storeIndex, storeRegister, cacheFieldType)
                    }
                    else -> false
                }
            } == true
    }
    return consumers.size == 1
}

/**
 * The cache object built by the `<init>` at [initIndex] (receiver [receiver]) is the value that
 * [storeRegister] holds at [storeIndex]. The unique `new-instance` of [cacheFieldType] that proves
 * the receiver at the constructor is the origin; the store must prove the same object.
 */
private fun MutableMethod.cacheObjectReachesStore(
    initIndex: Int,
    receiver: Int,
    storeIndex: Int,
    storeRegister: Int,
    cacheFieldType: String,
): Boolean {
    val origins = instructions.withIndex().filter { (index, instruction) ->
        index < initIndex &&
            instruction.opcode == Opcode.NEW_INSTANCE &&
            instruction.getReference<TypeReference>()?.type == cacheFieldType &&
            provesValueFromInstruction(index, (instruction as OneRegisterInstruction).registerA, initIndex, receiver)
    }
    val origin = origins.singleOrNull() ?: return false
    val originRegister = (origin.value as OneRegisterInstruction).registerA
    return provesValueFromInstruction(origin.index, originRegister, storeIndex, storeRegister)
}

private fun MutableMethod.resolvePaletteAllocationIndex(
    factorySelector: Int,
    paletteDescriptor: String,
    kind: PaletteKind,
    constructorContract: PaletteConstructorContract,
): PaletteAllocation {
    val switchInstructions = instructions.withIndex().filter { indexed ->
        indexed.value.opcode == Opcode.PACKED_SWITCH
    }
    val switchInstruction =
        requireExactlyOne("NewX palette factory packed switch", switchInstructions)
            .value as? BuilderInstruction31t
        ?: throw PatchException("NewX palette factory switch is not mutable: $this")
    val payload = switchInstruction.target.location.instruction as? SwitchPayload
        ?: throw PatchException("NewX palette factory switch payload is missing: $this")
    val switchElements = payload.switchElements.map { element ->
        element as? BuilderSwitchElement
            ?: throw PatchException("NewX palette factory switch case is not mutable: $this")
    }
    val explicitCase = switchElements.singleOrNull { element -> element.key == factorySelector }
    val defaultStart = switchInstruction.location.index + 1
    val caseStart = explicitCase?.target?.location?.index ?: defaultStart
    val caseEnd = switchElements
        .mapNotNull { element -> element.target.location.index.takeIf { index -> index > caseStart } }
        .minOrNull() ?: instructions.size
    if (explicitCase == null &&
        !isProvenDefaultPaletteBranch(
            branchStart = defaultStart,
            branchEnd = caseEnd,
            paletteDescriptor = paletteDescriptor,
            constructorContract = constructorContract,
        )
    ) {
        throw PatchException(
            "NewX ${kind.name} selector $factorySelector has no explicit palette case and " +
                "its default branch is not proven to return the palette: $this",
        )
    }
    val paletteAllocations = instructions.withIndex().filter { indexed ->
        indexed.index in caseStart until caseEnd &&
            indexed.value.opcode == Opcode.NEW_INSTANCE &&
            indexed.value.getReference<TypeReference>()?.type == paletteDescriptor
    }
    if (paletteAllocations.size != 1) {
        val totalAllocations = instructions.count { instruction ->
            instruction.opcode == Opcode.NEW_INSTANCE &&
                instruction.getReference<TypeReference>()?.type == paletteDescriptor
        }
        throw PatchException(
            "Expected one ${kind.name} NewX palette allocation in selector case, found " +
                "${paletteAllocations.size} of $totalAllocations: $this",
        )
    }
    return PaletteAllocation(
        index = paletteAllocations.single().index,
        branchEndIndex = caseEnd,
    )
}

private fun MutableMethod.isProvenDefaultPaletteBranch(
    branchStart: Int,
    branchEnd: Int,
    paletteDescriptor: String,
    constructorContract: PaletteConstructorContract,
): Boolean {
    if (branchStart >= branchEnd || branchEnd > instructions.size) return false
    val allocations = instructions.withIndex().filter { indexed ->
        indexed.index in branchStart until branchEnd &&
            indexed.value.opcode == Opcode.NEW_INSTANCE &&
            indexed.value.getReference<TypeReference>()?.type == paletteDescriptor
    }
    if (allocations.size != 1) return false
    val allocation = allocations.single()
    val allocationRegister =
        (allocation.value as? OneRegisterInstruction)?.registerA ?: return false
    val constructors = instructions.withIndex().filter { indexed ->
        indexed.index > allocation.index &&
            indexed.index < branchEnd &&
            indexed.value.getReference<MethodReference>()?.toString()
                ?.let(constructorContract.acceptedReferences::contains) == true &&
            indexed.value.registersUsed.firstOrNull() == allocationRegister
    }
    if (constructors.size != 1) return false
    val returns = instructions.withIndex().filter { indexed ->
        indexed.index > constructors.single().index &&
            indexed.index < branchEnd &&
            indexed.value.opcode == Opcode.RETURN_OBJECT &&
            (indexed.value as? OneRegisterInstruction)?.registerA == allocationRegister
    }
    return returns.size == 1
}

private fun MutableMethod.resolvePaletteIsLight(
    allocation: PaletteAllocation,
    constructorContract: PaletteConstructorContract,
): Boolean {
    val constructor = resolvePaletteConstructor(allocation, constructorContract)
    val isLightRegister = constructor.instruction.startRegister + 1
    val isLightLiterals = instructions.withIndex().filter { indexed ->
        val instruction = indexed.value
        val oneRegister = instruction as? OneRegisterInstruction
        val narrowLiteral = instruction as? NarrowLiteralInstruction
        indexed.index in (allocation.index + 1) until constructor.index &&
            oneRegister != null &&
            narrowLiteral != null &&
            oneRegister.registerA == isLightRegister &&
            narrowLiteral.narrowLiteral in 0..1
    }
    requireExactlyOne("NewX palette isLight literal in selected branch", isLightLiterals)
    val isLightLiteral = isLightLiterals.single().value as NarrowLiteralInstruction
    return isLightLiteral.narrowLiteral == 1
}

private fun MutableMethod.resolvePaletteConstructor(
    allocation: PaletteAllocation,
    constructorContract: PaletteConstructorContract,
): PaletteConstructor {
    val constructorCandidates = instructions.withIndex().filter { indexed ->
        indexed.index > allocation.index &&
            indexed.index < allocation.branchEndIndex &&
            indexed.value.getReference<MethodReference>()?.toString()
                ?.let(constructorContract.acceptedReferences::contains) == true &&
            indexed.value.registersUsed.firstOrNull() ==
                (instructions[allocation.index] as? OneRegisterInstruction)?.registerA
    }
    val constructor =
        requireExactlyOne(
            "NewX palette constructor in selected allocation branch",
            constructorCandidates,
        )
    val range = constructor.value as? RegisterRangeInstruction
        ?: throw PatchException("NewX palette constructor is not an invoke-range: $this")
    val allocationRegister =
        (instructions[allocation.index] as? OneRegisterInstruction)?.registerA
            ?: throw PatchException("NewX palette allocation has no destination register: $this")
    val reference = constructor.value.getReference<MethodReference>()
        ?: throw PatchException("NewX palette constructor reference is missing: $this")
    if (allocationRegister != range.startRegister) {
        throw PatchException(
            "NewX palette allocation v$allocationRegister does not match constructor receiver " +
                "v${range.startRegister}: $this",
        )
    }
    val expectedRegisterCount = 1 + reference.parameterTypes.sumOf { parameter ->
        if (parameter.toString() in setOf("J", "D")) 2 else 1
    }
    val startsWithIsLight = reference.parameterTypes.firstOrNull()?.toString() == "Z"
    if (range.registerCount != expectedRegisterCount || startsWithIsLight != constructorContract.hasIsLight) {
        throw PatchException(
            "NewX palette constructor ${reference} has an unexpected register shape: " +
                "expected $expectedRegisterCount registers beginning with isLight, found " +
                "${range.registerCount}: $this",
        )
    }
    return PaletteConstructor(
        index = constructor.index,
        instruction = range,
        reference = reference.toString(),
        usesDefaultArguments = reference.toString() in constructorContract.defaultArgumentReferences,
        firstColorOffset = constructorContract.firstColorOffset,
    )
}

/** Implementations of the returned color-scale interface, one cast per theme variant. */
private fun Method.colorScaleCasts(): List<String> =
    implementation?.instructions?.toList().orEmpty()
        .filter { instruction -> instruction.opcode == Opcode.CHECK_CAST }
        .mapNotNull { instruction -> instruction.getReference<TypeReference>()?.type }
        .filter { descriptor -> classDefByOrNull(descriptor)?.interfaces?.contains(returnType) == true }

private fun patchDynamicAccentPalettes() {
    val providerMatches =
        NewXDynamicColorPaletteProviderFingerprint.scopedMatchAll()
    val provider =
        requireExactlyOne(
            "NewX dynamic color-scale provider",
            // Grok's provider merges variants or reuses one scale; the app maps every variant to the light or dark one.
            providerMatches.filter { match ->
                val scales = match.originalMethod.colorScaleCasts()
                val variant = match.originalMethod.parameterTypes.first().toString()
                scales.distinct().size == 2 &&
                    scales.size == classDefByOrNull(variant)?.staticFields?.count { it.type == variant }
            },
        ).method
    val paletteInterfaceDescriptor = provider.returnType
    if (!paletteInterfaceDescriptor.startsWith("L")) {
        throw PatchException(
            "NewX dynamic color-scale provider does not return an object: $provider",
        )
    }

    val implementationCasts = provider.colorScaleCasts()
    val (standardDescriptor, darkDescriptor) =
        if (implementationCasts.size == 2) {
            // 12.52+ (no DIM): one cast per remaining variant, told apart by the variant branches.
            val providerInstructions = provider.instructions.toList()
            val castByKind =
                provider.resolveThemeVariantBranchStarts(provider.resolvePaletteKinds())
                    .mapValues { (kind, branchStart) ->
                        val branchCasts = buildList {
                            for (index in branchStart until providerInstructions.size) {
                                val instruction = providerInstructions[index]
                                if (instruction.opcode == Opcode.CHECK_CAST) {
                                    val type = instruction.getReference<TypeReference>()?.type
                                    if (type != null && type in implementationCasts) add(type)
                                }
                                if (instruction.opcode in setOf(
                                        Opcode.GOTO,
                                        Opcode.GOTO_16,
                                        Opcode.GOTO_32,
                                        Opcode.RETURN_OBJECT,
                                        Opcode.RETURN_VOID,
                                        Opcode.THROW,
                                    )
                                ) {
                                    break
                                }
                            }
                        }
                        requireExactlyOne(
                            "NewX dynamic palette $kind cast at $branchStart in $provider",
                            branchCasts,
                        )
                    }
            val standard = castByKind.getValue(PaletteKind.STANDARD)
            val dark = castByKind.getValue(PaletteKind.LIGHTS_OUT)
            if (standard == dark || setOf(standard, dark) != implementationCasts.toSet()) {
                throw PatchException("Unexpected NewX dynamic palette casts: $castByKind")
            }
            standard to dark
        } else {
            if (implementationCasts.size != 3) {
                throw PatchException(
                    "Expected three NewX dynamic palette casts, found ${implementationCasts.size}: " +
                        implementationCasts.joinToString(),
                )
            }
            val castsByDescriptor = implementationCasts.groupingBy { descriptor -> descriptor }.eachCount()
            val standard =
                castsByDescriptor.entries.singleOrNull { entry -> entry.value == 1 }?.key
                    ?: throw PatchException(
                        "Expected one standard NewX dynamic palette cast: $castsByDescriptor",
                    )
            val dark =
                castsByDescriptor.entries.singleOrNull { entry -> entry.value == 2 }?.key
                    ?: throw PatchException(
                        "Expected two shared dark NewX dynamic palette casts: $castsByDescriptor",
                    )
            standard to dark
        }

    if (patchConstantAccentGetters(paletteInterfaceDescriptor, standardDescriptor, darkDescriptor)) {
        return
    }

    val standardConstructor = resolveNoArgConstructor(standardDescriptor)
    val darkConstructor = resolveNoArgConstructor(darkDescriptor)
    val standardAccentFields =
        resolveAccentRamp(
            standardConstructor.staticColorFields(),
            darkConstructor.staticColorFields(),
        )

    if (standardAccentFields.distinctBy(FieldReference::toString).size != ACCENT_TONE_COUNT) {
        throw PatchException(
            "Expected $ACCENT_TONE_COUNT distinct standard NewX accent fields, found " +
                standardAccentFields.joinToString(),
        )
    }
    if (standardAccentFields.map { field -> field.definingClass }.distinct().size != 1) {
        throw PatchException(
            "NewX accent fields must share one static palette: " +
                standardAccentFields.joinToString(),
        )
    }

    val tonesByField =
        standardAccentFields
            .mapIndexed { tone, field -> field.toString() to tone }
            .toMap()
    val expandedStandard =
        standardConstructor.expandForDynamicAccentTones(standardDescriptor)
    val expandedDark =
        darkConstructor.expandForDynamicAccentTones(darkDescriptor)
    expandedStandard.method.injectDynamicAccentTones(
        tonesByField,
        expandedStandard.scratchRegisterStart,
    )
    expandedDark.method.injectDynamicAccentTones(
        tonesByField,
        expandedDark.scratchRegisterStart,
    )
}

/**
 * 12.52+ R8 folds the palette color fields into getters that return a wide literal, so the palette
 * classes no longer read the static color ramp in a constructor. The accent getters are resolved by
 * the XDS color-name lookup ("blue0" .. "blue1100"), and each palette getter is hooked by the tone
 * whose standard value it returns, which keeps the reversed dark ramp mapped like the field reads.
 *
 * Returns false when the palettes still use the constructor layout.
 */
private fun patchConstantAccentGetters(
    paletteInterfaceDescriptor: String,
    standardDescriptor: String,
    darkDescriptor: String,
): Boolean {
    val standardClass = mutableClassDefBy(standardDescriptor)
    val darkClass = mutableClassDefBy(darkDescriptor)
    val hasConstructorRamp =
        standardClass.methods.any { method ->
            method.name == "<init>" &&
                method.parameterTypes.isEmpty() &&
                method.instructionsOrNull?.any { it.opcode == Opcode.SGET_WIDE } == true
        }
    if (hasConstructorRamp) return false

    val accentGetters = resolveAccentGetterNames(paletteInterfaceDescriptor)
    val standardGetters = accentGetters.map { name -> standardClass.constantColorGetter(name) }
    val darkGetters = accentGetters.map { name -> darkClass.constantColorGetter(name) }
    val standardValues = standardGetters.map { (_, value) -> value }
    val darkValues = darkGetters.map { (_, value) -> value }
    if (standardValues.distinct().size != ACCENT_TONE_COUNT || darkValues != standardValues.asReversed()) {
        throw PatchException(
            "NewX constant accent getters are not a reversed ramp: " +
                "standard=${standardValues.map(java.lang.Long::toHexString)}, " +
                "dark=${darkValues.map(java.lang.Long::toHexString)}",
        )
    }

    (standardGetters + darkGetters).forEach { (getter, value) ->
        getter.injectConstantAccentTone(standardValues.indexOf(value))
    }
    return true
}

// NarrowLiteralInstruction extends WideLiteralInstruction, so colors are matched by opcode.
private val WIDE_COLOR_LITERAL_OPCODES =
    setOf(Opcode.CONST_WIDE, Opcode.CONST_WIDE_16, Opcode.CONST_WIDE_32, Opcode.CONST_WIDE_HIGH16)

private fun Instruction.wideColorLiteralOrNull(): Long? =
    if (opcode in WIDE_COLOR_LITERAL_OPCODES) (this as? WideLiteralInstruction)?.wideLiteral else null

private val ACCENT_COLOR_NAMES =
    listOf(
        "blue0", "blue50", "blue100", "blue200", "blue300", "blue400", "blue500",
        "blue600", "blue700", "blue800", "blue900", "blue1000", "blue1100",
    )

private fun resolveAccentGetterNames(paletteInterfaceDescriptor: String): List<String> {
    val namedColorGetters = mutableMapOf<String, MutableSet<String>>()
    classDefForEach { classDef ->
        classDef.methods.forEach { method ->
            if (method.returnType != "J" || method.parameterTypes.firstOrNull() != "Ljava/lang/String;") {
                return@forEach
            }
            method.collectNamedAccentGetters(paletteInterfaceDescriptor).forEach { (name, getters) ->
                namedColorGetters.getOrPut(name) { mutableSetOf() }.addAll(getters)
            }
        }
    }
    return ACCENT_COLOR_NAMES.map { name ->
        requireExactlyOne(
            "NewX palette getter for color $name",
            namedColorGetters[name].orEmpty(),
        )
    }.also { names ->
        if (names.distinct().size != ACCENT_TONE_COUNT) {
            throw PatchException("NewX accent color getters are not distinct: $names")
        }
    }
}

/**
 * Extracts `"blue0" .. "blue1100"` -> palette getter mappings from a color-name lookup method.
 * Requires a `String.equals` comparison on the color name before accepting the getter call and
 * resets pending state on branch-exiting instructions so names cannot leak across switch cases.
 */
private fun Method.collectNamedAccentGetters(
    paletteInterfaceDescriptor: String,
): Map<String, Set<String>> {
    val instructions = instructionsOrNull ?: return emptyMap()
    val result = mutableMapOf<String, MutableSet<String>>()
    var colorName: String? = null
    var matchedEquals = false
    instructions.forEach { instruction ->
        when (instruction.opcode) {
            Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO -> {
                colorName = instruction.getReference<StringReference>()?.string
                    ?.takeIf { name -> name in ACCENT_COLOR_NAMES }
                matchedEquals = false
            }
            Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE -> {
                val reference = instruction.getReference<MethodReference>()
                if (colorName != null &&
                    reference?.definingClass == "Ljava/lang/String;" &&
                    reference.name == "equals" &&
                    reference.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;") &&
                    reference.returnType == "Z"
                ) {
                    matchedEquals = true
                }
            }
            Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE -> {
                val reference = instruction.getReference<MethodReference>()
                val name = colorName
                if (name != null &&
                    matchedEquals &&
                    reference?.definingClass == paletteInterfaceDescriptor &&
                    reference.parameterTypes.isEmpty() &&
                    reference.returnType == "J"
                ) {
                    result.getOrPut(name) { mutableSetOf() }.add(reference.name)
                    colorName = null
                    matchedEquals = false
                }
            }
            Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32,
            Opcode.RETURN_WIDE, Opcode.RETURN_OBJECT, Opcode.RETURN_VOID, Opcode.THROW -> {
                colorName = null
                matchedEquals = false
            }
            else -> Unit
        }
    }
    return result
}

private val Method.instructionsOrNull: Iterable<Instruction>?
    get() = implementation?.instructions

private fun app.morphe.patcher.util.proxy.mutableTypes.MutableClass.constantColorGetter(
    name: String,
): Pair<MutableMethod, Long> {
    val getter =
        methods.singleOrNull { method ->
            method.name == name && method.parameterTypes.isEmpty() && method.returnType == "J"
        } ?: throw PatchException("NewX palette $type has no single color getter $name()J")
    val instructions = getter.instructions.toList()
    val returnIndex = getter.singleWideReturnIndex()
    val returnRegister = (instructions[returnIndex] as OneRegisterInstruction).registerA
    val values = instructions.mapIndexedNotNull { index, instruction ->
        instruction.wideColorLiteralOrNull()?.takeIf {
            getter.provesValueFromInstruction(
                index, (instruction as OneRegisterInstruction).registerA, returnIndex, returnRegister,
            )
        }
    }
    val value = values.singleOrNull()
        ?: throw PatchException("NewX palette getter $getter does not return a constant color")
    return getter to value
}

private fun MutableMethod.singleWideReturnIndex(): Int =
    requireExactlyOne(
        "NewX palette getter return in $this",
        instructions.indices.filter { index -> instructions[index].opcode == Opcode.RETURN_WIDE },
    )

private fun MutableMethod.injectConstantAccentTone(tone: Int) {
    if (tone !in 0 until ACCENT_TONE_COUNT) {
        throw PatchException("NewX accent tone $tone is out of range for $this")
    }
    val returnIndex = singleWideReturnIndex()
    val colorRegister = (instructions[returnIndex] as OneRegisterInstruction).registerA
    // The getter only returns the literal, so the receiver register is free for the settings flag.
    val enabledRegister = p0Register
    if (colorRegister !in 0..14 || enabledRegister > 15 || enabledRegister in colorRegister..colorRegister + 1) {
        throw PatchException("NewX accent getter $this has unexpected registers")
    }
    insertHook(index = returnIndex, relocateBranchTargets = false) {
        invokeStatic(methodReference(PALETTE_IS_ENABLED_METHOD))
        moveResult(enabledRegister, "Z")
        invokeStatic(
            methodReference("$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->accentTone$tone(JZ)J"),
            colorRegister,
            colorRegister + 1,
            enabledRegister,
        )
        moveResult(colorRegister, "J")
    }
}

private fun resolveNoArgConstructor(descriptor: String): MutableMethod {
    val constructors =
        mutableClassDefBy(descriptor)
            .methods
            .filter { method ->
                method.name == "<init>" &&
                    method.parameterTypes.isEmpty() &&
                    method.returnType == "V"
            }
    return requireExactlyOne(
        "NewX no-argument dynamic palette constructor for $descriptor",
        constructors,
    )
}

private fun MutableMethod.expandForDynamicAccentTones(
    ownerDescriptor: String,
): ExpandedAccentConstructor {
    val originalRegisterCount =
        implementation?.registerCount
            ?: throw PatchException("NewX dynamic accent constructor has no implementation: $this")
    val expandedMethod =
        cloneMutable(
            additionalRegisters =
                numberOfParameterRegisters + ACCENT_SETTINGS_SCRATCH_REGISTER_COUNT,
        )
    val owner = mutableClassDefBy(ownerDescriptor)
    owner.methods.remove(this)
    owner.methods.add(expandedMethod)
    return ExpandedAccentConstructor(
        method = expandedMethod,
        scratchRegisterStart = originalRegisterCount,
    )
}

private fun MutableMethod.staticColorFields(): List<FieldReference> =
    instructions.mapNotNull { instruction ->
        if (instruction.opcode != Opcode.SGET_WIDE) return@mapNotNull null
        instruction.getReference<FieldReference>()
    }

private fun resolveAccentRamp(
    standardFields: List<FieldReference>,
    darkFields: List<FieldReference>,
): List<FieldReference> {
    val expectedColorCount = ACCENT_TONE_COUNT * COLOR_SCALE_COUNT
    if (standardFields.size != expectedColorCount || darkFields.size != expectedColorCount) {
        throw PatchException(
            "Expected $expectedColorCount NewX color-scale fields per palette, found " +
                "standard=${standardFields.size}, dark=${darkFields.size}",
        )
    }
    val standardScales = standardFields.chunked(ACCENT_TONE_COUNT)
    val darkScales = darkFields.chunked(ACCENT_TONE_COUNT)
    val mismatchedScales =
        standardScales.indices.filter { scale ->
            darkScales[scale].map(FieldReference::toString) !=
                standardScales[scale].asReversed().map(FieldReference::toString)
        }
    if (mismatchedScales.isNotEmpty()) {
        throw PatchException("NewX dark color scales are not reversed at $mismatchedScales")
    }
    // Palette fields are emitted in semantic scale order; the first scale is the accent ramp.
    return standardScales.first()
}

private fun patchInlineActionTints() {
    val models = resolvedNewXInlineActionModels()
    val actionTypeDescriptor = models.postActionTypeDescriptor
    val candidate = requireExactlyOne(
        "NewX captured inline-action entry renderer",
        capturedInlineActionRendererCandidates(models),
    )
    val (_, entryMethod) = candidate.method.resolveMutableMethodOwner(
        "NewX mutable captured inline-action renderer",
    )
    val capturedRenderer = resolveCapturedInlineActionEntryRenderer(
        entryMethod,
        candidate.owner,
        models,
        resolveIconSize = false,
    )
    val (_, tintMethod) = capturedRenderer.tintRenderer.resolveMutableMethodOwner(
        "NewX inline action tint renderer",
    )
    val unfavoriteReads = tintMethod.instructions.withIndex().filter { indexed ->
        indexed.value.opcode == Opcode.SGET_OBJECT &&
            indexed.value.getReference<FieldReference>()?.let { field ->
                field.definingClass == actionTypeDescriptor && field.name == "Unfavorite"
            } == true
    }
    val unfavoriteRead = requireExactlyOne("NewX Unfavorite enum read", unfavoriteReads)
    val likeComposable = tintMethod.resolveLikeIconComposable(unfavoriteRead.index)
    val unifiedLikeRendererCandidates =
        if (likeComposable == null) tintMethod.unifiedLikeButtonRendererCalls() else emptyList()

    val colorLoads = buildList {
        add(Triple(capturedRenderer.tintReadIndex, capturedRenderer.tintRegister, INLINE_ACTION_TINT_METHOD))
        if (capturedRenderer.contentTintReadIndex != null && capturedRenderer.contentTintRegister != null) {
            add(
                Triple(
                    capturedRenderer.contentTintReadIndex,
                    capturedRenderer.contentTintRegister,
                    INLINE_ACTION_CONTENT_TINT_METHOD,
                ),
            )
        }
    }
    colorLoads.sortedByDescending { (readIndex, _, _) -> readIndex }.forEach { (readIndex, register, method) ->
        val hookIndex = readIndex + 1
        if (!entryMethod.hasOnlyFallThroughInto(hookIndex)) {
            throw PatchException(
                "NewX captured inline-action tint hook has an unproven incoming edge: $entryMethod at $hookIndex",
            )
        }
        entryMethod.hookWideColorAt(hookIndex, method, register, relocateBranchTargets = false)
    }
    val activatedTint = tintMethod.injectActivatedLikeTint(unfavoriteRead.index)
    if (likeComposable != null) {
        patchLikeIconComposable(likeComposable, activatedTint)
    } else {
        requireExactlyOne(
            "NewX unified like-button renderer receiving the activated tint",
            unifiedLikeRendererCandidates.filter { it.index == activatedTint.rendererCallIndex },
        )
    }
}

/** The unified icon/button composable consumes two action callbacks and both tint planes. */
private fun MutableMethod.unifiedLikeButtonRendererCalls(): List<IndexedValue<Instruction>> =
    instructions.withIndex().filter { indexed ->
        val instruction = indexed.value
        if (instruction.opcode != Opcode.INVOKE_STATIC && instruction.opcode != Opcode.INVOKE_STATIC_RANGE) {
            return@filter false
        }
        val reference = instruction.getReference<MethodReference>() ?: return@filter false
        val parameters = reference.parameterTypes.map(CharSequence::toString)
        instruction.isComposeRendererCall() &&
            COMPOSE_RUNTIME_COMPOSER_DESCRIPTOR in parameters &&
            parameters.count { parameter -> parameter == FUNCTION0_DESCRIPTOR } >= 2 &&
            parameters.count { parameter -> parameter == "J" } >= 3
    }

private const val TAB_TINT_METHOD = "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->tabTint(J)J"
private const val TAB_SECONDARY_TINT_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->tabSecondaryTint(J)J"
private const val ANDROIDX_CLASS_PREFIX = "Landroidx/"
private const val INDICATOR_COLOR_LABEL = "indicatorColor"
private const val COMPOSE_MODIFIER_DESCRIPTOR = "Landroidx/compose/ui/Modifier;"
private const val COMPOSE_RUNTIME_COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
private const val COMPOSE_FOUNDATION_SCOPE = "Landroidx/compose/foundation/"

/**
 * Wide color reads grouped by owner. Owners are never named: R8 reassigns app classes (the tab
 * provider already moved across namespaces) and Compose renames single-letter helpers between
 * releases. Framework slot-table, density, and color-unpack reads are noise and excluded, as
 * are the resolved Horizon reads. Callers pass the resolved Horizon descriptor.
 */
internal val FRAMEWORK_OWNER_PREFIXES = listOf(
    "Landroidx/",
    "Lkotlin/",
    "Lkotlinx/",
    "Ljava/",
    "Ljavax/",
    "Ldalvik/",
)

private fun wideReadsByOwner(
    method: Method,
    horizon: String,
): Map<String, List<IndexedValue<Instruction>>> =
    method.implementation?.instructions?.toList().orEmpty().withIndex()
        .filter { (_, instruction) ->
            instruction.opcode == Opcode.IGET_WIDE &&
                instruction.getReference<FieldReference>()?.definingClass?.let { owner ->
                    owner != horizon && FRAMEWORK_OWNER_PREFIXES.none(owner::startsWith)
                } == true
        }
        .groupBy { (_, instruction) ->
            instruction.getReference<FieldReference>()?.definingClass.orEmpty()
        }

/**
 * Tab slot colors enter through exactly two reads from one non-Horizon owner (primary first,
 * secondary second in every observed target) that flow into a same-class String-consuming
 * callee rendering the labels. Hooking the source tints labels and icons together while the
 * slot's alpha-driven selection emphasis flows through untouched.
 */
private fun isTabSlotColors(method: Method, horizon: String): Boolean {
    val reads = wideReadsByOwner(method, horizon)
    if (reads.size != 1) return false
    val ownerReads = reads.values.first()
    if (ownerReads.size != 2) return false
    if (ownerReads.map { it.value.getReference<FieldReference>() }.distinct().size != 2) return false
    return method.implementation?.instructions?.toList().orEmpty().any { instruction ->
        instruction.getReference<MethodReference>()?.let { reference ->
            reference.definingClass == method.definingClass &&
                "Ljava/lang/String;" in reference.parameterTypes &&
                "J" in reference.parameterTypes
        } == true
    } == true
}

internal fun MethodReference.isFoundationBackground(): Boolean {
    val parameters = parameterTypes.map(CharSequence::toString)
    return definingClass.startsWith(COMPOSE_FOUNDATION_SCOPE) &&
        parameters.firstOrNull() == COMPOSE_MODIFIER_DESCRIPTOR &&
        "J" in parameters &&
        returnType == COMPOSE_MODIFIER_DESCRIPTOR
}

private fun isTabIndicatorRenderer(method: Method): Boolean {
    if ("J" !in method.parameterTypes) return false
    val instructions = method.implementation?.instructions?.toList().orEmpty()
    return instructions.any { instruction ->
        instruction.opcode == Opcode.CONST_STRING &&
            instruction.getReference<StringReference>()?.string == INDICATOR_COLOR_LABEL
    } && instructions.any { it.getReference<MethodReference>()?.isFoundationBackground() == true }
}

private object NewXTabIndicatorRendererFingerprint : Fingerprint(
    filters = listOf(string(INDICATOR_COLOR_LABEL)),
    custom = { method, _ -> isTabIndicatorRenderer(method) },
)

private fun resolveTabSlotRenderer(
    indicatorClass: ClassDef,
    horizon: String,
): MutableMethod? {
    // R8 may keep the slot renderer in the same class as the indicator renderer (12.53 `tabs/a`)
    // or split it into a helper class directly invoked by the tab strip composable in
    // `indicatorClass` (12.54.2 `ports/user/x;->f` -> `post/a;->b`).
    val candidateClasses = linkedSetOf(indicatorClass.type)
    indicatorClass.methods.forEach { method ->
        method.implementation?.instructions?.forEach { instruction ->
            if (instruction.opcode != Opcode.INVOKE_STATIC && instruction.opcode != Opcode.INVOKE_STATIC_RANGE) {
                return@forEach
            }
            val reference = instruction.getReference<MethodReference>() ?: return@forEach
            if (!reference.definingClass.startsWith(ANDROIDX_CLASS_PREFIX) && reference.returnType == "V") {
                candidateClasses += reference.definingClass
            }
        }
    }
    val candidates = candidateClasses.flatMap { classType ->
        classDefByOrNull(classType)?.methods?.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && isTabSlotColors(method, horizon)
        }.orEmpty()
    }
    val winner = requireAtMostOne("NewX tab slot renderer", candidates) ?: return null
    val mutableOwner = mutableClassDefBy(winner.definingClass)
    return requireExactlyOne(
        "NewX mutable tab slot renderer $winner",
        mutableOwner.methods.filter { it.isSameMethodAs(winner) },
    )
}

private fun patchTabTints(horizon: String) {
    val indicatorMatches = NewXTabIndicatorRendererFingerprint.matchAllOrNull().orEmpty()
    val indicatorMatch = requireAtMostOne("NewX tab indicator renderer", indicatorMatches)
    val slotMethod = indicatorMatch?.let { resolveTabSlotRenderer(it.originalClassDef, horizon) }
    if (slotMethod == null || indicatorMatch == null) {
        throw PatchException(
            "NewX tab tint shapes are unmapped: slots=${if (slotMethod == null) 0 else 1}, " +
                "indicator=${indicatorMatches.size} for $horizon: " +
                indicatorMatches.joinToString(),
        )
    }
    // Resolve every site before the first mutation: the slot tints and the indicator
    // parameter tint must not shift the callback's instruction indices.
    val site = resolveTabIndicatorTintSite(slotMethod, horizon)
    val callbackMethod = site.method
    if (
        callbackMethod.isSameMethodAs(slotMethod) ||
            callbackMethod.isSameMethodAs(indicatorMatch.method)
    ) {
        throw PatchException("NewX tab indicator callback shares a method with another tint site")
    }
    slotMethod.injectTabSlotTints(horizon)
    indicatorMatch.method.injectTabIndicatorTint()
    callbackMethod.injectTabIndicatorCallbackTint(site)
}

private fun Method.isSameMethodAs(other: Method): Boolean =
    definingClass == other.definingClass &&
        name == other.name &&
        returnType == other.returnType &&
        parameterTypes.map(CharSequence::toString) == other.parameterTypes.map(CharSequence::toString)

/** The J field read is the indexable anchor; [isComposeModifierBackground] stays the shape check. */
private object XdsChromeBackgroundFingerprint : Fingerprint(
    filters = listOf(
        fieldAccess(opcode = Opcode.IGET_WIDE, type = "J"),
        // The background call that uses the color returns a Modifier, which the instruction index finds.
        methodCall(returnType = COMPOSE_MODIFIER_DESCRIPTOR),
    ),
    custom = { method, _ -> method.isComposeModifierBackground() },
)

private data class ResolvedXdsSchemeCandidate(
    val field: FieldReference,
    val constructor: Method,
    val classInitializer: Method,
    val darkConstructions: List<XdsDarkConstruction>,
    val foldedDark: XdsFoldedDarkBackground?,
)

private fun patchXdsChromeBackground(): Pair<MutableMethod, FieldReference> {
    val backgroundFields =
        XdsChromeBackgroundFingerprint
            .matchAllOrNull()
            .orEmpty()
            .flatMap { match ->
                val instructions =
                    match.originalMethod.implementation?.instructions?.toList() ?: return@flatMap emptyList()
                buildList {
                    for ((index, instruction) in instructions.withIndex()) {
                        if (instruction.opcode != Opcode.IGET_WIDE) continue
                        val field = instruction.getReference<FieldReference>() ?: continue
                        if (field.type != "J") continue
                        val colorRegister =
                            (instruction as? TwoRegisterInstruction)?.registerA
                                ?: throw PatchException("NewX XDS background field read has no destination: $instruction")
                        if (instructions.hasComposeBackgroundUse(index, colorRegister)) add(field)
                    }
                }
            }.distinctBy(FieldReference::toString)

    val schemeResolution = mutableListOf<String>()
    val candidates = backgroundFields.mapNotNull { field ->
        val schemeClass = mutableClassDefByOrNull(field.definingClass) ?: run {
            schemeResolution += "$field: owner missing"
            return@mapNotNull null
        }
        val constructor = requireAtMostOne(
            "NewX XDS first-color constructor for $field",
            schemeClass.methods.filter { method ->
                method.name == "<init>" &&
                    method.returnType == "V" &&
                    method.firstColorParameterIndex() != null &&
                    method.assignsFirstColorParameter(field)
            },
        ) ?: run {
            schemeResolution += "$field: no first-color constructor"
            return@mapNotNull null
        }
        val classInitializer = requireAtMostOne(
            "NewX XDS class initializer for ${schemeClass.type}",
            schemeClass.methods.filter { method ->
                method.name == "<clinit>" && method.parameterTypes.isEmpty() && method.returnType == "V"
            },
        ) ?: run {
            schemeResolution += "$field: no static initializer"
            return@mapNotNull null
        }
        val darkConstructions = classInitializer.findDarkSchemeConstructions(
            schemeClass.type,
            darkSchemeEntryConstructors(schemeClass.methods, constructor),
        )
        val foldedDark = if (darkConstructions.size == 1) null else {
            resolveFoldedDarkBackground(
                schemeDescriptor = schemeClass.type,
                backgroundField = field,
                verifySoleCaller = false,
            )
        }
        val matched = darkConstructions.size == 1 || foldedDark != null
        schemeResolution += "$field: singleton shape=$matched"
        if (matched) ResolvedXdsSchemeCandidate(field, constructor, classInitializer, darkConstructions, foldedDark) else null
    }
    if (candidates.isEmpty()) {
        throw PatchException(
            "NewX XDS chrome background field has no unique dark scheme candidate: " +
                schemeResolution.joinToString(),
        )
    }
    val primaryField = primaryChromeBackgroundField(candidates.map { it.field })
    val winner = if (primaryField != null) {
        candidates.single { it.field.toString() == primaryField.toString() }
    } else {
        requireExactlyOne("NewX XDS chrome background field", candidates)
    }
    val constructor = winner.constructor as MutableMethod
    val classInitializer = winner.classInitializer as MutableMethod
    if (winner.darkConstructions.isEmpty()) {
        val folded = winner.foldedDark
            ?: throw PatchException(
                "NewX XDS scheme has neither a dark scheme construction nor a folded dark " +
                    "background: ${winner.field.definingClass}",
            )
        if (!folded.overload.isOnlyCalledFrom(classInitializer)) {
            throw PatchException(
                "NewX XDS folded dark background overload has callers outside <clinit>: ${folded.overload}",
            )
        }
        folded.overload.hookWideColorAt(
            index = folded.literalIndex + 1,
            methodDescriptor = XDS_CHROME_BACKGROUND_METHOD,
            colorRegister = folded.colorRegister,
            relocateBranchTargets = false,
        )
        return constructor to winner.field
    }
    val darkConstruction =
        requireExactlyOne(
            "NewX XDS dark scheme construction for the chrome background",
            winner.darkConstructions,
        )
    classInitializer.hookWideColorAt(
        index = darkConstruction.index,
        methodDescriptor = XDS_CHROME_BACKGROUND_METHOD,
        colorRegister = darkConstruction.colorRegister,
        relocateBranchTargets = false,
    )
    return constructor to winner.field
}

/**
 * Several dark-scheme fields can pass the shape checks, because they share one scheme class. The
 * chrome background is the primary surface, and the scheme's `toString` prints `backgroundPrimary`
 * before any other color, so the first candidate it reads is the chrome background. Returns null
 * unless every candidate belongs to one class, so the caller's cardinality check still applies.
 */
private fun primaryChromeBackgroundField(candidates: List<FieldReference>): FieldReference? {
    val owners = candidates.map { field -> field.definingClass }.distinct()
    if (owners.size != 1) return null
    val toStringMethod =
        requireAtMostOne(
            "NewX XDS scheme toString",
            mutableClassDefBy(owners.single()).methods.filter { method ->
                method.name == "toString" && method.parameterTypes.isEmpty()
            },
        ) ?: return null
    val candidateNames = candidates.map { field -> field.toString() }.toSet()
    return toStringMethod.implementation?.instructions?.firstNotNullOfOrNull { instruction ->
        if (instruction.opcode != Opcode.IGET_WIDE) return@firstNotNullOfOrNull null
        instruction.getReference<FieldReference>()?.takeIf { field -> field.toString() in candidateNames }
    }
}

/** [role] mirrors `DynamicColorPalette.XDS_FOREGROUND_*`. */
private enum class XdsForegroundRole(val propertyName: String, val role: Int) {
    PRIMARY("foregroundPrimary", 0),
    SECONDARY("foregroundSecondary", 1),
    TERTIARY("foregroundTertiary", 2),
}

private data class XdsSchemeFields(
    val foreground: Map<XdsForegroundRole, FieldReference>,
    val isLight: FieldReference,
)

private val XDS_PROPERTY_NAME = Regex("([A-Za-z0-9]+)=$")

/**
 * Themes the XDS text roles and the chrome background at the end of the scheme constructor, which
 * both the light and dark schemes run through. Fields are matched by the property names `toString`
 * prints, not by R8 names: the n-th color read there is the n-th property name. The chrome
 * background is the primary surface; the light scheme's copy is set by this same constructor,
 * since its colors are all constructor defaults and no call site ever passes them.
 */
private fun patchXdsForegroundColors(constructor: MutableMethod, chromeBackground: FieldReference) {
    val schemeDescriptor = constructor.definingClass
    val schemeToString =
        requireExactlyOne(
            "NewX XDS scheme toString",
            mutableClassDefBy(schemeDescriptor).methods.filter { method ->
                method.name == "toString" &&
                    method.parameterTypes.isEmpty() &&
                    method.returnType == "Ljava/lang/String;"
            },
        )
    val fields = schemeToString.resolveXdsSchemeFields(schemeDescriptor)

    val constructorInstructions = constructor.instructions.toList()
    val storedFields =
        constructorInstructions.mapNotNull { instruction ->
            if (instruction.opcode != Opcode.IPUT_WIDE && instruction.opcode != Opcode.IPUT_BOOLEAN) {
                return@mapNotNull null
            }
            instruction.getReference<FieldReference>()?.toString()
        }
    (fields.foreground.values + fields.isLight + chromeBackground).forEach { field ->
        if (storedFields.count { stored -> stored == field.toString() } != 1) {
            throw PatchException(
                "NewX XDS scheme field $field is not assigned exactly once in $constructor",
            )
        }
    }
    val returnIndex =
        requireExactlyOne(
            "NewX XDS scheme constructor return",
            constructorInstructions.withIndex().filter { (_, instruction) ->
                instruction.opcode == Opcode.RETURN_VOID
            },
        ).index
    // Field accesses need a 4-bit instance register, so the receiver is copied out of its
    // parameter slot, or from the local that still holds it when the constructor reuses the slot.
    val selfRegister = constructor.findLiveParameterRegister(returnIndex, constructor.p0Register)
        ?: throw PatchException("NewX XDS scheme constructor rewrites its receiver: $constructor")

    constructor.insertHook(
        index = returnIndex,
        relocateBranchTargets = true,
    ) {
        val self = scratchRegister(RegisterLimit.FOUR_BIT)
        val isLight = scratchRegister(RegisterLimit.FOUR_BIT)
        val role = scratchRegister(RegisterLimit.FOUR_BIT)
        val color = scratchRegister(RegisterLimit.FOUR_BIT)
        val colorHigh = scratchRegister(RegisterLimit.FOUR_BIT)
        if (colorHigh != color + 1) {
            throw PatchException("NewX XDS foreground scratch registers are not a pair: $constructor")
        }
        move(self, selfRegister, "Ljava/lang/Object;")
        iget(isLight, self, fields.isLight)
        fields.foreground.forEach { (xdsRole, field) ->
            iget(color, self, field)
            constInt(role, xdsRole.role)
            invokeStatic(methodReference(XDS_FOREGROUND_METHOD), role, isLight, color, colorHigh)
            moveResult(color, "J")
            iput(color, self, field)
        }
        // The chrome background is the surface the top bar and nav bar tint with; the extension
        // only changes the light scheme's copy, so the dark scheme keeps its class-init value.
        iget(color, self, chromeBackground)
        invokeStatic(methodReference(XDS_SCHEME_BACKGROUND_METHOD), isLight, color, colorHigh)
        moveResult(color, "J")
        iput(color, self, chromeBackground)
    }
}

private fun MutableMethod.resolveXdsSchemeFields(schemeDescriptor: String): XdsSchemeFields {
    val methodInstructions = instructions.toList()
    val colorFields =
        methodInstructions.mapNotNull { instruction ->
            if (instruction.opcode != Opcode.IGET_WIDE) return@mapNotNull null
            instruction.getReference<FieldReference>()?.takeIf { field ->
                field.definingClass == schemeDescriptor && field.type == "J"
            }
        }
    val lightFields =
        methodInstructions.mapNotNull { instruction ->
            if (instruction.opcode != Opcode.IGET_BOOLEAN) return@mapNotNull null
            instruction.getReference<FieldReference>()?.takeIf { field ->
                field.definingClass == schemeDescriptor
            }
        }.distinctBy(FieldReference::toString)
    val isLight = requireExactlyOne("NewX XDS scheme isLight field", lightFields)
    val propertyNames =
        methodInstructions.mapNotNull { instruction ->
            if (instruction.opcode != Opcode.CONST_STRING &&
                instruction.opcode != Opcode.CONST_STRING_JUMBO
            ) {
                return@mapNotNull null
            }
            instruction.getReference<StringReference>()?.string
                ?.let { text -> XDS_PROPERTY_NAME.find(text)?.groupValues?.get(1) }
        }.filter { name -> name != "isLight" }
    if (colorFields.distinctBy(FieldReference::toString).size != colorFields.size ||
        propertyNames.distinct().size != propertyNames.size ||
        propertyNames.size != colorFields.size
    ) {
        throw PatchException(
            "NewX XDS scheme toString does not pair ${propertyNames.size} property names with " +
                "${colorFields.size} color fields: $this",
        )
    }

    val foreground =
        XdsForegroundRole.values().associateWith { role ->
            val index = propertyNames.indexOf(role.propertyName)
            if (index < 0) {
                throw PatchException("NewX XDS scheme property ${role.propertyName} not found: $this")
            }
            index
        }
    // The text roles are declared back to back; anything else means the pairing above is off.
    val indices = XdsForegroundRole.values().map(foreground::getValue)
    if (indices.zipWithNext().any { (first, second) -> second != first + 1 }) {
        throw PatchException("NewX XDS foreground roles are not adjacent: $indices in $this")
    }
    return XdsSchemeFields(foreground.mapValues { (_, index) -> colorFields[index] }, isLight)
}

/**
 * Routes the color argument of every material3 Text call in the media viewer chrome through the
 * palette hook. The chrome's name, caption, and follow label pass plain sRGB white, which the
 * Horizon and XDS hooks never see. The color is the first long after the text and modifier, and
 * the hook only changes that exact white, so other colors keep their values.
 */
private fun patchMediaViewerTextColors() {
    val chromeClasses = mutableListOf<String>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith(MEDIA_VIEWER_CHROME_PACKAGE)) chromeClasses += classDef.type
    }
    if (chromeClasses.isEmpty()) {
        throw PatchException("NewX media viewer immersive chrome is missing")
    }
    val hookCount = chromeClasses.sumOf { descriptor ->
        mutableClassDefBy(descriptor).methods.sumOf { method ->
            method.hookWideCallArg(
                predicate = Instruction::isMaterialTextCall,
                colorParameter = ::materialTextColorParameter,
                targetMethod = MEDIA_TEXT_COLOR_METHOD,
                label = "NewX media viewer Text color",
            )
        }
    }
    if (hookCount == 0) {
        throw PatchException("NewX media viewer chrome has no material Text calls to theme")
    }
    patchMediaViewerRichTextColors()
    patchMediaViewerIconTints(chromeClasses)
    patchMediaViewerFollowPill(chromeClasses)
    patchMediaViewerButtonContentColors()
    patchMediaViewerUserNameColors()
}

private fun patchMediaViewerIconTints(chromeClasses: List<String>) {
    val iconDescriptor = resolveNewXIconDescriptor()
    val hookCount = chromeClasses.sumOf { descriptor ->
        mutableClassDefBy(descriptor).methods.sumOf { method ->
            if (method.implementation != null) method.hookIconTints(iconDescriptor) else 0
        }
    }
    if (hookCount == 0) {
        throw PatchException("NewX media viewer has no shared icon calls to theme for $iconDescriptor")
    }
}

private fun patchMediaViewerFollowPill(chromeClasses: List<String>) {
    val buttonCalls = chromeClasses.flatMap { descriptor ->
        classDefByOrNull(descriptor)?.methods?.toList().orEmpty().flatMap { caller ->
            caller.implementation?.instructions?.mapNotNull { instruction ->
                if (instruction.opcode !in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)) {
                    return@mapNotNull null
                }
                instruction.getReference<MethodReference>()?.takeIf {
                    it.definingClass.startsWith(PORTS_BUTTON_PACKAGE)
                }
            }.orEmpty()
        }
    }.distinctBy(MethodReference::toString)
    val iconDescriptor = resolveNewXIconDescriptor()
    val buttonContentMethods = buttonCalls.mapNotNull { reference ->
        reference.takeIf { ref ->
            classDefByOrNull(ref.definingClass)?.methods?.singleOrNull {
                it.toString() == ref.toString()
            }?.isMediaViewerButtonContent(iconDescriptor) == true
        }
    }.distinctBy(MethodReference::toString)
    val targetRef = requireAtMostOne("NewX media viewer follow pill content", buttonContentMethods) ?: return
    val (_, method) = targetRef.resolveMutableMethodOwner("NewX media viewer button method")
    val hookCount = method.hookWideCallArg(
        predicate = { it.isComposeIconCall(iconDescriptor) },
        colorParameter = { reference ->
            reference.parameterTypes.indexOfFirst { it.toString() == "J" }.takeIf { it >= 0 }
        },
        targetMethod = MEDIA_TEXT_COLOR_METHOD,
        label = "NewX media viewer follow pill icon tint",
    )
    if (hookCount == 0) {
        throw PatchException("NewX media viewer follow pill has no icon to theme: $method")
    }
}

private fun Method.isMediaViewerButtonContent(iconDescriptor: String): Boolean {
    if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != "V") return false
    val parameters = parameterTypes.map(CharSequence::toString)
    if (parameters.count { it == COMPOSE_RUNTIME_COMPOSER_DESCRIPTOR } != 1) return false
    val instructions = implementation?.instructions?.toList() ?: return false
    if (instructions.none { it.isMaterialTextCall() }) return false
    return instructions.withIndex().any { (index, instruction) ->
        if (!instruction.isComposeIconCall(iconDescriptor)) return@any false
        val reference = instruction.getReference<MethodReference>() ?: return@any false
        val callParameters = reference.parameterTypes.map(CharSequence::toString)
        val tintParam = reference.iconTintParameterIndex()
        val defaultsParam = callParameters.lastIndexOf("I")
        val flagsRegister = instruction.argumentRegister(reference, defaultsParam)
            ?: throw PatchException("NewX media button icon defaults register is missing: $this")
        val flags = instructions.resolveIntegerLiteralOnCurrentPath(index, flagsRegister)
            ?: throw PatchException("NewX media button icon defaults are unproven: $this")
        flags and (1 shl tintParam) == 0
    }
}

private fun patchMediaViewerButtonContentColors() {
    findMethodsInPackage(MEDIA_PLAYBACK_PACKAGE) { method ->
        method.implementation?.instructions?.any { it.isColorStateCall() } == true
    }.forEach { method ->
        method.hookWideCallArg(
            predicate = Instruction::isColorStateCall,
            colorParameter = { 2 },
            targetMethod = MEDIA_TEXT_COLOR_METHOD,
            label = "NewX media button content color",
        )
    }
}

private fun Instruction.isColorStateCall(): Boolean {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val reference = getReference<MethodReference>() ?: return false
    val parameters = reference.parameterTypes.map(CharSequence::toString)
    return reference.returnType.startsWith("Landroidx/compose/ui/graphics/") &&
        parameters.size == 3 &&
        parameters[0].startsWith("Landroidx/compose/runtime/") &&
        parameters[1] == "Z" &&
        parameters[2] == "J"
}

private fun patchMediaViewerUserNameColors() {
    val method = requireExactlyOne(
        "NewX media viewer author name",
        findMethodsInPackage(USER_ROW_PACKAGE) { candidate ->
            candidate.parameterDescriptors().filter(String::isObjectDescriptor).take(2) ==
                listOf("Ljava/lang/String;", "Ljava/lang/String;") &&
                candidate.implementation?.instructions?.any { it.isMaterialTextCall() } == true
        },
    )
    val hookCount = method.hookWideCallArg(
        predicate = Instruction::isMaterialTextCall,
        colorParameter = ::materialTextColorParameter,
        targetMethod = MEDIA_TEXT_COLOR_METHOD,
        label = "NewX media viewer Text color",
    )
    if (hookCount == 0) {
        throw PatchException("NewX media viewer author name has no Text calls to theme: $method")
    }
}

private fun findMethodsInPackage(
    packagePrefix: String,
    predicate: (Method) -> Boolean,
): List<MutableMethod> {
    val matches = mutableListOf<MutableMethod>()
    classDefForEach { classDef ->
        if (!classDef.type.startsWith(packagePrefix)) return@classDefForEach
        if (classDef.methods.none(predicate)) return@classDefForEach
        matches += mutableClassDefBy(classDef.type).methods.filter(predicate)
    }
    return matches
}

private fun MutableMethod.hookWideColorAt(
    index: Int,
    methodDescriptor: String,
    colorRegister: Int,
    relocateBranchTargets: Boolean,
) {
    insertHook(index = index, relocateBranchTargets = relocateBranchTargets) {
        invokeStatic(methodReference(methodDescriptor), colorRegister, colorRegister + 1)
        moveResult(colorRegister, "J")
    }
}

private fun MutableMethod.hookWideCallArg(
    predicate: (Instruction) -> Boolean,
    colorParameter: (MethodReference) -> Int?,
    targetMethod: String,
    label: String,
): Int {
    if (implementation == null) return 0
    val methodInstructions = instructions.toList()
    val calls = methodInstructions.withIndex().filter { (_, instruction) -> predicate(instruction) }
    for ((index, instruction) in calls.asReversed()) {
        val reference = instruction.getReference<MethodReference>() ?: continue
        val paramIndex = colorParameter(reference) ?: throw PatchException("$label is missing: $this")
        val colorRegister = instruction.argumentRegister(reference, paramIndex)
            ?: throw PatchException("$label is missing: $this")
        hookWideColorAt(index, targetMethod, colorRegister, relocateBranchTargets = true)
    }
    return calls.size
}

private fun MutableMethod.hookIconTints(iconDescriptor: String): Int {
    val methodInstructions = instructions.toList()
    val iconCalls = methodInstructions.withIndex().filter { (_, instruction) ->
        instruction.isComposeIconCall(iconDescriptor)
    }
    for ((index, instruction) in iconCalls.asReversed()) {
        val reference = instruction.getReference<MethodReference>() ?: continue
        val parameters = reference.parameterTypes.map(CharSequence::toString)
        val tintParam = reference.iconTintParameterIndex()
        val defaultsParam = parameters.lastIndexOf("I")
        val tintRegister = instruction.argumentRegister(reference, tintParam)
            ?: throw PatchException("NewX media viewer icon tint is missing: $this")
        val defaultsRegister = instruction.argumentRegister(reference, defaultsParam)
            ?: throw PatchException("NewX media viewer icon defaults are missing: $this")
        insertHook(index = index, relocateBranchTargets = true) {
            invokeStatic(methodReference(MEDIA_ICON_TINT_METHOD), tintRegister, tintRegister + 1)
            moveResult(tintRegister, "J")
            invokeStatic(methodReference(MEDIA_ICON_DEFAULTS_METHOD), defaultsRegister)
            moveResult(defaultsRegister, "I")
        }
    }
    return iconCalls.size
}

/** Tint parameter of a shared icon call; fails closed when its default bit no longer matches the extension. */
private fun MethodReference.iconTintParameterIndex(): Int {
    val tintParam = parameterTypes.indexOfFirst { it.toString() == "J" }
    if (tintParam != ICON_TINT_PARAMETER_INDEX) {
        throw PatchException(
            "NewX icon tint moved to parameter $tintParam, but the extension clears the default bit of " +
                "parameter $ICON_TINT_PARAMETER_INDEX: $this",
        )
    }
    return tintParam
}

/**
 * Matches the shared icon composable by its semantic parameter contract: resolved icon model,
 * contentDescription String, Modifier, a single long tint, a boolean, Composer, and at least two
 * trailing int flags (`$changed` and `$default`). Resilient to class renaming, parameter
 * reordering, and extra synthetic int masks.
 */
private fun Instruction.isComposeIconCall(iconDescriptor: String): Boolean {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val reference = getReference<MethodReference>() ?: return false
    val parameters = reference.parameterTypes.map(CharSequence::toString)
    val intCount = parameters.count { it == "I" }
    return reference.returnType == "V" &&
        intCount >= 2 &&
        parameters.size == 6 + intCount &&
        parameters.last() == "I" &&
        parameters.count { it == iconDescriptor } == 1 &&
        parameters.count { it == "Ljava/lang/String;" } == 1 &&
        parameters.count { it == "Landroidx/compose/ui/Modifier;" } == 1 &&
        parameters.count { it == "J" } == 1 &&
        parameters.count { it == "Z" } == 1 &&
        parameters.count { it == "Landroidx/compose/runtime/Composer;" } == 1
}

/**
 * The post body in the media viewer is drawn by the shared rich-text composable, not material3
 * Text. Its color is the eighth parameter (a long after the text model and the TextStyle), and the
 * viewer passes plain white there. Only the media playback package is hooked, so the same
 * composable keeps its color across the rest of the app.
 */
private fun patchMediaViewerRichTextColors() {
    val hookCount = findMethodsInPackage(MEDIA_PLAYBACK_PACKAGE) { method ->
        method.implementation?.instructions?.any { it.isRichTextColorCall() } == true
    }.sumOf { method ->
        method.hookWideCallArg(
            predicate = Instruction::isRichTextColorCall,
            colorParameter = ::richTextColorParameter,
            targetMethod = MEDIA_TEXT_COLOR_METHOD,
            label = "NewX media viewer rich text color",
        )
    }
    if (hookCount == 0) {
        throw PatchException("NewX media viewer rich text has no shared rich-text calls to theme")
    }
}

/**
 * Matches the shared rich-text composable by its signature: a static call on the text package
 * (the owner class and method name are renamed per build: `text/i` in 12.33, `text/h` in 12.29)
 * with a String text, whose single color long comes after a TextStyle. The parameter count
 * and position drift between releases (12.31 has one fewer boolean than 12.33), and R8 renames the
 * TextStyle class, so the color is located by that neighbor rather than by index.
 */
private fun Instruction.isRichTextColorCall(): Boolean {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val reference = getReference<MethodReference>() ?: return false
    return reference.definingClass.startsWith(RICH_TEXT_PACKAGE) &&
        reference.returnType == "V" &&
        richTextColorParameter(reference) != null
}

/**
 * The index of the color long in the rich-text composable, or null when the shape is absent.
 * The String text is the first object parameter. The color directly follows the TextStyle, or is the
 * only long after it when parameters were reordered.
 */
private fun richTextColorParameter(reference: MethodReference): Int? {
    val parameters = reference.parameterTypes.map(CharSequence::toString)
    if (parameters.firstOrNull(String::isObjectDescriptor) != "Ljava/lang/String;") return null
    val colors = parameters.indices.filter { parameters[it] == "J" }
    colors.singleOrNull { it > 0 && parameters[it - 1].startsWith(TEXT_STYLE_PACKAGE) }?.let { return it }
    val firstTextStyle = parameters.indexOfFirst { it.startsWith(TEXT_STYLE_PACKAGE) }
    return colors.singleOrNull { firstTextStyle in 0 until it }
}

/** The color is the first long, directly after the text and the modifier. */
private fun materialTextColorParameter(reference: MethodReference): Int? {
    val parameters = reference.parameterTypes.map(CharSequence::toString)
    val color = parameters.indexOf("J")
    if (color < 1 || parameters[color - 1] != "Landroidx/compose/ui/Modifier;") return null
    return color.takeIf {
        parameters.take(color).filter(String::isObjectDescriptor) ==
            listOf("Ljava/lang/String;", "Landroidx/compose/ui/Modifier;")
    }
}

/**
 * R8 renames the material3 holder class per build (`ue` in 12.33, `se` in 12.31), so the Text
 * composable is matched by its signature: text, modifier, then the color long.
 */
private fun Instruction.isMaterialTextCall(): Boolean {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val reference = getReference<MethodReference>() ?: return false
    return reference.definingClass.startsWith(MATERIAL3_PACKAGE) &&
        reference.returnType == "V" &&
        materialTextColorParameter(reference) != null
}

private data class XdsDarkConstruction(
    val index: Int,
    val colorRegister: Int,
)

private fun Method.findDarkSchemeConstructions(
    schemeDescriptor: String,
    constructors: Collection<Method>,
): List<XdsDarkConstruction> {
    val instructions = implementation?.instructions?.toList() ?: return emptyList()

    return instructions.withIndex().mapNotNull { indexed ->
        val instruction = indexed.value
        val reference = instruction.getReference<MethodReference>() ?: return@mapNotNull null
        val constructor =
            requireAtMostOne(
                "NewX XDS dark scheme constructor target",
                constructors.filter { candidate -> reference.isSameConstructorAs(candidate) },
            ) ?: return@mapNotNull null
        val constructorParameters = constructor.parameterTypes.map(CharSequence::toString)
        val firstMaskIndex = constructorParameters.indexOfFirst { parameter -> parameter == "I" }
        if (firstMaskIndex < 0 || !constructor.hasFirstColorDefaultMaskBit()) return@mapNotNull null
        if (reference.definingClass != schemeDescriptor ||
            reference.returnType != "V" ||
            constructorParameters.firstOrNull() != "J"
        ) {
            return@mapNotNull null
        }

        val registers = instruction as? RegisterRangeInstruction ?: return@mapNotNull null
        val expectedRegisterCount = 1 + constructorParameters.sumOf(String::registerWidth)
        if (registers.registerCount != expectedRegisterCount) return@mapNotNull null

        val maskRegister = registers.startRegister + 1 +
            constructorParameters.take(firstMaskIndex).sumOf(String::registerWidth)
        val maskValue = instructions.resolveIntegerLiteralOnCurrentPath(indexed.index, maskRegister)
            ?: return@mapNotNull null
        if ((maskValue and 1) != 0) return@mapNotNull null

        val nextInstruction = instructions.getOrNull(indexed.index + 1) ?: return@mapNotNull null
        val singletonField = nextInstruction.getReference<FieldReference>() ?: return@mapNotNull null
        if (nextInstruction.opcode != Opcode.SPUT_OBJECT ||
            singletonField.type != schemeDescriptor ||
            (nextInstruction as? OneRegisterInstruction)?.registerA != registers.startRegister
        ) {
            return@mapNotNull null
        }

        val colorRegister = registers.startRegister + 1
        val latestColorWrite = instructions.withIndex()
            .take(indexed.index)
            .lastOrNull { (_, prior) -> prior.writesWideRegisterPair(colorRegister) }
            ?.value
        if (latestColorWrite?.opcode != Opcode.SGET_WIDE ||
            (latestColorWrite as? OneRegisterInstruction)?.registerA != colorRegister
        ) {
            return@mapNotNull null
        }
        XdsDarkConstruction(indexed.index, colorRegister)
    }
}

/**
 * The static initializer does not always call the constructor that stores the first color. 12.34
 * adds a default-mask overload that forwards into the storing constructor, and the dark scheme
 * construction calls the overload. Both count, because the overload is the one that carries the
 * default-mask bit the dark construction is recognized by.
 */
private fun darkSchemeEntryConstructors(
    methods: Iterable<Method>,
    storingConstructor: Method,
): List<Method> = buildList {
    add(storingConstructor)
    methods.filterTo(this) { method ->
        method !== storingConstructor &&
            method.name == "<init>" &&
            method.returnType == "V" &&
            method.parameterTypes.firstOrNull()?.toString() == "J" &&
            method.delegatesToConstructor(storingConstructor)
    }
}

private fun Method.delegatesToConstructor(target: Method): Boolean {
    val instructions = implementation?.instructions?.toList() ?: return false
    return instructions.any { instruction ->
        instruction.opcode in DIRECT_INVOKE_OPCODES &&
            instruction.getReference<MethodReference>()?.isSameConstructorAs(target) == true
    }
}

private fun MethodReference.isSameConstructorAs(method: Method): Boolean =
    definingClass == method.definingClass &&
        name == "<init>" &&
        parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)

private val DIRECT_INVOKE_OPCODES = setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE)

private fun Method.hasFirstColorDefaultMaskBit(): Boolean {
    val implementation = implementation ?: return false
    val instructions = implementation.instructions.toList()
    val parameters = parameterTypes.map(CharSequence::toString)
    val firstMaskIndex = parameters.indexOfFirst { parameter -> parameter == "I" }
    if (firstMaskIndex < 0) return false
    val parameterStart = implementation.registerCount - parameters.sumOf(String::registerWidth)
    val firstMaskRegister = parameterStart +
        parameters.take(firstMaskIndex).sumOf(String::registerWidth)

    return instructions.withIndex().any { (index, instruction) ->
        if (instruction.opcode != Opcode.AND_INT_LIT8 &&
            instruction.opcode != Opcode.AND_INT_LIT16
        ) {
            return@any false
        }
        val and = instruction as? TwoRegisterInstruction ?: return@any false
        val literal = instruction as? NarrowLiteralInstruction ?: return@any false
        if (literal.narrowLiteral != 1) return@any false
        val branch = instructions.getOrNull(index + 1) ?: return@any false
        if (branch.opcode != Opcode.IF_EQZ ||
            (branch as? OneRegisterInstruction)?.registerA != and.registerA
        ) {
            return@any false
        }
        instructions.integerRegisterResolvesToParameter(index, and.registerB, firstMaskRegister)
    }
}

private fun List<Instruction>.integerRegisterResolvesToParameter(
    instructionIndex: Int,
    register: Int,
    parameterRegister: Int,
): Boolean {
    var sourceRegister = register
    for (index in instructionIndex - 1 downTo 0) {
        val instruction = this[index]
        if (instruction.opcode in INTEGER_MOVE_OPCODES) {
            val move = instruction as? TwoRegisterInstruction ?: return false
            if (move.registerA != sourceRegister) continue
            sourceRegister = move.registerB
            if (sourceRegister == parameterRegister) return true
            continue
        }
        if (instruction.destinationRegisterOrNull() == sourceRegister) return false
    }
    return sourceRegister == parameterRegister
}

private fun Method.isComposeModifierBackground(): Boolean {
    if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != COMPOSE_MODIFIER_DESCRIPTOR) return false
    val parameters = parameterTypes.map(CharSequence::toString)
    return COMPOSE_MODIFIER_DESCRIPTOR in parameters && COMPOSE_RUNTIME_COMPOSER_DESCRIPTOR in parameters
}

private fun List<Instruction>.hasComposeBackgroundUse(
    fieldReadIndex: Int,
    colorRegister: Int,
): Boolean = withIndex().any { (index, instruction) ->
    index > fieldReadIndex && instruction.isComposeBackgroundInvoke(colorRegister)
}

private fun Instruction.isComposeBackgroundInvoke(colorRegister: Int): Boolean {
    val reference = getReference<MethodReference>() ?: return false
    val parameters = reference.parameterTypes.map(CharSequence::toString)
    if (reference.returnType != COMPOSE_MODIFIER_DESCRIPTOR || COMPOSE_MODIFIER_DESCRIPTOR !in parameters) {
        return false
    }
    val registers = registersUsed
    var registerIndex = if (opcode == Opcode.INVOKE_STATIC || opcode == Opcode.INVOKE_STATIC_RANGE) 0 else 1
    for (parameter in parameters) {
        if (parameter == "J" && registers.getOrNull(registerIndex) == colorRegister) return true
        registerIndex += parameter.registerWidth()
    }
    return false
}

/**
 * Index of the scheme's first color parameter: the first parameter, or the second one when 12.52+
 * declares `isLight` ahead of the colors.
 */
private fun Method.firstColorParameterIndex(): Int? {
    val parameters = parameterTypes.map(CharSequence::toString)
    return when {
        parameters.firstOrNull() == "J" -> 0
        parameters.getOrNull(0) == "Z" && parameters.getOrNull(1) == "J" -> 1
        else -> null
    }
}

private class XdsFoldedDarkBackground(
    val overload: MutableMethod,
    val literalIndex: Int,
    val colorRegister: Int,
)

/**
 * 12.52+ R8 folds the dark scheme's class-init arguments into the default-mask overload: the
 * static initializer passes only masks, and the branch taken when the first-color mask bit is
 * clear loads the dark background as a literal. That literal is the dark chrome background, as
 * long as the static initializer is the only caller of the overload and exactly one of its
 * constructions clears the bit (together with the `isLight` bit, so it is the dark scheme).
 */
private fun resolveFoldedDarkBackground(
    schemeDescriptor: String,
    backgroundField: FieldReference,
    verifySoleCaller: Boolean,
): XdsFoldedDarkBackground? {
    // Branch targets are only resolvable on the mutable copy of the scheme class.
    val methods = mutableClassDefBy(schemeDescriptor).methods
    val storingConstructor =
        requireAtMostOne(
            "NewX XDS folded-dark storing constructor in $schemeDescriptor",
            methods.filter { method ->
                method.name == "<init>" &&
                    method.returnType == "V" &&
                    method.firstColorParameterIndex() != null &&
                    method.assignsFirstColorParameter(backgroundField)
            },
        ) ?: return null
    val classInitializer =
        requireAtMostOne(
            "NewX XDS folded-dark class initializer in $schemeDescriptor",
            methods.filter { method ->
                method.name == "<clinit>" && method.parameterTypes.isEmpty() && method.returnType == "V"
            },
        ) ?: return null
    val colorIndex = storingConstructor.firstColorParameterIndex() ?: return null
    if (colorIndex != 1) return null
    val colorBit = 1 shl colorIndex
    val overload =
        requireAtMostOne(
            "NewX XDS folded-dark default-mask overload in $schemeDescriptor",
            methods.filter { method ->
                method !== storingConstructor &&
                    method.name == "<init>" &&
                    method.returnType == "V" &&
                    method.parameterTypes.firstOrNull()?.toString() == "I" &&
                    method.delegatesToConstructor(storingConstructor)
            },
        ) ?: return null
    val overloadParameters = overload.parameterTypes.map(CharSequence::toString)

    val initializerInstructions = classInitializer.implementation?.instructions?.toList() ?: return null
    val masks = buildList {
        for ((index, instruction) in initializerInstructions.withIndex()) {
            val reference = instruction.getReference<MethodReference>() ?: continue
            if (instruction.opcode !in DIRECT_INVOKE_OPCODES || !reference.isSameConstructorAs(overload)) {
                continue
            }
            val registers = instruction as? RegisterRangeInstruction ?: return null
            if (registers.registerCount != 1 + overloadParameters.sumOf(String::registerWidth)) return null
            val mask = initializerInstructions.resolveIntegerLiteralOnCurrentPath(index, registers.startRegister + 1)
                ?: return null
            add(mask)
        }
    }
    val explicitColorMasks = masks.filter { mask -> mask and colorBit == 0 }
    if (masks.size != 2 || explicitColorMasks.size != 1 || explicitColorMasks.single() and 1 != 0) {
        return null
    }
    if (verifySoleCaller && !overload.isOnlyCalledFrom(classInitializer)) return null

    return overload.resolveFoldedDarkBackgroundSite(storingConstructor, colorIndex)
}

private fun MutableMethod.resolveFoldedDarkBackgroundSite(
    storingConstructor: Method,
    colorIndex: Int,
): XdsFoldedDarkBackground? {
    val colorBit = 1 shl colorIndex
    val implementation = implementation ?: return null
    val instructions = implementation.instructions.toList()
    val overloadParameters = parameterTypes.map(CharSequence::toString)
    val maskRegister =
        implementation.registerCount - overloadParameters.sumOf(String::registerWidth)
    val branchCandidates = buildList {
        for ((index, instruction) in instructions.withIndex()) {
            if (instruction.opcode != Opcode.AND_INT_LIT8 && instruction.opcode != Opcode.AND_INT_LIT16) {
                continue
            }
            val and = instruction as? TwoRegisterInstruction ?: continue
            if ((instruction as? NarrowLiteralInstruction)?.narrowLiteral != colorBit) continue
            if (!instructions.integerRegisterResolvesToParameter(index, and.registerB, maskRegister)) {
                continue
            }
            val branch = instructions.getOrNull(index + 1) as? BuilderOffsetInstruction ?: continue
            if (branch.opcode != Opcode.IF_EQZ || (branch as OneRegisterInstruction).registerA != and.registerA) {
                continue
            }
            add((index + 1) to branch.target.location.index)
        }
    }
    val (branchIndex, literalIndex) =
        requireAtMostOne(
            "NewX XDS folded dark background mask branch in $this",
            branchCandidates,
        ) ?: return null
    val literal = instructions.getOrNull(literalIndex)
    if (literal?.wideColorLiteralOrNull() == null) return null
    val colorRegister = (literal as OneRegisterInstruction).registerA
    if (colorRegister !in 0..14) return null

    // The default branch (between branchIndex and literalIndex) must end with a goto past the
    // explicit literal, contain no other control transfers, and load a wide literal into the same
    // register pair without overwriting it afterward.
    val defaultGotoIndex = literalIndex - 1
    if (defaultGotoIndex <= branchIndex + 1) return null
    val defaultGoto = instructions[defaultGotoIndex] as? BuilderOffsetInstruction ?: return null
    if (defaultGoto.opcode !in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32) ||
        defaultGoto.target.location.index != literalIndex + 1
    ) {
        return null
    }
    if ((branchIndex + 1 until defaultGotoIndex).any { idx ->
            val insn = instructions[idx]
            insn is BuilderOffsetInstruction ||
                insn.opcode in setOf(Opcode.RETURN_VOID, Opcode.RETURN_OBJECT, Opcode.RETURN, Opcode.RETURN_WIDE, Opcode.THROW)
        }
    ) {
        return null
    }
    val defaultLoadIndex =
        requireAtMostOne(
            "NewX XDS default background literal in $this",
            (branchIndex + 1 until defaultGotoIndex).filter { idx ->
                val insn = instructions[idx]
                insn.wideColorLiteralOrNull() != null &&
                    (insn as OneRegisterInstruction).registerA == colorRegister
            },
        ) ?: return null
    if ((defaultLoadIndex + 1 until defaultGotoIndex).any { idx ->
            instructions[idx].writesRegister(colorRegister) ||
                instructions[idx].writesRegister(colorRegister + 1)
        }
    ) {
        return null
    }

    // The explicit literal must be what the overload forwards as the storing constructor's first
    // color, after the receiver and the leading isLight flag.
    val delegation =
        requireAtMostOne(
            "NewX XDS folded dark background delegation in $this",
            instructions.withIndex().filter { (_, instruction) ->
                instruction.opcode in DIRECT_INVOKE_OPCODES &&
                    instruction.getReference<MethodReference>()?.isSameConstructorAs(storingConstructor) == true
            },
        ) ?: return null
    val delegationRegisters = delegation.value as? RegisterRangeInstruction ?: return null
    val storingParameters = storingConstructor.parameterTypes.map(CharSequence::toString)
    if (delegationRegisters.registerCount != 1 + storingParameters.sumOf(String::registerWidth)) return null
    val colorArgumentRegister = delegationRegisters.startRegister + 1 +
        storingParameters.take(colorIndex).sumOf(String::registerWidth)
    if (!provesValueFromInstructionOnSourcePaths(
            literalIndex,
            colorRegister,
            delegation.index,
            colorArgumentRegister,
        )
    ) {
        return null
    }
    return XdsFoldedDarkBackground(this, literalIndex, colorRegister)
}

private fun Method.isOnlyCalledFrom(caller: Method): Boolean {
    val callers = Fingerprint(
        filters = listOf(
            methodCall(
                definingClass = definingClass,
                name = "<init>",
                parameters = parameterTypes.map(CharSequence::toString),
                opcodes = DIRECT_INVOKE_OPCODES.toList(),
            ),
        ),
    ).matchAllOrNull() ?: return false
    return callers.all { match ->
        val method = match.originalMethod
        method.definingClass == caller.definingClass && method.name == caller.name
    }
}

private fun Method.assignsFirstColorParameter(field: FieldReference): Boolean {
    if (AccessFlags.STATIC.isSet(accessFlags)) return false
    val implementation = implementation ?: return false
    val instructions = implementation.instructions.toList()
    val fieldWrites = instructions.withIndex().filter { (_, instruction) ->
        instruction.opcode == Opcode.IPUT_WIDE &&
            instruction.getReference<FieldReference>()?.toString() == field.toString()
    }
    if (fieldWrites.size != 1) return false

    val (index, instruction) = fieldWrites.single()
    val storedColorRegister = (instruction as? TwoRegisterInstruction)?.registerA ?: return false
    val colorParameterIndex = firstColorParameterIndex() ?: return false
    val parameters = parameterTypes.map(CharSequence::toString)
    val firstParameterRegister =
        implementation.registerCount - parameters.sumOf(String::registerWidth) +
            parameters.take(colorParameterIndex).sumOf(String::registerWidth)
    if (storedColorRegister == firstParameterRegister) return true

    val latestStoredColorWrite = instructions.take(index)
        .lastOrNull { previous -> previous.writesWideRegisterPair(storedColorRegister) }
        ?: return false
    val move = latestStoredColorWrite as? TwoRegisterInstruction ?: return false
    return latestStoredColorWrite.opcode.setsWideRegister() &&
        move.registerA == storedColorRegister &&
        move.registerB == firstParameterRegister
}

private fun Instruction.writesRegister(register: Int): Boolean {
    val destination = destinationRegisterOrNull() ?: return false
    return destination == register || (opcode.setsWideRegister() && destination + 1 == register)
}

private fun Instruction.writesWideRegisterPair(register: Int): Boolean {
    val destination = destinationRegisterOrNull() ?: return false
    val destinationRegisters =
        if (opcode.setsWideRegister()) listOf(destination, destination + 1) else listOf(destination)
    return destinationRegisters.any { writtenRegister -> writtenRegister in register..register + 1 }
}

private fun String.registerWidth(): Int = if (this == "J" || this == "D") 2 else 1

private fun MutableMethod.injectTabSlotTints(horizon: String) {
    val reads =
        requireExactlyOne(
            "NewX tab slot color owner",
            wideReadsByOwner(this, horizon).values,
        )
    if (reads.size != 2) {
        throw PatchException("NewX tab slot colors have an unexpected shape: $this")
    }
    // Source order is primary-then-secondary in every observed target; the tint methods keep
    // incoming alpha, so the slot's selection emphasis survives regardless.
    val ordered = reads.sortedBy { (index, _) -> index }
    val methods = listOf(TAB_TINT_METHOD, TAB_SECONDARY_TINT_METHOD)
    ordered.zip(methods).sortedByDescending { (read, _) -> read.index }.forEach { (read, tintMethod) ->
        val colorRegister =
            (read.value as? OneRegisterInstruction)?.registerA
                ?: throw PatchException("NewX tab slot color has no register: $this")
        hookWideColorAt(read.index + 1, tintMethod, colorRegister, relocateBranchTargets = false)
    }
}

private fun MutableMethod.injectTabIndicatorTint() {
    if (parameterTypes.count { it == "J" } != 1) {
        throw PatchException("NewX tab indicator color parameter is ambiguous: $this")
    }
    val colorParam = parameterTypes.indexOf("J")
    var colorRegister = 0
    parameterTypes.take(colorParam).forEach { parameter ->
        colorRegister += if (parameter == "J" || parameter == "D") 2 else 1
    }
    val tintRegister = p0Register + colorRegister
    hookWideColorAt(0, TAB_TINT_METHOD, tintRegister, relocateBranchTargets = true)
}

private fun MutableMethod.injectTabIndicatorCallbackTint(site: TabIndicatorTintSite) {
    hookWideColorAt(site.loadIndex + 1, TAB_TINT_METHOD, site.colorRegister, relocateBranchTargets = false)
}

private fun String.resolveComposableLambdaInvoke(): MutableMethod? =
    requireAtMostOne(
        "NewX like content invoke in $this",
        mutableClassDefBy(this).methods.filter { method ->
            method.name == "invoke" &&
                method.parameterTypes == listOf("Ljava/lang/Object;", "Ljava/lang/Object;") &&
                method.returnType == "Ljava/lang/Object;"
        },
    )

private fun Instruction.likeIconCaptureConstructor(): MethodReference? {
    if (opcode !in DIRECT_INVOKE_OPCODES) return null
    val constructor = getReference<MethodReference>() ?: return null
    val parameters = constructor.parameterTypes.map(CharSequence::toString)
    return constructor.takeIf {
        constructor.name == "<init>" &&
            parameters.containsAll(listOf("Ljava/lang/String;", "Z", "Ljava/lang/Long;", "F")) &&
            parameters.any { it.startsWith("Landroidx/compose/runtime/") }
    }
}

private fun MutableMethod.resolveLikeIconComposable(unfavoriteIndex: Int): MutableMethod? {
    val candidates = instructions.drop(unfavoriteIndex + 1)
        .mapNotNull { it.likeIconCaptureConstructor() }
        .distinctBy { it.definingClass }
        .mapNotNull { it.definingClass.resolveComposableLambdaInvoke() }
        .flatMap { outer ->
            if (outer.lottieRendererCalls().isNotEmpty()) return@flatMap listOf(outer)
            val code = outer.instructions.toList()
            // A content wrapper can allocate a second lambda and pass it to the Compose factory.
            code.withIndex().mapNotNull { (index, instruction) ->
                val constructor = instruction.likeIconCaptureConstructor() ?: return@mapNotNull null
                val receiver = instruction.registersUsed.firstOrNull() ?: return@mapNotNull null
                val allocation = code.take(index).withIndex().singleOrNull { (sourceIndex, source) ->
                    source.opcode == Opcode.NEW_INSTANCE &&
                        source.getReference<TypeReference>()?.type == constructor.definingClass &&
                        outer.provesValueFromInstruction(
                            sourceIndex, (source as OneRegisterInstruction).registerA, index, receiver,
                        )
                } ?: return@mapNotNull null
                val allocatedRegister = (allocation.value as OneRegisterInstruction).registerA
                val wrapped = code.withIndex().drop(index + 1).any { (callIndex, call) ->
                    val factory = call.getReference<MethodReference>() ?: return@any false
                    val parameters = factory.parameterTypes.map(CharSequence::toString)
                    val arguments = call.registersUsed
                    // One register per parameter; a wide parameter would shift the mapping, so none is allowed.
                    if (call.opcode != Opcode.INVOKE_STATIC || arguments.size != parameters.size ||
                        parameters.any { it == "J" || it == "D" }
                    ) return@any false
                    factory.definingClass.startsWith("Landroidx/compose/runtime/internal/") &&
                        parameters.indices.any { slot ->
                            parameters[slot] in COMPOSE_CALLBACK_PARAMETER_TYPES &&
                                outer.provesValueFromInstruction(
                                    allocation.index, allocatedRegister, callIndex, arguments[slot],
                                )
                        }
                }
                if (!wrapped) return@mapNotNull null
                constructor.definingClass.resolveComposableLambdaInvoke()?.takeIf {
                    it.lottieRendererCalls().isNotEmpty()
                }
            }
        }.distinct()
    return requireAtMostOne("NewX like animation composable", candidates)
}

private data class ResolvedActivatedLikeTint(
    /** Static color field of the active tint, or null when 12.52+ R8 folded it into [literal]. */
    val field: FieldReference?,
    val literal: Long?,
    val rendererCallIndex: Int,
)

private fun Instruction.isActiveLikeColorLoad(): Boolean =
    (opcode == Opcode.SGET_WIDE && getReference<FieldReference>()?.type == "J") ||
        wideColorLiteralOrNull() != null

private fun Instruction.loadsSameActiveLikeColor(tint: ResolvedActivatedLikeTint): Boolean =
    if (tint.field != null) {
        opcode == Opcode.SGET_WIDE && getReference<FieldReference>()?.toString() == tint.field.toString()
    } else {
        tint.literal != null && wideColorLiteralOrNull() == tint.literal
    }

private fun MutableMethod.composeRendererCallsForWideValue(
    loadIndex: Int,
    loadRegister: Int,
): List<IndexedValue<Instruction>> {
    val methodInstructions = instructions.toList()
    return methodInstructions.withIndex().filter { indexed ->
        if (indexed.index <= loadIndex || !indexed.value.isComposeRendererCall()) return@filter false
        val reference = indexed.value.getReference<MethodReference>() ?: return@filter false
        indexed.value.wideArgumentStarts(reference).any { targetRegister ->
            provesValueFromInstructionOnSourcePaths(loadIndex, loadRegister, indexed.index, targetRegister)
        }
    }
}

private val WIDE_MOVE_OPCODES =
    setOf(Opcode.MOVE_WIDE, Opcode.MOVE_WIDE_FROM16, Opcode.MOVE_WIDE_16)

private val COMPOSE_CALLBACK_PARAMETER_TYPES = setOf("Lkotlin/Function;", "Ljava/lang/Object;")

private val BOOLEAN_NORMALIZATION_OPCODES =
    setOf(
        Opcode.MOVE,
        Opcode.MOVE_FROM16,
        Opcode.MOVE_16,
        Opcode.CONST_4,
        Opcode.CONST_16,
        Opcode.CONST,
    )

private fun Instruction.wideArgumentStarts(reference: MethodReference): List<Int> {
    val registers = registersUsed
    var registerIndex =
        if (opcode == Opcode.INVOKE_STATIC || opcode == Opcode.INVOKE_STATIC_RANGE) 0 else 1
    return reference.parameterTypes.mapNotNull { parameter ->
        val startRegister = registers.getOrNull(registerIndex)
        val type = parameter.toString()
        registerIndex += if (type == "J" || type == "D") 2 else 1
        startRegister.takeIf { type == "J" }
    }
}

private fun Instruction.isComposeRendererCall(): Boolean {
    val reference = getReference<MethodReference>() ?: return false
    val parameters = reference.parameterTypes.map(CharSequence::toString)
    return reference.returnType == "V" &&
        !reference.definingClass.startsWith(ANDROIDX_CLASS_PREFIX) &&
        "Ljava/lang/String;" in parameters &&
        COMPOSE_MODIFIER_DESCRIPTOR in parameters &&
        "J" in parameters
}

private fun MutableMethod.injectActivatedLikeTint(unfavoriteIndex: Int): ResolvedActivatedLikeTint {
    val methodInstructions = instructions.toList()
    val unfavoriteRead = methodInstructions.getOrNull(unfavoriteIndex)
        ?: throw PatchException("NewX Unfavorite enum read is out of bounds: $this")
    val unfavoriteRegister = (unfavoriteRead as? OneRegisterInstruction)?.registerA
        ?: throw PatchException("NewX Unfavorite enum read has no destination register: $this")

    val comparisons = methodInstructions.withIndex().mapNotNull { indexed ->
        if (indexed.value.opcode != Opcode.IF_EQ && indexed.value.opcode != Opcode.IF_NE) {
            return@mapNotNull null
        }
        if (unfavoriteRegister !in indexed.value.registersUsed) return@mapNotNull null
        val branch = indexed.value as? BuilderOffsetInstruction
            ?: throw PatchException("NewX Unfavorite comparison is not mutable: ${indexed.value}")
        val targetIndex = branch.target.location.index
        if (targetIndex <= indexed.index) return@mapNotNull null
        indexed.index to targetIndex
    }

    val colorCandidates = comparisons.flatMap { (comparisonIndex, comparisonTarget) ->
        methodInstructions.withIndex().flatMap { unary ->
            if (unary.index <= comparisonTarget || unary.value.opcode != Opcode.IF_EQZ) {
                return@flatMap emptyList()
            }
            val unaryBranch = unary.value as? BuilderOffsetInstruction
                ?: throw PatchException("NewX activated-like unary branch is not mutable: ${unary.value}")
            val activeEnd = unaryBranch.target.location.index
            if (activeEnd <= unary.index) return@flatMap emptyList()
            val booleanRegister = unary.value.registersUsed.singleOrNull()
                ?: return@flatMap emptyList()

            val mergeGotos = methodInstructions.withIndex().filter { indexed ->
                if (indexed.index !in (comparisonIndex + 1) until unary.index ||
                    indexed.value.opcode !in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)
                ) return@filter false
                val join = (indexed.value as? BuilderOffsetInstruction)?.target?.location?.index
                    ?: return@filter false
                join in (comparisonTarget + 1)..unary.index &&
                    methodInstructions.subList(join, unary.index).none {
                        it is OffsetInstruction || !it.opcode.canContinue() || it.writesRegister(booleanRegister)
                    }
            }
            if (mergeGotos.size != 1) return@flatMap emptyList()
            val mergeGotoIndex = mergeGotos.single().index
            val fallthroughEnd = minOf(comparisonTarget, mergeGotoIndex)
            val targetEnd =
                if (comparisonTarget < mergeGotoIndex) mergeGotoIndex else unary.index
            if (fallthroughEnd <= comparisonIndex + 1 || targetEnd <= comparisonTarget) {
                return@flatMap emptyList()
            }

            val fallthroughWrites = methodInstructions.withIndex()
                .filter { indexed ->
                    indexed.index in (comparisonIndex + 1) until fallthroughEnd &&
                        indexed.value.opcode in BOOLEAN_NORMALIZATION_OPCODES &&
                        (indexed.value as? OneRegisterInstruction)?.registerA == booleanRegister
                }
            val targetWrites = methodInstructions.withIndex()
                .filter { indexed ->
                    indexed.index in comparisonTarget until targetEnd &&
                        indexed.value.opcode in BOOLEAN_NORMALIZATION_OPCODES &&
                        (indexed.value as? OneRegisterInstruction)?.registerA == booleanRegister
                }
            if (fallthroughWrites.size != 1 || targetWrites.size != 1) return@flatMap emptyList()

            val comparison = methodInstructions[comparisonIndex]
            val equalWrites =
                if (comparison.opcode == Opcode.IF_NE) fallthroughWrites else targetWrites
            val nonEqualWrites =
                if (comparison.opcode == Opcode.IF_NE) targetWrites else fallthroughWrites
            val equalValue = methodInstructions.resolveBooleanNormalizationValue(equalWrites[0])
            val nonEqualValue = methodInstructions.resolveBooleanNormalizationValue(nonEqualWrites[0])
            if (equalValue != 1 || nonEqualValue != 0) return@flatMap emptyList()

            methodInstructions.withIndex().filter { indexed ->
                indexed.index in (unary.index + 1) until activeEnd &&
                    indexed.value.isActiveLikeColorLoad()
            }.filter { indexed ->
                val colorRegister = (indexed.value as? OneRegisterInstruction)?.registerA
                    ?: return@filter false
                composeRendererCallsForWideValue(indexed.index, colorRegister).isNotEmpty()
            }
        }
    }
    val colorLoad =
        if (colorCandidates.isNotEmpty()) {
            requireExactlyOne("NewX activated-like tint load in the active branch of $this", colorCandidates)
        } else {
            // 12.57+ inserts an override check (e.g. state.isForcedActive) between the Unfavorite
            // boolean and IF_EQZ, and splits the active branch between theme color (IGET_WIDE)
            // and the hardcoded pink literal (CONST_WIDE).
            val fallbackLoads =
                resolveSplitActivatedLikeTints(methodInstructions, comparisons).ifEmpty {
                    requireExactlyOne("NewX activated-like tint load in the active branch of $this", colorCandidates)
                    emptyList()
                }
            val literalLoad =
                requireExactlyOne(
                    "NewX activated-like literal tint in $this",
                    fallbackLoads.filter { it.value.wideColorLiteralOrNull() != null },
                )
            val literalReg = (literalLoad.value as? OneRegisterInstruction)?.registerA
                ?: throw PatchException("NewX activated-like tint is not a one-register wide load: $this")
            val rendererCallIndex = requireExactlyOne(
                "NewX activated-like tint Compose renderer call",
                composeRendererCallsForWideValue(literalLoad.index, literalReg),
            ).index
            fallbackLoads
                .sortedByDescending { it.index }
                .forEach { load ->
                    val reg = (load.value as? OneRegisterInstruction)?.registerA
                        ?: throw PatchException("NewX activated-like tint is not a one-register wide load: $this")
                    hookWideColorAt(
                        index = load.index + 1,
                        methodDescriptor = INLINE_ACTION_ACTIVE_TINT_METHOD,
                        colorRegister = reg,
                        relocateBranchTargets = false,
                    )
                }
            return ResolvedActivatedLikeTint(null, literalLoad.value.wideColorLiteralOrNull(), rendererCallIndex)
        }
    val activeLikeField = colorLoad.value.takeIf { it.opcode == Opcode.SGET_WIDE }
        ?.getReference<FieldReference>()
    val activeLikeLiteral = colorLoad.value.wideColorLiteralOrNull()
    val colorRegister = (colorLoad.value as? OneRegisterInstruction)?.registerA
        ?: throw PatchException("NewX activated-like tint is not a one-register wide load: $this")
    val rendererCallIndex = requireExactlyOne(
        "NewX activated-like tint Compose renderer call",
        composeRendererCallsForWideValue(colorLoad.index, colorRegister),
    ).index
    hookWideColorAt(
        index = colorLoad.index + 1,
        methodDescriptor = INLINE_ACTION_ACTIVE_TINT_METHOD,
        colorRegister = colorRegister,
        relocateBranchTargets = false,
    )
    return ResolvedActivatedLikeTint(activeLikeField, activeLikeLiteral, rendererCallIndex)
}

private fun MutableMethod.resolveSplitActivatedLikeTints(
    methodInstructions: List<Instruction>,
    comparisons: List<Pair<Int, Int>>,
): List<IndexedValue<Instruction>> {
    val candidates = comparisons.flatMap { (comparisonIndex, comparisonTarget) ->
        methodInstructions.withIndex().mapNotNull { unary ->
            if (unary.index <= comparisonTarget || unary.value.opcode != Opcode.IF_EQZ) {
                return@mapNotNull null
            }
            val unaryBranch = unary.value as? BuilderOffsetInstruction ?: return@mapNotNull null
            val activeEnd = unaryBranch.target.location.index
            if (activeEnd <= unary.index) return@mapNotNull null
            val booleanRegister = unary.value.registersUsed.singleOrNull() ?: return@mapNotNull null

            val mergeGotos = methodInstructions.withIndex().filter { indexed ->
                if (indexed.index !in (comparisonIndex + 1) until unary.index ||
                    indexed.value.opcode !in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)
                ) return@filter false
                val join = (indexed.value as? BuilderOffsetInstruction)?.target?.location?.index
                    ?: return@filter false
                join in (comparisonTarget + 1)..unary.index &&
                    (unary.index - join) in 1..12 &&
                    methodInstructions.subList(join, unary.index).none {
                        !it.opcode.canContinue() && it.opcode !in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32) ||
                            it.writesRegister(booleanRegister)
                    }
            }
            if (mergeGotos.size != 1) return@mapNotNull null
            val mergeGotoIndex = mergeGotos.single().index
            val fallthroughEnd = minOf(comparisonTarget, mergeGotoIndex)
            val targetEnd = if (comparisonTarget < mergeGotoIndex) mergeGotoIndex else unary.index
            if (fallthroughEnd <= comparisonIndex + 1 || targetEnd <= comparisonTarget) {
                return@mapNotNull null
            }
            val fallthroughWrites = methodInstructions.withIndex().filter { indexed ->
                indexed.index in (comparisonIndex + 1) until fallthroughEnd &&
                    indexed.value.opcode in BOOLEAN_NORMALIZATION_OPCODES &&
                    (indexed.value as? OneRegisterInstruction)?.registerA == booleanRegister
            }
            val targetWrites = methodInstructions.withIndex().filter { indexed ->
                indexed.index in comparisonTarget until targetEnd &&
                    indexed.value.opcode in BOOLEAN_NORMALIZATION_OPCODES &&
                    (indexed.value as? OneRegisterInstruction)?.registerA == booleanRegister
            }
            if (fallthroughWrites.size != 1 || targetWrites.size != 1) return@mapNotNull null
            val comparison = methodInstructions[comparisonIndex]
            val equalWrites = if (comparison.opcode == Opcode.IF_NE) fallthroughWrites else targetWrites
            val nonEqualWrites = if (comparison.opcode == Opcode.IF_NE) targetWrites else fallthroughWrites
            if (methodInstructions.resolveBooleanNormalizationValue(equalWrites[0]) != 1 ||
                methodInstructions.resolveBooleanNormalizationValue(nonEqualWrites[0]) != 0
            ) {
                return@mapNotNull null
            }

            val loads = methodInstructions.withIndex().filter { indexed ->
                indexed.index in (unary.index + 1) until activeEnd &&
                    (indexed.value.isActiveLikeColorLoad() ||
                        (indexed.value.opcode == Opcode.IGET_WIDE &&
                            indexed.value.getReference<FieldReference>()?.type == "J"))
            }.filter { indexed ->
                val colorRegister = (indexed.value as? OneRegisterInstruction)?.registerA ?: return@filter false
                composeRendererCallsForWideValue(indexed.index, colorRegister).isNotEmpty()
            }
            loads.takeIf { it.isNotEmpty() && it.any { l -> l.value.wideColorLiteralOrNull() != null } }
        }
    }
    return if (candidates.size == 1) candidates.single() else emptyList()
}

private fun List<Instruction>.resolveBooleanNormalizationValue(
    write: IndexedValue<Instruction>,
): Int? {
    val instruction = write.value
    val literal = instruction as? NarrowLiteralInstruction
    if (literal != null && instruction is OneRegisterInstruction) {
        return literal.narrowLiteral
    }
    val move = instruction as? TwoRegisterInstruction ?: return null
    if (instruction.opcode !in setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16)) {
        return null
    }
    return resolveLatestLiteral(write.index, move.registerB)
}

/**
 * Compose lottie renderer by shape, not by slot: one Lottie animation, one Function0, one Modifier,
 * one String, one Composer, exactly two Boolean flags, and trailing Int defaults. Slot order and the
 * optional trailing Int count are not part of the contract.
 */
private fun MutableMethod.lottieRendererCalls(): List<IndexedValue<Instruction>> =
    instructions.withIndex().filter { indexed ->
        val reference = indexed.value.getReference<MethodReference>() ?: return@filter false
        if (reference.parameterTypes.size !in 8..10 || reference.returnType != "V") return@filter false
        val parameters = reference.parameterTypes.map(CharSequence::toString)
        val allowed = parameters.all { type ->
            type == "Z" || type == "I" || type.startsWith("Lcom/x/lottie/") ||
                type == FUNCTION0_DESCRIPTOR || type == COMPOSE_MODIFIER_DESCRIPTOR ||
                type == "Ljava/lang/String;" || type == COMPOSE_RUNTIME_COMPOSER_DESCRIPTOR
        }
        allowed &&
            parameters.count { it.startsWith("Lcom/x/lottie/") } == 1 &&
            parameters.count { it == FUNCTION0_DESCRIPTOR } == 1 &&
            parameters.count { it == COMPOSE_MODIFIER_DESCRIPTOR } == 1 &&
            parameters.count { it == "Ljava/lang/String;" } == 1 &&
            parameters.count { it == COMPOSE_RUNTIME_COMPOSER_DESCRIPTOR } == 1 &&
            parameters.count { it == "Z" } == 2 &&
            parameters.count { it == "I" } >= 1
    }

/** Register slot of the animation flag: the second Boolean, which the inline hook overwrites. */
private fun MethodReference.lottieAnimationFlagSlot(): Int {
    val parameters = parameterTypes.map(CharSequence::toString)
    val flags = parameters.indices.filter { parameters[it] == "Z" }
    if (flags.size != 2) throw PatchException("NewX Lottie renderer must take exactly two Boolean flags: $this")
    return flags[1]
}

private fun MutableMethod.resolveLottieRenderer(): ResolvedLottieRenderer {
    val candidate = requireExactlyOne("NewX like Lottie renderer call", lottieRendererCalls())
    val reference = candidate.value.getReference<MethodReference>()
        ?: throw PatchException("NewX like Lottie renderer reference is missing: $this")
    val (_, method) = reference.resolveMutableMethodOwner("NewX Lottie renderer")
    return ResolvedLottieRenderer(
        index = candidate.index,
        instruction = candidate.value,
        method = method,
    )
}

private fun patchLikeIconComposable(
    composable: MutableMethod,
    activeLikeTint: ResolvedActivatedLikeTint,
) {
    val lottieRenderer = composable.resolveLottieRenderer()
    val rangeInstruction = lottieRenderer.instruction as? RegisterRangeInstruction
        ?: throw PatchException("NewX like Lottie renderer is not an invoke-range: $composable")
    val renderer = lottieRenderer.instruction.getReference<MethodReference>()
        ?: throw PatchException("NewX like Lottie renderer reference is missing: $composable")
    val animationRegister = rangeInstruction.startRegister + renderer.lottieAnimationFlagSlot()

    composable.insertHook(
        index = lottieRenderer.index,
        // The old insertion left labels on the renderer call: a branch straight to the call keeps
        // its untinted animation flag, matching the previous behavior.
        relocateBranchTargets = false,
    ) {
        invokeStatic(methodReference(INLINE_LIKE_ANIMATION_METHOD), animationRegister)
        moveResult(animationRegister, "Z")
    }
    lottieRenderer.method.injectLottieFallbackTint(activeLikeTint)
}

private fun MutableMethod.injectLottieFallbackTint(activeLikeTint: ResolvedActivatedLikeTint) {
    val colorLoads =
        instructions.withIndex().filter { (_, instruction) ->
            instruction.loadsSameActiveLikeColor(activeLikeTint)
        }
    val colorLoad = requireExactlyOne("NewX Lottie fallback tint", colorLoads)
    val colorRegister = (colorLoad.value as? OneRegisterInstruction)?.registerA
        ?: throw PatchException("NewX Lottie fallback tint has no wide register: $this")
    hookWideColorAt(
        index = colorLoad.index + 1,
        methodDescriptor = INLINE_ACTION_ACTIVE_TINT_METHOD,
        colorRegister = colorRegister,
        relocateBranchTargets = false,
    )
}

private fun MutableMethod.injectDynamicAccentTones(
    tonesByField: Map<String, Int>,
    scratchRegisterStart: Int,
) {
    val toneLoads =
        instructions.withIndex().mapNotNull { indexed ->
            if (indexed.value.opcode != Opcode.SGET_WIDE) return@mapNotNull null
            val field = indexed.value.getReference<FieldReference>() ?: return@mapNotNull null
            val tone = tonesByField[field.toString()] ?: return@mapNotNull null
            Triple(indexed.index, indexed.value, tone)
        }
    if (toneLoads.size != ACCENT_TONE_COUNT) {
        throw PatchException(
            "Expected $ACCENT_TONE_COUNT NewX accent loads in $this, found ${toneLoads.size}; " +
                "tones=${toneLoads.map { (_, _, tone) -> tone }}, " +
                "fields=${toneLoads.map { (_, instruction, _) -> instruction.getReference<FieldReference>() }}",
        )
    }
    val observedTones = toneLoads.map { (_, _, tone) -> tone }
    val observedFields = toneLoads.map { (_, instruction, _) ->
        instruction.getReference<FieldReference>()?.toString().orEmpty()
    }
    val expectedTones = (0 until ACCENT_TONE_COUNT).toList()
    if (observedTones.sorted() != expectedTones || observedFields.toSet().size != ACCENT_TONE_COUNT) {
        throw PatchException(
            "NewX accent tone coverage is ambiguous in $this: " +
                "tones=$observedTones, fields=$observedFields",
        )
    }

    val enabledRegister = scratchRegisterStart + 2
    val registerCount =
        implementation?.registerCount
            ?: throw PatchException("NewX dynamic palette constructor has no implementation: $this")
    if (enabledRegister >= registerCount) {
        throw PatchException(
            "NewX dynamic accent settings snapshot register v$enabledRegister is out of bounds " +
                "for $this with $registerCount registers",
        )
    }

    val firstToneIndex = toneLoads.minOf { (index, _, _) -> index }
    insertHook(
        index = firstToneIndex,
        // The old insertion left labels on the first tone load, so a branch straight to that load
        // keeps reading the snapshot register without the settings refresh, as before.
        relocateBranchTargets = false,
    ) {
        invokeStatic(methodReference(PALETTE_IS_ENABLED_METHOD))
        moveResult(enabledRegister, "Z")
    }

    toneLoads.asReversed().forEach { (index, instruction, tone) ->
        val colorRegister =
            (instruction as? OneRegisterInstruction)?.registerA
                ?: throw PatchException("NewX accent load has no destination register: $instruction")
        if (colorRegister !in 0..14) {
            throw PatchException(
                "NewX accent color needs a low wide register, found v$colorRegister: $this",
            )
        }
        insertHook(
            index = index + ACCENT_SETTINGS_SNAPSHOT_INSTRUCTION_COUNT + 1,
            // The old insertion left labels on the instruction after the tone load, so only the
            // paths that load the tone get the settings-aware value.
            relocateBranchTargets = false,
        ) {
            move(scratchRegisterStart, colorRegister, "J")
            invokeStatic(
                methodReference("$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->accentTone$tone(JZ)J"),
                scratchRegisterStart,
                scratchRegisterStart + 1,
                enabledRegister,
            )
            moveResult(colorRegister, "J")
        }
    }
}

private fun MutableMethod.injectDynamicPalette(
    allocation: PaletteAllocation,
    kind: PaletteKind,
    paletteDescriptor: String,
    constructorContract: PaletteConstructorContract,
) {
    val originalAllocation = instructions.getOrNull(allocation.index)
        ?: throw PatchException(
            "NewX $kind palette allocation index is out of bounds: ${allocation.index}",
        )
    if (originalAllocation.opcode != Opcode.NEW_INSTANCE ||
        originalAllocation.getReference<TypeReference>()?.type != paletteDescriptor
    ) {
        throw PatchException("NewX $kind palette allocation changed before mutation: $this")
    }
    val registerCount = implementation?.registerCount
        ?: throw PatchException("NewX $kind palette factory has no implementation: $this")
    if (registerCount < REQUIRED_FACTORY_REGISTER_COUNT) {
        throw PatchException(
            "NewX $kind palette factory needs $REQUIRED_FACTORY_REGISTER_COUNT registers, " +
                "found $registerCount: $this",
        )
    }

    if (!kind.isLight) {
        // Both dark factories own the same background family. The DIM palette stays reachable
        // from the app's own "dim" appearance paths, so the chooser must cover it too; otherwise
        // a dim-resolved surface keeps its blue-grey background while the rest of the app is
        // already on the selected style.
        injectDarkBackgrounds(
            resolvePaletteConstructor(allocation, constructorContract),
        )
    }

    // The typed hook relocates every incoming label from the original new-instance onto the API
    // guard, exactly like the helper it replaces: every path that reached the allocation runs the
    // guard first. Its trailing no-op falls through into the byte-for-byte original allocation
    // sequence, so API < 31 and dynamic-off keep allocating the native palette.
    insertHook(
        index = allocation.index,
        relocateBranchTargets = true,
    ) {
        emitDynamicPaletteGuard(kind, paletteDescriptor, constructorContract)
    }
}

private fun Block.emitDynamicPaletteGuard(
    kind: PaletteKind,
    paletteDescriptor: String,
    constructorContract: PaletteConstructorContract,
) {
    val originalLabel = "piko_newx_dynamic_color_original_${kind.name.lowercase()}"
    invokeStatic(methodReference(PALETTE_IS_ENABLED_METHOD))
    moveResult(36, "Z")
    ifEqz(36, Target.Local(originalLabel))
    newInstance(0, paletteDescriptor)
    if (constructorContract.hasIsLight) constInt(1, if (kind.isLight) 1 else 0)
    repeat(PALETTE_COLOR_COUNT) { token ->
        val colorRegister = constructorContract.firstColorOffset + token * 2
        constInt(colorRegister, token)
        invokeStatic(
            methodReference("$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->${kind.helperMethod}(I)J"),
            colorRegister,
        )
        moveResult(colorRegister, "J")
    }
    invokeDirect(
        methodReference(constructorContract.primaryReference),
        *IntArray(constructorContract.registerCount) { register -> register },
    )
    returnObject(0)
    label(originalLabel)
    nop()
}

/**
 * Runs on the original dark palette paths (DIM and LIGHTS_OUT) when the dynamic theme is off.
 * Writes the high-contrast black surfaces first and lets the Dim theme overwrite the same
 * tokens, so the chooser selects the whole background family on this path too. The Material You
 * theme needs the dynamic palette, and the Default theme keeps the native surfaces, so both
 * skip this rewrite instead of inventing fixed colors.
 */
private fun MutableMethod.injectDarkBackgrounds(constructor: PaletteConstructor) {
    // The dark style flag must not live in the constructor's argument registers: the block
    // rewrites the color arguments of the call it sits in front of.
    val constructorRegisters =
        (constructor.instruction.startRegister until
            constructor.instruction.startRegister + constructor.instruction.registerCount).toList()
    if (constructor.usesDefaultArguments &&
        (CONTRAST_BACKGROUND_COLORS[7] != CONTRAST_BACKGROUND_COLORS[15] ||
            DIM_BACKGROUND_COLORS[7] != DIM_BACKGROUND_COLORS[15])
    ) {
        throw PatchException(
            "NewX default palette constructor aliases background token 15 to token 7, " +
                "but the configured surfaces differ: $this",
        )
    }
    insertHook(
        index = constructor.index,
        excludedRegisters = constructorRegisters,
        // The old insertion kept incoming labels on the constructor call: a branch that reached
        // the call straight away kept the native surfaces and must keep them.
        relocateBranchTargets = false,
    ) {
        // `move-result` (11x) and `if-eqz` (21t) both encode a byte register.
        val materialRegister = scratchRegister(RegisterLimit.BYTE)
        invokeStatic(methodReference(PALETTE_USE_MATERIAL_BACKGROUND_METHOD))
        moveResult(materialRegister, "Z")
        ifNez(materialRegister, Target.Original)
        val defaultRegister = scratchRegister(RegisterLimit.BYTE)
        invokeStatic(methodReference(PALETTE_USE_DEFAULT_THEME_METHOD))
        moveResult(defaultRegister, "Z")
        ifNez(defaultRegister, Target.Original)
        // `move-result` (11x) and `if-eqz` (21t) both encode a byte register.
        val dimRegister = scratchRegister(RegisterLimit.BYTE)
        invokeStatic(methodReference(PALETTE_USE_DIM_THEME_METHOD))
        moveResult(dimRegister, "Z")
        appendBackgroundColors(constructor, CONTRAST_BACKGROUND_COLORS)
        // Dim: keep the dim surfaces and fall through into the untouched constructor call.
        ifEqz(dimRegister, Target.Original)
        appendBackgroundColors(constructor, DIM_BACKGROUND_COLORS)
    }
}

private fun Block.appendBackgroundColors(
    constructor: PaletteConstructor,
    colors: Map<Int, Long>,
) {
    colors.toSortedMap().forEach { (token, color) ->
        val colorRegister = constructor.instruction.startRegister + constructor.firstColorOffset + token * 2
        constLong(colorRegister, color)
    }
}
