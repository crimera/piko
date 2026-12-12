/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.entity.messageInfoEntity

import app.crimera.patches.instagram.entity.decoder.MEDIA_CLASS_NAME
import app.crimera.patches.instagram.entity.decoder.decoderEntity
import app.crimera.utils.changeFirstString
import app.crimera.utils.changeStringAt
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch

val messageInfoEntity =
    patch(
        description = "This patch is used for decoding obfuscated code of message info",
    ) {
        dependsOn(decoderEntity)
        execute {
            val voiceMediaField = StellaDirectMessagingServiceAudioRelatedFingerprint.instructionMatches.last().fieldReference
            GetAudioMediaExtension.changeFirstString(voiceMediaField.name)
            GetAudioMediaExtension.changeStringAt(
                1,
                classDefBy(voiceMediaField.type).instanceFields.single { it.type == MEDIA_CLASS_NAME }.name,
            )
        }
    }
