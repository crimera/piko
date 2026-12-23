package app.crimera.patches.newx.misc.customsharingdomain

import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.patch.patch

@Suppress("unused")
val newXPermanentShareLinksPatch =
    patch(
        name = "NewX: Permanent share links",
        description = "Uses stable account and post IDs in shared links when enabled.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        newXToggle(
            id = "newx.links.permanent_share_links",
            category = Categories.LINKS,
            strings = settingStrings("piko_newx_permanent_share_links_title", summary = "piko_newx_permanent_share_links_summary"),
            order = 510,
            defaultValue = false,
        )

        dependsOn(newXSharedUrlRewritePatch)
    }
