package app.crimera.patches.newx.models

import app.crimera.patches.common.ApkScoped
import app.crimera.patches.common.OBJECT_MOVE_OPCODES
import app.morphe.patcher.patch.classDefByOrNull
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.isAssignableTo
import app.crimera.patches.common.scopedMatchAll
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
private const val COMPOSE_MODIFIER_DESCRIPTOR = "Landroidx/compose/ui/Modifier;"
private const val ITERABLE_DESCRIPTOR = "Ljava/lang/Iterable;"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val ITERATOR_DESCRIPTOR = "Ljava/util/Iterator;"
private const val ARRAY_LIST_DESCRIPTOR = "Ljava/util/ArrayList;"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"

/**
 * Base post models: labels that are present whether or not the release keeps media or
 * action-entry facts. Media and action labels are resolved only by the narrower resolvers
 * that actually consume them.
 */
private object ContextualPostModelFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(
        string("ContextualPost(canonicalPost="),
        string(", quotedPost="),
    ),
)

private object CanonicalPostModelFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("CanonicalPost(id=")),
)

// Current NewX releases retain the count field while obfuscating the model owner and action type.
private object InlineActionEntryModelWithCountFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(
        string("InlineActionEntry(actionType="),
        string(", count="),
        string(", isEnabled="),
    ),
)

private object InlineImageMediaModelFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("MediaContentImage(mediaId=")),
)

private object InlineGifMediaModelFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("MediaContentGif(mediaId=")),
)

private object InlineVideoMediaModelFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("MediaContentVideo(mediaId=")),
)

private object InlineMediaVariantModelFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("MediaVariant(url=")),
)

internal data class ResolvedNewXPostModels(
    val contextualPostDescriptor: String,
    val contextualCanonicalPostField: FieldReference,
    val contextualQuotedPostField: FieldReference,
    val contextualRepostedPostField: FieldReference,
    val repostedCanonicalPostField: FieldReference,
    val canonicalPostDescriptor: String,
)

internal data class ResolvedNewXPostMediaModels(
    val postModels: ResolvedNewXPostModels,
    val contextualTweetInterstitialField: FieldReference,
    val contextualMediaVisibilityResultsField: FieldReference,
    val canonicalPostMediaField: FieldReference,
)

internal data class ResolvedNewXInlineActionModels(
    val inlineActionEntryDescriptor: String,
    val inlineActionTypeField: FieldReference,
    val inlineActionEnabledField: FieldReference,
    val postActionTypeDescriptor: String,
)

internal data class ResolvedNewXInlineActionBarModels(
    val canonicalPostInlineActionEntryField: FieldReference,
    val inlineActionBarDescriptor: String,
    val inlineActionStateBuilder: MethodReference,
)

internal data class ResolvedNewXInlineDownloadModels(
    val inlineActionEntryConstructor: MethodReference,
    val twitterShareActionField: FieldReference,
)

internal data class ResolvedNewXInlineMediaModels(
    val imageMediaDescriptor: String,
    val imageUrlField: FieldReference,
    val gifMediaDescriptor: String,
    val gifVariantsField: FieldReference,
    val videoMediaDescriptor: String,
    val videoVariantsField: FieldReference,
    val variantDescriptor: String,
    val variantUrlField: FieldReference,
    val variantContentTypeField: FieldReference,
)

/**
 * Handles for the shared inline-action-bar layout lambda. The injected download action reuses the
 * TwitterShare carrier for its icon/click semantics, but this release's layout switch does not map
 * TwitterShare to a native kind and classifies it as Countless, which reserves a wider slot. The
 * patch identity-gates the injected action immediately before the kind model is built and rewrites
 * only its kind to IconOnly.
 */
internal data class ResolvedNewXInlineActionKindOverride(
    val layoutLambda: MethodReference,
    val kindModelConstructor: MethodReference,
    val iconOnlyField: FieldReference,
)

/**
 * Immutable handles for the shared post-model fingerprints. Feature resolvers derive their own
 * fields from these handles so media/action requirements do not become core-post requirements.
 */
private data class ResolvedNewXPostModelAnchors(
    val contextualPostDescriptor: String,
    val contextualPostToStringMethod: MethodReference,
    val canonicalPostDescriptor: String,
    val canonicalPostToStringMethod: MethodReference,
)

private class PostModelResolutionState {
    private val postModelAnchors by lazy(::resolvePostModelAnchors)
    private val postModels by lazy(::resolvePostModels)
    private val postMediaModels by lazy { resolvePostMediaModels(postModels) }
    private val inlineActionModels by lazy(::resolveInlineActionModels)
    private val inlineActionBarModels by lazy { resolveInlineActionBarModels(postModels) }
    private val inlineDownloadModels by lazy { resolveInlineDownloadModels(inlineActionModels) }
    private val compositionMediaModels by lazy(::resolveNewXInlineMediaModels)
    private val inlineActionKindOverride by lazy { resolveInlineActionKindOverride(inlineActionModels) }

    fun postModelAnchors(): ResolvedNewXPostModelAnchors = postModelAnchors
    fun postModels(): ResolvedNewXPostModels = postModels
    fun postMediaModels(): ResolvedNewXPostMediaModels = postMediaModels
    fun inlineActionModels(): ResolvedNewXInlineActionModels = inlineActionModels
    fun inlineActionBarModels(): ResolvedNewXInlineActionBarModels = inlineActionBarModels
    fun inlineDownloadModels(): ResolvedNewXInlineDownloadModels = inlineDownloadModels
    fun compositionMediaModels(): ResolvedNewXInlineMediaModels = compositionMediaModels
    fun inlineActionKindOverride(): ResolvedNewXInlineActionKindOverride = inlineActionKindOverride
}

private val postModelResolutionStates = ApkScoped(::PostModelResolutionState)

internal val newXPostModelResolutionPatch =
    patch(default = false) {
        execute {
            resolvedNewXPostModels()
        }
    }

internal val newXPostMediaModelResolutionPatch =
    patch(default = false) {
        dependsOn(newXPostModelResolutionPatch)

        execute {
            resolvedNewXPostMediaModels()
        }
    }

internal val newXInlineActionModelResolutionPatch =
    patch(default = false) {
        execute {
            resolvedNewXInlineActionModels()
        }
    }

internal val newXInlineActionBarModelResolutionPatch =
    patch(default = false) {
        dependsOn(newXPostModelResolutionPatch)

        execute {
            resolvedNewXInlineActionBarModels()
        }
    }

internal val newXInlineDownloadModelResolutionPatch =
    patch(default = false) {
        dependsOn(newXInlineActionModelResolutionPatch)

        execute {
            resolvedNewXInlineDownloadModels()
        }
    }

private fun postModelResolutionState(): PostModelResolutionState = postModelResolutionStates.get()

private fun resolvedNewXPostModelAnchors(): ResolvedNewXPostModelAnchors =
    postModelResolutionState().postModelAnchors()

internal fun resolvedNewXPostModels(): ResolvedNewXPostModels =
    postModelResolutionState().postModels()

internal fun resolvedNewXPostMediaModels(): ResolvedNewXPostMediaModels =
    postModelResolutionState().postMediaModels()

internal fun resolvedNewXInlineActionModels(): ResolvedNewXInlineActionModels =
    postModelResolutionState().inlineActionModels()

internal fun resolvedNewXInlineActionBarModels(): ResolvedNewXInlineActionBarModels =
    postModelResolutionState().inlineActionBarModels()

internal fun resolvedNewXInlineDownloadModels(): ResolvedNewXInlineDownloadModels =
    postModelResolutionState().inlineDownloadModels()

internal fun resolvedNewXInlineMediaModels(): ResolvedNewXInlineMediaModels =
    postModelResolutionState().compositionMediaModels()

internal fun resolvedNewXInlineActionKindOverride(): ResolvedNewXInlineActionKindOverride =
    postModelResolutionState().inlineActionKindOverride()

/**
 * Semantic match for the NewX inline-action entry renderer. Never match this composable by an
 * exact parameter list: R8 repackages the owner (alpha.04 hides it under a
 * firebase/crashlytics namespace) and Compose inserts auxiliary params between releases
 * (Haze blur effect in alpha.01, an extra boolean in alpha.04). Invariants: void renderer,
 * first param is the entry model, Modifier and Composer present, trailing change-flags int.
 * Callers add the entry field-read filters and assert single cardinality.
 */
internal fun Method.isInlineActionEntryRenderer(entryDescriptor: String): Boolean {
    if (returnType != "V") return false
    val params = parameterTypes.map(CharSequence::toString)
    if (params.firstOrNull() != entryDescriptor) return false
    if (params.lastOrNull() != "I") return false
    if (COMPOSER_DESCRIPTOR !in params) return false
    if (COMPOSE_MODIFIER_DESCRIPTOR !in params) return false
    return true
}

/**
 * Slot of the first parameter with the given descriptor, counting wide (J/D) params as two
 * slots. For static methods the slot equals the p-register index.
 */
internal fun Method.firstParameterSlot(descriptor: String): Int {
    var slot = 0
    for (type in parameterTypes.map(CharSequence::toString)) {
        if (type == descriptor) return slot
        slot += if (type == "J" || type == "D") 2 else 1
    }
    throw PatchException("NewX renderer has no $descriptor parameter: $this")
}

private fun resolvePostModelAnchors(): ResolvedNewXPostModelAnchors {
    val contextualPostMatch = ContextualPostModelFingerprint.requireSingle("contextual post model")
    val canonicalPostMatch = CanonicalPostModelFingerprint.requireSingle("canonical post model")
    return ResolvedNewXPostModelAnchors(
        contextualPostDescriptor = contextualPostMatch.originalClassDef.type,
        contextualPostToStringMethod = contextualPostMatch.originalMethod,
        canonicalPostDescriptor = canonicalPostMatch.originalClassDef.type,
        canonicalPostToStringMethod = canonicalPostMatch.originalMethod,
    )
}

private fun resolvePostModels(): ResolvedNewXPostModels {
    val anchors = resolvedNewXPostModelAnchors()
    val contextualPostClass = classDefByOrNull(anchors.contextualPostDescriptor)
        ?: throw PatchException(
            "NewX contextual-post class was not found: ${anchors.contextualPostDescriptor}",
        )
    val canonicalPostDescriptor = anchors.canonicalPostDescriptor
    val contextualCanonicalPostField = contextualPostClass.fields.singleOrNull { field ->
        !AccessFlags.STATIC.isSet(field.accessFlags) && field.type == canonicalPostDescriptor
    } ?: throw PatchException(
        "Expected one NewX contextual canonical-post field in " +
            contextualPostClass,
    )
    val contextualPostMethod = anchors.contextualPostToStringMethod.resolveCurrentMethod(
        "contextual post toString",
    )
    val contextualQuotedPostReference =
        contextualPostMethod.fieldForToStringLabel(", quotedPost=")
    val contextualQuotedPostField = contextualPostClass.fields.singleOrNull { field ->
        field.toString() == contextualQuotedPostReference.toString()
    } ?: throw PatchException(
        "NewX contextual quoted-post field was not found in $contextualPostClass",
    )
    if (AccessFlags.STATIC.isSet(contextualQuotedPostField.accessFlags)) {
        throw PatchException(
            "NewX contextual quoted-post field is static: $contextualQuotedPostField",
        )
    }
    val contextualRepostedPostReference =
        contextualPostMethod.fieldForToStringLabel(", rePostedPost=")
    val contextualRepostedPostField = contextualPostClass.fields.singleOrNull { field ->
        field.toString() == contextualRepostedPostReference.toString()
    } ?: throw PatchException(
        "NewX contextual reposted-post field was not found in $contextualPostClass",
    )
    if (AccessFlags.STATIC.isSet(contextualRepostedPostField.accessFlags)) {
        throw PatchException(
            "NewX contextual reposted-post field is static: $contextualRepostedPostField",
        )
    }
    val repostedPostClass = classDefByOrNull(contextualRepostedPostField.type)
        ?: throw PatchException(
            "NewX reposted-post class was not found: ${contextualRepostedPostField.type}",
        )
    val repostedCanonicalPostField = repostedPostClass.fields.singleOrNull { field ->
        !AccessFlags.STATIC.isSet(field.accessFlags) && field.type == canonicalPostDescriptor
    } ?: throw PatchException(
        "Expected one NewX reposted canonical-post field in $repostedPostClass",
    )

    return ResolvedNewXPostModels(
        contextualPostDescriptor = anchors.contextualPostDescriptor,
        contextualCanonicalPostField = contextualCanonicalPostField,
        contextualQuotedPostField = contextualQuotedPostField,
        contextualRepostedPostField = contextualRepostedPostField,
        repostedCanonicalPostField = repostedCanonicalPostField,
        canonicalPostDescriptor = canonicalPostDescriptor,
    )
}

private fun resolvePostMediaModels(postModels: ResolvedNewXPostModels): ResolvedNewXPostMediaModels {
    val anchors = resolvedNewXPostModelAnchors()
    val contextualPostMethod = anchors.contextualPostToStringMethod.resolveCurrentMethod(
        "contextual post toString",
    )
    val canonicalPostMethod = anchors.canonicalPostToStringMethod.resolveCurrentMethod(
        "canonical post toString",
    )

    return ResolvedNewXPostMediaModels(
        postModels = postModels,
        contextualTweetInterstitialField =
            contextualPostMethod.fieldForToStringLabel(", tweetInterstitial="),
        contextualMediaVisibilityResultsField =
            contextualPostMethod.fieldForToStringLabel(", mediaVisibilityResults="),
        canonicalPostMediaField = canonicalPostMethod.fieldForToStringLabel(", media="),
    )
}

private fun resolveInlineActionModels(): ResolvedNewXInlineActionModels {
    val inlineActionEntryMatch = requireExactlyOne(
        "NewX inline-action entry model",
        InlineActionEntryModelWithCountFingerprint.scopedMatchAll(),
    ) { it.originalMethod.toString() }
    val inlineActionEntryClass = inlineActionEntryMatch.originalClassDef
    val inlineActionTypeField =
        inlineActionEntryMatch.fieldForToStringLabel("InlineActionEntry(actionType=")
    val inlineActionEnabledField = inlineActionEntryMatch.fieldForBooleanToStringLabel(", isEnabled=")
    if (!inlineActionTypeField.type.startsWith("L")) {
        throw PatchException("NewX inline-action type field is not an object: $inlineActionTypeField")
    }

    return ResolvedNewXInlineActionModels(
        inlineActionEntryDescriptor = inlineActionEntryClass.type,
        inlineActionTypeField = inlineActionTypeField,
        inlineActionEnabledField = inlineActionEnabledField,
        postActionTypeDescriptor = inlineActionTypeField.type,
    )
}

private fun resolveInlineActionBarModels(
    postModels: ResolvedNewXPostModels,
): ResolvedNewXInlineActionBarModels {
    val anchors = resolvedNewXPostModelAnchors()
    val inlineActionModels = resolvedNewXInlineActionModels()
    val canonicalPostClass = classDefByOrNull(postModels.canonicalPostDescriptor)
        ?: throw PatchException(
            "NewX canonical-post class was not found: ${postModels.canonicalPostDescriptor}",
        )
    val canonicalPostInterfaceDescriptor = canonicalPostClass.interfaces.singleOrNull()
        ?: throw PatchException(
            "Expected one NewX canonical-post interface in $canonicalPostClass: " +
                canonicalPostClass.interfaces.joinToString(),
        )
    val canonicalPostInlineActionEntryField = anchors.canonicalPostToStringMethod
        .resolveCurrentMethod("canonical post toString")
        .fieldForToStringLabel(", inlineActionEntry=")
    if (!canonicalPostInlineActionEntryField.type.startsWith("L")) {
        throw PatchException(
            "NewX canonical-post inline-action field is not an object collection: " +
                canonicalPostInlineActionEntryField,
        )
    }
    val inlineActionBarMatch = Fingerprint(
        filters = listOf(
            methodCall(
                definingClass = canonicalPostInterfaceDescriptor,
                parameters = emptyList(),
                returnType = canonicalPostInlineActionEntryField.type,
            ),
            methodCall(smali = "Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z"),
        ),
        custom = { method, _ ->
            method.parameterTypes.firstOrNull()?.toString() == COMPOSER_DESCRIPTOR &&
                method.parameterTypes.drop(1).all { it.toString() == "I" } &&
                method.hasInlineActionCollectionResultFlow(
                    definingClass = canonicalPostInterfaceDescriptor,
                    collectionType = canonicalPostInlineActionEntryField.type,
                    elementType = inlineActionModels.inlineActionEntryDescriptor,
                )
        },
    ).requireSingle("inline action state builder")

    return ResolvedNewXInlineActionBarModels(
        canonicalPostInlineActionEntryField = canonicalPostInlineActionEntryField,
        inlineActionBarDescriptor = inlineActionBarMatch.originalClassDef.type,
        inlineActionStateBuilder = inlineActionBarMatch.originalMethod,
    )
}

/**
 * The canonical-post accessor returns a collection of inline-action entries. The presenter
 * iterates that collection, casts each element to the resolved model, optionally maps it through
 * a copy/factory method, and adds the resulting entry to an ArrayList.
 */
private fun Method.hasInlineActionCollectionResultFlow(
    definingClass: String,
    collectionType: String,
    elementType: String,
): Boolean {
    val methodInstructions = implementation?.instructions?.toList() ?: return false

    fun moveResultObjectRegister(index: Int): Int? {
        val moveResult = methodInstructions.getOrNull(index + 1) ?: return null
        if (moveResult.opcode != Opcode.MOVE_RESULT_OBJECT) return null
        return (moveResult as? OneRegisterInstruction)?.registerA
    }

    fun singleFlowCall(
        startIndex: Int,
        initialRegister: Int,
        matches: (MethodReference) -> Boolean,
    ): Pair<Int, Int>? {
        val aliases = linkedSetOf(initialRegister)
        var hit: Pair<Int, Int>? = null
        for (index in startIndex until methodInstructions.size) {
            val instruction = methodInstructions[index]
            val reference = instruction.getReference<MethodReference>()
            if (reference != null && matches(reference) && instruction.registersUsed.firstOrNull() in aliases) {
                val result = moveResultObjectRegister(index) ?: continue
                if (hit != null) return null
                hit = index to result
            }
            updateObjectAliases(instruction, aliases)
        }
        return hit
    }

    val accessorCalls = methodInstructions.mapIndexedNotNull { index, instruction ->
        val reference = instruction.getReference<MethodReference>() ?: return@mapIndexedNotNull null
        if (reference.definingClass != definingClass ||
            reference.parameterTypes.isNotEmpty() ||
            reference.returnType != collectionType
        ) return@mapIndexedNotNull null
        moveResultObjectRegister(index)?.let { index to it }
    }
    if (accessorCalls.size != 1) return false

    val (accessorIndex, collectionResultRegister) = accessorCalls.single()
    val (iteratorIndex, iteratorResultRegister) = singleFlowCall(accessorIndex + 2, collectionResultRegister) { ref ->
        ref.definingClass == ITERABLE_DESCRIPTOR && ref.name == "iterator" &&
            ref.parameterTypes.isEmpty() && ref.returnType == ITERATOR_DESCRIPTOR
    } ?: return false
    val (nextIndex, nextResultRegister) = singleFlowCall(iteratorIndex + 2, iteratorResultRegister) { ref ->
        ref.definingClass == ITERATOR_DESCRIPTOR && ref.name == "next" &&
            ref.parameterTypes.isEmpty() && ref.returnType == OBJECT_DESCRIPTOR
    } ?: return false

    val elementRegisters = linkedSetOf(nextResultRegister)
    val elementCastIndices = mutableListOf<Pair<Int, Int>>()
    for (index in nextIndex + 2 until methodInstructions.size) {
        val instruction = methodInstructions[index]
        if (instruction.opcode == Opcode.CHECK_CAST) {
            val castRegister = (instruction as? OneRegisterInstruction)?.registerA
            val castType = instruction.getReference<TypeReference>()?.type
            if (castRegister in elementRegisters && castType == elementType) {
                castRegister?.let { elementCastIndices += index to it }
            }
        }
        updateObjectAliases(instruction, elementRegisters)
    }
    if (elementCastIndices.size != 1) return false

    val (elementCastIndex, elementRegister) = elementCastIndices.single()
    val valueRegisters = linkedSetOf(elementRegister)
    val replacementRegisters = mutableSetOf<Int>()
    val pendingEntryResults = mutableMapOf<Int, Int>()
    val consumerIndices = mutableListOf<Int>()
    for (index in elementCastIndex + 1 until methodInstructions.size) {
        val instruction = methodInstructions[index]
        val reference = instruction.getReference<MethodReference>()
        val arguments = instruction.registersUsed

        if (reference != null &&
            reference.definingClass == ARRAY_LIST_DESCRIPTOR &&
            reference.name == "add" &&
            reference.parameterTypes.map(CharSequence::toString) == listOf(OBJECT_DESCRIPTOR) &&
            reference.returnType == "Z" &&
            arguments.size == 2 &&
            arguments[1] in valueRegisters
        ) {
            consumerIndices += index
        }

        if (reference != null && reference.returnType == elementType && arguments.any { it in valueRegisters }) {
            moveResultObjectRegister(index)?.let { resultRegister ->
                pendingEntryResults[index + 1] = resultRegister
            }
        }

        if (instruction.opcode == Opcode.MOVE_RESULT_OBJECT) {
            val resultRegister = (instruction as? OneRegisterInstruction)?.registerA
            if (resultRegister != null) {
                valueRegisters.remove(resultRegister)
                replacementRegisters.remove(resultRegister)
                if (pendingEntryResults.remove(index) == resultRegister) {
                    valueRegisters += resultRegister
                }
            }
        } else if (instruction.opcode == Opcode.NEW_INSTANCE &&
            instruction.getReference<TypeReference>()?.type == elementType
        ) {
            // 12.52+ builds the Dislike replacement entry in a scratch register and then moves it
            // into the element register; only that move keeps the replacement in the value flow.
            (instruction as? OneRegisterInstruction)?.registerA
                ?.takeIf { it !in valueRegisters }
                ?.let(replacementRegisters::add)
        } else if (instruction.opcode in OBJECT_MOVE_OPCODES &&
            (instruction as TwoRegisterInstruction).registerB in replacementRegisters &&
            instruction.registerA in valueRegisters
        ) {
            replacementRegisters.remove(instruction.registerB)
        } else {
            updateObjectAliases(instruction, valueRegisters)
            if (instruction.opcode.setsRegister()) {
                (instruction as? OneRegisterInstruction)?.registerA?.let { dest ->
                    replacementRegisters.remove(dest)
                    if (instruction.opcode.setsWideRegister()) replacementRegisters.remove(dest + 1)
                }
            }
        }
    }
    return consumerIndices.size == 1
}

private fun updateObjectAliases(
    instruction: Instruction,
    registers: MutableSet<Int>,
) {
    when {
        instruction.opcode in OBJECT_MOVE_OPCODES -> {
            val move = instruction as? TwoRegisterInstruction ?: return
            registers.remove(move.registerA)
            if (move.registerB in registers) registers += move.registerA
        }
        instruction.opcode == Opcode.MOVE_RESULT_OBJECT -> {
            (instruction as? OneRegisterInstruction)?.registerA?.let(registers::remove)
        }
    }
}

private fun resolveInlineDownloadModels(
    entryModels: ResolvedNewXInlineActionModels,
): ResolvedNewXInlineDownloadModels {
    val inlineActionEntryClass = classDefByOrNull(entryModels.inlineActionEntryDescriptor)
        ?: throw PatchException(
            "NewX inline action entry class was not found: ${entryModels.inlineActionEntryDescriptor}",
        )
    val inlineActionEntryConstructor = inlineActionEntryClass.methods.singleOrNull { method ->
        method.name == "<init>" &&
            method.parameterTypes.map(CharSequence::toString) ==
            listOf(entryModels.postActionTypeDescriptor, "Ljava/lang/Long;", "Z") &&
            method.returnType == "V"
    } ?: throw PatchException(
        "Expected one NewX inline-action constructor in $inlineActionEntryClass",
    )
    val actionTypeClass = classDefByOrNull(entryModels.postActionTypeDescriptor)
        ?: throw PatchException(
            "NewX post action type class was not found: ${entryModels.postActionTypeDescriptor}",
        )
    val twitterShareActionField = actionTypeClass.fields.singleOrNull { field ->
        AccessFlags.STATIC.isSet(field.accessFlags) &&
            field.type == entryModels.postActionTypeDescriptor &&
            field.name == "TwitterShare"
    } ?: throw PatchException(
        "Expected one NewX TwitterShare action constant in $actionTypeClass",
    )

    return ResolvedNewXInlineDownloadModels(
        inlineActionEntryConstructor = inlineActionEntryConstructor,
        twitterShareActionField = twitterShareActionField,
    )
}

private fun resolveNewXInlineMediaModels(): ResolvedNewXInlineMediaModels {
    val imageMatch = requireExactlyOne(
        "NewX inline image media model",
        InlineImageMediaModelFingerprint.scopedMatchAll(),
    )
    val gifMatch = requireExactlyOne(
        "NewX inline GIF media model",
        InlineGifMediaModelFingerprint.scopedMatchAll(),
    )
    val videoMatch = requireExactlyOne(
        "NewX inline video media model",
        InlineVideoMediaModelFingerprint.scopedMatchAll(),
    )
    val variantMatch = requireExactlyOne(
        "NewX inline media variant model",
        InlineMediaVariantModelFingerprint.scopedMatchAll(),
    )

    val imageDescriptor = imageMatch.originalClassDef.type
    val gifDescriptor = gifMatch.originalClassDef.type
    val videoDescriptor = videoMatch.originalClassDef.type
    val variantDescriptor = variantMatch.originalClassDef.type
    val imageUrlField = imageMatch.fieldForToStringLabel(", imageUrl=")
    val videoVariantsField = videoMatch.fieldForToStringLabel(", variants=")
    val gifVariantsField = gifMatch.originalMethod.fieldForOutlinedToStringLabel(", variants=")
    val variantUrlField = variantMatch.fieldForToStringLabel("MediaVariant(url=")
    val variantContentTypeField = variantMatch.originalMethod.fieldForOutlinedToStringLabel(", contentType=")

    requireInlineMediaField(imageDescriptor, imageUrlField, "image URL", STRING_DESCRIPTOR)
    requireInlineMediaField(gifDescriptor, gifVariantsField, "GIF variants")
    requireInlineMediaField(videoDescriptor, videoVariantsField, "video variants")
    requireInlineMediaField(variantDescriptor, variantUrlField, "variant URL", STRING_DESCRIPTOR)
    requireInlineMediaField(variantDescriptor, variantContentTypeField, "variant content type", STRING_DESCRIPTOR)
    if (!isAssignableTo(gifVariantsField.type, LIST_DESCRIPTOR)) {
        throw PatchException("NewX inline GIF variants are not a List: $gifVariantsField")
    }
    if (!isAssignableTo(videoVariantsField.type, LIST_DESCRIPTOR)) {
        throw PatchException("NewX inline video variants are not a List: $videoVariantsField")
    }

    return ResolvedNewXInlineMediaModels(
        imageMediaDescriptor = imageDescriptor,
        imageUrlField = imageUrlField,
        gifMediaDescriptor = gifDescriptor,
        gifVariantsField = gifVariantsField,
        videoMediaDescriptor = videoDescriptor,
        videoVariantsField = videoVariantsField,
        variantDescriptor = variantDescriptor,
        variantUrlField = variantUrlField,
        variantContentTypeField = variantContentTypeField,
    )
}

private fun requireInlineMediaField(
    modelDescriptor: String,
    field: FieldReference,
    semanticName: String,
    expectedType: String? = null,
) {
    if (expectedType != null && field.type != expectedType) {
        throw PatchException("NewX inline $semanticName field has type ${field.type}: $field")
    }
    if (!isAssignableTo(modelDescriptor, field.definingClass)) {
        throw PatchException(
            "NewX inline $semanticName field owner ${field.definingClass} is outside " +
                "$modelDescriptor hierarchy",
        )
    }
    val declaringClass = classDefByOrNull(field.definingClass)
        ?: throw PatchException("NewX inline $semanticName field owner was not found: $field")
    val declaration = declaringClass.fields.singleOrNull { it.toString() == field.toString() }
        ?: throw PatchException("NewX inline $semanticName field declaration was not found: $field")
    if (AccessFlags.STATIC.isSet(declaration.accessFlags)) {
        throw PatchException("NewX inline $semanticName field is static: $field")
    }
    mutableClassDefBy(field.definingClass).requirePublicFields(listOf(field))
}

private fun resolveInlineActionKindOverride(
    entryModels: ResolvedNewXInlineActionModels,
): ResolvedNewXInlineActionKindOverride {
    val layoutLambda = requireExactlyOne(
        "NewX inline-action kind layout lambda",
        Fingerprint(
            name = "invoke",
            returnType = OBJECT_DESCRIPTOR,
            filters = listOf(
                fieldAccess(
                    opcode = Opcode.IGET_OBJECT,
                    reference = entryModels.inlineActionTypeField,
                ),
            ),
        ).scopedMatchAll().map { it.originalMethod }.filter { method ->
            method.implementation?.instructions?.any { instruction ->
                isInlineActionKindModelConstructor(instruction) { descriptor ->
                    classDefByOrNull(descriptor)?.let { kindClass ->
                        AccessFlags.ENUM.isSet(kindClass.accessFlags) &&
                            kindClass.fields.any { it.name == "IconOnly" && it.type == descriptor }
                    } == true
                }
            } == true
        },
    )
    val kindConstructor = requireExactlyOne(
        "NewX inline-action kind model constructor",
        layoutLambda.implementation?.instructions?.toList().orEmpty().filter { instruction ->
            isInlineActionKindModelConstructor(instruction) { type ->
                classDefByOrNull(type)?.let { AccessFlags.ENUM.isSet(it.accessFlags) } == true
            }
        },
    ).getReference<MethodReference>()
        ?: throw PatchException("NewX inline-action kind model constructor has no reference")
    val kindEnumDescriptor = kindConstructor.parameterTypes.last().toString()
    val kindEnumClass = classDefByOrNull(kindEnumDescriptor)
        ?: throw PatchException("NewX inline-action kind enum was not found: $kindEnumDescriptor")
    val iconOnlyField = requireExactlyOne(
        "NewX inline-action IconOnly kind",
        kindEnumClass.fields.filter { field ->
            field.name == "IconOnly" &&
                field.type == kindEnumDescriptor &&
                AccessFlags.STATIC.isSet(field.accessFlags)
        },
    )
    return ResolvedNewXInlineActionKindOverride(
        layoutLambda = layoutLambda,
        kindModelConstructor = kindConstructor,
        iconOnlyField = iconOnlyField,
    )
}

/**
 * A kind model constructor takes exactly three parameters and its final parameter is the kind
 * enum.
 */
private fun isInlineActionKindModelConstructor(
    instruction: Instruction,
    isEnumType: (String) -> Boolean,
): Boolean {
    if (instruction.opcode != Opcode.INVOKE_DIRECT) return false
    val reference = instruction.getReference<MethodReference>() ?: return false
    if (reference.name != "<init>" || reference.parameterTypes.size != 3) return false
    val kindType = reference.parameterTypes.last().toString()
    return kindType != "J" && kindType != "D" && isEnumType(kindType)
}
