/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.entity.mediadata

import app.crimera.patches.instagram.entity.decoder.MEDIA_CLASS_NAME
import app.crimera.patches.instagram.entity.decoder.USER_MODEL_CLASS_NAME
import app.crimera.patches.instagram.utils.Constants
import app.crimera.patches.instagram.utils.Constants.MUSIC_INFO_CLASS
import app.crimera.patches.instagram.utils.Constants.ORIGINAL_SOUND_DATA_INTF
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode

internal const val AUDIO_SRC_KEY = "audio_src"
internal const val EXTENSION_CLASS_DESCRIPTOR = "${Constants.ENTITY_CLASS}/MediaData;"
internal object GetHelperClassExtensionFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
    name = "getHelperClass",
)

internal object GetImageVariantsExtensionFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
    name = "getImageVariants",
)

internal object GetAdditionalImageCandidatesExtensionFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
    name = "getAdditionalImageCandidates",
)

internal object GetUserDataWithUserSessionExtensionFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
    name = "getUserDataWithUserSession",
)

internal object GetMediaPkIdExtensionFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
    name = "getMediaPkId",
)

internal object GetOriginalSoundDataIntfExtensionFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
    name = "getOriginalSoundDataIntf",
)

internal object GetTrackDataIntfExtensionFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
    name = "getTrackDataIntf",
)

internal object GetMessageAudioUrlExtensionFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
    name = "getMessageAudioUrl",
)

internal object IsVideoExtensionFingerprint : Fingerprint(
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
    name = "isVideo",
)

// The carousel size calculation accepts a photo first, then tests the same item for video.
internal object MediaIsVideoFingerprint : Fingerprint(
    definingClass = Constants.EDIT_MEDIA_INFO_FRAGMENT_CLASS,
    parameters = listOf(Constants.EDIT_MEDIA_INFO_FRAGMENT_CLASS),
    returnType = "F",
    filters = listOf(
        methodCall(definingClass = MEDIA_CLASS_NAME, parameters = emptyList(), returnType = "Z", opcode = Opcode.INVOKE_VIRTUAL),
        opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
        opcode(Opcode.IF_NEZ, MatchAfterImmediately()),
        methodCall(
            definingClass = MEDIA_CLASS_NAME, parameters = emptyList(), returnType = "Z",
            opcode = Opcode.INVOKE_VIRTUAL, location = MatchAfterImmediately(),
        ),
        opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
        opcode(Opcode.IF_EQZ, MatchAfterImmediately()),
    ),
)

internal val mediaVideoGetter get() = MediaIsVideoFingerprint.instructionMatches[3].methodReference

internal object FanClubContentPreviewInteractorImplFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/fanclub/preview/impl/FanClubContentPreviewInteractorImpl;",
    strings = listOf("subscription_exclusive_content_public_preview_select"),
    filters = listOf(
        string("creator_igid"),
        // Media pk id.
        methodCall(definingClass = MEDIA_CLASS_NAME, returnType = "Ljava/lang/String;"),
    ),
)

internal object AudioIntfMapperFingerprint : Fingerprint(
    returnType = "Ljava/util/Map;",
    strings = listOf("audio_src_expiration_timestamp_us", "codec", "duration", "fallback", "file_format"),
    filters = listOf(
        string(AUDIO_SRC_KEY),
        // Audio URL of the audio interface.
        methodCall(returnType = "Ljava/lang/String;", opcode = Opcode.INVOKE_INTERFACE, location = MatchAfterImmediately()),
    ),
)

internal object ExtMediaDictImageInfoMapperFingerprint : Fingerprint(
    returnType = "Ljava/util/Map;",
    filters = listOf(
        string("igtv_shopping_info"),
        fieldAccess(type = "Lcom/instagram/model/mediasize/ImageInfo;", opcode = Opcode.IGET_OBJECT, location = MatchAfterWithin(2)),
        string("image_versions2"),
    ),
)

internal object ImageInfoCandidatesMapperFingerprint : Fingerprint(
    parameters = listOf("Lcom/instagram/model/mediasize/ImageInfo;"),
    returnType = "Ljava/util/Map;",
    strings = listOf("additional_candidates"),
    filters = listOf(
        // Image candidates.
        methodCall(definingClass = "Lcom/instagram/model/mediasize/ImageInfo;", parameters = listOf(), returnType = "Ljava/util/List;"),
        string("candidates"),
    ),
)

internal object ImageInfoAdditionalCandidatesMapperFingerprint : Fingerprint(
    parameters = listOf("Lcom/instagram/model/mediasize/ImageInfo;"),
    returnType = "Ljava/util/Map;",
    filters = listOf(
        methodCall(definingClass = "Lcom/instagram/model/mediasize/ImageInfo;", parameters = listOf(),
            returnType = "Lcom/instagram/model/mediasize/AdditionalCandidates;"),
        string("additional_candidates"),
    ),
)

internal object AdditionalImageCandidatesMapperFingerprint : Fingerprint(
    parameters = listOf("Lcom/instagram/model/mediasize/AdditionalCandidates;"),
    returnType = "Ljava/util/Map;",
    filters = listOf(
        methodCall(definingClass = "Lcom/instagram/model/mediasize/AdditionalCandidates;", parameters = listOf(),
            returnType = "Lcom/instagram/model/mediasize/ExtendedImageUrl;"),
        string("first_frame"),
        methodCall(definingClass = "Lcom/instagram/model/mediasize/AdditionalCandidates;", parameters = listOf(),
            returnType = "Lcom/instagram/model/mediasize/ExtendedImageUrl;"),
        string("igtv_first_frame"),
        methodCall(definingClass = "Lcom/instagram/model/mediasize/AdditionalCandidates;", parameters = listOf(),
            returnType = "Lcom/instagram/model/mediasize/ExtendedImageUrl;"),
        string("smart_frame"),
    ),
)

internal object GetOriginalSoundDataIntfFromMediaFingerprint : Fingerprint(
    isStatic = true,
    parameters = listOf(MEDIA_CLASS_NAME),
    returnType = ORIGINAL_SOUND_DATA_INTF,
)

internal object GetUserDataFromMediaFingerprint : Fingerprint(
    classFingerprint = GetOriginalSoundDataIntfFromMediaFingerprint,
    isStatic = true,
    parameters = listOf(USER_SESSION_CLASS, MEDIA_CLASS_NAME),
    returnType = USER_MODEL_CLASS_NAME,
)

internal fun metadataFieldFingerprint(key: String) = Fingerprint(
    classFingerprint = ExtMediaDictImageInfoMapperFingerprint,
    returnType = "Ljava/util/Map;",
    filters = listOf(
        fieldAccess(definingClass = "this", opcode = Opcode.IGET_OBJECT),
        opcode(Opcode.IF_EQZ, location = MatchAfterImmediately()),
        methodCall(opcode = Opcode.INVOKE_STATIC, location = MatchAfterImmediately()),
        opcode(Opcode.MOVE_RESULT_OBJECT, location = MatchAfterImmediately()),
        string(key, location = MatchAfterImmediately()),
    ),
)

internal fun musicInfoGetterFingerprint(metadataClass: String) = Fingerprint(
    definingClass = metadataClass,
    parameters = emptyList(),
    returnType = MUSIC_INFO_CLASS,
)
