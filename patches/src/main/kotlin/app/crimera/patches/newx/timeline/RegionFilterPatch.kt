package app.crimera.patches.newx.timeline

import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.timeline.postfilter.newXTimelineTextModelAdapterPatch
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.input
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.morphe.patcher.patch.patch

@Suppress("unused")
val newXRegionFilterPatch =
    patch(
        name = "NewX: Hide posts from regions",
        description = "Hides NewX posts whose author's X-reported location matches a country or region list.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(newXTimelineTextModelAdapterPatch, newXTimelineFilterPatch)

        newXSettings {
            category(Categories.CONTENT) {
                toggle(
                    id = "newx.content.region_filter.enabled",
                    strings = settingStrings("piko_newx_region_filter_enabled_title", summary = "piko_newx_region_filter_enabled_summary"),
                    order = 260,
                    defaultValue = false,
                )
                input(
                    id = "newx.content.region_filter.blocked",
                    strings = settingStrings("piko_newx_region_filter_blocked_title", summary = "piko_newx_region_filter_blocked_summary"),
                    order = 270,
                    defaultValue = "",
                )
            }
        }
    }
