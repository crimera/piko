package app.crimera.patches.newx.ads

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.timeline.newXContentDisclosureModelAdapterPatch
import app.crimera.patches.newx.timeline.newXTimelineFilterPatch
import app.crimera.patches.newx.timeline.patchPaidPromotionDisclosureAccessor
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.morphe.patcher.patch.patch

@Suppress("unused")
val newXHideAdsPatch =
    patch(
        name = "NewX: Remove ads",
        description = "Filters promoted posts and modules from NewX timelines, with an option to hide paid partnerships.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXTimelineAdModelAdapterPatch, newXContentDisclosureModelAdapterPatch, newXTimelineFilterPatch)

        newXSettings {
            category(Categories.CONTENT) {
                toggle(
                    id = "newx.content.filter_promoted_posts",
                    strings = settingStrings("piko_newx_filter_promoted_posts_title", summary = "piko_newx_filter_promoted_posts_summary"),
                    order = 100,
                    defaultValue = true,
                )
                toggle(
                    id = "newx.content.hide_paid_partnerships",
                    strings = settingStrings("piko_newx_hide_paid_partnerships_title", summary = "piko_newx_hide_paid_partnerships_summary"),
                    order = 110,
                    defaultValue = false,
                )
            }
        }

        execute {
            patchPaidPromotionDisclosureAccessor()
        }
    }
