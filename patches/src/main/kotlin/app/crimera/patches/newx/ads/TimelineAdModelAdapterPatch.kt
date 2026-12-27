package app.crimera.patches.newx.ads

import app.crimera.bytecode.Target
import app.crimera.patches.newx.models.fieldForToStringLabel
import app.crimera.patches.newx.models.newXTimelineModelAdapterPatch
import app.crimera.patches.newx.models.patchBridge
import app.crimera.patches.newx.models.patchInstanceOfBridge
import app.crimera.patches.newx.models.patchObjectAccessorGetter
import app.crimera.patches.newx.models.readModelAccessor
import app.crimera.patches.newx.models.requireBridge
import app.crimera.patches.newx.models.requireSingle
import app.crimera.patches.newx.models.resolveFieldAccessor
import app.crimera.patches.newx.utils.Constants.TIMELINE_FILTER_DESCRIPTOR
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.p0Register

private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val NULL_RESULT_LABEL = "cond_null"

private object TimelineRtbImageAdModelFingerprint : Fingerprint(
    definingClass = "Lcom/x/models/timelines/items/",
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("UrtTimelineRtbImageAd(advertiserAvatarImageUrl=")),
)

private object UrtTimelineTrendModelFingerprint : Fingerprint(
    definingClass = "Lcom/x/models/timelines/items/",
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("UrtTimelineTrend(timelineTrend=")),
)

private object TimelineTrendModelFingerprint : Fingerprint(
    definingClass = "Lcom/x/models/",
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("TimelineTrend(thumbnailImageUrl="), string(", promotedMetadata=")),
)

private object UrtTimelineEventSummaryModelFingerprint : Fingerprint(
    definingClass = "Lcom/x/models/timelines/items/",
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("UrtTimelineEventSummary(eventSummary=")),
)

private object EventSummaryModelFingerprint : Fingerprint(
    definingClass = "Lcom/x/models/",
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("EventSummary(title="), string(", promotedMetadata=")),
)

internal val newXTimelineAdModelAdapterPatch =
    patch(default = false) {
        dependsOn(newXTimelineModelAdapterPatch)

        execute {
            val filterClass = mutableClassDefBy(TIMELINE_FILTER_DESCRIPTOR)
            val adMatch = TimelineRtbImageAdModelFingerprint.requireSingle("timeline RTB image-ad model")
            filterClass.patchInstanceOfBridge("isTimelineRtbImageAd", adMatch.originalClassDef.type)

            val urtTrendMatch = UrtTimelineTrendModelFingerprint.requireSingle("URT trend item model")
            val trendMatch = TimelineTrendModelFingerprint.requireSingle("trend model")
            val urtEventMatch = UrtTimelineEventSummaryModelFingerprint.requireSingle("URT event summary item model")
            val eventMatch = EventSummaryModelFingerprint.requireSingle("event summary model")

            val urtTrendClass = mutableClassDefBy(urtTrendMatch.originalClassDef.type)
            val trendClass = mutableClassDefBy(trendMatch.originalClassDef.type)
            val urtEventClass = mutableClassDefBy(urtEventMatch.originalClassDef.type)
            val eventClass = mutableClassDefBy(eventMatch.originalClassDef.type)

            val timelineTrendAccessor = urtTrendClass.resolveFieldAccessor(
                urtTrendMatch.fieldForToStringLabel("UrtTimelineTrend(timelineTrend="),
                "URT timeline-trend model",
            )
            val eventSummaryAccessor = urtEventClass.resolveFieldAccessor(
                urtEventMatch.fieldForToStringLabel("UrtTimelineEventSummary(eventSummary="),
                "URT event-summary model",
            )

            filterClass.patchInstanceOfBridge("isTimelineTrend", urtTrendClass.type)
            filterClass.patchObjectAccessorGetter(
                "getTrendEntryId",
                urtTrendClass.type,
                urtTrendClass.resolveFieldAccessor(urtTrendMatch.fieldForToStringLabel(", entryId="), "URT trend entry ID"),
                STRING_DESCRIPTOR,
            )
            filterClass.patchObjectAccessorGetter(
                "getTrendClientEventInfo",
                urtTrendClass.type,
                urtTrendClass.resolveFieldAccessor(
                    urtTrendMatch.fieldForToStringLabel(", clientEventInfo="),
                    "URT trend client-event info",
                ),
            )
            filterClass.patchNestedObjectAccessorGetter(
                "getTrendPromotedMetadata",
                OBJECT_DESCRIPTOR,
                urtTrendClass.type,
                timelineTrendAccessor,
                trendClass.type,
                trendClass.resolveFieldAccessor(
                    trendMatch.fieldForToStringLabel(", promotedMetadata="),
                    "trend promoted metadata",
                ),
            )
            filterClass.patchNestedObjectAccessorGetter(
                "getTrendPromotedDescription",
                STRING_DESCRIPTOR,
                urtTrendClass.type,
                timelineTrendAccessor,
                trendClass.type,
                trendClass.resolveFieldAccessor(
                    trendMatch.fieldForToStringLabel(", promotedDescription="),
                    "trend promoted description",
                ),
            )

            filterClass.patchInstanceOfBridge("isTimelineEventSummary", urtEventClass.type)
            filterClass.patchObjectAccessorGetter(
                "getEventSummaryEntryId",
                urtEventClass.type,
                urtEventClass.resolveFieldAccessor(
                    urtEventMatch.fieldForToStringLabel(", entryId="),
                    "URT event-summary entry ID",
                ),
                STRING_DESCRIPTOR,
            )
            filterClass.patchObjectAccessorGetter(
                "getEventSummaryClientEventInfo",
                urtEventClass.type,
                urtEventClass.resolveFieldAccessor(
                    urtEventMatch.fieldForToStringLabel(", clientEventInfo="),
                    "URT event-summary client-event info",
                ),
            )
            filterClass.patchNestedObjectAccessorGetter(
                "getEventSummaryPromotedMetadata",
                OBJECT_DESCRIPTOR,
                urtEventClass.type,
                eventSummaryAccessor,
                eventClass.type,
                eventClass.resolveFieldAccessor(
                    eventMatch.fieldForToStringLabel(", promotedMetadata="),
                    "event-summary promoted metadata",
                ),
            )
        }
    }

private fun MutableClass.patchNestedObjectAccessorGetter(
    name: String,
    returnType: String,
    outerType: String,
    outerAccessor: app.crimera.patches.newx.models.ModelFieldAccessor,
    innerType: String,
    innerAccessor: app.crimera.patches.newx.models.ModelFieldAccessor,
) {
    val bridge = requireBridge(name, OBJECT_DESCRIPTOR, returnType)
    bridge.patchBridge {
        val receiver = bridge.p0Register
        checkCast(receiver, outerType)
        readModelAccessor(outerAccessor, receiver)
        ifEqz(receiver, Target.Local(NULL_RESULT_LABEL))
        checkCast(receiver, innerType)
        readModelAccessor(innerAccessor, receiver)
        returnObject(receiver)
        label(NULL_RESULT_LABEL)
        constInt(receiver, 0)
        returnObject(receiver)
    }
}

