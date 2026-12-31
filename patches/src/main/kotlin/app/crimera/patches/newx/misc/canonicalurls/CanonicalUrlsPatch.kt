package app.crimera.patches.newx.misc.canonicalurls

import app.crimera.patches.newx.misc.inlineactions.argumentRegister
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.models.resolvedNewXPostModels
import app.crimera.patches.newx.models.toStringModelFingerprint
import app.crimera.patches.newx.models.newXPostModelResolutionPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.ToggleSettingDefinition
import app.crimera.patches.settings.injectRead
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.SETTINGS_REGISTRY_DESCRIPTOR
import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.isObjectDescriptor
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.newx.models.requireSingle
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.Match
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.checkCast
import app.morphe.patcher.instanceOf
import app.morphe.patcher.methodCall
import app.morphe.patcher.newInstance
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
private const val URI = "Landroid/net/Uri;"
private const val CANONICAL_URL_RESOLVER =
    "Lapp/morphe/extension/newx/misc/CanonicalUrlResolver;"
private const val CANONICAL_URL_RESOLVE_METHOD =
    "$CANONICAL_URL_RESOLVER->resolve(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/String;"
private const val SETTINGS_GET_BOOLEAN_DESCRIPTOR =
    "$SETTINGS_REGISTRY_DESCRIPTOR->getBooleanOrDefault(Ljava/lang/String;)Z"
private const val POST_URL_FIELD_FILTER_INDEX = 3
private const val TEXT_ENTITY_URL_FIELD_FILTER_INDEX = 5
private const val RICH_TEXT_DISPLAY_URL_FIELD_FILTER_INDEX = 2
private const val PROFILE_LINK_DISPLAY_URL_FIELD_FILTER_INDEX = 0
private const val PROFILE_LINK_OPEN_URL_FIELD_FILTER_INDEX = 1

private object UrlEntityModelFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("UrlEntity(displayUrl=")),
)

private object MentionEntityModelFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("MentionEntity(userId="), string(", startIdx=")),
)

// Many models are named Url; only the card action carries a carousel slide.
private val cardUrlActionModelFingerprint
    get() = toStringModelFingerprint("Url", "url", "slideIndex")

internal data class UrlEntityFields(
    val type: String,
    val displayUrl: FieldReference,
    val expandedUrl: FieldReference,
    val url: FieldReference,
)

private data class InlinedUrlPickerSite(
    val gateIndex: Int,
    val selectedRegister: Int,
    val expandedRegister: Int,
    val continuationIndex: Int,
)

private data class UrlPickerMatch(
    val match: Match,
    val sites: List<InlinedUrlPickerSite>,
)

/** Opens expanded URL values in the Compose/URT navigation paths. */
@Suppress("unused")
val newXCanonicalUrlsPatch =
    patch(
        name = "NewX: Open canonical URLs",
        description =
            "Opens the expanded (canonical) URL directly when clicking links instead of the shortened t.co link.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXPostModelResolutionPatch, newXExtensionPatch)

        val useCanonicalUrls =
            newXToggle(
                id = "newx.content.use_canonical_urls",
                category = Categories.CONTENT,
                strings = settingStrings("piko_newx_canonical_urls_title", summary = "piko_newx_canonical_urls_summary"),
                order = 400,
                defaultValue = true,
            )

        execute {
            val postModels = resolvedNewXPostModels()
            val urlEntityFields = resolveUrlEntityFields(
                UrlEntityModelFingerprint.requireSingle("URL entity model"),
            )
            val mentionType = MentionEntityModelFingerprint.requireSingle("mention entity model").originalClassDef.type
            val textEntityNavigation = Fingerprint(
                returnType = "V",
                custom = { method, _ ->
                    val (objects, auxiliary) = method.parameterDescriptors().partition(String::isObjectDescriptor)
                    objects.size in 2..3 && auxiliary.all { it == "Z" }
                },
                filters = listOf(
                    instanceOf(mentionType),
                    instanceOf(urlEntityFields.type),
                    fieldAccess(opcode = Opcode.IGET_OBJECT, reference = urlEntityFields.expandedUrl),
                    uriParseCall(),
                    uriAuthorityCall(),
                    fieldAccess(opcode = Opcode.IGET_OBJECT, reference = urlEntityFields.url),
                ),
            ).requireSingle("text-entity navigation")
            val urlPicker = resolveUrlPickerMatch(textEntityNavigation.originalClassDef.type)
            val postLinkClick = Fingerprint(
                returnType = "V",
                custom = { method, _ ->
                    val parameters = method.parameterDescriptors()
                    postModels.contextualPostDescriptor in parameters &&
                        parameters.all { it.isObjectDescriptor() || it == "Z" }
                },
                filters = listOf(
                    fieldAccess(opcode = Opcode.IGET_OBJECT, reference = urlEntityFields.expandedUrl),
                    uriParseCall(),
                    uriAuthorityCall(),
                    fieldAccess(opcode = Opcode.IGET_OBJECT, reference = urlEntityFields.url),
                    methodCall(opcode = Opcode.INVOKE_INTERFACE, name = "getId", parameters = emptyList(), returnType = "L"),
                    fieldAccess(opcode = Opcode.IGET_WIDE, type = "J"),
                ),
            ).requireSingle("post link click handler")

            replaceUrlEntityFieldRead(postLinkClick, POST_URL_FIELD_FILTER_INDEX, urlEntityFields.expandedUrl, useCanonicalUrls)
            replaceUrlEntityFieldRead(textEntityNavigation, TEXT_ENTITY_URL_FIELD_FILTER_INDEX, urlEntityFields.expandedUrl, useCanonicalUrls)
            urlPicker.sites.sortedByDescending(InlinedUrlPickerSite::gateIndex).forEach { site ->
                patchInlinedUrlPickerSite(urlPicker.match.method, site, useCanonicalUrls)
            }
            patchProfileLinkValues(urlEntityFields, useCanonicalUrls)
            patchRichTextUrlDisplay(urlEntityFields, useCanonicalUrls)

            val cardUrlActionType = resolveCardUrlActionType()
            patchCardNavigation(cardUrlActionType, postModels.contextualPostDescriptor, useCanonicalUrls)
        }
    }

internal fun resolveUrlEntityFields(match: Match): UrlEntityFields {
    val owner = match.originalClassDef.type
    val instructions = match.originalMethod.implementation?.instructions?.toList()
        ?: throw PatchException("URL entity toString method has no implementation")
    listOf(
        "UrlEntity(displayUrl=",
        ", expandedUrl=",
        ", url=",
    ).forEach { label ->
        requireExactlyOne(
            "URL entity toString label '$label'",
            instructions.filter { instruction ->
                instruction.getReference<StringReference>()?.string == label
            },
        )
    }

    // Kotlin's data-class formatting contract consumes these properties in declaration order.
    // Unlike constructor null-check parameter names, these reads survive both compiler lowerings.
    val orderedReads = instructions.mapNotNull { instruction ->
        if (instruction.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
        instruction.getReference<FieldReference>()?.takeIf { field ->
            field.definingClass == owner && field.type == STRING_DESCRIPTOR
        }
    }
    if (orderedReads.size != 3 || orderedReads.distinctBy(FieldReference::toString).size != 3) {
        throw PatchException(
            "Expected three distinct ordered URL entity String reads in toString, found " +
                orderedReads.joinToString(),
        )
    }

    val declaredStringFields = match.originalClassDef.fields.filter { field ->
        field.type == STRING_DESCRIPTOR && !AccessFlags.STATIC.isSet(field.accessFlags)
    }
    if (declaredStringFields.size != 3) {
        throw PatchException(
            "Expected exactly three URL entity instance String fields, found " +
                declaredStringFields.joinToString(),
        )
    }
    val fields = listOf("displayUrl", "expandedUrl", "url").mapIndexed { index, label ->
        val read = orderedReads[index]
        requireExactlyOne(
            "URL entity $label field declaration",
            declaredStringFields.filter { field -> field.toString() == read.toString() },
        )
    }
    val (displayUrl, expandedUrl, url) = fields

    return UrlEntityFields(
        type = owner,
        displayUrl = displayUrl,
        expandedUrl = expandedUrl,
        url = url,
    )
}

private fun resolveUrlPickerMatch(navigationOwner: String): UrlPickerMatch {
    val inlined = Fingerprint(
        definingClass = navigationOwner,
        returnType = "V",
        filters = listOf(uriParseCall(), uriAuthorityCall()),
    ).scopedMatchAllOrNull().orEmpty().distinctBy { it.originalMethod.toString() }
        .mapNotNull { match ->
            match.originalMethod.resolveInlinedUrlPickerSites(navigationOwner)
                .takeIf { sites -> sites.size == 2 }
                ?.let { sites -> UrlPickerMatch(match, sites) }
        }
    return requireExactlyOne("inlined URL picker", inlined) { it.match.originalMethod.toString() }
}

private fun Method.resolveInlinedUrlPickerSites(owner: String): List<InlinedUrlPickerSite> {
    val instructions = implementation?.instructions?.toList() ?: return emptyList()
    val offsets = IntArray(instructions.size)
    val indexByOffset = mutableMapOf<Int, Int>()
    var codeOffset = 0
    instructions.forEachIndexed { i, insn ->
        offsets[i] = codeOffset
        indexByOffset[codeOffset] = i
        codeOffset += insn.codeUnits
    }
    fun branchTarget(i: Int): Int? = (instructions.getOrNull(i) as? OffsetInstruction)?.let {
        indexByOffset[offsets[i] + it.codeOffset]
    }
    val leaders = mutableSetOf(0)
    instructions.forEachIndexed { i, insn ->
        branchTarget(i)?.let(leaders::add)
        if (insn.opcode in BASIC_BLOCK_BOUNDARY_OPCODES && i + 1 < instructions.size) leaders += i + 1
    }
    fun blockStart(i: Int): Int {
        var s = i
        while (s > 0 && s !in leaders) s--
        return s
    }
    return instructions.indices.mapNotNull { parseIndex ->
        resolveInlinedUrlPickerSite(instructions, parseIndex, owner, ::blockStart, ::branchTarget)
    }.distinctBy(InlinedUrlPickerSite::gateIndex)
}

private fun resolveInlinedUrlPickerSite(
    instructions: List<Instruction>,
    parseIndex: Int,
    navigationOwner: String,
    blockStart: (Int) -> Int,
    branchTarget: (Int) -> Int?,
): InlinedUrlPickerSite? {
    val parse = instructions[parseIndex]
    val parseRef = parse.getReference<MethodReference>() ?: return null
    val normalizedRegister = parse.registersUsed.singleOrNull() ?: return null
    if (parse.opcode != Opcode.INVOKE_STATIC ||
        parseRef.definingClass != URI || parseRef.name != "parse" ||
        parseRef.parameterTypes.map(CharSequence::toString) != listOf(STRING_DESCRIPTOR) ||
        parseRef.returnType != URI
    ) return null
    val parseResult = instructions.getOrNull(parseIndex + 1) as? OneRegisterInstruction ?: return null
    if (instructions[parseIndex + 1].opcode != Opcode.MOVE_RESULT_OBJECT) return null
    val authorityCall = instructions.getOrNull(parseIndex + 2) ?: return null
    val authorityReference = authorityCall.getReference<MethodReference>() ?: return null
    if (
        authorityCall.opcode != Opcode.INVOKE_VIRTUAL ||
        authorityReference.definingClass != URI ||
        authorityReference.name != "getAuthority" ||
        authorityReference.parameterTypes.isNotEmpty() ||
        authorityReference.returnType != STRING_DESCRIPTOR ||
        authorityCall.registersUsed != listOf(parseResult.registerA)
    ) return null
    val authorityCallIndex = parseIndex + 2

    val normalization = requireAtMostOne(
        "inlined URL picker normalization",
        (blockStart(parseIndex) until parseIndex).mapNotNull { index ->
            val instruction = instructions[index]
            val reference = instruction.getReference<MethodReference>() ?: return@mapNotNull null
            val result = instructions.getOrNull(index + 1) as? OneRegisterInstruction
            if (
                instruction.opcode != Opcode.INVOKE_STATIC ||
                reference.definingClass != navigationOwner ||
                reference.parameterTypes.map(CharSequence::toString) != listOf(STRING_DESCRIPTOR) ||
                reference.returnType != STRING_DESCRIPTOR ||
                instruction.registersUsed.size != 1 ||
                instructions.getOrNull(index + 1)?.opcode != Opcode.MOVE_RESULT_OBJECT ||
                result?.registerA != normalizedRegister
            ) return@mapNotNull null
            index to instruction.registersUsed.single()
        },
    ) ?: return null
    val (normalizationIndex, expandedRegister) = normalization

    val normalizationBlockStart = blockStart(normalizationIndex)
    val gateIndex = requireAtMostOne(
        "inlined URL picker expanded-URL null gate",
        instructions.indices.filter { index ->
            val branch = instructions[index] as? OneRegisterInstruction
            instructions[index].opcode == Opcode.IF_EQZ &&
                branch?.registerA == expandedRegister &&
                (index + 1 == normalizationBlockStart || branchTarget(index) == normalizationBlockStart)
        },
    ) ?: return null
    val continuationIndex = branchTarget(gateIndex) ?: return null
    if (continuationIndex <= parseIndex || continuationIndex >= instructions.size) return null

    val stringReads = (blockStart(gateIndex) until gateIndex).mapNotNull { index ->
        val instruction = instructions[index]
        val read = instruction as? TwoRegisterInstruction ?: return@mapNotNull null
        val field = instruction.getReference<FieldReference>() ?: return@mapNotNull null
        if (instruction.opcode != Opcode.IGET_OBJECT || field.type != STRING_DESCRIPTOR) return@mapNotNull null
        Triple(index, read, field)
    }
    val expandedRead = requireAtMostOne(
        "inlined URL picker expanded-URL field read",
        stringReads.filter { (_, read, _) -> read.registerA == expandedRegister },
    ) ?: return null
    val baseRead = requireAtMostOne(
        "inlined URL picker base-URL field read",
        stringReads.filter { (_, read, field) ->
            read.registerA != expandedRegister &&
                read.registerB == expandedRead.second.registerB &&
                field.definingClass == expandedRead.third.definingClass
        },
    ) ?: return null
    if (baseRead.third.toString() == expandedRead.third.toString()) return null
    val selectedRegister = baseRead.second.registerA

    requireAtMostOne(
        "inlined URL picker URL-entity cast",
        (blockStart(baseRead.first) until baseRead.first).filter { index ->
            val cast = instructions[index] as? OneRegisterInstruction
            instructions[index].opcode == Opcode.CHECK_CAST &&
                cast?.registerA == baseRead.second.registerB &&
                instructions[index].getReference<TypeReference>()?.type == baseRead.third.definingClass
        },
    ) ?: return null
    val provesBaseNonNull = (expandedRead.first + 1 until gateIndex).any { index ->
        val instruction = instructions[index]
        val reference = instruction.getReference<MethodReference>() ?: return@any false
        val arguments = instruction.registersUsed
        (instruction.opcode == Opcode.INVOKE_VIRTUAL &&
            reference.definingClass == "Ljava/lang/Object;" &&
            reference.name == "getClass" &&
            arguments == listOf(selectedRegister)) ||
            (instruction.opcode == Opcode.INVOKE_STATIC &&
                reference.parameterTypes.indices.any { parameter ->
                    reference.parameterTypes[parameter].toString() == "Ljava/lang/Object;" &&
                        instruction.argumentRegister(reference, parameter) == selectedRegister
                })
    }
    if (!provesBaseNonNull) return null

    val policyBranchIndex = requireAtMostOne(
        "inlined URL picker authority-policy branch",
        (authorityCallIndex + 1 until continuationIndex).filter { index ->
            val branch = instructions[index] as? OneRegisterInstruction
            instructions[index].opcode == Opcode.IF_EQZ &&
                branch != null &&
                branchTarget(index) == continuationIndex
        },
    ) ?: return null
    requireAtMostOne(
        "inlined URL picker canonical-URL selection",
        (policyBranchIndex + 1 until continuationIndex).filter { index ->
            val selection = instructions[index] as? TwoRegisterInstruction ?: return@filter false
            instructions[index].opcode in
                setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16) &&
                selection.registerA == selectedRegister &&
                selection.registerB == normalizedRegister
        },
    ) ?: return null

    val consumer = instructions[continuationIndex]
    val consumerReference = consumer.getReference<MethodReference>() ?: return null
    if (
        consumer.opcode != Opcode.INVOKE_STATIC ||
        consumerReference.definingClass != navigationOwner ||
        consumerReference.returnType != STRING_DESCRIPTOR ||
        consumerReference.parameterTypes.indices.none { parameter ->
            consumerReference.parameterTypes[parameter].toString() == STRING_DESCRIPTOR &&
                consumer.argumentRegister(consumerReference, parameter) == selectedRegister
        }
    ) return null

    return InlinedUrlPickerSite(gateIndex, selectedRegister, expandedRegister, continuationIndex)
}

private val BASIC_BLOCK_BOUNDARY_OPCODES =
    setOf(
        Opcode.GOTO,
        Opcode.GOTO_16,
        Opcode.GOTO_32,
        Opcode.IF_EQ,
        Opcode.IF_NE,
        Opcode.IF_LT,
        Opcode.IF_GE,
        Opcode.IF_GT,
        Opcode.IF_LE,
        Opcode.IF_EQZ,
        Opcode.IF_NEZ,
        Opcode.IF_LTZ,
        Opcode.IF_GEZ,
        Opcode.IF_GTZ,
        Opcode.IF_LEZ,
        Opcode.PACKED_SWITCH,
        Opcode.SPARSE_SWITCH,
        Opcode.RETURN_VOID,
        Opcode.RETURN,
        Opcode.RETURN_WIDE,
        Opcode.RETURN_OBJECT,
        Opcode.THROW,
    )

private fun uriParseCall() =
    methodCall(
        opcode = Opcode.INVOKE_STATIC,
        definingClass = URI,
        name = "parse",
        parameters = listOf(STRING_DESCRIPTOR),
        returnType = URI,
    )

private fun uriAuthorityCall(
    location: InstructionLocation = InstructionLocation.MatchAfterAnywhere(),
) =
    methodCall(
        opcode = Opcode.INVOKE_VIRTUAL,
        definingClass = URI,
        name = "getAuthority",
        parameters = emptyList(),
        returnType = STRING_DESCRIPTOR,
        location = location,
    )

private fun replaceUrlEntityFieldRead(
    match: Match,
    filterIndex: Int,
    replacement: FieldReference,
    setting: ToggleSettingDefinition,
) {
    val method = match.method
    val fieldReadIndex = match.instructionMatches[filterIndex].index
    val fieldRead =
        method.instructions[fieldReadIndex] as? TwoRegisterInstruction
            ?: throw PatchException(
                "Expected an encoded URL-entity field read at instruction $fieldReadIndex",
            )
    if (fieldRead.opcode != Opcode.IGET_OBJECT) {
        throw PatchException(
            "Expected an iget-object URL-entity field read at instruction $fieldReadIndex",
        )
    }

    val originalField = fieldRead.getReference<FieldReference>()
        ?: throw PatchException(
            "URL-entity field read at instruction $fieldReadIndex has no field reference",
        )
    if (originalField == replacement) {
        throw PatchException(
            "URL-entity field read at instruction $fieldReadIndex already uses the replacement field",
        )
    }
    // The entry instruction is kept as the setting-off path and the hook jumps past it, so it
    // needs an instruction behind it to land on.
    if (fieldReadIndex + 1 !in method.instructions.indices) {
        throw PatchException(
            "URL-entity field read at instruction $fieldReadIndex has no continuation",
        )
    }
    // const-string, invoke-static and if-eqz all support byte-addressable registers, which avoids
    // rejecting valid high-register Compose methods under register pressure. The field access
    // itself keeps its original four-bit operands.
    method.insertHook(
        index = fieldReadIndex,
        excludedRegisters = listOf(fieldRead.registerA, fieldRead.registerB),
        // The old patch replaced the read with the setting check, so every path that used to
        // reach the read - the branches labelled on it included - has to run the check first.
        relocateBranchTargets = true,
    ) {
        val settingRegister = scratchRegister(RegisterLimit.BYTE)
        constString(settingRegister, setting.id)
        invokeStatic(methodReference(SETTINGS_GET_BOOLEAN_DESCRIPTOR), settingRegister)
        moveResult(settingRegister, "Z")
        ifEqz(settingRegister, Target.Original)
        iget(fieldRead.registerA, fieldRead.registerB, replacement)
        goto(Target.AfterOriginal(1))
    }
}

private fun patchInlinedUrlPickerSite(
    method: MutableMethod,
    site: InlinedUrlPickerSite,
    setting: ToggleSettingDefinition,
) {
    if (site.selectedRegister !in 0..15 || site.expandedRegister !in 0..15) {
        throw PatchException(
            "Inlined canonical URL picker requires four-bit registers: " +
                "selected=v${site.selectedRegister}, expanded=v${site.expandedRegister}",
        )
    }
    // The gate is the original instruction at the hook index, so it has to exist.
    if (site.gateIndex !in method.instructions.indices) {
        throw PatchException("Inlined URL picker has no expanded-URL gate")
    }
    val settingRead =
        setting.injectRead(
            method = method,
            index = site.gateIndex,
            excludedRegisters = listOf(site.selectedRegister, site.expandedRegister),
            registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
        )
    // The setting read was inserted in front of the gate, so the gate is the original instruction
    // at the hook index and the URL consumer keeps its old distance behind the gate. Both old
    // labels targeted instructions the hook does not move, so incoming labels stay where they are.
    val continuationOffset = site.continuationIndex - site.gateIndex
    method.insertHook(
        index = settingRead.nextIndex,
        relocateBranchTargets = false,
    ) {
        ifEqz(settingRead.register, Target.Original)
        ifEqz(site.expandedRegister, Target.Original)
        move(site.selectedRegister, site.expandedRegister, OBJECT_DESCRIPTOR)
        goto(Target.AfterOriginal(continuationOffset))
    }
}

private fun patchProfileLinkValues(
    urlEntityFields: UrlEntityFields,
    setting: ToggleSettingDefinition,
) {
    val match =
        Fingerprint(
            // The profile-link builder is an R8-merged class whose owner moved from
            // `Lcom/x/media/imageloader/telemetry` (through 12.28) to `Lcom/x/media/playback`
            // (12.29), so the owner is not a stable scope. Anchor on the `(Object) -> Object`
            // shape, the URL-entity field pair, and the profile-header model construction.
            returnType = OBJECT_DESCRIPTOR,
            parameters = listOf(OBJECT_DESCRIPTOR),
            filters = listOf(
                fieldAccess(
                    opcode = Opcode.IGET_OBJECT,
                    reference = urlEntityFields.displayUrl,
                ),
                fieldAccess(
                    opcode = Opcode.IGET_OBJECT,
                    reference = urlEntityFields.url,
                ),
                // The URL entity values feed a profile header entry.
                newInstance("L"),
            ),
        ).requireSingle("profile link values")

    // The injected branch widens each matched read; patch the later read first so the earlier
    // match index remains valid.
    replaceUrlEntityFieldRead(
        match,
        PROFILE_LINK_OPEN_URL_FIELD_FILTER_INDEX,
        urlEntityFields.expandedUrl,
        setting,
    )
    replaceUrlEntityFieldRead(
        match,
        PROFILE_LINK_DISPLAY_URL_FIELD_FILTER_INDEX,
        urlEntityFields.expandedUrl,
        setting,
    )
}

private fun patchRichTextUrlDisplay(
    urlEntityFields: UrlEntityFields,
    setting: ToggleSettingDefinition,
) {
    val match =
        Fingerprint(
            // The rich-text renderer is a composable; other display-URL readers format plain text.
            custom = { method, _ -> COMPOSER_DESCRIPTOR in method.parameterDescriptors() },
            filters = listOf(
                instanceOf(urlEntityFields.type),
                checkCast(urlEntityFields.type),
                fieldAccess(
                    opcode = Opcode.IGET_OBJECT,
                    reference = urlEntityFields.displayUrl,
                ),
            ),
        ).requireSingle("rich-text URL display")

    replaceUrlEntityFieldRead(
        match,
        RICH_TEXT_DISPLAY_URL_FIELD_FILTER_INDEX,
        urlEntityFields.expandedUrl,
        setting,
    )
}

private fun resolveCardUrlActionType(): String =
    cardUrlActionModelFingerprint.requireSingle("card URL action model")
        .originalClassDef.type

private fun patchCardUrl(
    match: Match,
    insertionIndex: Int,
    postRegister: Int,
    urlRegister: Int,
    setting: ToggleSettingDefinition,
) {
    if (postRegister !in 0..15 || urlRegister !in 0..15) {
        throw PatchException(
            "Card canonical URL resolver requires four-bit registers: " +
                "post=v$postRegister, url=v$urlRegister",
        )
    }

    val method = match.method
    // The card navigation call that consumes the URL is the original instruction at the hook index.
    if (insertionIndex !in method.instructions.indices) {
        throw PatchException("Card URL resolver has no continuation instruction")
    }
    val settingRead =
        setting.injectRead(
            method = method,
            index = insertionIndex,
            excludedRegisters = listOf(postRegister, urlRegister),
            registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
        )
    // The old insertion left incoming labels on the result handling, so a path that branched
    // straight to it kept skipping the resolver.
    method.insertHook(
        index = settingRead.nextIndex,
        relocateBranchTargets = false,
    ) {
        ifEqz(settingRead.register, Target.Original)
        invokeStatic(methodReference(CANONICAL_URL_RESOLVE_METHOD), postRegister, urlRegister)
        moveResult(urlRegister, STRING_DESCRIPTOR)
    }
}

private fun patchCardNavigation(
    cardUrlActionType: String,
    contextualPostType: String,
    setting: ToggleSettingDefinition,
) {
    // The URL handed to the card navigation call is the card URL field read directly, because the
    // getter is inlined into the callback. The tail anchors keep the match on the card path even
    // when the callback contains other navigation calls.
    // The navigation helper's arity is not an invariant: 12.34 added a boolean argument to it
    // (`navigation/kd;->a(String, L, Z)`). The URL-as-first-argument contract is checked by
    // verifyCardNavigationConsumes, so the parameter list is left unconstrained here.
    val tailFilters =
        listOf(
            methodCall(
                opcode = Opcode.INVOKE_STATIC,
                returnType = STRING_DESCRIPTOR,
            ),
            methodCall(
                opcode = Opcode.INVOKE_INTERFACE,
                name = "getId",
                parameters = emptyList(),
                returnType = "L",
            ),
            fieldAccess(opcode = Opcode.IGET_WIDE, type = "J"),
            methodCall(
                parameters = listOf(STRING_DESCRIPTOR, "J", "L", STRING_DESCRIPTOR),
                returnType = "L",
            ),
        )
    val inlinedMatches =
        Fingerprint(
            parameters = listOf("Ljava/lang/Object;"),
            returnType = "Ljava/lang/Object;",
            filters =
                listOf(
                    instanceOf(cardUrlActionType),
                    fieldAccess(opcode = Opcode.IGET_OBJECT, type = STRING_DESCRIPTOR),
                ) + tailFilters,
        ).scopedMatchAllOrNull().orEmpty()
    val match = requireExactlyOne(
        "inlined card navigation callback",
        inlinedMatches.distinctBy { it.originalMethod.toString() },
    ) { it.originalMethod.toString() }
    val instructions = match.originalMethod.implementation?.instructions?.toList()
        ?: throw PatchException("Card navigation callback has no implementation")
    val read = instructions.getOrNull(match.instructionMatches[1].index)
        ?: throw PatchException("Card URL field read is missing")
    val field = read.getReference<FieldReference>()
    if (read.opcode != Opcode.IGET_OBJECT ||
        field?.definingClass != cardUrlActionType ||
        field.type != STRING_DESCRIPTOR
    ) {
        throw PatchException("Card URL field read is not the card URL field: $read")
    }
    val urlRegister = (read as? TwoRegisterInstruction)?.registerA
        ?: throw PatchException("Card URL field read has no destination register")
    val navigationIndex = match.instructionMatches[2].index
    val navigationCall = instructions[navigationIndex]
    val consumed = navigationCall.getReference<MethodReference>()?.let { reference ->
        navigationCall.argumentRegister(reference, reference.parameterTypes.indexOfFirst { it.toString() == STRING_DESCRIPTOR })
    }
    if (consumed != urlRegister) {
        throw PatchException("Card navigation call consumes v$consumed; expected the URL register v$urlRegister")
    }
    val postRegister = resolveContextualPostRegister(
        match.originalMethod,
        navigationIndex + 1,
        match.instructionMatches[3].index,
        contextualPostType,
    )
    patchCardUrl(match, navigationIndex, postRegister, urlRegister, setting)
}

private fun resolveContextualPostRegister(
    method: Method,
    afterIndex: Int,
    getIdIndex: Int,
    contextualPostType: String,
): Int {
    val instructions = method.instructions.toList()
    val getId = instructions.getOrNull(getIdIndex)
        ?: throw PatchException("Card navigation getId call is missing")
    val getIdReceiver = requireExactlyOne(
        "card navigation getId receiver register",
        getId.registersUsed,
    )
    val candidates = (afterIndex until getIdIndex).mapNotNull { index ->
        val instruction = instructions[index]
        val read = instruction as? TwoRegisterInstruction ?: return@mapNotNull null
        val field = instruction.getReference<FieldReference>() ?: return@mapNotNull null
        read.registerB.takeIf {
            instruction.opcode == Opcode.IGET_OBJECT &&
                read.registerA == getIdReceiver &&
                field.definingClass == contextualPostType &&
                field.type.startsWith("L")
        }
    }.distinct()
    return requireExactlyOne("card navigation contextual-post source", candidates)
}
