package app.crimera.patches.newx.timeline

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.models.newXTimelineModelAdapterPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.morphe.patcher.patch.patch

@Suppress("unused")
val newXHideWhoToFollowPatch =
    patch(
        name = "NewX: Hide who to follow",
        description = "Hides recommended-user sections (\"Who to follow\") from NewX timelines and profile pages.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(newXTimelineModelAdapterPatch, newXTimelineFilterPatch)

        newXSettings {
            category(Categories.CONTENT) {
                toggle(
                    id = "newx.content.hide_who_to_follow",
                    strings = settingStrings("piko_newx_hide_who_to_follow_title", summary = "piko_newx_hide_who_to_follow_summary"),
                    order = 200,
                    defaultValue = false,
                )
            }
        }
    }
