/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.entity.reelResponseItem

import app.crimera.patches.instagram.entity.decoder.USER_MODEL_CLASS_NAME
import app.crimera.patches.instagram.entity.decoder.decoderEntity
import app.crimera.utils.changeFirstString
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch

internal const val REEL_RESPONSE_ITEM_INTF = "Lcom/instagram/model/reels/ReelResponseItemIntf;"

val reelResponseItemEntity =
    patch(
        description = "This patch is used for decoding obfuscated code of ReelResponseItem class",
    ) {
        dependsOn(decoderEntity)
        execute {
            // The tray also accepts immutable Pando items, which store these values differently.
            val methods = classDefBy(REEL_RESPONSE_ITEM_INTF).methods
            fun getter(returnType: String) = methods.single {
                it.parameterTypes.isEmpty() && it.returnType == returnType
            }.name

            GetReelTypeExtensionFingerprint.changeFirstString(getter(ReelTypeEnumInitFingerprint.originalClassDef.type))
            GetUserDataExtensionFingerprint.changeFirstString(getter(USER_MODEL_CLASS_NAME))

            GetMediaCountExtensionFingerprint.changeFirstString(
                ReelMediaCountFingerprint.originalMethod.name,
            )
            GetLatestReelMediaExtensionFingerprint.changeFirstString(LatestReelMediaFingerprint.originalMethod.name)
            GetExpiringAtExtensionFingerprint.changeFirstString(ExpiringAtFingerprint.originalMethod.name)
            GetMediaIdsExtensionFingerprint.changeFirstString(MediaIdsFingerprint.originalMethod.name)
            GetSeenExtensionFingerprint.changeFirstString(SeenFingerprint.originalMethod.name)
            HasBestiesMediaExtensionFingerprint.changeFirstString(HasBestiesMediaFingerprint.originalMethod.name)
        }
    }
