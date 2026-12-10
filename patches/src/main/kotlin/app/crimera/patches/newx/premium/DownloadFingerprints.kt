package app.crimera.patches.newx.premium

import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.misc.postdetails.resolveToStringFieldFollowingLabel
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.methodCall
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

// Shared URT/Compose timeline media-action handler.
internal object NewXDownloadEventHandlerFingerprint : Fingerprint(
    definingClass = "Lcom/x/urt/items/post/",
    filters = listOf(string("download_video_to_offline")),
)

/** Video-tab handler or extracted helper that runs the media download/save path. */
internal object NewXVideoTabDownloadHandlerFingerprint : Fingerprint(
    definingClass = "Lcom/x/video/tab/",
    filters = listOf(
        // Subscription check.
        methodCall(definingClass = "Lcom/x/subscriptions/", returnType = "Z"),
        // Media downloadable check.
        methodCall(definingClass = "Lcom/x/models/", parameters = emptyList(), returnType = "Z"),
        string("subscriptions_watermarked_video_download_enabled"),
    ),
    returnType = "V",
)

// All-tier premium gate used by media saving.
internal object SubscriptionsFeaturesHasAnyPremiumFingerprint : Fingerprint(
    definingClass = "Lcom/x/subscriptions/",
    returnType = "Z",
    strings =
        listOf(
            "feature/premium_basic",
            "feature/premium_plus",
            "feature/twitter_blue_verified",
        ),
)

/** Two-tier premium gate used by offline-video and media-gallery downloads. */
internal object SubscriptionsFeaturesOfflinePremiumFingerprint : Fingerprint(
    definingClass = "Lcom/x/subscriptions/",
    returnType = "Z",
    parameters = emptyList(),
    filters =
        listOf(
            string("feature/twitter_blue_verified"),
            string("feature/premium_plus"),
        ),
    custom = { method, _ ->
        method.implementation?.instructions?.none { instruction ->
            instruction.getReference<StringReference>()?.string == "feature/premium_basic"
        } == true
    },
)

// Global feature flag used by every offline-video surface.
internal object SubscriptionsFeaturesOfflineVideoEnabledFingerprint : Fingerprint(
    definingClass = "Lcom/x/subscriptions/",
    returnType = "Z",
    parameters = emptyList(),
    filters = listOf(string("subscriptions_feature_offline_video")),
)

private const val DOWNLOADABLE_TEXT = ", isDownloadable="
private const val DOWNLOADABLE_ACCESSOR_NAME = "isDownloadable"

/** Media-content models whose `isDownloadable` flag gates the native save actions. */
internal enum class NewXMediaContentKind(
    val label: String,
    toStringPrefix: String,
) {
    VIDEO("video", "MediaContentVideo(mediaId="),
    GIF("GIF", "MediaContentGif(mediaId="),
    IMAGE("image", "MediaContentImage(mediaId="),
    ;

    // The data-class label is unique across the APK, so no package scope is needed; R8 may
    // repackage the model.
    internal val toStringFingerprint =
        Fingerprint(
            name = "toString",
            returnType = "Ljava/lang/String;",
            parameters = emptyList(),
            filters = listOf(string(toStringPrefix)),
        )
}

/**
 * The resolved downloadability contract of one media-content model.
 *
 * [field] and its constructor writes are required: callers may read the field directly once R8
 * inlines the getter (12.50 removed `MediaContentImage.isDownloadable()`). [getter] is optional
 * and is only patched when the model still declares it.
 */
internal class MediaDownloadability(
    val classType: String,
    val field: FieldReference,
    val getter: Method?,
    val constructorWriteCount: Int,
) {
    override fun toString(): String = "$classType field=$field getter=$getter"
}

internal fun resolveMediaDownloadability(
    classDef: ClassDef,
    toStringMethod: Method,
    // Fixtures resolve outlined StringBuilder helpers without a patch context.
    resolveMethod: ((MethodReference) -> Method?)? = null,
): MediaDownloadability {
    if (toStringMethod.definingClass != classDef.type) {
        throw PatchException("NewX media toString() $toStringMethod is not declared by ${classDef.type}")
    }

    val field =
        if (resolveMethod == null) {
            resolveToStringFieldFollowingLabel(toStringMethod, DOWNLOADABLE_TEXT)
        } else {
            resolveToStringFieldFollowingLabel(toStringMethod, DOWNLOADABLE_TEXT, resolveMethod)
        }
    if (field.definingClass != classDef.type || field.type != "Z") {
        throw PatchException(
            "NewX '$DOWNLOADABLE_TEXT' resolved to an unexpected field in ${classDef.type}; " +
                "expected local boolean, found $field",
        )
    }
    val declared =
        requireExactlyOne(
            "NewX instance field $field in ${classDef.type}",
            classDef.fields.filter { candidate ->
                candidate.name == field.name &&
                    candidate.type == field.type &&
                    !AccessFlags.STATIC.isSet(candidate.accessFlags)
            },
        )

    val constructors = classDef.methods.filter { it.name == "<init>" }
    val constructorWrites =
        constructors
            .associateWith { constructor -> constructor.fieldWriteIndexes(field) }
            .filterValues { it.isNotEmpty() }
    if (constructorWrites.isEmpty()) {
        throw PatchException(
            "NewX downloadable field $declared is not initialized by any constructor in ${classDef.type}; " +
                "constructors: " + constructors.joinToString { it.toString() }.ifEmpty { "<none>" },
        )
    }

    return MediaDownloadability(
        classDef.type,
        field,
        classDef.downloadableGetter(field),
        constructorWrites.values.sumOf { it.size },
    )
}

internal fun Method.fieldWriteIndexes(field: FieldReference): List<Int> =
    implementation?.instructions?.withIndex()
        ?.filter { (_, instruction) ->
            instruction.opcode == Opcode.IPUT_BOOLEAN &&
                instruction.getReference<FieldReference>()?.toString() == field.toString()
        }?.map { it.index }
        .orEmpty()

private fun Method.booleanFieldsRead(): List<FieldReference> =
    implementation?.instructions
        ?.filter { instruction -> instruction.opcode == Opcode.IGET_BOOLEAN }
        ?.mapNotNull { instruction -> instruction.getReference<FieldReference>() }
        ?.distinctBy(FieldReference::toString)
        .orEmpty()

/**
 * A preserved `isDownloadable()Z` is preferred. Otherwise the obfuscated accessor is the only
 * final no-argument boolean method whose sole boolean field read is [field]. Zero accessors is a
 * valid R8 shape (callers read the field directly); two or more fail closed.
 */
private fun ClassDef.downloadableGetter(field: FieldReference): Method? {
    val noArgumentBooleans =
        methods.filter { method ->
            method.parameterTypes.isEmpty() &&
                method.returnType == "Z" &&
                !AccessFlags.STATIC.isSet(method.accessFlags) &&
                method.implementation != null
        }
    val named =
        requireAtMostOne(
            "NewX named downloadable accessor in $type",
            noArgumentBooleans.filter { it.name == DOWNLOADABLE_ACCESSOR_NAME },
        )
    // A preserved semantic accessor is already the preferred shape. Do not reinterpret a
    // generated component reader as a second legacy accessor in that shape.
    if (named != null) return named

    return requireAtMostOne(
        "NewX legacy downloadable accessor for $field in $type",
        noArgumentBooleans.filter { method ->
            AccessFlags.FINAL.isSet(method.accessFlags) &&
                method.booleanFieldsRead().map(FieldReference::toString) == listOf(field.toString())
        },
    )
}
