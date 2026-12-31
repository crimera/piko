package app.crimera.patches.newx.timeline.postfilter

import app.crimera.bytecode.Block
import app.crimera.bytecode.Target
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.models.ModelFieldAccessor
import app.crimera.patches.newx.models.ResolvedNewXPostModels
import app.crimera.patches.newx.models.fieldForOutlinedToStringLabel
import app.crimera.patches.newx.models.fieldForToStringLabel
import app.crimera.patches.newx.models.newXPostModelResolutionPatch
import app.crimera.patches.newx.models.newXTimelineModelAdapterPatch
import app.crimera.patches.newx.models.readModelAccessor
import app.crimera.patches.newx.models.replaceBridge
import app.crimera.patches.newx.models.requirePublicFields
import app.crimera.patches.newx.models.requireSingle
import app.crimera.patches.newx.models.resolveFieldAccessor
import app.crimera.patches.newx.models.resolvedNewXPostModels
import app.crimera.patches.newx.models.resolvedNewXTimelineModels
import app.crimera.patches.newx.utils.Constants.TIMELINE_FILTER_DESCRIPTOR
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.Match
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val INTEGER_DESCRIPTOR = "I"
private const val LONG_OBJECT_DESCRIPTOR = "Ljava/lang/Long;"
private const val OBJECT_TO_STRING_DESCRIPTOR = "Ljava/lang/Object;->toString()Ljava/lang/String;"

private const val NO_CONTEXTUAL_LABEL = "piko_newx_no_contextual_result"
private const val NULL_VALUE_LABEL = "piko_newx_null_value"

private object PostEntityListModelFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("PostEntityList(mentions=")),
)

private object MentionEntityModelFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("MentionEntity(userId=")),
)

private object MinimalUserModelFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("MinimalUser(id=")),
)

/** Post text/mention/author models resolved for the post-filter keyword bridges. */
private data class ResolvedPostTextModels(
    val postResultField: FieldReference,
    val contextualPostDescriptor: String,
    val contextualCanonicalPost: ModelFieldAccessor,
    val contextualQuotedPost: ModelFieldAccessor,
    val canonicalPostDescriptor: String,
    val repliedPostIdField: FieldReference,
    val entityListField: FieldReference,
    val mentionsField: FieldReference,
    val mentionDescriptor: String,
    val mentionStartIdxField: FieldReference,
    val mentionEndIdxField: FieldReference,
    val mentionScreenNameField: FieldReference,
    val authorField: FieldReference,
    val authorScreenNameGetter: MethodReference,
    val authorVerifiedTypeGetter: MethodReference,
    val authorIdGetter: MethodReference,
)

internal val newXTimelineTextModelAdapterPatch =
    patch(default = false) {
        dependsOn(newXTimelineModelAdapterPatch, newXPostModelResolutionPatch)

        execute {
            val timelineModels = resolvedNewXTimelineModels()
            val postModels = resolvedNewXPostModels()
            patchPostTextBridges(
                postDescriptor = timelineModels.postDescriptor,
                textGetter = timelineModels.postTextGetter,
                postTextModels = resolvePostTextModels(
                    postDescriptor = timelineModels.postDescriptor,
                    postResultField = timelineModels.postResultField,
                    postModels = postModels,
                ),
            )
        }
    }

private fun resolvePostTextModels(
    postDescriptor: String,
    postResultField: FieldReference,
    postModels: ResolvedNewXPostModels,
): ResolvedPostTextModels {
    val postClass = mutableClassDefBy(postDescriptor)
    val contextualPostClass = mutableClassDefBy(postModels.contextualPostDescriptor)
    val contextualCanonicalPostAccessor =
        contextualPostClass.resolveFieldAccessor(
            postModels.contextualCanonicalPostField,
            "contextual canonical post",
        )
    val contextualQuotedPostAccessor =
        contextualPostClass.resolveFieldAccessor(
            postModels.contextualQuotedPostField,
            "contextual quoted post",
        )
    postClass.requirePublicFields(listOf(postResultField))

    val canonicalPostDescriptor = postModels.canonicalPostDescriptor
    val canonicalPostClass = mutableClassDefBy(canonicalPostDescriptor)
    val canonicalToString = requireExactlyOne(
        "NewX canonical post toString",
        canonicalPostClass.methods.filter {
            it.name == "toString" && it.returnType == STRING_DESCRIPTOR && it.parameterTypes.isEmpty()
        },
    )
    val entityListField = canonicalToString.fieldForToStringLabel(", entityList=")
    val authorField = canonicalToString.fieldForToStringLabel(", author=")
    val repliedPostIdField = canonicalToString.fieldForToStringLabel(", repliedPostId=")
    repliedPostIdField.requireType(LONG_OBJECT_DESCRIPTOR, "canonical-post replied-post ID")
    canonicalPostClass.requirePublicFields(listOf(entityListField, authorField, repliedPostIdField))

    val entityListMatch = PostEntityListModelFingerprint.requireSingle("post-entity-list model")
    if (entityListMatch.originalClassDef.type != entityListField.type) {
        throw PatchException(
            "NewX canonical-post entity-list field does not point to the matched model: " +
                "field=$entityListField, model=${entityListMatch.originalClassDef.type}",
        )
    }
    val mentionsField = entityListMatch.originalMethod.fieldForOutlinedToStringLabel("PostEntityList(mentions=")
    mentionsField.requireType(LIST_DESCRIPTOR, "post-entity-list mentions")
    mutableClassDefBy(entityListField.type).requirePublicFields(listOf(mentionsField))

    val mentionMatch = MentionEntityModelFingerprint.requireSingle("mention-entity model")
    val mentionDescriptor = mentionMatch.originalClassDef.type
    val mentionStartIdxField = mentionMatch.fieldForToStringLabel(", startIdx=")
    val mentionEndIdxField = mentionMatch.originalMethod.fieldForOutlinedToStringLabel(", endIdx=")
    val mentionScreenNameField = mentionMatch.originalMethod.fieldForOutlinedToStringLabel(", screenName=")
    mentionStartIdxField.requireType(INTEGER_DESCRIPTOR, "mention start index")
    mentionEndIdxField.requireType(INTEGER_DESCRIPTOR, "mention end index")
    mentionScreenNameField.requireType(STRING_DESCRIPTOR, "mention screen name")
    mutableClassDefBy(mentionDescriptor).requirePublicFields(
        listOf(mentionStartIdxField, mentionEndIdxField, mentionScreenNameField),
    )

    val minimalUserMatch = MinimalUserModelFingerprint.requireSingle("minimal-user model")
    val authorScreenNameGetter =
        resolveAuthorFieldGetter(
            authorDescriptor = authorField.type,
            minimalUserMatch = minimalUserMatch,
            fieldLabel = ", screenName=",
            expectedType = STRING_DESCRIPTOR,
            semanticName = "screen-name",
        )
    val authorVerifiedTypeGetter =
        resolveAuthorFieldGetter(
            authorDescriptor = authorField.type,
            minimalUserMatch = minimalUserMatch,
            fieldLabel = ", verifiedType=",
            expectedType = null,
            semanticName = "verified-type",
        )
    val authorIdGetter =
        resolveAuthorMethodGetter(
            authorDescriptor = authorField.type,
            name = "getId",
            semanticName = "author ID",
        )

    return ResolvedPostTextModels(
        postResultField = postResultField,
        contextualPostDescriptor = postModels.contextualPostDescriptor,
        contextualCanonicalPost = contextualCanonicalPostAccessor,
        contextualQuotedPost = contextualQuotedPostAccessor,
        canonicalPostDescriptor = canonicalPostDescriptor,
        repliedPostIdField = repliedPostIdField,
        entityListField = entityListField,
        mentionsField = mentionsField,
        mentionDescriptor = mentionDescriptor,
        mentionStartIdxField = mentionStartIdxField,
        mentionEndIdxField = mentionEndIdxField,
        mentionScreenNameField = mentionScreenNameField,
        authorField = authorField,
        authorScreenNameGetter = authorScreenNameGetter,
        authorVerifiedTypeGetter = authorVerifiedTypeGetter,
        authorIdGetter = authorIdGetter,
    )
}

/**
 * Post-model text/mention/author bridges resolved from the minimal-user model and its direct
 * getters. Keep `isDirectFieldGetter` because `MinimalUser` getters use obfuscated names.
 */
private fun resolveAuthorFieldGetter(
    authorDescriptor: String,
    minimalUserMatch: Match,
    fieldLabel: String,
    expectedType: String?,
    semanticName: String,
): MethodReference {
    val field = minimalUserMatch.originalMethod.fieldForOutlinedToStringLabel(fieldLabel)
    if (expectedType != null) {
        field.requireType(expectedType, "minimal-user $semanticName")
    } else if (!field.type.startsWith("L") || !field.type.endsWith(";")) {
        throw PatchException("Expected NewX minimal-user $semanticName field to be an object: $field")
    }
    val userClass = mutableClassDefBy(minimalUserMatch.originalClassDef.type)
    val getter = requireExactlyOne(
        "NewX minimal-user $semanticName accessor in $userClass",
        userClass.methods.filter { it.isDirectFieldGetter(field) },
    )
    return resolveInterfaceMethod(
        descriptor = authorDescriptor,
        name = getter.name,
        parameterTypes = getter.parameterTypes.map(CharSequence::toString),
        returnType = getter.returnType,
        semanticName = semanticName,
    ) ?: throw PatchException(
        "NewX author type $authorDescriptor does not expose the minimal-user $semanticName accessor ${getter.name}()",
    )
}

private fun resolveAuthorMethodGetter(
    authorDescriptor: String,
    name: String,
    semanticName: String,
): MethodReference {
    val getter = resolveInterfaceMethod(
        descriptor = authorDescriptor,
        name = name,
        parameterTypes = emptyList(),
        returnType = null,
        semanticName = semanticName,
    ) ?: throw PatchException("NewX author type $authorDescriptor does not expose the $semanticName accessor $name()")
    if (!getter.returnType.startsWith("L") || !getter.returnType.endsWith(";")) {
        throw PatchException("NewX $semanticName accessor must return an object: $getter")
    }
    return getter
}

private fun resolveInterfaceMethod(
    descriptor: String,
    name: String,
    parameterTypes: List<String>,
    returnType: String?,
    semanticName: String,
    visited: MutableSet<String> = mutableSetOf(),
): MethodReference? {
    if (!visited.add(descriptor)) return null
    val classDef = classDefByOrNull(descriptor) ?: return null
    val matches = classDef.methods.filter { method ->
        method.name == name &&
            method.parameterTypes.map(CharSequence::toString) == parameterTypes &&
            (returnType == null || method.returnType == returnType)
    }
    if (matches.isNotEmpty()) {
        val method = requireExactlyOne("NewX author $semanticName declaration in $classDef", matches)
        return ImmutableMethodReference(descriptor, name, parameterTypes, method.returnType)
    }
    for (interfaceDescriptor in classDef.interfaces) {
        resolveInterfaceMethod(interfaceDescriptor.toString(), name, parameterTypes, returnType, semanticName, visited)
            ?.let { return it }
    }
    return null
}

private fun Method.isDirectFieldGetter(field: FieldReference): Boolean {
    val instructions = implementation?.instructions?.toList() ?: return false
    return instructions.size == 2 &&
        instructions[0].opcode == Opcode.IGET_OBJECT &&
        instructions[0].getReference<FieldReference>()?.toString() == field.toString() &&
        instructions[1].opcode == Opcode.RETURN_OBJECT
}

private fun FieldReference.requireType(expectedType: String, semanticName: String) {
    if (type != expectedType) throw PatchException("Expected NewX $semanticName field of type $expectedType, found $this")
}

private fun patchPostTextBridges(
    postDescriptor: String,
    textGetter: MethodReference,
    postTextModels: ResolvedPostTextModels,
) {
    val filterClass = mutableClassDefBy(TIMELINE_FILTER_DESCRIPTOR)

    filterClass.replaceBridge("getPostText", OBJECT_DESCRIPTOR, STRING_DESCRIPTOR, clearBody = false) { method ->
        val reg = method.p0Register
        checkCast(reg, postDescriptor)
        invokeVirtual(textGetter, reg)
        moveResult(reg, STRING_DESCRIPTOR)
        returnObject(reg)
    }

    fun patchMentionBridge(name: String, returnType: String, field: FieldReference) {
        filterClass.replaceBridge(name, OBJECT_DESCRIPTOR, returnType, clearBody = false) { method ->
            val reg = method.p0Register
            checkCast(reg, postTextModels.mentionDescriptor)
            iget(reg, reg, field)
            if (returnType == INTEGER_DESCRIPTOR) returnValue(reg) else returnObject(reg)
        }
    }
    patchMentionBridge("getMentionStartIdx", INTEGER_DESCRIPTOR, postTextModels.mentionStartIdxField)
    patchMentionBridge("getMentionEndIdx", INTEGER_DESCRIPTOR, postTextModels.mentionEndIdxField)
    patchMentionBridge("getMentionScreenName", STRING_DESCRIPTOR, postTextModels.mentionScreenNameField)

    fun patchContextualBridge(
        name: String,
        returnType: String,
        followQuotedPost: Boolean = false,
        body: Block.(workRegister: Int) -> Unit,
    ) {
        filterClass.replaceBridge(
            name = name,
            parameters = OBJECT_DESCRIPTOR,
            returnType = returnType,
            additionalRegisters = 2,
        ) { method ->
            val work = 0
            move(work, method.p0Register, OBJECT_DESCRIPTOR)
            checkCast(work, postDescriptor)
            iget(work, work, postTextModels.postResultField)
            instanceOf(1, work, postTextModels.contextualPostDescriptor)
            ifEqz(1, Target.Local(NO_CONTEXTUAL_LABEL))
            checkCast(work, postTextModels.contextualPostDescriptor)
            if (followQuotedPost) {
                readModelAccessor(postTextModels.contextualQuotedPost, work)
                instanceOf(1, work, postTextModels.contextualPostDescriptor)
                ifEqz(1, Target.Local(NO_CONTEXTUAL_LABEL))
                checkCast(work, postTextModels.contextualPostDescriptor)
            }
            readModelAccessor(postTextModels.contextualCanonicalPost, work)
            checkCast(work, postTextModels.canonicalPostDescriptor)
            body(work)
            returnObject(work)
            label(NO_CONTEXTUAL_LABEL)
            label(NULL_VALUE_LABEL)
            constInt(work, 0)
            returnObject(work)
        }
    }

    patchContextualBridge("getPostRepliedPostId", OBJECT_DESCRIPTOR) { work ->
        iget(work, work, postTextModels.repliedPostIdField)
    }
    patchContextualBridge("getPostMentions", LIST_DESCRIPTOR) { work ->
        iget(work, work, postTextModels.entityListField)
        ifEqz(work, Target.Local(NULL_VALUE_LABEL))
        checkCast(work, postTextModels.entityListField.type)
        iget(work, work, postTextModels.mentionsField)
    }
    patchContextualBridge("getPostAuthorScreenName", STRING_DESCRIPTOR) { work ->
        iget(work, work, postTextModels.authorField)
        ifEqz(work, Target.Local(NULL_VALUE_LABEL))
        checkCast(work, postTextModels.authorField.type)
        invokeInterface(postTextModels.authorScreenNameGetter, work)
        moveResult(work, STRING_DESCRIPTOR)
    }
    patchContextualBridge("getPostAuthorVerifiedType", OBJECT_DESCRIPTOR) { work ->
        iget(work, work, postTextModels.authorField)
        ifEqz(work, Target.Local(NULL_VALUE_LABEL))
        checkCast(work, postTextModels.authorField.type)
        invokeInterface(postTextModels.authorVerifiedTypeGetter, work)
        moveResult(work, OBJECT_DESCRIPTOR)
    }
    patchContextualBridge("getPostAuthorId", STRING_DESCRIPTOR) { work ->
        iget(work, work, postTextModels.authorField)
        ifEqz(work, Target.Local(NULL_VALUE_LABEL))
        checkCast(work, postTextModels.authorField.type)
        invokeInterface(postTextModels.authorIdGetter, work)
        moveResult(work, OBJECT_DESCRIPTOR)
        ifEqz(work, Target.Local(NULL_VALUE_LABEL))
        invokeVirtual(methodReference(OBJECT_TO_STRING_DESCRIPTOR), work)
        moveResult(work, STRING_DESCRIPTOR)
    }
    patchContextualBridge("getPostQuotedAuthorScreenName", STRING_DESCRIPTOR, followQuotedPost = true) { work ->
        iget(work, work, postTextModels.authorField)
        ifEqz(work, Target.Local(NULL_VALUE_LABEL))
        checkCast(work, postTextModels.authorField.type)
        invokeInterface(postTextModels.authorScreenNameGetter, work)
        moveResult(work, STRING_DESCRIPTOR)
    }
    patchContextualBridge("getPostQuotedAuthorVerifiedType", OBJECT_DESCRIPTOR, followQuotedPost = true) { work ->
        iget(work, work, postTextModels.authorField)
        ifEqz(work, Target.Local(NULL_VALUE_LABEL))
        checkCast(work, postTextModels.authorField.type)
        invokeInterface(postTextModels.authorVerifiedTypeGetter, work)
        moveResult(work, OBJECT_DESCRIPTOR)
    }
    patchContextualBridge("getPostQuotedAuthorId", STRING_DESCRIPTOR, followQuotedPost = true) { work ->
        iget(work, work, postTextModels.authorField)
        ifEqz(work, Target.Local(NULL_VALUE_LABEL))
        checkCast(work, postTextModels.authorField.type)
        invokeInterface(postTextModels.authorIdGetter, work)
        moveResult(work, OBJECT_DESCRIPTOR)
        ifEqz(work, Target.Local(NULL_VALUE_LABEL))
        invokeVirtual(methodReference(OBJECT_TO_STRING_DESCRIPTOR), work)
        moveResult(work, STRING_DESCRIPTOR)
    }
}
