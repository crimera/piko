/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.entity.reelResponseItem

import app.crimera.patches.instagram.utils.Constants
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.methodCall
import app.morphe.patcher.literal

internal const val EXTENSION_CLASS_DESCRIPTOR = "${Constants.ENTITY_CLASS}/ReelResponseItem;"

internal object ReelMediaCountFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/model/reels/ImmutablePandoReelResponseItem;",
    returnType = "Ljava/lang/Integer;",
    parameters = emptyList(),
    filters = listOf(
        literal("media_count".hashCode().toLong()),
        methodCall(name = "getOptionalIntValueByHashCode", location = MatchAfterImmediately()),
    ),
)

internal object LatestReelMediaFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/model/reels/ImmutablePandoReelResponseItem;",
    returnType = "Ljava/lang/Long;",
    parameters = emptyList(),
    filters = listOf(
        literal("latest_reel_media".hashCode().toLong()),
        methodCall(name = "getOptionalTimeValueByHashCode", location = MatchAfterImmediately()),
    ),
)

internal object ExpiringAtFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/model/reels/ImmutablePandoReelResponseItem;",
    returnType = "Ljava/lang/Long;",
    parameters = emptyList(),
    filters = listOf(
        literal("expiring_at".hashCode().toLong()),
        methodCall(name = "getOptionalTimeValueByHashCode", location = MatchAfterImmediately()),
    ),
)

internal object MediaIdsFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/model/reels/ImmutablePandoReelResponseItem;",
    returnType = "Ljava/util/List;",
    parameters = emptyList(),
    filters = listOf(
        literal("media_ids".hashCode().toLong()),
        methodCall(parameters = listOf("I"), returnType = "Ljava/util/List;", location = MatchAfterImmediately()),
    ),
)

internal object SeenFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/model/reels/ImmutablePandoReelResponseItem;",
    returnType = "Ljava/lang/Integer;",
    parameters = emptyList(),
    filters = listOf(
        literal("seen".hashCode().toLong()),
        methodCall(name = "getOptionalIntValueByHashCode", location = MatchAfterImmediately()),
    ),
)

internal object HasBestiesMediaFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/model/reels/ImmutablePandoReelResponseItem;",
    returnType = "Ljava/lang/Boolean;",
    parameters = emptyList(),
    filters = listOf(
        literal("has_besties_media".hashCode().toLong()),
        methodCall(name = "getOptionalBooleanValueByHashCode", location = MatchAfterImmediately()),
    ),
)

internal object ReelTypeEnumInitFingerprint : Fingerprint(
    name = "<clinit>",
    strings =
        listOf("UNSET_OR_UNRECOGNIZED_ENUM_VALUE", "ads_reel", "ar_effect_preview", "archive_day_media_reel"),
)

internal object GetReelTypeExtensionFingerprint : Fingerprint(
    name = "getReelType",
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
)

internal object GetUserDataExtensionFingerprint : Fingerprint(
    name = "getUserData",
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
)

internal object GetMediaCountExtensionFingerprint : Fingerprint(
    name = "getMediaCount",
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
)

internal object GetLatestReelMediaExtensionFingerprint : Fingerprint(
    name = "getLatestReelMedia",
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
)

internal object GetExpiringAtExtensionFingerprint : Fingerprint(
    name = "getExpiringAt",
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
)

internal object GetMediaIdsExtensionFingerprint : Fingerprint(
    name = "getMediaIds",
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
)

internal object GetSeenExtensionFingerprint : Fingerprint(
    name = "getSeen",
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
)

internal object HasBestiesMediaExtensionFingerprint : Fingerprint(
    name = "hasBestiesMedia",
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
)
