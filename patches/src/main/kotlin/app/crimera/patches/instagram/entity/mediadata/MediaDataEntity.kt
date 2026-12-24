/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.entity.mediadata

import app.crimera.patches.instagram.entity.decoder.decoderEntity
import app.crimera.patches.instagram.entity.originalSoundDataIntf.originalSoundDataIntfEntity
import app.crimera.patches.instagram.entity.trackDataIntf.trackDataIntfEntity
import app.crimera.patches.instagram.entity.userdata.userDataEntity
import app.crimera.patches.instagram.entity.videoData.videoDataEntity
import app.crimera.utils.changeFirstString
import app.crimera.utils.changeString
import app.crimera.utils.classNameToExtension
import app.morphe.patcher.patch.patch

internal val mediaUrlPatch = patch {
    dependsOn(decoderEntity, videoDataEntity)
    execute {
        IsVideoExtensionFingerprint.changeFirstString(mediaVideoGetter.name)
        GetImageVariantsExtensionFingerprint.changeString(
            "methodName",
            ImageInfoCandidatesMapperFingerprint.instructionMatches.first().methodReference.name,
        )
        GetMessageAudioUrlExtensionFingerprint.changeString(
            "BAj",
            AudioIntfMapperFingerprint.instructionMatches.last().methodReference.name,
        )
    }
}

val mediaDataEntity =
    patch(
        description = "This patch is used for decoding obfuscated code of the media data",
    ) {
        dependsOn(mediaUrlPatch, userDataEntity, originalSoundDataIntfEntity, trackDataIntfEntity)
        execute {
            GetHelperClassExtensionFingerprint.changeFirstString(classNameToExtension(GetOriginalSoundDataIntfFromMediaFingerprint.originalClassDef.type))

            // Extracting get original sound info data using media and user session.
            GetOriginalSoundDataIntfExtensionFingerprint.changeFirstString(
                GetOriginalSoundDataIntfFromMediaFingerprint.originalMethod.name,
            )

            // Extracting get user data using media and user session.
            GetUserDataWithUserSessionExtensionFingerprint.changeFirstString(
                GetUserDataFromMediaFingerprint.originalMethod.name,
            )

            GetAdditionalImageCandidatesExtensionFingerprint.changeString(
                "additionalMethod",
                ImageInfoAdditionalCandidatesMapperFingerprint.instructionMatches[0].methodReference.name,
            )
            GetAdditionalImageCandidatesExtensionFingerprint.changeString(
                "firstFrameMethod",
                AdditionalImageCandidatesMapperFingerprint.instructionMatches[0].methodReference.name,
            )
            GetAdditionalImageCandidatesExtensionFingerprint.changeString(
                "igtvFrameMethod",
                AdditionalImageCandidatesMapperFingerprint.instructionMatches[2].methodReference.name,
            )
            GetAdditionalImageCandidatesExtensionFingerprint.changeString(
                "smartFrameMethod",
                AdditionalImageCandidatesMapperFingerprint.instructionMatches[4].methodReference.name,
            )

            GetMediaPkIdExtensionFingerprint.changeFirstString(
                FanClubContentPreviewInteractorImplFingerprint.instructionMatches.last().methodReference.name,
            )

            listOf("clips", "music").forEach { kind ->
                val metadata = metadataFieldFingerprint("${kind}_metadata").instructionMatches.first().fieldReference
                GetTrackDataIntfExtensionFingerprint.changeString(
                    if (kind == "clips") "clipsMusicInfo" else "musicInfo",
                    musicInfoGetterFingerprint(metadata.type).originalMethod.name,
                )
            }
        }
    }
