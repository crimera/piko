package app.crimera.patches.newx.timeline

import app.crimera.bytecode.Target
import app.crimera.patches.newx.models.ModelFieldAccessor
import app.crimera.patches.newx.models.newXPostModelResolutionPatch
import app.crimera.patches.newx.models.newXTimelineModelAdapterPatch
import app.crimera.patches.newx.models.patchBooleanAccessorGetter
import app.crimera.patches.newx.models.patchObjectAccessorGetter
import app.crimera.patches.newx.models.readModelAccessor
import app.crimera.patches.newx.models.replaceBridge
import app.crimera.patches.newx.models.requireSingle
import app.crimera.patches.newx.models.requireSingleInstanceField
import app.crimera.patches.newx.models.resolveFieldAccessor
import app.crimera.patches.newx.models.resolvedNewXPostModels
import app.crimera.patches.newx.models.resolvedNewXTimelineModels
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.TIMELINE_FILTER_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.multiChoice
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.Match
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

@Suppress("unused")
val newXHideAiGeneratedPostsPatch =
    patch(
        name = "NewX: Hide AI-generated posts",
        description = "Hides selected AI-generated posts from NewX timelines.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(newXTimelineModelAdapterPatch, newXPostModelResolutionPatch, newXTimelineFilterPatch)

        newXSettings {
            category(Categories.CONTENT) {
                multiChoice(
                    id = "newx.content.hide_ai_generated_posts",
                    strings = settingStrings("piko_newx_hide_ai_generated_posts_title", summary = "piko_newx_hide_ai_generated_posts_summary"),
                    order = 300,
                    defaultValue = emptySet(),
                    options =
                        listOf(
                            choice("UserMarked", "piko_newx_hide_ai_generated_posts_user_marked"),
                            choice("AutoDetected", "piko_newx_hide_ai_generated_posts_auto_detected"),
                            choice("SourceNotIdentified", "piko_newx_hide_ai_generated_posts_source_not_identified"),
                        ),
                )
            }
        }

        execute {
            patchAiDisclosureAccessors(resolveAiDisclosureAccessors())
        }
    }

private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val CONTENT_DISCLOSURE_HELPER = "getContentDisclosure"
private const val HAS_AI_DISCLOSURE_HELPER = "hasAiGeneratedDisclosure"
private const val SOURCE_HELPER = "getAiDetectionSource"
private const val NO_CONTEXTUAL_POST_RESULT_LABEL = "piko_newx_no_contextual_post_result"

private object ContentDisclosureModelFingerprint : Fingerprint(
    definingClass = "Lcom/x/models/",
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(string("ContentDisclosure(hasPaidPromotionDisclosure=")),
)

private data class AiDisclosureAccessors(
    val timelinePostDescriptor: String,
    val timelinePostResult: ModelFieldAccessor,
    val contextualPostDescriptor: String,
    val contextualCanonicalPost: ModelFieldAccessor,
    val canonicalContentDisclosure: ModelFieldAccessor,
    val contentDisclosureDescriptor: String,
    val hasAiDisclosure: ModelFieldAccessor,
    val source: ModelFieldAccessor,
)

private fun resolveAiDisclosureAccessors(): AiDisclosureAccessors {
    val contentDisclosureMatch = ContentDisclosureModelFingerprint.requireSingle("content disclosure model")
    val contentDisclosureDescriptor = contentDisclosureMatch.originalClassDef.type
    val contentDisclosureClass = mutableClassDefBy(contentDisclosureDescriptor)
    val disclosureBooleanFields = contentDisclosureMatch.instanceFieldsRead("Z")
    if (disclosureBooleanFields.size != 3) {
        throw PatchException(
            "Expected three ordered NewX content-disclosure booleans, found " +
                "${disclosureBooleanFields.size}: ${disclosureBooleanFields.joinToString()}",
        )
    }
    val hasAiDisclosureField = disclosureBooleanFields[1]
    val sourceField = app.crimera.patches.common.requireExactlyOne(
        "NewX content-disclosure source field",
        contentDisclosureClass.fields.filter { field ->
            !AccessFlags.STATIC.isSet(field.accessFlags) &&
                field.type.startsWith("L") && field.type.endsWith(";")
        },
    )

    val timelineModels = resolvedNewXTimelineModels()
    val postModels = resolvedNewXPostModels()
    val canonicalPostClass = mutableClassDefBy(postModels.canonicalPostDescriptor)
    val canonicalContentDisclosureField =
        canonicalPostClass.requireSingleInstanceField(contentDisclosureDescriptor, "canonical-post content disclosure")

    return AiDisclosureAccessors(
        timelinePostDescriptor = timelineModels.postDescriptor,
        timelinePostResult = mutableClassDefBy(timelineModels.postDescriptor)
            .resolveFieldAccessor(timelineModels.postResultField, "timeline post result"),
        contextualPostDescriptor = postModels.contextualPostDescriptor,
        contextualCanonicalPost = mutableClassDefBy(postModels.contextualPostDescriptor)
            .resolveFieldAccessor(postModels.contextualCanonicalPostField, "contextual canonical post"),
        canonicalContentDisclosure = canonicalPostClass
            .resolveFieldAccessor(canonicalContentDisclosureField, "canonical content disclosure"),
        contentDisclosureDescriptor = contentDisclosureDescriptor,
        hasAiDisclosure = contentDisclosureClass.resolveFieldAccessor(hasAiDisclosureField, "AI disclosure"),
        source = contentDisclosureClass.resolveFieldAccessor(sourceField, "AI disclosure source"),
    )
}

private fun patchAiDisclosureAccessors(accessors: AiDisclosureAccessors) {
    val filterClass = mutableClassDefBy(TIMELINE_FILTER_DESCRIPTOR)
    filterClass.replaceBridge(
        name = CONTENT_DISCLOSURE_HELPER,
        parameters = OBJECT_DESCRIPTOR,
        returnType = OBJECT_DESCRIPTOR,
        additionalRegisters = 2,
    ) { method ->
        val workRegister = 0
        val typeCheckRegister = 1
        move(workRegister, method.p0Register, OBJECT_DESCRIPTOR)
        checkCast(workRegister, accessors.timelinePostDescriptor)
        readModelAccessor(accessors.timelinePostResult, workRegister)
        instanceOf(typeCheckRegister, workRegister, accessors.contextualPostDescriptor)
        ifEqz(typeCheckRegister, Target.Local(NO_CONTEXTUAL_POST_RESULT_LABEL))
        checkCast(workRegister, accessors.contextualPostDescriptor)
        readModelAccessor(accessors.contextualCanonicalPost, workRegister)
        readModelAccessor(accessors.canonicalContentDisclosure, workRegister)
        returnObject(workRegister)
        label(NO_CONTEXTUAL_POST_RESULT_LABEL)
        constInt(workRegister, 0)
        returnObject(workRegister)
    }
    filterClass.patchBooleanAccessorGetter(
        HAS_AI_DISCLOSURE_HELPER,
        accessors.contentDisclosureDescriptor,
        accessors.hasAiDisclosure,
    )
    filterClass.patchObjectAccessorGetter(
        SOURCE_HELPER,
        accessors.contentDisclosureDescriptor,
        accessors.source,
    )
}

private fun Match.instanceFieldsRead(type: String): List<FieldReference> =
    originalMethod.implementation?.instructions?.toList().orEmpty().mapNotNull { instruction ->
        instruction.getReference<FieldReference>()?.takeIf { field ->
            field.definingClass == originalMethod.definingClass && field.type == type
        }
    }.distinctBy(FieldReference::toString)
