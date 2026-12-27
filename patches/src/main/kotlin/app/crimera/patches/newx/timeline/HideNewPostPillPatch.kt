package app.crimera.patches.newx.timeline

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.returnVoidIfEnabled
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.common.hasComposeShape
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.string
import app.morphe.patcher.patch.patch

private object NewXNewPostsPillFingerprint : Fingerprint(
    definingClass = "Lcom/x/urt/instructions/",
    returnType = "V",
    filters = listOf(string("ntp")),
    custom = { method, _ ->
        method.parameterDescriptors().hasComposeShape(
            required =
                // `Modifier` is optional: 12.32 dropped it from the renderer.
                listOf(
                    "Lkotlin/jvm/functions/Function0;",
                    "Landroidx/compose/runtime/Composer;",
                ),
            last = "I",
        )
    },
)

@Suppress("unused")
val hideNewPostPillPatch =
    patch(
        name = "NewX: Hide new posts pill",
        description = "Hides the new posts pill in NewX timelines.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        val hideNewPostPill =
            newXToggle(
                id = "newx.timeline.hide_new_post_pill",
                category = Categories.TIMELINE,
                strings = settingStrings("piko_newx_hide_new_post_pill_title", summary = "piko_newx_hide_new_post_pill_summary"),
                order = 200,
                defaultValue = true,
            )

        execute {
            val match = requireExactlyOne(
                "NewX new-post pill renderer",
                NewXNewPostsPillFingerprint.scopedMatchAll(),
            ) { it.originalMethod.toString() }
            hideNewPostPill.returnVoidIfEnabled(match.method, 0)
        }
    }
