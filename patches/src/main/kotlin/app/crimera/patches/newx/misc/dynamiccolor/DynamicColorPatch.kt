package app.crimera.patches.newx.misc.dynamiccolor

import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.Groups
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.group
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.singleChoice
import app.crimera.patches.settings.toggle
import app.crimera.patches.newx.models.resolvedNewXInlineActionModels
import app.crimera.patches.newx.misc.inlineactions.capturedInlineActionRendererCandidates
import app.crimera.patches.newx.misc.inlineactions.resolveCapturedInlineActionEntryRenderer
import app.crimera.patches.newx.misc.inlineactions.hasOnlyFallThroughInto
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstructionOnSourcePaths
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.newx.models.newXInlineActionModelResolutionPatch
import app.crimera.patches.newx.models.firstParameterSlot
import app.crimera.patches.newx.models.isInlineActionEntryRenderer
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXTENSION_PACKAGE
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.INTEGER_MOVE_OPCODES
import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Block
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.destinationRegisterOrNull
import app.crimera.patches.common.resolveIntegerLiteralOnCurrentPath
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.common.valueReachesRegister
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.Match
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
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
import com.android.tools.smali.dexlib2.Format
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction22t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderSwitchElement
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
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
private const val COMPOSE_ICON_OWNER_PARAMETER = "Lcom/x/icons/b;"
private const val COMPOSE_ICON_TINT_PARAMETER = 3
private const val COMPOSE_ICON_DEFAULTS_PARAMETER = 7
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
    val index: Int,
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
        category("NewX patches")
        dependsOn(newXInlineActionModelResolutionPatch)

        val theme =
            newXSettings {
                category(Categories.APPEARANCE) {
                    group(Groups.THEME) {
                        singleChoice(
                            id = "newx.theme.dark_style",
                            strings = settingStrings("piko_newx_theme"),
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
                            strings = settingStrings("piko_newx_dynamic_color_like"),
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
                    providerMatches,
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

private fun resolvePaletteConstructorReference(paletteDescriptor: String): PaletteConstructorContract {
    val paletteClass = mutableClassDefBy(paletteDescriptor)
    val constructors = paletteClass.methods.filter { method ->
        method.name == "<init>" && method.returnType == "V" &&
            method.parameterTypes.joinToString("") in
            setOf(PALETTE_CONSTRUCTOR_PARAMETERS, PALETTE_CONSTRUCTOR_PARAMETERS_WITHOUT_IS_LIGHT)
    }
    val primary = requireExactlyOne("NewX Horizon palette constructor", constructors)
    val primaryReference = primary.toString()
    val hasIsLight = primary.parameterTypes.firstOrNull()?.toString() == "Z"
    val defaultArgumentConstructors = paletteClass.methods.filter { method ->
        method.isDefaultPaletteConstructorAdapter(primaryReference)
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
internal fun Method.isDefaultPaletteConstructorAdapter(primaryReference: String): Boolean {
    return defaultPaletteConstructorRejection(primaryReference) == null
}

internal fun Method.defaultPaletteConstructorRejection(primaryReference: String): String? {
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
    val offsets = code.runningFold(0) { offset, instruction -> offset + instruction.codeUnits }
    val indexByOffset = offsets.dropLast(1).withIndex().associate { it.value to it.index }
    val incoming = arrayOfNulls<List<Set<Int>>>(code.size)
    val parameterStart = body.registerCount - numberOfParameterRegisters
    incoming[0] = List(body.registerCount) { register ->
        setOf(if (register >= parameterStart) register else -1)
    }
    val pending = java.util.ArrayDeque<Int>()
    pending.add(0)
    val narrowMoves = setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16,
        Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)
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
            val destination = (instruction as? OneRegisterInstruction)?.registerA ?: return null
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
        val branch = instruction as? OffsetInstruction
        val successors = when {
            branch == null && !instruction.opcode.canContinue() -> emptyList()
            branch != null -> {
                val target = indexByOffset[offsets[index] + branch.codeOffset] ?: return null
                if (!instruction.opcode.canContinue()) listOf(target)
                else if (instruction.opcode.format in setOf(Format.Format21t, Format.Format22t)) listOf(target, index + 1)
                else return null
            }
            else -> listOf(index + 1)
        }
        for (successor in successors) {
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
                constructor.value.receiverRegister() == allocationRegister
        }
        if (constructors.size != 1) return@mapNotNull null
        val constructor = constructors[0]
        val constructorInstruction = constructor.value as? FiveRegisterInstruction
            ?: return@mapNotNull null
        if (constructorInstruction.registerCount != 2) return@mapNotNull null
        val selectorLiterals = instructions.withIndex().filter { literal ->
            val instruction = literal.value
            val oneRegister = instruction as? OneRegisterInstruction
            val narrowLiteral = instruction as? NarrowLiteralInstruction
            literal.index in (allocation.index + 1) until constructor.index &&
                oneRegister != null &&
                narrowLiteral != null &&
                oneRegister.registerA == constructorInstruction.registerD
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
            index = allocation.index,
            descriptor = factoryDescriptor,
            selector = (selectorLiterals[0].value as NarrowLiteralInstruction).narrowLiteral,
        )
    }
    val factoryAllocation =
        requireExactlyOne("NewX $kind Function0 cache allocation", factoryCandidates)
    val factoryDescriptor = factoryAllocation.descriptor
    val factorySelector = factoryAllocation.selector

    val factoryClass = mutableClassDefBy(factoryDescriptor)
    val invokes =
        factoryClass.methods.filter { method ->
            method.name == "invoke" &&
                method.parameterTypes.isEmpty() &&
                method.returnType == "Ljava/lang/Object;"
        }
    val invoke = requireExactlyOne("NewX $kind Function0.invoke()", invokes)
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

private fun Instruction.receiverRegister(): Int? =
    when (this) {
        is FiveRegisterInstruction -> registerC.takeIf { registerCount > 0 }
        is RegisterRangeInstruction -> startRegister.takeIf { registerCount > 0 }
        else -> null
    }

/**
 * True when exactly one consumer receives the factory allocated at [allocationIndex] and its result
 * reaches [storeIndex] in [storeRegister]. Both links are CFG provenance, not literal register or
 * adjacency checks: moves, check-casts and unrelated instructions between them are tolerated.
 */
internal fun MutableMethod.factoryResultFeedsStore(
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
            indexed.value.receiverRegister() == allocationRegister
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
            indexed.value.receiverRegister() ==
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

private fun patchDynamicAccentPalettes() {
    val providerMatches =
        NewXDynamicColorPaletteProviderFingerprint.scopedMatchAll()
    val provider =
        requireExactlyOne("NewX dynamic color-scale provider", providerMatches).method
    val paletteInterfaceDescriptor = provider.returnType
    if (!paletteInterfaceDescriptor.startsWith("L")) {
        throw PatchException(
            "NewX dynamic color-scale provider does not return an object: $provider",
        )
    }

    val implementationCasts =
        provider.instructions
            .filter { instruction -> instruction.opcode == Opcode.CHECK_CAST }
            .mapNotNull { instruction -> instruction.getReference<TypeReference>()?.type }
            .filter { descriptor ->
                paletteInterfaceDescriptor in mutableClassDefBy(descriptor).interfaces
            }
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
        if (!classDef.type.startsWith("Lcom/x/")) return@classDefForEach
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
internal fun Method.collectNamedAccentGetters(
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
    val literal = instructions.getOrNull(0)
    val value = literal?.wideColorLiteralOrNull()
    val returned = instructions.getOrNull(1)
    if (instructions.size != 2 ||
        value == null ||
        returned?.opcode != Opcode.RETURN_WIDE ||
        (returned as OneRegisterInstruction).registerA != (literal as OneRegisterInstruction).registerA
    ) {
        throw PatchException("NewX palette getter $getter does not return a constant color")
    }
    return getter to value
}

private fun MutableMethod.injectConstantAccentTone(tone: Int) {
    if (tone !in 0 until ACCENT_TONE_COUNT) {
        throw PatchException("NewX accent tone $tone is out of range for $this")
    }
    val colorRegister = (instructions.first() as OneRegisterInstruction).registerA
    // The getter only returns the literal, so the receiver register is free for the settings flag.
    val enabledRegister = p0Register
    if (colorRegister !in 0..14 || enabledRegister > 15 || enabledRegister in colorRegister..colorRegister + 1) {
        throw PatchException("NewX accent getter $this has unexpected registers")
    }
    insertHook(index = 1, relocateBranchTargets = false) {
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
    // newx-resolver-lint: allow raw-first because palette order selects the accent ramp
    return standardScales.first()
}

private fun patchInlineActionTints() {
    val models = resolvedNewXInlineActionModels()
    val inlineActionEntryClass = mutableClassDefBy(models.inlineActionEntryDescriptor)
    val actionTypeField = models.inlineActionTypeField
    val actionTypeDescriptor = models.postActionTypeDescriptor
    val staticEntryMatches =
        Fingerprint(
            returnType = "V",
            custom = { method, _ ->
                method.isInlineActionEntryRenderer(inlineActionEntryClass.type)
            },
            filters = listOf(
                fieldAccess(opcode = Opcode.IGET_OBJECT, reference = actionTypeField),
                fieldAccess(opcode = Opcode.IGET_BOOLEAN, reference = models.inlineActionEnabledField),
            ),
        ).scopedMatchAllOrNull().orEmpty()
    val capturedEntryMatches = capturedInlineActionRendererCandidates(models)
    val selectedRenderer = requireExactlyOne(
        "NewX inline action renderer across direct and captured shapes",
        staticEntryMatches.map { match -> match.originalMethod } +
            capturedEntryMatches.map { candidate -> candidate.method },
    )
    val staticEntryMatch = staticEntryMatches.singleOrNull { match -> match.originalMethod == selectedRenderer }
    val capturedEntryMatch = if (staticEntryMatch == null) {
        requireExactlyOne(
            "NewX captured inline action renderer candidate",
            capturedEntryMatches.filter { candidate -> candidate.method == selectedRenderer },
        )
    } else null
    val entryMethod = if (staticEntryMatch != null) {
        staticEntryMatch.method
    } else {
        val candidate = requireNotNull(capturedEntryMatch)
        requireExactlyOne(
            "NewX mutable captured inline action renderer",
            mutableClassDefBy(candidate.method.definingClass).methods.filter { method ->
                method.name == candidate.method.name &&
                    method.parameterTypes == candidate.method.parameterTypes &&
                    method.returnType == candidate.method.returnType
            },
        )
    }
    val capturedRenderer = if (capturedEntryMatch == null) null else {
        resolveCapturedInlineActionEntryRenderer(
            entryMethod,
            capturedEntryMatch.owner,
            models,
            resolveIconSize = false,
        )
    }
    val tintReference = if (capturedRenderer != null) {
        capturedRenderer.tintRenderer
    } else {
        requireExactlyOne(
            "NewX inline action tint renderer call in $entryMethod",
            entryMethod.instructions.mapNotNull { instruction ->
            if (instruction.opcode != Opcode.INVOKE_STATIC &&
                instruction.opcode != Opcode.INVOKE_STATIC_RANGE
            ) {
                    return@mapNotNull null
            }
            instruction.getReference<MethodReference>()
            }.filter { reference ->
                reference.parameterTypes.firstOrNull()?.toString() == actionTypeDescriptor &&
                    reference.returnType == "V"
            },
        )
    }
    val tintMethod = tintReference.resolveMutableMethod("NewX inline action tint renderer")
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

    if (capturedRenderer == null) {
        // Historical renderers receive both colors as composable parameters. Resolve the wide
        // slots from the ABI instead of tying them to one lowered parameter count.
        if (!AccessFlags.STATIC.isSet(entryMethod.accessFlags)) {
            throw PatchException("NewX inline action entry renderer is unexpectedly instance: $entryMethod")
        }
        val tintRegister = entryMethod.p0Register + entryMethod.firstParameterSlot("J")
        val contentRegister = entryMethod.resolveInlineActionContentRegister(tintRegister)
        entryMethod.insertHook(0, relocateBranchTargets = false) {
            invokeStatic(methodReference(INLINE_ACTION_TINT_METHOD), tintRegister, tintRegister + 1)
            moveResult(tintRegister, "J")
        }
        if (contentRegister != null) {
            entryMethod.insertHook(index = 0, relocateBranchTargets = false) {
                invokeStatic(
                    methodReference(INLINE_ACTION_CONTENT_TINT_METHOD),
                    contentRegister,
                    contentRegister + 1,
                )
                moveResult(contentRegister, "J")
            }
        }
    } else {
        val colorLoads = buildList {
            add(
                Triple(
                    capturedRenderer.tintReadIndex,
                    capturedRenderer.tintRegister,
                    INLINE_ACTION_TINT_METHOD,
                ),
            )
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
                    "NewX captured inline-action tint hook has an unproven incoming edge: " +
                        "$entryMethod at $hookIndex",
                )
            }
            entryMethod.insertHook(hookIndex, relocateBranchTargets = false) {
                invokeStatic(methodReference(method), register, register + 1)
                moveResult(register, "J")
            }
        }
    }
    val activatedTint = tintMethod.injectActivatedLikeTint(unfavoriteRead.index)
    if (likeComposable != null) {
        patchLikeIconComposable(likeComposable, activatedTint)
    } else {
        requireExactlyOne(
            "NewX unified like-button renderer receiving the activated tint",
            unifiedLikeRendererCandidates.filter { candidate ->
                candidate.index == activatedTint.rendererCallIndex
            },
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

/**
 * The count color the host may override (the media viewer passes plain white), found by data
 * flow: the pill call takes the tint as its first long and the count color as its third (the
 * second is the count font size), and the renderer forwards each from one of its own long
 * parameters. Releases whose renderer has
 * no such call keep their original behavior.
 */
private fun MutableMethod.resolveInlineActionContentRegister(tintRegister: Int): Int? {
    val methodInstructions = instructions.toList()
    val longRegisters =
        parameterTypes.map(CharSequence::toString).let { parameters ->
            parameters.indices.filter { index -> parameters[index] == "J" }.map { index ->
                p0Register + parameters.take(index).sumOf(String::registerWidth)
            }
        }
    val calls = methodInstructions.withIndex().filter { (index, instruction) ->
        if (instruction.opcode != Opcode.INVOKE_STATIC &&
            instruction.opcode != Opcode.INVOKE_STATIC_RANGE
        ) {
            return@filter false
        }
        val reference = instruction.getReference<MethodReference>() ?: return@filter false
        val parameters = reference.parameterTypes.map(CharSequence::toString)
        reference.returnType == "V" &&
            COMPOSE_MODIFIER_DESCRIPTOR in parameters &&
            COMPOSE_RUNTIME_COMPOSER_DESCRIPTOR in parameters &&
            parameters.count { parameter -> parameter == "J" } == 3 &&
            methodInstructions.wideParameterSource(
                index,
                methodInstructions.invokeArgumentRegister(
                    index,
                    reference,
                    parameters.indexOf("J"),
                ) ?: return@filter false,
            ) == tintRegister
    }
    val call = requireAtMostOne("NewX inline action pill call", calls) ?: return null
    val reference =
        call.value.getReference<MethodReference>()
            ?: throw PatchException("NewX inline action pill call has no reference: $this")
    val longIndices =
        reference.parameterTypes.map(CharSequence::toString).let { parameters ->
            parameters.indices.filter { index -> parameters[index] == "J" }
        }
    val countArgument =
        methodInstructions.invokeArgumentRegister(call.index, reference, longIndices[2])
            ?: throw PatchException("NewX inline action count color argument is missing: $this")
    val source = methodInstructions.wideParameterSource(call.index, countArgument)
    if (source !in longRegisters || source == tintRegister) {
        throw PatchException(
            "NewX inline action count color does not come from a renderer parameter: $this",
        )
    }
    return source
}

/** Follows wide moves back from [register] before [callIndex] to the register that holds the value. */
private fun List<Instruction>.wideParameterSource(callIndex: Int, register: Int): Int {
    var current = register
    var end = callIndex
    while (true) {
        val definition =
            (end - 1 downTo 0).firstOrNull { index -> this[index].wideDestinationRegister() == current }
                ?: return current
        current = this[definition].wideSourceRegister() ?: return -1
        end = definition
    }
}

private const val TAB_TINT_METHOD = "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->tabTint(J)J"
private const val TAB_SECONDARY_TINT_METHOD =
    "$DYNAMIC_COLOR_PALETTE_DESCRIPTOR->tabSecondaryTint(J)J"
private const val TAB_RENDERER_SCOPE = "Lcom/x/ui/common/tabs/"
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
 * secondary second in every observed target) that flow into a String-consuming tabs-scope
 * callee rendering the labels. Hooking the source tints labels and icons together while the
 * slot's alpha-driven selection emphasis flows through untouched.
 */
internal fun isTabSlotColors(method: Method, horizon: String): Boolean {
    val reads = wideReadsByOwner(method, horizon)
    if (reads.size != 1) return false
    val ownerReads = reads.values.first()
    if (ownerReads.size != 2) return false
    if (ownerReads.map { it.value.getReference<FieldReference>() }.distinct().size != 2) return false
    return method.implementation?.instructions?.toList().orEmpty().any { instruction ->
        instruction.getReference<MethodReference>()?.let { reference ->
            reference.definingClass.startsWith(TAB_RENDERER_SCOPE) &&
                "Ljava/lang/String;" in reference.parameterTypes &&
                "J" in reference.parameterTypes
        } == true
    } == true
}


private fun hasFoundationBackground(instructions: List<Instruction>): Boolean =
    instructions.any { instruction ->
        instruction.getReference<MethodReference>()?.let { reference ->
            reference.definingClass.startsWith(COMPOSE_FOUNDATION_SCOPE) &&
                reference.parameterTypes.getOrNull(0) == COMPOSE_MODIFIER_DESCRIPTOR &&
                "J" in reference.parameterTypes &&
                reference.returnType == COMPOSE_MODIFIER_DESCRIPTOR
        } == true
    }

private fun isTabIndicatorRenderer(method: Method): Boolean {
    if ("J" !in method.parameterTypes) return false
    val instructions = method.implementation?.instructions?.toList().orEmpty()
    return instructions.any { instruction ->
        instruction.opcode == Opcode.CONST_STRING &&
            instruction.getReference<StringReference>()?.string == INDICATOR_COLOR_LABEL
    } && hasFoundationBackground(instructions)
}

private fun tabSlotColorsFingerprint(horizon: String) = Fingerprint(
    definingClass = TAB_RENDERER_SCOPE,
    custom = { method, _ -> isTabSlotColors(method, horizon) },
)

private object NewXTabIndicatorRendererFingerprint : Fingerprint(
    definingClass = TAB_RENDERER_SCOPE,
    custom = { method, _ -> isTabIndicatorRenderer(method) },
)

private fun patchTabTints(horizon: String) {
    val slots = tabSlotColorsFingerprint(horizon).scopedMatchAllOrNull().orEmpty()
    val indicatorMatches = NewXTabIndicatorRendererFingerprint.scopedMatchAllOrNull().orEmpty()
    val slotMatch = requireAtMostOne("NewX tab slot renderer", slots)
    val indicatorMatch = requireAtMostOne("NewX tab indicator renderer", indicatorMatches)
    if (slotMatch == null || indicatorMatch == null) {
        throw PatchException(
            "NewX tab tint shapes are unmapped: slots=${slots.size}, " +
                "indicator=${indicatorMatches.size} for $horizon: " +
                (slots + indicatorMatches).joinToString(),
        )
    }
    // Resolve every site before the first mutation: the slot tints and the indicator
    // parameter tint must not shift the callback's instruction indices.
    val site = resolveTabIndicatorTintSite(slotMatch.method, horizon) { descriptor ->
        mutableClassDefByOrNull(descriptor)
    }
    val callbackMethod = site.method as? MutableMethod
        ?: throw PatchException("NewX tab indicator callback is not mutable: ${site.method}")
    if (
        callbackMethod.isSameMethodAs(slotMatch.method) ||
            callbackMethod.isSameMethodAs(indicatorMatch.method)
    ) {
        throw PatchException("NewX tab indicator callback shares a method with another tint site")
    }
    slotMatch.method.injectTabSlotTints(horizon)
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
        methodCall(returnType = MODIFIER_DESCRIPTOR),
    ),
    custom = { method, _ -> method.isComposeModifierBackground() },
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
                                ?: throw PatchException(
                                    "NewX XDS background field read has no destination: $instruction",
                                )
                        if (instructions.hasComposeBackgroundUse(index, colorRegister)) add(field)
                    }
                }
            }.distinctBy(FieldReference::toString)

    val schemeResolution = mutableListOf<String>()
    val schemeBackgroundFields = backgroundFields.filter { field ->
        val schemeClass = classDefByOrNull(field.definingClass)
        if (schemeClass == null) {
            schemeResolution += "$field: owner missing"
            return@filter false
        }
        val constructors = schemeClass.methods.filter { method ->
            method.name == "<init>" &&
                method.returnType == "V" &&
                method.firstColorParameterIndex() != null &&
                method.assignsFirstColorParameter(field)
        }
        val constructor =
            requireAtMostOne(
                "NewX XDS first-color constructor for $field",
                constructors,
            ) ?: run {
                schemeResolution += "$field: no first-color constructor"
                return@filter false
            }

        val classInitializers = schemeClass.methods.filter { method ->
            method.name == "<clinit>" &&
                method.parameterTypes.isEmpty() &&
                method.returnType == "V"
        }
        val classInitializer =
            requireAtMostOne(
                "NewX XDS class initializer for ${schemeClass.type}",
                classInitializers,
            ) ?: run {
                schemeResolution += "$field: no static initializer"
                return@filter false
            }

        val darkConstructionCount = classInitializer.findDarkSchemeConstructions(
            schemeClass.type,
            darkSchemeEntryConstructors(schemeClass.methods, constructor),
        ).size == 1 ||
            resolveFoldedDarkBackground(
                schemeDescriptor = schemeClass.type,
                backgroundField = field,
                verifySoleCaller = false,
            ) != null
        schemeResolution += "$field: singleton shape=$darkConstructionCount"
        darkConstructionCount
    }
    if (schemeBackgroundFields.isEmpty()) {
        throw PatchException(
            "NewX XDS chrome background field has no unique dark scheme candidate: " +
                schemeResolution.joinToString(),
        )
    }
    val backgroundField =
        primaryChromeBackgroundField(schemeBackgroundFields)
            ?: requireExactlyOne("NewX XDS chrome background field", schemeBackgroundFields)
    val schemeClass = mutableClassDefBy(backgroundField.definingClass)
    val constructor =
        requireExactlyOne(
            "NewX XDS scheme constructor for the chrome background",
            schemeClass.methods.filter { method ->
                method.name == "<init>" &&
                    method.returnType == "V" &&
                    method.firstColorParameterIndex() != null &&
                    method.assignsFirstColorParameter(backgroundField)
            },
        )
    val classInitializer =
        requireExactlyOne(
            "NewX XDS scheme static initializer",
            schemeClass.methods.filter { method ->
                method.name == "<clinit>" &&
                    method.parameterTypes.isEmpty() &&
                    method.returnType == "V"
            },
        )
    val darkSchemeConstructions =
        classInitializer.findDarkSchemeConstructions(
            schemeClass.type,
            darkSchemeEntryConstructors(schemeClass.methods, constructor),
        )
    if (darkSchemeConstructions.isEmpty()) {
        val folded =
            resolveFoldedDarkBackground(
                schemeDescriptor = schemeClass.type,
                backgroundField = backgroundField,
                verifySoleCaller = true,
            )
                ?: throw PatchException(
                    "NewX XDS scheme has neither a dark scheme construction nor a folded dark " +
                        "background: ${schemeClass.type}",
                )
        folded.overload.insertHook(
            index = folded.literalIndex + 1,
            // The default branch jumps past the explicit color, so its label must stay on the
            // merge instruction and only the explicit (dark) value is routed through the hook.
            relocateBranchTargets = false,
        ) {
            invokeStatic(
                methodReference(XDS_CHROME_BACKGROUND_METHOD),
                folded.colorRegister,
                folded.colorRegister + 1,
            )
            moveResult(folded.colorRegister, "J")
        }
        return constructor to backgroundField
    }
    val darkConstruction =
        requireExactlyOne(
            "NewX XDS dark scheme construction for the chrome background",
            darkSchemeConstructions,
        )

    classInitializer.insertHook(
        index = darkConstruction.index,
        // The old insertion left every incoming label on the dark scheme constructor, so the
        // hook only replaces the color for the paths that already reached it.
        relocateBranchTargets = false,
    ) {
        invokeStatic(
            methodReference(XDS_CHROME_BACKGROUND_METHOD),
            darkConstruction.colorRegister,
            darkConstruction.colorRegister + 1,
        )
        moveResult(darkConstruction.colorRegister, "J")
    }
    return constructor to backgroundField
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
    // parameter slot; that is only sound while the constructor never rewrites the slot.
    val selfRegister = constructor.p0Register
    if (constructorInstructions.any { instruction -> instruction.writesRegister(selfRegister) }) {
        throw PatchException("NewX XDS scheme constructor rewrites its receiver: $constructor")
    }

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
    var hookCount = 0
    for (descriptor in chromeClasses) {
        for (method in mutableClassDefBy(descriptor).methods) {
            val methodInstructions = method.instructions.toList()
            val textCalls =
                methodInstructions.withIndex().filter { (_, instruction) ->
                    instruction.isMaterialTextCall()
                }
            // Descending order keeps the lower call indexes valid while the hooks are inserted.
            for ((index, instruction) in textCalls.asReversed()) {
                val reference = instruction.getReference<MethodReference>() ?: continue
                val colorRegister =
                    methodInstructions.invokeArgumentRegister(index, reference, 2)
                        ?: throw PatchException("NewX media viewer Text color is missing: $method")
                // Text calls sit at the branch targets of the conditional content blocks, so the
                // hook must run on every path into the call.
                method.insertHook(index = index, relocateBranchTargets = true) {
                    invokeStatic(methodReference(MEDIA_TEXT_COLOR_METHOD), colorRegister, colorRegister + 1)
                    moveResult(colorRegister, "J")
                }
                hookCount++
            }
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

/**
 * Icons in the media viewer chrome go through the shared icon composable, which takes its tint
 * from a long argument unless the default bit (0x8) of the last int is set. The chrome passes
 * either explicit sRGB white or the ambient tint (raw zero with the default bit), so the hook
 * routes both through the palette, and clears the default bit only when the palette replaced it.
 */
private fun patchMediaViewerIconTints(chromeClasses: List<String>) {
    var hookCount = 0
    for (descriptor in chromeClasses) {
        for (method in mutableClassDefBy(descriptor).methods) {
            if (method.implementation == null) continue
            hookCount += method.hookIconTints()
        }
    }
    // Same rule as the rich text hook: a viewer without matching icon calls keeps its icons.
    if (hookCount == 0) return
}

/**
 * The media Follow pill is the shared ports button composable reached from the author row: its
 * icon tint is LocalContentColor copied into the explicit tint pair before the icon call (default
 * bit clear). Exact sRGB white is routed through the palette; other colors are unchanged, so other
 * buttons keep their values. Zero matches skip the pill; more than one throws.
 */
private fun patchMediaViewerFollowPill(chromeClasses: List<String>) {
    val buttonCalls = chromeClasses.flatMap { descriptor ->
        mutableClassDefBy(descriptor).methods.flatMap { caller ->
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
    val buttonContentMethods = buttonCalls.mapNotNull { reference ->
        val owner = mutableClassDefBy(reference.definingClass)
        requireExactlyOne(
            "NewX media viewer button method $reference",
            owner.methods.filter { it.toString() == reference.toString() },
        ).takeIf { it.isMediaViewerButtonContent() }
    }.distinctBy { it.toString() }
    val method = requireAtMostOne("NewX media viewer follow pill content", buttonContentMethods) ?: return
    if (method.hookExactWhiteIconTints() == 0) {
        throw PatchException("NewX media viewer follow pill has no icon to theme: $method")
    }
}

internal fun Method.isMediaViewerButtonContent(): Boolean {
    if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != "V") return false
    val parameters = parameterTypes.map(CharSequence::toString)
    if (parameters.count { it == COMPOSER_DESCRIPTOR } != 1) return false
    val instructions = implementation?.instructions?.toList() ?: return false
    if (instructions.none { it.isMaterialTextCall() }) return false
    return instructions.withIndex().any { (index, instruction) ->
        if (!instruction.isComposeIconCall()) return@any false
        val reference = instruction.getReference<MethodReference>() ?: return@any false
        val flagsRegister = instructions.invokeArgumentRegister(index, reference, COMPOSE_ICON_DEFAULTS_PARAMETER)
            ?: throw PatchException("NewX media button icon defaults register is missing: $this")
        val flags = instructions.resolveIntegerLiteralOnCurrentPath(index, flagsRegister)
            ?: throw PatchException("NewX media button icon defaults are unproven: $this")
        // A defaulted tint ignores the explicit argument and cannot be themed at this edge.
        flags and (1 shl COMPOSE_ICON_TINT_PARAMETER) == 0
    }
}

/**
 * The media author row builds its Follow button style from small color suppliers in the media
 * package; the content-color supplier wraps Compose white in a color state, and the surface
 * provides that value as the ambient content color for both the caption and the icon. Routing the
 * color long through the palette themes both without touching the shared button composable. Only
 * exact sRGB white changes, and builds without such a call skip it.
 */
private fun patchMediaViewerButtonContentColors() {
    val mediaClasses = mutableListOf<String>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith(MEDIA_PLAYBACK_PACKAGE)) mediaClasses += classDef.type
    }
    for (descriptor in mediaClasses) {
        for (method in mutableClassDefBy(descriptor).methods) {
            if (method.implementation == null) continue
            val methodInstructions = method.instructions.toList()
            val colorStateCalls =
                methodInstructions.withIndex().filter { (_, instruction) ->
                    instruction.isColorStateCall()
                }
            for ((index, instruction) in colorStateCalls.asReversed()) {
                val reference = instruction.getReference<MethodReference>() ?: continue
                val colorRegister =
                    methodInstructions.invokeArgumentRegister(index, reference, 2)
                        ?: throw PatchException("NewX media button content color is missing: $method")
                method.insertHook(index = index, relocateBranchTargets = true) {
                    invokeStatic(methodReference(MEDIA_TEXT_COLOR_METHOD), colorRegister, colorRegister + 1)
                    moveResult(colorRegister, "J")
                }
            }
        }
    }
}

/**
 * Compose's color-state helper: a static call on the animation package taking a composer, a
 * boolean, and the color long, and returning a Compose graphics type. R8 moves the owner between
 * `animation` and `animation/core` per build (12.33 alpha.01 and 12.32 alpha.04 use the former), so
 * only the package family and the parameter shape are matched.
 */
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

/**
 * Routes the explicit tint pair of each icon call through the exact-white text mapping. Only the
 * pair is read and rewritten, in place, before the verified icon invoke.
 */
private fun MutableMethod.hookExactWhiteIconTints(): Int {
    val methodInstructions = instructions.toList()
    val iconCalls =
        methodInstructions.withIndex().filter { (_, instruction) ->
            instruction.isComposeIconCall()
        }
    for ((index, instruction) in iconCalls.asReversed()) {
        val reference = instruction.getReference<MethodReference>() ?: continue
        val tintRegister =
            methodInstructions.invokeArgumentRegister(index, reference, COMPOSE_ICON_TINT_PARAMETER)
                ?: throw PatchException("NewX media viewer follow pill icon tint is missing: $this")
        insertHook(index = index, relocateBranchTargets = true) {
            invokeStatic(methodReference(MEDIA_TEXT_COLOR_METHOD), tintRegister, tintRegister + 1)
            moveResult(tintRegister, "J")
        }
    }
    return iconCalls.size
}

/**
 * The author name in the media viewer is the user row's name composable, which takes two strings
 * (name, handle) and passes its color through to material Text. The viewer passes explicit sRGB
 * white to it, so only that exact white is routed through the palette.
 */
private fun patchMediaViewerUserNameColors() {
    val nameMethods =
        findMethodsInPackage(USER_ROW_PACKAGE) { method ->
            method.parameterTypes.take(2).map(CharSequence::toString) ==
                listOf("Ljava/lang/String;", "Ljava/lang/String;") &&
                method.implementation?.instructions?.any { it.isMaterialTextCall() } == true
        }
    val method = requireExactlyOne("NewX media viewer author name", nameMethods)
    if (method.hookMaterialTextColors() == 0) {
        throw PatchException("NewX media viewer author name has no Text calls to theme: $method")
    }
}

/**
 * Collects the mutable methods in the package whose immutable form satisfies [predicate]. The
 * immutable scan keeps the mutable class lookup limited to the matching classes.
 */
private fun findMethodsInPackage(
    packagePrefix: String,
    predicate: (com.android.tools.smali.dexlib2.iface.Method) -> Boolean,
): List<MutableMethod> {
    val matches = mutableListOf<MutableMethod>()
    classDefForEach { classDef ->
        if (!classDef.type.startsWith(packagePrefix)) return@classDefForEach
        if (classDef.methods.none(predicate)) return@classDefForEach
        matches += mutableClassDefBy(classDef.type).methods.filter(predicate)
    }
    return matches
}

private fun MutableMethod.hookIconTints(): Int {
    val methodInstructions = instructions.toList()
    val iconCalls =
        methodInstructions.withIndex().filter { (_, instruction) ->
            instruction.isComposeIconCall()
        }
    // Descending order keeps the lower call indexes valid while the hooks are inserted.
    for ((index, instruction) in iconCalls.asReversed()) {
        val reference = instruction.getReference<MethodReference>() ?: continue
        val tintRegister =
            methodInstructions.invokeArgumentRegister(index, reference, COMPOSE_ICON_TINT_PARAMETER)
                ?: throw PatchException("NewX media viewer icon tint is missing: $this")
        val defaultsRegister =
            methodInstructions.invokeArgumentRegister(index, reference, COMPOSE_ICON_DEFAULTS_PARAMETER)
                ?: throw PatchException("NewX media viewer icon defaults are missing: $this")
        // Each hook only reads and writes the exact argument registers of the g.d call (the tint
        // pair and the defaults int), in place. Both are guaranteed by the verified invoke on every
        // path into the hook, so no argument copies are introduced.
        insertHook(index = index, relocateBranchTargets = true) {
            invokeStatic(methodReference(MEDIA_ICON_TINT_METHOD), tintRegister, tintRegister + 1)
            moveResult(tintRegister, "J")
            invokeStatic(methodReference(MEDIA_ICON_DEFAULTS_METHOD), defaultsRegister)
            moveResult(defaultsRegister, "I")
        }
    }
    return iconCalls.size
}

private fun MutableMethod.hookMaterialTextColors(): Int {
    val methodInstructions = instructions.toList()
    val textCalls =
        methodInstructions.withIndex().filter { (_, instruction) ->
            instruction.isMaterialTextCall()
        }
    for ((index, instruction) in textCalls.asReversed()) {
        val reference = instruction.getReference<MethodReference>() ?: continue
        val colorRegister =
            methodInstructions.invokeArgumentRegister(index, reference, 2)
                ?: throw PatchException("NewX media viewer Text color is missing: $this")
        insertHook(index = index, relocateBranchTargets = true) {
            invokeStatic(methodReference(MEDIA_TEXT_COLOR_METHOD), colorRegister, colorRegister + 1)
            moveResult(colorRegister, "J")
        }
    }
    return textCalls.size
}

/**
 * Matches the shared icon composable by its signature: icon, label, modifier, a long tint, a
 * boolean, the composer, then the two int flags. The owner class is not checked because R8
 * renames it, and the call is only hooked inside the media viewer methods.
 */
private fun Instruction.isComposeIconCall(): Boolean {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val reference = getReference<MethodReference>() ?: return false
    val parameters = reference.parameterTypes.map(CharSequence::toString)
    return reference.returnType == "V" &&
        parameters.size == 8 &&
        parameters[0] == COMPOSE_ICON_OWNER_PARAMETER &&
        parameters[1] == "Ljava/lang/String;" &&
        parameters[2] == "Landroidx/compose/ui/Modifier;" &&
        parameters[COMPOSE_ICON_TINT_PARAMETER] == "J" &&
        parameters[4] == "Z" &&
        parameters[5] == "Landroidx/compose/runtime/Composer;" &&
        parameters[COMPOSE_ICON_DEFAULTS_PARAMETER] == "I"
}

/**
 * The post body in the media viewer is drawn by the shared rich-text composable, not material3
 * Text. Its color is the eighth parameter (a long after the text model and the TextStyle), and the
 * viewer passes plain white there. Only the media playback package is hooked, so the same
 * composable keeps its color across the rest of the app.
 */
private fun patchMediaViewerRichTextColors() {
    val mediaClasses = mutableListOf<String>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith(MEDIA_PLAYBACK_PACKAGE)) mediaClasses += classDef.type
    }
    var hookCount = 0
    for (descriptor in mediaClasses) {
        for (method in mutableClassDefBy(descriptor).methods) {
            // Abstract and native methods have no body to hook.
            if (method.implementation == null) continue
            val methodInstructions = method.instructions.toList()
            val richTextCalls =
                methodInstructions.withIndex().filter { (_, instruction) ->
                    instruction.isRichTextColorCall()
                }
            for ((index, instruction) in richTextCalls.asReversed()) {
                val reference = instruction.getReference<MethodReference>() ?: continue
                val colorParameter = richTextColorParameter(reference)
                    ?: throw PatchException("NewX media viewer rich text color is missing: $method")
                val colorRegister =
                    methodInstructions.invokeArgumentRegister(index, reference, colorParameter)
                        ?: throw PatchException("NewX media viewer rich text color is missing: $method")
                method.insertHook(index = index, relocateBranchTargets = true) {
                    invokeStatic(methodReference(MEDIA_TEXT_COLOR_METHOD), colorRegister, colorRegister + 1)
                    moveResult(colorRegister, "J")
                }
                hookCount++
            }
        }
    }
    if (hookCount == 0) {
        throw PatchException("NewX media viewer rich text has no shared rich-text calls to theme")
    }
}

/**
 * Matches the shared rich-text composable by its signature: a static call on the text package
 * (the owner class and method name are renamed per build: `text/i` in 12.33, `text/h` in 12.29)
 * with a String text, whose single color long directly follows a TextStyle. The parameter count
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
 * The String text is parameter 0 and the color is the only long placed after a TextStyle.
 */
private fun richTextColorParameter(reference: MethodReference): Int? {
    val parameters = reference.parameterTypes.map(CharSequence::toString)
    if (parameters.getOrNull(0) != "Ljava/lang/String;") return null
    return parameters.indices
        .filter { index ->
            index > 0 &&
                parameters[index] == "J" &&
                parameters[index - 1].startsWith(TEXT_STYLE_PACKAGE)
        }
        .singleOrNull()
}

/**
 * R8 renames the material3 holder class per build (`ue` in 12.33, `se` in 12.31), so the Text
 * composable is matched by its signature: text, modifier, then the color long.
 */
private fun Instruction.isMaterialTextCall(): Boolean {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val reference = getReference<MethodReference>() ?: return false
    val parameters = reference.parameterTypes.map(CharSequence::toString)
    return reference.definingClass.startsWith(MATERIAL3_PACKAGE) &&
        reference.returnType == "V" &&
        parameters.getOrNull(0) == "Ljava/lang/String;" &&
        parameters.getOrNull(1) == "Landroidx/compose/ui/Modifier;" &&
        parameters.getOrNull(2) == "J"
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
    if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != MODIFIER_DESCRIPTOR) return false
    val parameters = parameterTypes.map(CharSequence::toString)
    return MODIFIER_DESCRIPTOR in parameters && COMPOSER_DESCRIPTOR in parameters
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
    if (reference.returnType != MODIFIER_DESCRIPTOR || MODIFIER_DESCRIPTOR !in parameters) {
        return false
    }
    val registers = invokeArgumentRegisters() ?: return false
    var registerIndex = 0
    for (parameter in parameters) {
        if (parameter == "J" && registers.getOrNull(registerIndex) == colorRegister) return true
        registerIndex += parameter.registerWidth()
    }
    return false
}

private fun Instruction.invokeArgumentRegisters(): List<Int>? = when (this) {
    is RegisterRangeInstruction ->
        (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction ->
        listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> null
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

internal class XdsFoldedDarkBackground(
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

internal fun MutableMethod.resolveFoldedDarkBackgroundSite(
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
    var foundInCaller = false
    var foundOutsideCaller = false
    classDefForEach { classDef ->
        if (foundOutsideCaller) return@classDefForEach
        classDef.methods.forEach { method ->
            method.implementation?.instructions?.forEach { instruction ->
                if (instruction.opcode in DIRECT_INVOKE_OPCODES &&
                    instruction.getReference<MethodReference>()?.isSameConstructorAs(this) == true
                ) {
                    if (method.definingClass != caller.definingClass || method.name != caller.name) {
                        foundOutsideCaller = true
                    } else {
                        foundInCaller = true
                    }
                }
            }
        }
    }
    return foundInCaller && !foundOutsideCaller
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

private fun Instruction.destinationRegister(): Int? =
    when (this) {
        is OneRegisterInstruction -> registerA
        is TwoRegisterInstruction -> registerA
        is ThreeRegisterInstruction -> registerA
        else -> null
    }

private fun Instruction.writesRegister(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val destination = destinationRegister() ?: return false
    return destination == register || (opcode.setsWideRegister() && destination + 1 == register)
}

private fun Instruction.writesWideRegisterPair(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val destination = destinationRegister() ?: return false
    val destinationRegisters =
        if (opcode.setsWideRegister()) listOf(destination, destination + 1) else listOf(destination)
    return destinationRegisters.any { writtenRegister -> writtenRegister in register..register + 1 }
}

private fun String.registerWidth(): Int = if (this == "J" || this == "D") 2 else 1

private const val MODIFIER_DESCRIPTOR = "Landroidx/compose/ui/Modifier;"
private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"

private val TAB_WIDE_MOVE_OPCODES =
    setOf(Opcode.MOVE_WIDE, Opcode.MOVE_WIDE_FROM16, Opcode.MOVE_WIDE_16)

private fun Instruction.wideDestinationRegister(): Int? =
    when {
        opcode in TAB_WIDE_MOVE_OPCODES ||
            opcode == Opcode.IGET_WIDE ->
            (this as? TwoRegisterInstruction)?.registerA
        opcode == Opcode.SGET_WIDE ||
            opcode == Opcode.MOVE_RESULT_WIDE ->
            (this as? OneRegisterInstruction)?.registerA
        else -> null
    }

private fun Instruction.wideSourceRegister(): Int? =
    if (opcode in TAB_WIDE_MOVE_OPCODES) {
        (this as? TwoRegisterInstruction)?.registerB
    } else {
        null
    }

private fun List<Instruction>.invokeArgumentRegister(
    callIndex: Int,
    reference: MethodReference,
    parameterIndex: Int,
): Int? {
    val wordOffset =
        reference.parameterTypes
            .take(parameterIndex)
            .sumOf { parameter -> if (parameter == "J" || parameter == "D") 2 else 1 }
    return getOrNull(callIndex)?.registersUsed?.getOrNull(wordOffset)
}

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
    ordered.zip(methods).sortedByDescending { (read, _) -> read.index }.forEach {
        (read, tintMethod) ->
        val colorRegister =
            (read.value as? OneRegisterInstruction)?.registerA
                ?: throw PatchException("NewX tab slot color has no register: $this")
        insertHook(
            index = read.index + 1,
            // The old insertion left labels on the color read, so only the paths that read the
            // slot color are tinted, exactly as before.
            relocateBranchTargets = false,
        ) {
            invokeStatic(methodReference(tintMethod), colorRegister, colorRegister + 1)
            moveResult(colorRegister, "J")
        }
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
    // `addInstructionsAtControlFlowLabel` moved every incoming label onto the guard so that the
    // parameter is tinted once, before its first read, on all paths reaching the method head.
    insertHook(
        index = 0,
        relocateBranchTargets = true,
    ) {
        invokeStatic(methodReference(TAB_TINT_METHOD), tintRegister, tintRegister + 1)
        moveResult(tintRegister, "J")
    }
}

private fun MutableMethod.injectTabIndicatorCallbackTint(site: TabIndicatorTintSite) {
    insertHook(
        index = site.loadIndex + 1,
        // Labels stay on the original instruction, so a path that reaches another color read
        // bypasses this tint, matching the slot tint policy.
        relocateBranchTargets = false,
    ) {
        invokeStatic(methodReference(TAB_TINT_METHOD), site.colorRegister, site.colorRegister + 1)
        moveResult(site.colorRegister, "J")
    }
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

private fun MethodReference.resolveMutableMethod(label: String): MutableMethod =
    mutableClassDefBy(definingClass)
        .methods.singleOrNull { method ->
            method.name == name &&
                method.parameterTypes == parameterTypes &&
                method.returnType == returnType
        } ?: throw PatchException("$label not found: $this")

private val WIDE_MOVE_OPCODES =
    setOf(Opcode.MOVE_WIDE, Opcode.MOVE_WIDE_FROM16, Opcode.MOVE_WIDE_16)

/** Parameter types that can carry a Compose content lambda into a runtime-internal factory. */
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
        reference.definingClass.startsWith("Lcom/") &&
        "Ljava/lang/String;" in parameters &&
        COMPOSE_MODIFIER_DESCRIPTOR in parameters &&
        "J" in parameters
}

internal data class ResolvedActivatedLikeTint(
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

internal fun MutableMethod.injectActivatedLikeTint(unfavoriteIndex: Int): ResolvedActivatedLikeTint {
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
        requireExactlyOne("NewX activated-like tint load in the active branch of $this", colorCandidates)
    val activeLikeField = colorLoad.value.takeIf { it.opcode == Opcode.SGET_WIDE }
        ?.getReference<FieldReference>()
    val activeLikeLiteral = colorLoad.value.wideColorLiteralOrNull()
    val colorRegister = (colorLoad.value as? OneRegisterInstruction)?.registerA
        ?: throw PatchException("NewX activated-like tint is not a one-register wide load: $this")
    val rendererCallIndex = requireExactlyOne(
        "NewX activated-like tint Compose renderer call",
        composeRendererCallsForWideValue(colorLoad.index, colorRegister),
    ).index
    insertHook(
        index = colorLoad.index + 1,
        // The old insertion left labels on the active-branch color load, so the tint still covers
        // exactly the paths that load the field.
        relocateBranchTargets = false,
    ) {
        invokeStatic(
            methodReference(INLINE_ACTION_ACTIVE_TINT_METHOD),
            colorRegister,
            colorRegister + 1,
        )
        moveResult(colorRegister, "J")
    }
    return ResolvedActivatedLikeTint(activeLikeField, activeLikeLiteral, rendererCallIndex)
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
    return ResolvedLottieRenderer(
        index = candidate.index,
        instruction = candidate.value,
        method = reference.resolveMutableMethod("NewX Lottie renderer"),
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
    insertHook(
        index = colorLoad.index + 1,
        // The old insertion left labels on the fallback color load, so the tint still covers
        // exactly the paths that load it.
        relocateBranchTargets = false,
    ) {
        invokeStatic(
            methodReference(INLINE_ACTION_ACTIVE_TINT_METHOD),
            colorRegister,
            colorRegister + 1,
        )
        moveResult(colorRegister, "J")
    }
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
