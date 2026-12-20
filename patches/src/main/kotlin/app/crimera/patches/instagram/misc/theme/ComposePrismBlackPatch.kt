/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.theme

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation
import app.morphe.patcher.Match
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.string
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableField.Companion.toMutable
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.toInstruction
import app.morphe.util.findInstructionIndicesReversed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MethodImplementationBuilder
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

// GRAY_1600 is compiled into Compose, so runtime themes override only its background uses.
private const val PRISM_COLORS_CLASS = "Lcom/instagram/compose/core/theme/BasePrismColors;"
private const val PRISM_COLORS_V2_CLASS = "Lcom/instagram/compose/core/theme/BasePrismColorsV2;"
private const val PRISM_ORIGINALS_SAVED_FIELD = "pikoPrismOriginalsSaved"
private const val GRAY_1600_FIELD_NAME = "GRAY_1600"
private const val GRAY_0100_FIELD_NAME = "GRAY_0100"
private const val MATERIAL_YOU_THEME_CLASS =
    "Lapp/morphe/extension/instagram/theme/MaterialYouTheme;"
private const val COMPOSE_PRISM_COLOR_BRIDGE_NAME = "applyComposePrismColor"
private const val COMPOSE_PRISM_REFRESH_METHOD_NAME = "pikoRefreshPrismPalette"
private const val COMPOSE_SEARCH_ROW_BACKGROUND_RESOLVER =
    "$MATERIAL_YOU_THEME_CLASS->resolveComposeSearchRowBackground(J)J"
private const val PURE_BLACK_ARGB = 0xff000000L
private const val EXPECTED_COMPOSE_PRISM_PALETTE_HOLDERS = 2
private const val SEARCH_ROW_SEMANTICS_ID = "search_row"

internal object ComposePrismBlackFingerprint : Fingerprint(
    definingClass = PRISM_COLORS_V2_CLASS,
    name = "<clinit>",
    filters = listOf(
        opcode(Opcode.CONST_WIDE),
        // Packing shift of the color.
        opcode(Opcode.SHL_LONG_2ADDR, InstructionLocation.MatchAfterImmediately()),
        fieldAccess(
            definingClass = PRISM_COLORS_V2_CLASS,
            name = GRAY_1600_FIELD_NAME,
            opcode = Opcode.SPUT_WIDE,
            location = InstructionLocation.MatchAfterImmediately(),
        ),
    ),
)

/**
 * Matches two methods: SearchBarV1 and SearchBarV2.
 */
internal object ComposeSearchRowFingerprint : Fingerprint(
    returnType = "V",
    filters = listOf(
        // Palette surface color.
        fieldAccess(type = "J", opcode = Opcode.IGET_WIDE),
        string(SEARCH_ROW_SEMANTICS_ID),
        // Both native color branches feed the background modifier on this row.
        methodCall(parameters = listOf("L", "J"), returnType = "L", opcode = Opcode.INVOKE_STATIC),
    ),
)

/**
 * Class initializer of a cached Compose prism palette, which is constructed from the prism colors.
 */
internal object ComposePrismPaletteHolderFingerprint : Fingerprint(
    name = "<clinit>",
    returnType = "V",
    parameters = emptyList(),
    filters = listOf(
        fieldAccess(definingClass = PRISM_COLORS_V2_CLASS, name = GRAY_1600_FIELD_NAME, opcode = Opcode.SGET_WIDE),
        // Palette constructor.
        methodCall(name = "<init>", opcode = Opcode.INVOKE_DIRECT_RANGE),
        // Cached palette.
        fieldAccess(definingClass = "this", opcode = Opcode.SPUT_OBJECT),
    ),
)

internal fun composePrismBlackLiteral(
    legacyAmoled: Boolean,
    nativeArgb: Long,
): Long = if (legacyAmoled) PURE_BLACK_ARGB else nativeArgb

internal fun composePrismBlackFieldAccessFlags(accessFlags: Int): Int =
    accessFlags and AccessFlags.FINAL.value.inv()

internal data class ComposePrismPaletteHolder(
    val cachedPaletteField: FieldReference,
    val refreshMethod: MethodReference,
)

internal data class ComposePrismPaletteRuntime(
    val backgroundFields: List<FieldReference>,
    val holders: List<ComposePrismPaletteHolder>,
)

internal data class ComposePrismColorOverride(
    val field: FieldReference,
    val shadeSlot: Int,
    val originalField: FieldReference,
)

internal fun createComposePrismColorBridge(
    owner: String,
    paletteRuntime: ComposePrismPaletteRuntime,
    colorOverrides: List<ComposePrismColorOverride>,
): MutableMethod {
    val implementation =
        MethodImplementationBuilder(12).apply {
            // Save the stock Prism colors once so disabling Material You can restore them.
            addInstruction("sget-boolean v0, $owner->$PRISM_ORIGINALS_SAVED_FIELD:Z".toInstruction())
            addInstruction(
                BuilderInstruction21t(
                    Opcode.IF_NEZ,
                    0,
                    getLabel("piko_prism_originals_saved"),
                ),
            )
            colorOverrides.forEach { override ->
                addInstruction("sget-wide v2, ${override.field}".toInstruction())
                addInstruction("sput-wide v2, ${override.originalField}".toInstruction())
            }
            addInstruction("const/4 v0, 1".toInstruction())
            addInstruction("sput-boolean v0, $owner->$PRISM_ORIGINALS_SAVED_FIELD:Z".toInstruction())
            addLabel("piko_prism_originals_saved")

            // A null accent array restores the stock Prism palette.
            addInstruction(
                BuilderInstruction21t(
                    Opcode.IF_EQZ,
                    11,
                    getLabel("piko_prism_restore"),
                ),
            )
            colorOverrides.forEach { override ->
                addInstruction("const/16 v5, ${override.shadeSlot}".toInstruction())
                addInstruction("aget v1, v11, v5".toInstruction())
                addInstruction("int-to-long v2, v1".toInstruction())
                addInstruction("const/16 v4, 0x20".toInstruction())
                addInstruction("shl-long/2addr v2, v4".toInstruction())
                addInstruction("sput-wide v2, ${override.field}".toInstruction())
            }
            addInstruction(
                BuilderInstruction10t(
                    Opcode.GOTO,
                    getLabel("piko_prism_colors_applied"),
                ),
            )
            addLabel("piko_prism_restore")
            colorOverrides.forEach { override ->
                addInstruction("sget-wide v2, ${override.originalField}".toInstruction())
                addInstruction("sput-wide v2, ${override.field}".toInstruction())
            }
            addLabel("piko_prism_colors_applied")

            addInstruction(
                BuilderInstruction21t(
                    Opcode.IF_EQZ,
                    10,
                    getLabel("piko_prism_palettes_refreshed"),
                ),
            )
            paletteRuntime.holders.forEach { holder ->
                addInstruction("invoke-static {}, ${holder.refreshMethod}".toInstruction())
            }
            addLabel("piko_prism_palettes_refreshed")

            addInstruction(
                BuilderInstruction21t(
                    Opcode.IF_EQZ,
                    9,
                    getLabel("piko_prism_return"),
                ),
            )
            addInstruction("int-to-long v2, v9".toInstruction())
            addInstruction("const/16 v4, 0x20".toInstruction())
            addInstruction("shl-long/2addr v2, v4".toInstruction())
            paletteRuntime.holders.forEach { holder ->
                addInstruction(
                    "sget-object v0, ${holder.cachedPaletteField}".toInstruction(),
                )
                paletteRuntime.backgroundFields.forEach { backgroundField ->
                    addInstruction(
                        "iput-wide v2, v0, $backgroundField".toInstruction(),
                    )
                }
            }
            addLabel("piko_prism_return")
            addInstruction("return-void".toInstruction())
        }.methodImplementation
    return MutableMethod(
        ImmutableMethod(
            owner,
            COMPOSE_PRISM_COLOR_BRIDGE_NAME,
            listOf(
                ImmutableMethodParameter("I", emptySet(), null),
                ImmutableMethodParameter("Z", emptySet(), null),
                ImmutableMethodParameter("[I", emptySet(), null),
            ),
            "V",
            AccessFlags.PRIVATE.value or AccessFlags.STATIC.value,
            emptySet(),
            emptySet(),
            implementation,
        ),
    )
}

internal fun installComposePrismBlackRuntime(legacyAmoled: Boolean) {
    val method = ComposePrismBlackFingerprint.method
    val constWideMatch = ComposePrismBlackFingerprint.instructionMatches[0]
    val register = constWideMatch.getInstruction<OneRegisterInstruction>().registerA
    val nativeArgb = constWideMatch.getInstruction<WideLiteralInstruction>().wideLiteral
    val legacyLiteral = composePrismBlackLiteral(legacyAmoled, nativeArgb)
    if (legacyLiteral != nativeArgb) {
        method.replaceInstruction(
            constWideMatch.index,
            "const-wide v$register, ${wideLiteral(legacyLiteral)}",
        )
    }
    val extensionClass = mutableClassDefBy(MATERIAL_YOU_THEME_CLASS)
    val colorOverrides = installComposePrismAccentOverrides(extensionClass)
    val paletteRuntime = installComposePrismPaletteRuntime(colorOverrides.map { it.field }.toSet())
    installComposeSearchRowBackgroundOverride()

    val bridgeCandidates =
        extensionClass.methods.filter {
            it.name == COMPOSE_PRISM_COLOR_BRIDGE_NAME &&
                it.parameterTypes.map(CharSequence::toString) == listOf("I", "Z", "[I") &&
                it.returnType == "V"
        }
    if (bridgeCandidates.size != 1) {
        throw PatchException(
            "Expected one MaterialYouTheme compose prism bridge, found " +
                bridgeCandidates.size,
        )
    }
    val bridgeStub = bridgeCandidates.single()
    if (
        !AccessFlags.PRIVATE.isSet(bridgeStub.accessFlags) ||
        !AccessFlags.STATIC.isSet(bridgeStub.accessFlags) ||
        !AccessFlags.NATIVE.isSet(bridgeStub.accessFlags)
    ) {
        throw PatchException("MaterialYouTheme compose prism bridge has an invalid signature")
    }
    extensionClass.methods.remove(bridgeStub)
    extensionClass.methods.add(
        createComposePrismColorBridge(
            owner = MATERIAL_YOU_THEME_CLASS,
            paletteRuntime = paletteRuntime,
            colorOverrides = colorOverrides,
        ),
    )
}

// Slots match MaterialYouThemeAPI31.ACCENT1_RESOURCES / SeedPalette TONES:
// 0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000.
private val prismIndigoShadeSlotsV2 =
    mapOf(
        "INDIGO_0000" to 2,
        "INDIGO_0100" to 2,
        "INDIGO_0200" to 3,
        "INDIGO_0300" to 3,
        "INDIGO_0400" to 4,
        "INDIGO_0500" to 4,
        "INDIGO_0600" to 5,
        "INDIGO_0700" to 6,
        "INDIGO_0800" to 7,
        "INDIGO_0900" to 8,
        "INDIGO_1000" to 8,
        "INDIGO_1100" to 9,
        "INDIGO_1200" to 9,
        "INDIGO_1300" to 10,
        "INDIGO_1400" to 10,
        "INDIGO_1500" to 11,
        "INDIGO_1600" to 11,
    )

private val prismBlueShadeSlotsV2 =
    mapOf(
        "BLUE_0000" to 2,
        "BLUE_0100" to 2,
        "BLUE_0200" to 3,
        "BLUE_0300" to 3,
        "BLUE_0400" to 3,
        "BLUE_0500" to 4,
        "BLUE_0600" to 4,
        "BLUE_0700" to 5,
        "BLUE_0800" to 6,
        "BLUE_0900" to 7,
        "BLUE_1000" to 8,
        "BLUE_1100" to 9,
        "BLUE_1200" to 10,
        "BLUE_1300" to 10,
        "BLUE_1400" to 11,
        "BLUE_1500" to 11,
        "BLUE_1600" to 11,
    )

private val prismIndigoShadeSlotsLegacy =
    mapOf(
        "INDIGO_000" to 2,
        "INDIGO_050" to 3,
        "INDIGO_400" to 7,
        "INDIGO_0" to 2,
        "INDIGO_1" to 4,
        "INDIGO_2" to 5,
        "INDIGO_3" to 6,
        "INDIGO_4" to 8,
        "INDIGO_5" to 8,
        "INDIGO_6" to 9,
        "INDIGO_7" to 10,
        "INDIGO_8" to 10,
        "INDIGO_9" to 11,
    )

private val prismBlueShadeSlotsLegacy =
    mapOf(
        "BLUE_0" to 2,
        "BLUE_1" to 3,
        "BLUE_2" to 4,
        "BLUE_3" to 5,
        "BLUE_4" to 6,
        "BLUE_5" to 7,
        "BLUE_6" to 8,
        "BLUE_7" to 9,
        "BLUE_8" to 10,
        "BLUE_9" to 11,
    )

private fun installComposePrismAccentOverrides(
    extensionClass: MutableClass,
): List<ComposePrismColorOverride> {
    val originalFields =
        extensionClass.fields.filter { field ->
            field.name.startsWith("pikoPrismOriginal") && field.type == "J"
        }
    check(originalFields.isEmpty()) {
        "Compose prism accent originals already exist in MaterialYouTheme"
    }
    if (
        extensionClass.fields.none {
            it.name == PRISM_ORIGINALS_SAVED_FIELD && it.type == "Z"
        }
    ) {
        extensionClass.fields.add(
            ImmutableField(
                MATERIAL_YOU_THEME_CLASS,
                PRISM_ORIGINALS_SAVED_FIELD,
                "Z",
                AccessFlags.PRIVATE.value or AccessFlags.STATIC.value,
                null,
                emptySet(),
                emptySet(),
            ).toMutable(),
        )
    }

    val classMappings =
        listOf(
            PRISM_COLORS_V2_CLASS to (prismIndigoShadeSlotsV2 + prismBlueShadeSlotsV2),
            PRISM_COLORS_CLASS to (prismIndigoShadeSlotsLegacy + prismBlueShadeSlotsLegacy),
        )
    val overrides = mutableListOf<ComposePrismColorOverride>()
    classMappings.forEach { (classDescriptor, shadeSlots) ->
        val classDef = mutableClassDefBy(classDescriptor)
        shadeSlots.forEach { (fieldName, shadeSlot) ->
            val field =
                classDef.fields.singleOrNull {
                    it.name == fieldName && it.type == "J"
                } ?: return@forEach
            if (
                !AccessFlags.PUBLIC.isSet(field.accessFlags) ||
                !AccessFlags.STATIC.isSet(field.accessFlags)
            ) {
                throw PatchException(
                    "Prism color field $classDescriptor->$fieldName has an invalid shape",
                )
            }
            field.accessFlags = composePrismBlackFieldAccessFlags(field.accessFlags)
            val originalName = "pikoPrismOriginal${overrides.size}"
            val originalField =
                ImmutableField(
                    MATERIAL_YOU_THEME_CLASS,
                    originalName,
                    "J",
                    AccessFlags.PRIVATE.value or AccessFlags.STATIC.value,
                    null,
                    emptySet(),
                    emptySet(),
                )
            extensionClass.fields.add(originalField.toMutable())
            overrides +=
                ComposePrismColorOverride(
                    field = ImmutableFieldReference(classDescriptor, fieldName, "J"),
                    shadeSlot = shadeSlot,
                    originalField = ImmutableFieldReference(MATERIAL_YOU_THEME_CLASS, originalName, "J"),
                )
        }
    }
    check(
        overrides.any {
            it.field.definingClass == PRISM_COLORS_V2_CLASS && it.field.name == "INDIGO_1000"
        },
    ) {
        "Unable to find Prism accent color fields"
    }
    return overrides
}

private fun installComposeSearchRowBackgroundOverride() {
    ComposeSearchRowFingerprint.matchAll(2..2).forEach {
        val background = it.instructionMatches.last()
        val registers = background.instruction.registersUsed
        if (registers.size != 3 || registers[2] != registers[1] + 1 ||
            background.methodReference.returnType != background.methodReference.parameterTypes[0].toString()) {
            throw PatchException("Expected a Compose background modifier with a packed color")
        }
        it.method.addInstructionsAtControlFlowLabel(background.index, composeSearchRowOverrideInstructions(registers[1]))
    }
}

internal fun composeSearchRowOverrideInstructions(register: Int): String {
    if (register !in 0..14) {
        throw PatchException(
            "Compose search-row surface requires a 4-bit wide register, found v$register",
        )
    }
    return """
        invoke-static {v$register, v${register + 1}}, $COMPOSE_SEARCH_ROW_BACKGROUND_RESOLVER
        move-result-wide v$register
        """.trimIndent()
}

// Rebuilding the palette reuses its delegate. Its accent getters otherwise keep returning
// the copies made at class initialization, including after Material You is turned off.
private fun redirectPrismDelegateAccents(holder: Match, accentFields: Set<FieldReference>) {
    val constructor = holder.instructionMatches[1]
    val delegateType = constructor.methodReference.parameterTypes.first().toString()
    check(delegateType.startsWith("L")) { "Expected a delegate before the Compose prism palette colors" }
    val delegateRegister = constructor.instruction.registersUsed[1]
    val instance = holder.originalMethod.implementation!!.instructions.take(constructor.index)
        .singleOrNull { it.opcode == Opcode.SGET_OBJECT && it.registersUsed.single() == delegateRegister }
        ?.getReference<FieldReference>()
        ?: throw PatchException("Expected one Compose prism palette delegate")
    val delegate = mutableClassDefBy(instance.type)
    check(instance.definingClass == delegate.type && delegateType in delegate.interfaces) {
        "Unexpected Compose prism delegate ${instance.type}"
    }

    val copies = mutableMapOf<FieldReference, FieldReference>()
    val initializer = delegate.methods.single { it.name == "<clinit>" }
    for ((read, write) in initializer.instructions.zipWithNext()) {
        if (read.opcode != Opcode.SGET_WIDE || write.opcode != Opcode.SPUT_WIDE) continue
        val source = read.getReference<FieldReference>() ?: continue
        if (source !in accentFields || read.registersUsed != write.registersUsed) continue
        val target = write.getReference<FieldReference>() ?: continue
        if (target.definingClass == delegate.type && target.type == "J") copies[target] = source
    }
    check(copies.size == 3) { "Expected three cached accents in ${delegate.type}, found ${copies.size}" }

    val redirected = mutableSetOf<FieldReference>()
    for (method in delegate.methods) {
        if (method.returnType != "J" || method.parameterTypes.isNotEmpty()) continue
        val code = method.implementation?.instructions ?: continue
        if (code.size != 2 || code[0].opcode != Opcode.SGET_WIDE || code[1].opcode != Opcode.RETURN_WIDE) continue
        val cached = code[0].getReference<FieldReference>() ?: continue
        val source = copies[cached] ?: continue
        val register = code[0].registersUsed.single()
        check(code[1].registersUsed.single() == register && redirected.add(cached)) {
            "Unexpected Compose prism accent getter $method"
        }
        method.replaceInstruction(0, "sget-wide v$register, $source")
    }
    check(redirected == copies.keys) { "Missing Compose prism accent getters in ${delegate.type}" }
}

private fun installComposePrismPaletteRuntime(
    accentFields: Set<FieldReference>,
): ComposePrismPaletteRuntime {
    // Other Compose caches also read GRAY_1600 without constructing a Prism palette.
    val holderMatches = ComposePrismPaletteHolderFingerprint.matchAll().filter { match ->
        val constructor = match.instructionMatches[1].methodReference
        constructor.isPrismPaletteConstructor() &&
            match.instructionMatches[2].fieldReference.type == constructor.definingClass
    }
    if (holderMatches.size != EXPECTED_COMPOSE_PRISM_PALETTE_HOLDERS) {
        throw PatchException(
            "Expected $EXPECTED_COMPOSE_PRISM_PALETTE_HOLDERS cached Compose prism " +
                "palette holders, found ${holderMatches.size}",
        )
    }
    val rootBackgroundParameterOrdinal = composePrismRootBackgroundParameterOrdinal(holderMatches)
    holderMatches.forEach { redirectPrismDelegateAccents(it, accentFields) }
    val holderClasses = holderMatches.map { it.originalClassDef }

    val holders = holderClasses.map { classDef ->
        val holderClass = mutableClassDefBy(classDef)
        if (
            holderClass.methods.any {
                it.name == COMPOSE_PRISM_REFRESH_METHOD_NAME
            }
        ) {
            throw PatchException(
                "Compose prism palette refresh already exists in ${holderClass.type}",
            )
        }
        val clinit =
            holderClass.methods.single {
                it.name == "<clinit>" &&
                    it.parameterTypes.isEmpty() &&
                    it.returnType == "V"
            }
        val holderWrites =
            clinit.instructions
                .filter { instruction ->
                    instruction.opcode == Opcode.SPUT_OBJECT &&
                        ((instruction as? ReferenceInstruction)?.reference as? FieldReference)
                            ?.definingClass == holderClass.type
                }
                .map { instruction ->
                    (instruction as ReferenceInstruction).reference as FieldReference
                }
                .distinct()
        if (holderWrites.size != 1) {
            throw PatchException(
                "Expected one cached Compose prism palette field in ${holderClass.type}",
            )
        }
        val holderFieldReference = holderWrites.single()
        val holderField =
            holderClass.fields.singleOrNull {
                it.name == holderFieldReference.name &&
                    it.type == holderFieldReference.type
            } ?: throw PatchException(
                "Cached Compose prism palette field is missing in ${holderClass.type}",
            )
        if (
            !AccessFlags.PUBLIC.isSet(holderField.accessFlags) ||
            !AccessFlags.STATIC.isSet(holderField.accessFlags) ||
            !AccessFlags.FINAL.isSet(holderField.accessFlags)
        ) {
            throw PatchException(
                "Cached Compose prism palette field has an invalid shape in " +
                    holderClass.type,
            )
        }
        holderField.accessFlags =
            composePrismBlackFieldAccessFlags(holderField.accessFlags)

        val refreshMethod =
            MutableMethod(clinit).apply {
                name = COMPOSE_PRISM_REFRESH_METHOD_NAME
                accessFlags =
                    AccessFlags.PUBLIC.value or
                    AccessFlags.STATIC.value
            }
        holderClass.methods.add(refreshMethod)
        ComposePrismPaletteHolder(
            cachedPaletteField = holderFieldReference,
            refreshMethod =
                ImmutableMethodReference(
                    holderClass.type,
                    COMPOSE_PRISM_REFRESH_METHOD_NAME,
                    emptyList(),
                    "V",
                ),
        )
    }

    val paletteTypes = holders.map { it.cachedPaletteField.type }.distinct()
    if (paletteTypes.size != 1) {
        throw PatchException(
            "Cached Compose prism palettes use different types: $paletteTypes",
        )
    }
    val paletteClass = mutableClassDefBy(paletteTypes.single())
    val paletteConstructors = paletteClass.methods.filter { it.isPrismPaletteConstructor() }
    val primaryBackgroundField =
        paletteConstructors
            .mapNotNull { method -> composePrismBackgroundField(method, method.firstPrismColorIndex()) }
            .distinct()
            .singleOrNull()
            ?: throw PatchException(
                "Expected one cached Compose prism primary background field",
            )
    val bdsBackgroundField =
        paletteConstructors
            .mapNotNull { method ->
                composePrismBackgroundField(method, method.firstPrismColorIndex() + rootBackgroundParameterOrdinal)
            }
            .distinct()
            .singleOrNull()
            ?: throw PatchException(
                "Expected one cached Compose BDS root background field",
            )
    val backgroundFields =
        listOf(primaryBackgroundField, bdsBackgroundField).distinct()
    if (backgroundFields.size != 2) {
        throw PatchException(
            "Compose primary and BDS root backgrounds must use different fields",
        )
    }
    backgroundFields.forEach { backgroundField ->
        val definition =
            paletteClass.fields.singleOrNull { field ->
                field.name == backgroundField.name && field.type == backgroundField.type
            } ?: throw PatchException(
                "Cached Compose background field is missing",
            )
        if (
            !AccessFlags.PUBLIC.isSet(definition.accessFlags) ||
            AccessFlags.STATIC.isSet(definition.accessFlags) ||
            !AccessFlags.FINAL.isSet(definition.accessFlags)
        ) {
            throw PatchException(
                "Cached Compose background field has an invalid shape",
            )
        }
        definition.accessFlags =
            composePrismBlackFieldAccessFlags(definition.accessFlags)
    }

    return ComposePrismPaletteRuntime(
        backgroundFields = backgroundFields,
        holders = holders,
    )
}

private data class ComposePrismHolderColorOrdinals(
    val gray1600: Set<Int>,
    val gray0100: Set<Int>,
)

// Newer palettes take a delegate before the packed color arguments.
private fun MethodReference.firstPrismColorIndex() = if (parameterTypes.firstOrNull()?.startsWith("L") == true) 1 else 0

private fun MethodReference.isPrismPaletteConstructor(): Boolean {
    val firstColor = firstPrismColorIndex()
    return name == "<init>" && parameterTypes.size > firstColor &&
        parameterTypes.drop(firstColor).all { it.toString() == "J" }
}

/**
 * Constructor parameter of the root background, which the dark palette sets from GRAY_1600 and
 * the light palette from GRAY_0100.
 */
private fun composePrismRootBackgroundParameterOrdinal(holderMatches: List<Match>): Int {
    val holderSources =
        holderMatches.map { match ->
            val method = match.originalMethod
            val constructorCall = match.instructionMatches[1]
            val firstColor = constructorCall.methodReference.firstPrismColorIndex()
            val constructorParameterCount = constructorCall.methodReference.parameterTypes.size - firstColor
            val firstParameterRegister =
                constructorCall.getInstruction<RegisterRangeInstruction>().startRegister + 1 + firstColor

            fun sourceOrdinals(fieldName: String): Set<Int> =
                method.findInstructionIndicesReversed(
                    fieldAccess(definingClass = PRISM_COLORS_V2_CLASS, name = fieldName, opcode = Opcode.SGET_WIDE),
                ).filter { it < constructorCall.index }.mapNotNull { index ->
                    val offset =
                        method.getInstruction<OneRegisterInstruction>(index).registerA - firstParameterRegister
                    (offset / 2).takeIf { offset >= 0 && offset % 2 == 0 && it < constructorParameterCount }
                }.toSet()

            ComposePrismHolderColorOrdinals(
                gray1600 = sourceOrdinals(GRAY_1600_FIELD_NAME),
                gray0100 = sourceOrdinals(GRAY_0100_FIELD_NAME),
            )
        }
    val darkHolder =
        holderSources.singleOrNull { holder -> 0 in holder.gray1600 }
            ?: throw PatchException(
                "Expected one dark Compose prism palette initializer",
            )
    val lightHolder =
        holderSources.single { holder -> holder !== darkHolder }
    val candidates = darkHolder.gray1600.intersect(lightHolder.gray0100)
    return candidates.singleOrNull()
        ?: throw PatchException(
            "Expected one Compose prism root background parameter, found $candidates",
        )
}

/**
 * Field the palette constructor stores the wide color parameter [parameterOrdinal] in,
 * or null if the constructor does not store it in exactly one field.
 */
private fun composePrismBackgroundField(
    constructor: Method,
    parameterOrdinal: Int,
): FieldReference? {
    if (
        constructor.implementation == null ||
        constructor.parameterTypes.getOrNull(parameterOrdinal)?.toString() != "J"
    ) {
        return null
    }
    val thisRegister = constructor.p0Register
    val colorRegister =
        thisRegister + 1 +
            constructor.parameterTypes.take(parameterOrdinal).sumOf { type ->
                if (type.toString() == "J" || type.toString() == "D") 2 else 1
            }
    return constructor.findInstructionIndicesReversed(
        fieldAccess(definingClass = constructor.definingClass, type = "J", opcode = Opcode.IPUT_WIDE),
    ).filter { index ->
        val store = constructor.getInstruction<TwoRegisterInstruction>(index)
        if (store.registerB != thisRegister) return@filter false
        if (store.registerA == colorRegister) return@filter true
        if (index == 0) return@filter false
        val move = constructor.getInstruction(index - 1)
        move.opcode in setOf(Opcode.MOVE_WIDE, Opcode.MOVE_WIDE_FROM16, Opcode.MOVE_WIDE_16) &&
            (move as TwoRegisterInstruction).registerA == store.registerA &&
            move.registerB == colorRegister
    }.map { constructor.getInstruction(it).getReference<FieldReference>()!! }
        .distinct()
        .singleOrNull()
}

private fun wideLiteral(value: Long): String =
    "0x${value.toULong().toString(16)}L"
