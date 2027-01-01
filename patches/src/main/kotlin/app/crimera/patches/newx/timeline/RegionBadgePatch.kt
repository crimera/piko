package app.crimera.patches.newx.timeline

import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.newx.models.requireSingle
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.timeline.postfilter.newXTimelineTextModelAdapterPatch
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.AccessFlags

private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
private const val REGION_BADGE_DESCRIPTOR =
    "Lapp/morphe/extension/newx/timeline/RegionFilter;->decorateName" +
        "($STRING_DESCRIPTOR$STRING_DESCRIPTOR)$STRING_DESCRIPTOR"

/**
 * Shared name-row composable: name, handle, badges, then the Compose text-styling parameters.
 * The immutable-list, font, text-style and user types are matched by shape because R8 renames the
 * app-owned ones between releases.
 */
private object NameRowComposableFingerprint : Fingerprint(
    returnType = "V",
    custom = { method, _ ->
        val parameters = method.parameterTypes.map(CharSequence::toString)
        AccessFlags.STATIC.isSet(method.accessFlags) &&
            parameters.size == 17 &&
            parameters[0] == STRING_DESCRIPTOR &&
            parameters[1] == STRING_DESCRIPTOR &&
            parameters[2].startsWith("Lkotlinx/collections/immutable/") &&
            parameters[3] == "Landroidx/compose/ui/Modifier;" &&
            parameters[4] == "Lkotlin/time/Instant;" &&
            parameters[5] == STRING_DESCRIPTOR &&
            parameters[6] == "Landroidx/compose/ui/text/font/t;" &&
            parameters[7] == "J" &&
            parameters[8] == "J" &&
            parameters[9] == "F" &&
            parameters[10] == "Landroidx/compose/ui/text/b1;" &&
            parameters[11].startsWith("Lkotlinx/collections/immutable/") &&
            parameters[12].startsWith("Lcom/x/") &&
            parameters[12].endsWith(";") &&
            parameters[13] == COMPOSER_DESCRIPTOR &&
            parameters[14] == "I" &&
            parameters[15] == "I" &&
            parameters[16] == "I"
    },
)

@Suppress("unused")
val newXRegionBadgePatch =
    patch(
        name = "NewX: Show region badge",
        description = "Shows the author's X-reported two-letter country code before their name in NewX.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(newXTimelineTextModelAdapterPatch, newXTimelineFilterPatch)

        newXSettings {
            category(Categories.CONTENT) {
                toggle(
                    id = "newx.content.region_badge.enabled",
                    strings = settingStrings("piko_newx_region_badge_enabled_title", summary = "piko_newx_region_badge_enabled_summary"),
                    order = 250,
                    defaultValue = true,
                )
            }
        }

        execute {
            val nameRow = NameRowComposableFingerprint.requireSingle("name row composable").method
            val nameRegister = nameRow.p0Register
            nameRow.insertHook(index = 0, relocateBranchTargets = false) {
                invokeStatic(
                    methodReference(REGION_BADGE_DESCRIPTOR),
                    nameRegister,
                    nameRegister + 1,
                )
                moveResult(nameRegister, STRING_DESCRIPTOR)
            }
        }
    }
