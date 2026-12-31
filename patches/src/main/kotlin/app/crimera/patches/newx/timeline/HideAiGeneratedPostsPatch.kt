package app.crimera.patches.newx.timeline

import app.crimera.bytecode.Target
import app.crimera.patches.common.ApkScoped
import app.crimera.patches.newx.models.fieldForOutlinedToStringField
import app.crimera.patches.newx.models.toStringModelFingerprint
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
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

internal val newXContentDisclosureModelAdapterPatch =
    patch(default = false) {
        dependsOn(newXTimelineModelAdapterPatch, newXPostModelResolutionPatch)

        execute {
            patchContentDisclosureAccessor()
        }
    }

@Suppress("unused")
val newXHideAiGeneratedPostsPatch =
    patch(
        name = "NewX: Hide AI-generated posts",
        description = "Hides selected AI-generated posts from NewX timelines.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXContentDisclosureModelAdapterPatch, newXTimelineFilterPatch)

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
            patchAiDisclosureAccessors()
        }
    }

private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val CONTENT_DISCLOSURE_HELPER = "getContentDisclosure"
private const val PAID_PROMOTION_FIELD = "hasPaidPromotionDisclosure"
private const val AI_DISCLOSURE_FIELD = "hasAIGeneratedDisclosure"
private const val AI_SOURCE_FIELD = "aiGeneratedDetectionSource"
private const val HAS_AI_DISCLOSURE_HELPER = "hasAiGeneratedDisclosure"
private const val SOURCE_HELPER = "getAiDetectionSource"
private const val NO_CONTEXTUAL_POST_RESULT_LABEL = "piko_newx_no_contextual_post_result"

private val contentDisclosureModel = ApkScoped {
    toStringModelFingerprint("ContentDisclosure", PAID_PROMOTION_FIELD, AI_DISCLOSURE_FIELD, AI_SOURCE_FIELD)
        .requireSingle("content disclosure model")
}

/** The model field printed as [name], whose type starts with [type]; R8 outlines parts of this `toString()`. */
private fun disclosureField(name: String, type: String): FieldReference {
    val field = contentDisclosureModel.get().originalMethod.fieldForOutlinedToStringField(name)
    if (!field.type.startsWith(type)) {
        throw PatchException("NewX content-disclosure field $name has an unexpected type: $field")
    }
    return field
}

internal fun patchPaidPromotionDisclosureAccessor() {
    val field = disclosureField(PAID_PROMOTION_FIELD, "Z")
    val disclosureClass = mutableClassDefBy(contentDisclosureModel.get().originalClassDef.type)
    mutableClassDefBy(TIMELINE_FILTER_DESCRIPTOR).patchBooleanAccessorGetter(
        "hasPaidPromotionDisclosure",
        disclosureClass.type,
        disclosureClass.resolveFieldAccessor(field, "paid promotion disclosure"),
    )
}

private fun patchAiDisclosureAccessors() {
    val contentDisclosureDescriptor = contentDisclosureModel.get().originalClassDef.type
    val contentDisclosureClass = mutableClassDefBy(contentDisclosureDescriptor)
    val hasAiDisclosureField = disclosureField(AI_DISCLOSURE_FIELD, "Z")
    val sourceField = disclosureField(AI_SOURCE_FIELD, "L")

    val filterClass = mutableClassDefBy(TIMELINE_FILTER_DESCRIPTOR)
    filterClass.patchBooleanAccessorGetter(
        HAS_AI_DISCLOSURE_HELPER,
        contentDisclosureDescriptor,
        contentDisclosureClass.resolveFieldAccessor(hasAiDisclosureField, "AI disclosure"),
    )
    filterClass.patchObjectAccessorGetter(
        SOURCE_HELPER,
        contentDisclosureDescriptor,
        contentDisclosureClass.resolveFieldAccessor(sourceField, "AI disclosure source"),
    )
}

private fun patchContentDisclosureAccessor() {
    val contentDisclosureDescriptor = contentDisclosureModel.get().originalClassDef.type
    val timelineModels = resolvedNewXTimelineModels()
    val postModels = resolvedNewXPostModels()
    val canonicalPostClass = mutableClassDefBy(postModels.canonicalPostDescriptor)
    val canonicalContentDisclosureField =
        canonicalPostClass.requireSingleInstanceField(contentDisclosureDescriptor, "canonical-post content disclosure")

    val timelinePostResult = mutableClassDefBy(timelineModels.postDescriptor)
        .resolveFieldAccessor(timelineModels.postResultField, "timeline post result")
    val contextualCanonicalPost = mutableClassDefBy(postModels.contextualPostDescriptor)
        .resolveFieldAccessor(postModels.contextualCanonicalPostField, "contextual canonical post")
    val canonicalContentDisclosure = canonicalPostClass
        .resolveFieldAccessor(canonicalContentDisclosureField, "canonical content disclosure")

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
        checkCast(workRegister, timelineModels.postDescriptor)
        readModelAccessor(timelinePostResult, workRegister)
        instanceOf(typeCheckRegister, workRegister, postModels.contextualPostDescriptor)
        ifEqz(typeCheckRegister, Target.Local(NO_CONTEXTUAL_POST_RESULT_LABEL))
        checkCast(workRegister, postModels.contextualPostDescriptor)
        readModelAccessor(contextualCanonicalPost, workRegister)
        readModelAccessor(canonicalContentDisclosure, workRegister)
        returnObject(workRegister)
        label(NO_CONTEXTUAL_POST_RESULT_LABEL)
        constInt(workRegister, 0)
        returnObject(workRegister)
    }
}
