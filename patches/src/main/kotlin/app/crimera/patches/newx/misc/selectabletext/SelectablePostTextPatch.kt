package app.crimera.patches.newx.misc.selectabletext

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.misc.postoptions.SELECTABLE_TEXT_ACTION
import app.crimera.patches.newx.misc.postoptions.newXPostOption
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.morphe.patcher.patch.patch

private const val SELECTABLE_POST_TEXT_HANDLER =
    "Lapp/morphe/extension/newx/misc/SelectablePostTextHandler;"

/**
 * Partial copy for NewX post text: adds a "Select text" option to post menus that
 * shows the post text in a selectable view, so part of it (for example just a link
 * inside the text) can be drag-selected and copied.
 *
 * Wrapping the timeline's Compose Text in a SelectionContainer is not what this does:
 * no existing NewX patch hooks a Compose text renderer, and the composable that
 * renders post text has no fingerprint in this repo. The sheet reuses the same
 * selectable-TextView pattern the translator's bottom sheet already uses.
 */
@Suppress("unused")
val newXSelectablePostTextPatch =
    patch(
        name = "NewX: Selectable post text",
        description = "Adds a Select text option to NewX post menus that shows the post text in a selectable view, so part of it can be copied.",
        default = false,
    ) {
        unsupportedOnMount(default = false)
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        newXSettings {
            category(Categories.POST_ACTIONS_MEDIA) {
                toggle(
                    id = "newx.content.selectable_post_text",
                    strings = settingStrings("piko_newx_selectable_post_text"),
                    order = 100,
                    defaultValue = true,
                )
            }
        }
        newXPostOption(
            handlerDescriptor = SELECTABLE_POST_TEXT_HANDLER,
            actionName = SELECTABLE_TEXT_ACTION,
            iconResourceName = "ic_vector_filter",
            order = 290,
        )
    }
