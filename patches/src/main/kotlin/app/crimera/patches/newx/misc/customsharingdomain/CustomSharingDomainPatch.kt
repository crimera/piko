package app.crimera.patches.newx.misc.customsharingdomain

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXTextInput
import app.crimera.patches.settings.InputKind
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.bytecode.Block
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAllOrNull
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.Match
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.instanceOf
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.numberOfParameterRegisters
import app.morphe.patcher.util.registersUsed
import app.morphe.util.cloneMutable
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val SHARE_URL_RESOLVER_DESCRIPTOR =
    "Lapp/morphe/extension/newx/misc/ShareUrlResolver;"
private const val REWRITE_SHARED_URL_METHOD =
    "$SHARE_URL_RESOLVER_DESCRIPTOR->rewriteSharedUrl(Ljava/lang/String;)Ljava/lang/String;"
private const val REWRITE_PROFILE_URL_METHOD =
    "$SHARE_URL_RESOLVER_DESCRIPTOR->rewriteProfileUrl(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/String;"
private const val CUSTOM_DOMAIN_VALIDATOR_DESCRIPTOR =
    "Lapp/morphe/extension/newx/misc/CustomSharingDomainValidator;"
private const val SHARE_SHEET_DESCRIPTOR_PREFIX = "Lcom/x/dms/components/sharesheet/"
private const val SHARE_IMPL_DESCRIPTOR_PREFIX = "Lcom/x/share/impl/"
private const val SHARE_API_I_DESCRIPTOR = "Lcom/x/share/api/i;"
private const val NAVIGATION_DESCRIPTOR_PREFIX = "Lcom/x/navigation/"
private const val PROFILE_MODEL_DESCRIPTOR_PREFIX = "Lcom/x/models/profile/"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val SHARE_STATUS_URL_PREFIX = "https://x.com/i/status/"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val INTENT_DESCRIPTOR = "Landroid/content/Intent;"
private const val SEND_ACTION = "android.intent.action.SEND"
private const val EXTRA_TEXT = "android.intent.extra.TEXT"
private const val SHARE_ATTRIBUTION_QUERY_PARAMETER = "s="

private data class ShareIntentCallSite(
    val instructionIndex: Int,
    val urlRegister: Int,
)

private object ShareSheetUrlConstructorFingerprint : Fingerprint(
    definingClass = SHARE_SHEET_DESCRIPTOR_PREFIX,
    returnType = "V",
    filters = listOf(string(SHARE_STATUS_URL_PREFIX)),
)

private object MovedShareIntentBuilderFingerprint : Fingerprint(
    parameters = listOf(STRING_DESCRIPTOR, STRING_DESCRIPTOR),
    returnType = INTENT_DESCRIPTOR,
    filters = listOf(
        string(SEND_ACTION),
        methodCall(
            definingClass = INTENT_DESCRIPTOR,
            name = "<init>",
            parameters = listOf(STRING_DESCRIPTOR),
            location = MatchAfterImmediately(),
        ),
        string(EXTRA_TEXT),
        methodCall(
            definingClass = INTENT_DESCRIPTOR,
            name = "putExtra",
            parameters = listOf(STRING_DESCRIPTOR, STRING_DESCRIPTOR),
            location = MatchAfterImmediately(),
        ),
    ),
)

/** Appends the source code to an X URL. Hooking its result also covers direct share paths that
 * construct an Intent without passing through the common share-Intent builder. */
private object ShareAttributionUrlBuilderFingerprint : Fingerprint(
    returnType = STRING_DESCRIPTOR,
    parameters = listOf(STRING_DESCRIPTOR, "L"),
    filters = listOf(
        // Attribution source code.
        methodCall(name = "getCode", parameters = emptyList(), returnType = STRING_DESCRIPTOR),
        opcode(Opcode.MOVE_RESULT_OBJECT, location = MatchAfterImmediately()),
        string(SHARE_ATTRIBUTION_QUERY_PARAMETER),
        // Concatenates the URL, separator, query parameter and source code.
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            returnType = STRING_DESCRIPTOR,
            location = MatchAfterImmediately(),
        ),
        opcode(Opcode.MOVE_RESULT_OBJECT, location = MatchAfterImmediately()),
        opcode(Opcode.RETURN_OBJECT, location = MatchAfterImmediately()),
    ),
    custom = { method, _ -> AccessFlags.STATIC.isSet(method.accessFlags) },
)

/** Post share Intent builder owning status URL construction (12.28+ static helper). */
private object ShareImplIntentBuilderFingerprint : Fingerprint(
    definingClass = SHARE_IMPL_DESCRIPTOR_PREFIX,
    parameters = listOf(SHARE_API_I_DESCRIPTOR),
    returnType = INTENT_DESCRIPTOR,
    filters = listOf(string(SHARE_STATUS_URL_PREFIX)),
)

/** URL getter used by post-detail navigation and quote/interactor links. */
private object PostNavigationUrlFingerprint : Fingerprint(
    definingClass = NAVIGATION_DESCRIPTOR_PREFIX,
    parameters = emptyList(),
    returnType = STRING_DESCRIPTOR,
    filters = listOf(
        string(SHARE_STATUS_URL_PREFIX),
        // Builds the returned URL from the status URL prefix.
        methodCall(returnType = STRING_DESCRIPTOR),
        opcode(Opcode.MOVE_RESULT_OBJECT, location = MatchAfterImmediately()),
        opcode(Opcode.RETURN_OBJECT, location = MatchAfterImmediately()),
    ),
)

/** Profile URL route whose model carries the account ID alongside its mutable handle. */
private object ProfileNavigationUrlFingerprint : Fingerprint(
    definingClass = NAVIGATION_DESCRIPTOR_PREFIX,
    parameters = emptyList(),
    returnType = STRING_DESCRIPTOR,
    filters = listOf(
        // Normalized profile model consumed by the profile variant branches.
        methodCall(returnType = PROFILE_MODEL_DESCRIPTOR_PREFIX),
        opcode(Opcode.MOVE_RESULT_OBJECT, location = MatchAfterImmediately()),
        instanceOf(PROFILE_MODEL_DESCRIPTOR_PREFIX),
        string("https://x.com/"),
    ),
)

private object ProfileUserStringFingerprint : Fingerprint(
    definingClass = "Lcom/x/models/",
    parameters = emptyList(),
    returnType = STRING_DESCRIPTOR,
    filters = listOf(string("ProfileUser(id=")),
)

private object ProfileShareUrlFingerprint : Fingerprint(
    definingClass = "Lcom/x/share/api/",
    parameters = emptyList(),
    returnType = STRING_DESCRIPTOR,
    filters = listOf(string("https://x.com/")),
)

private data class ProfileModelResult(
    val resultIndex: Int,
    val register: Int,
)

/** Finds the normalized profile object consumed by the route's profile-variant branches. */
private fun Method.profileModelResults(): List<ProfileModelResult> {
    val methodInstructions = implementation?.instructions?.toList() ?: return emptyList()
    return methodInstructions.mapIndexedNotNull { index, instruction ->
        val reference = instruction.getReference<MethodReference>() ?: return@mapIndexedNotNull null
        if (!reference.returnType.startsWith(PROFILE_MODEL_DESCRIPTOR_PREFIX)) {
            return@mapIndexedNotNull null
        }

        val resultIndex = index + 1
        val resultInstruction = methodInstructions.getOrNull(resultIndex)
        if (resultInstruction?.opcode != Opcode.MOVE_RESULT_OBJECT) return@mapIndexedNotNull null
        val resultRegister = (resultInstruction as? OneRegisterInstruction)?.registerA
            ?: return@mapIndexedNotNull null
        val consumedAsProfile = methodInstructions.drop(resultIndex + 1).any { candidate ->
            val type = candidate.getReference<TypeReference>()?.type
                ?: return@any false
            if (!type.startsWith(PROFILE_MODEL_DESCRIPTOR_PREFIX)) return@any false

            when (candidate.opcode) {
                Opcode.INSTANCE_OF ->
                    (candidate as? TwoRegisterInstruction)?.registerB == resultRegister
                Opcode.CHECK_CAST ->
                    (candidate as? OneRegisterInstruction)?.registerA == resultRegister
                else -> false
            }
        }
        if (consumedAsProfile) ProfileModelResult(resultIndex, resultRegister) else null
    }
}

@Suppress("unused")
internal val newXSharedUrlRewritePatch =
    patch {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXExtensionPatch)

        execute {
            hookShareSheetPostUrls()
            hookShareIntentBuilder()
            hookShareAttributionUrlBuilder()
            hookPostNavigationUrls()
            hookProfileNavigationUrls()
            hookProfileShareUrl()
        }
    }

@Suppress("unused")
val newXCustomSharingDomainPatch =
    patch(
        name = "NewX: Custom sharing domain",
        description = "Allows for using domains like fxtwitter when sharing tweets/posts.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        newXTextInput(
            id = "newx.content.custom_sharing_domain",
            category = Categories.LINKS,
            strings = settingStrings("piko_newx_custom_sharing_domain_title", summary = "piko_newx_custom_sharing_domain_summary"),
            order = 500,
            defaultValue = "",
            inputKind = InputKind.URI,
            validatorClassDescriptor = CUSTOM_DOMAIN_VALIDATOR_DESCRIPTOR,
        )

        dependsOn(newXSharedUrlRewritePatch)
    }

private fun Fingerprint.requireSingleMatch(label: String): Match {
    return requireExactlyOne(
        label = label,
        candidates = scopedMatchAllOrNull().orEmpty(),
    )
}

private fun hookShareSheetPostUrls() {
    val method =
        ShareSheetUrlConstructorFingerprint
            .requireSingleMatch("NewX share-sheet URL constructor")
            .method
    hookShareSheetUrlConstructor(method)
}

private fun hookShareIntentBuilder() {
    val helperMethod = MovedShareIntentBuilderFingerprint.requireSingleMatch("NewX share Intent builder variant").method
    val newOwner = ShareImplIntentBuilderFingerprint.requireSingleMatch("NewX share Intent owner")
    hookHelperCallSites(newOwner.method.definingClass, helperMethod)
}

private fun hookShareAttributionUrlBuilder() {
    ShareAttributionUrlBuilderFingerprint
        .requireSingleMatch("NewX share attribution URL builder")
        .method
        .rewriteSingleReturnedUrl("attribution URL", relocateBranchTargets = true)
}

private fun MutableMethod.rewriteSingleReturnedUrl(
    label: String,
    relocateBranchTargets: Boolean,
) {
    val returnIndex = requireExactlyOne(
        "returned $label in $this",
        instructions.mapIndexedNotNull { index, instruction ->
            index.takeIf { instruction.opcode == Opcode.RETURN_OBJECT }
        },
    )
    val returnRegister = (instructions[returnIndex] as? OneRegisterInstruction)?.registerA
        ?: throw PatchException("Expected one returned $label register in $this")
    insertHook(index = returnIndex, relocateBranchTargets = relocateBranchTargets) {
        rewriteSharedUrl(returnRegister)
    }
}

private fun hookHelperCallSites(shareClassDescriptor: String, helperMethod: MutableMethod) {
    val shareClass = classDefByOrNull(shareClassDescriptor)
        ?: throw PatchException("NewX share implementation class is missing: $shareClassDescriptor")
    val methodsWithCalls = shareClass.methods.mapNotNull { method ->
        val callSites = method.implementation?.instructions?.mapIndexedNotNull { index, instruction ->
            if (instruction.opcode != Opcode.INVOKE_STATIC &&
                instruction.opcode != Opcode.INVOKE_STATIC_RANGE
            ) return@mapIndexedNotNull null
            val reference = instruction.getReference<MethodReference>() ?: return@mapIndexedNotNull null
            if (!reference.matches(helperMethod)) return@mapIndexedNotNull null
            val urlRegister = instruction.registersUsed.firstOrNull()
                ?: throw PatchException("NewX share Intent call has no URL argument: $method")
            ShareIntentCallSite(index, urlRegister)
        }.orEmpty()
        if (callSites.isEmpty()) return@mapNotNull null
        val mutableMethod = method as? MutableMethod
            ?: throw PatchException("NewX share Intent call method is not mutable: $method")
        mutableMethod to callSites
    }
    if (methodsWithCalls.isEmpty()) {
        throw PatchException("NewX moved share Intent helper has no share implementation call sites")
    }
    methodsWithCalls.forEach { (method, callSites) ->
        callSites.asReversed().forEach { callSite ->
            method.addSharedUrlRewrite(callSite.instructionIndex, callSite.urlRegister)
        }
    }
}

private fun hookPostNavigationUrls() {
    val matches = PostNavigationUrlFingerprint.scopedMatchAllOrNull().orEmpty()
    if (matches.size != 2) {
        throw PatchException(
            "Expected two NewX post navigation URL getters, found ${matches.size}: " +
                matches.joinToString { it.originalMethod.toString() },
        )
    }
    matches.forEach { it.method.rewriteSingleReturnedUrl("URL", relocateBranchTargets = false) }
}

private fun hookProfileUrlWithSnapshot(
    match: Match,
    label: String,
    rejectTargetedReturns: Boolean,
    findSnapshotSite: (MutableMethod) -> Pair<Int, Int>,
) {
    val original = match.method
    val impl = original.implementation ?: throw PatchException("$label has no implementation: $original")
    if (original.numberOfParameterRegisters == 0) {
        throw PatchException("$label has no instance receiver: $original")
    }
    val snapshotRegister = impl.registerCount
    val method = original.cloneMutable(additionalRegisters = original.numberOfParameterRegisters + 1)
    val expandedImpl = method.implementation ?: throw PatchException("Expanded $label has no implementation: $original")
    val firstParameterRegister = expandedImpl.registerCount - method.numberOfParameterRegisters
    if (snapshotRegister !in 0 until firstParameterRegister) {
        throw PatchException("NewX profile snapshot register v$snapshotRegister is not a local in $method")
    }
    val (saveIndex, sourceRegister) = findSnapshotSite(method)
    val branchTargets = method.instructions.branchTargetIndices()
    if (saveIndex in branchTargets) {
        throw PatchException("$label snapshot has an incoming branch at $method instruction $saveIndex")
    }
    val returnIndices = method.instructions.mapIndexedNotNull { index, instruction ->
        index.takeIf { instruction.opcode == Opcode.RETURN_OBJECT }
    }
    if (returnIndices.isEmpty()) throw PatchException("$label has no object return: $method")
    if (rejectTargetedReturns && returnIndices.any { it in branchTargets }) {
        throw PatchException("$label has branch-targeted returns that cannot be rewritten in $method")
    }
    if (!rejectTargetedReturns && returnIndices.singleOrNull()?.let { it !in branchTargets } != true) {
        throw PatchException("$label must have one untargeted return: $method")
    }
    returnIndices.asReversed().forEach { returnIndex ->
        val returnRegister = (method.instructions[returnIndex] as? OneRegisterInstruction)?.registerA
            ?: throw PatchException("Expected a one-register profile URL return in $method")
        method.insertHook(
            index = returnIndex,
            excludedRegisters = listOf(returnRegister, snapshotRegister),
            relocateBranchTargets = false,
        ) {
            invokeStatic(methodReference(REWRITE_PROFILE_URL_METHOD), returnRegister, snapshotRegister)
            moveResult(returnRegister, STRING_DESCRIPTOR)
        }
    }
    method.insertHook(index = saveIndex, relocateBranchTargets = false) {
        move(snapshotRegister, sourceRegister, OBJECT_DESCRIPTOR)
    }
    match.classDef.methods.remove(original)
    match.classDef.methods.add(method)
}

private fun hookProfileShareUrl() {
    val profileType = ProfileUserStringFingerprint.requireSingleMatch("NewX profile user model").originalMethod.definingClass
    val match = requireExactlyOne(
        "NewX profile share URL getter",
        ProfileShareUrlFingerprint.scopedMatchAllOrNull().orEmpty().filter {
            it.originalMethod.profileShareModelReads(profileType).size == 1
        },
    )
    hookProfileUrlWithSnapshot(match, "NewX profile share URL getter", rejectTargetedReturns = false) { method ->
        val (readIndex, readReg) = requireExactlyOne(
            "NewX profile share model read in $method",
            method.profileShareModelReads(profileType),
        )
        (readIndex + 1) to readReg
    }
}

private fun Method.profileShareModelReads(profileType: String): List<Pair<Int, Int>> {
    val code = implementation?.instructions?.toList() ?: return emptyList()
    return code.mapIndexedNotNull { index, instruction ->
        if (instruction.opcode != Opcode.IGET_OBJECT) return@mapIndexedNotNull null
        val field = instruction.getReference<FieldReference>() ?: return@mapIndexedNotNull null
        val read = instruction as? TwoRegisterInstruction ?: return@mapIndexedNotNull null
        if (field.definingClass != definingClass || field.type != profileType) return@mapIndexedNotNull null
        val next = code.getOrNull(index + 1) as? TwoRegisterInstruction ?: return@mapIndexedNotNull null
        val nextField = code[index + 1].getReference<FieldReference>() ?: return@mapIndexedNotNull null
        if (code[index + 1].opcode != Opcode.IGET_OBJECT || next.registerB != read.registerA ||
            nextField.definingClass != profileType || nextField.type != STRING_DESCRIPTOR
        ) return@mapIndexedNotNull null
        index to read.registerA
    }
}

private fun hookProfileNavigationUrls() {
    val match = ProfileNavigationUrlFingerprint.requireSingleMatch("NewX profile navigation URL getter")
    hookProfileUrlWithSnapshot(match, "NewX profile navigation URL getter", rejectTargetedReturns = true) { method ->
        val profileResult = requireExactlyOne("normalized profile model in $method", method.profileModelResults())
        (profileResult.resultIndex + 1) to profileResult.register
    }
}

private fun hookShareSheetUrlConstructor(method: MutableMethod) {
    val statusResultIndex = requireExactlyOne(
        "status URL result in NewX share-sheet constructor $method",
        method.findStatusUrlResultIndices(),
    )
    val fieldStoreIndex = requireExactlyOne(
        "final share URL field store in NewX share-sheet constructor $method",
        method.instructions.mapIndexedNotNull { index, instruction ->
            if (index <= statusResultIndex || instruction.opcode != Opcode.IPUT_OBJECT) return@mapIndexedNotNull null
            val field = instruction.getReference<FieldReference>() ?: return@mapIndexedNotNull null
            index.takeIf { field.definingClass == method.definingClass && field.type == STRING_DESCRIPTOR }
        },
    )
    val valueRegister = (method.instructions[fieldStoreIndex] as? TwoRegisterInstruction)?.registerA
        ?: throw PatchException("Expected a two-register share URL field store in $method")
    method.addSharedUrlRewriteAtControlFlowLabel(fieldStoreIndex, valueRegister)
}

private fun List<Instruction>.instructionOffsets(): Pair<IntArray, Map<Int, Int>> {
    val offsets = IntArray(size)
    val indexByOffset = mutableMapOf<Int, Int>()
    var codeOffset = 0
    forEachIndexed { index, instruction ->
        offsets[index] = codeOffset
        indexByOffset[codeOffset] = index
        codeOffset += instruction.codeUnits
    }
    return offsets to indexByOffset
}

private fun MutableMethod.findStatusUrlResultIndices(): List<Int> {
    val methodInstructions = instructions
    val (offsets, indexByOffset) = methodInstructions.instructionOffsets()
    return methodInstructions.mapIndexedNotNull { index, instruction ->
        if (instruction.opcode != Opcode.CONST_STRING && instruction.opcode != Opcode.CONST_STRING_JUMBO) {
            return@mapIndexedNotNull null
        }
        val reference = instruction.getReference<StringReference>() ?: return@mapIndexedNotNull null
        if (reference.string != SHARE_STATUS_URL_PREFIX) return@mapIndexedNotNull null
        val markerRegister = (instruction as? OneRegisterInstruction)?.registerA
            ?: throw PatchException("Expected a one-register status URL prefix in $this at instruction $index")
        val successorIndex = index + 1
        val successor = methodInstructions.getOrNull(successorIndex)
            ?: throw PatchException("Expected status URL prefix to be followed by a static builder invoke in $this at instruction $index")
        val builderIndex = when (successor.opcode) {
            Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32 ->
                indexByOffset[offsets[successorIndex] + (successor as OffsetInstruction).codeOffset]
                    ?: throw PatchException("Expected status URL goto to resolve to a static builder invoke in $this at instruction $successorIndex")
            else -> successorIndex
        }
        val builder = methodInstructions.getOrNull(builderIndex)
        if (builder?.opcode != Opcode.INVOKE_STATIC && builder?.opcode != Opcode.INVOKE_STATIC_RANGE) {
            throw PatchException("Expected status URL prefix to be followed by a static builder invoke in $this at instruction $index")
        }
        if (markerRegister !in builder.registersUsed) {
            throw PatchException("Expected status URL builder to consume the prefix register in $this at instruction $builderIndex")
        }
        val resultIndex = builderIndex + 1
        if (methodInstructions.getOrNull(resultIndex)?.opcode != Opcode.MOVE_RESULT_OBJECT) {
            throw PatchException("Expected status URL builder to be followed by move-result-object in $this at instruction $builderIndex")
        }
        resultIndex
    }
}

private fun MethodReference.matches(method: MutableMethod): Boolean =
    definingClass == method.definingClass &&
        name == method.name &&
        returnType == method.returnType &&
        parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)

private fun List<Instruction>.branchTargetIndices(): Set<Int> {
    val (offsets, indexByOffset) = instructionOffsets()
    return mapIndexedNotNull { index, instruction ->
        val branch = instruction as? OffsetInstruction ?: return@mapIndexedNotNull null
        indexByOffset[offsets[index] + branch.codeOffset]
    }.toSet()
}

/**
 * Rewrites the URL held in [register] through the custom-domain resolver, in place.
 *
 * The API lowers the call to `invoke-static/range` by itself when [register] is above `v15`,
 * which is what the old hand written opcode choice did.
 */
private fun Block.rewriteSharedUrl(register: Int) {
    invokeStatic(methodReference(REWRITE_SHARED_URL_METHOD), register)
    moveResult(register, STRING_DESCRIPTOR)
}

/**
 * Rewrites the URL in front of [instructionIndex] keeping every incoming branch on the original
 * instruction, which is what the plain `addInstructions` this replaces did.
 */
private fun MutableMethod.addSharedUrlRewrite(instructionIndex: Int, register: Int) {
    insertHook(index = instructionIndex, relocateBranchTargets = false) { rewriteSharedUrl(register) }
}

/**
 * The field store is the merge point of every URL branch, and those branches have to run the
 * rewrite, so their labels must move onto the injected block. The typed hook's relocation left a
 * label unplaced on 12.28.0-prod.01 (see docs/newx-typed-api-port.md), so this one site keeps the
 * library helper that is proven in production until that is fixed.
 */
private fun MutableMethod.addSharedUrlRewriteAtControlFlowLabel(instructionIndex: Int, register: Int) {
    addInstructionsAtControlFlowLabel(
        instructionIndex,
        rewriteSharedUrlInstructions(register),
    )
}

private fun rewriteSharedUrlInstructions(register: Int): String =
    """
        invoke-static {v$register}, $REWRITE_SHARED_URL_METHOD
        move-result-object v$register
    """.trimIndent()
