package app.crimera.patches.newx.timeline

import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.Groups
import app.crimera.patches.settings.group
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.settings.returnVoidIfEnabled
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.common.requireExactlyOne
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.Match
import app.morphe.patcher.literal
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val COMPOSE_PACKAGE_SCOPE = "Landroidx/compose/"
private const val FUNCTION_ZERO_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
private const val FUNCTION_ONE_DESCRIPTOR = "Lkotlin/jvm/functions/Function1;"
private const val MODIFIER_DESCRIPTOR = "Landroidx/compose/ui/Modifier;"
private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
private const val INTEGER_DESCRIPTOR = "I"
private const val BOOLEAN_DESCRIPTOR = "Z"

// android.R.string "add_tab" ("Add tab"): the content description only the home timeline
// add-tab button carries. The resource id is stable across the declared NewX targets.
private const val ADD_TAB_STRING_RESOURCE_NAME = "add_tab"

private const val COMPOSE_PAGER_SCOPE = "Landroidx/compose/foundation/pager/"

// Required semantic parameters of both renderer variants. Only presence is constrained: the flag
// band, tab styling models (12.50 added `com/x/ui/common/tabs/d0` before the callback) and
// trailing change masks are auxiliary and may move or grow between releases.
private const val TIMELINE_TABS_MIN_PAGE_CALLBACKS = 2
private const val TIMELINE_TABS_MIN_FLAGS = 1

/** The two renderer variants: a static strip, and the one driven by the home pager state. */
private enum class TimelineTabsVariant { STATIC, PAGER }

/** The button takes only its click callback; flags and change masks around it are auxiliary. */
private val TIMELINE_ADD_TAB_OBJECTS = setOf(FUNCTION_ZERO_DESCRIPTOR, COMPOSER_DESCRIPTOR)

private object NewXTimelineTabsBarFingerprint : Fingerprint(
    returnType = "V",
    custom = { method, _ -> method.isTimelineTabsRenderer() },
)

private object NewXTimelineAddTabButtonFingerprint : Fingerprint(
    returnType = "V",
    // Resource ids shift whenever the app adds a string (12.32 moved `add_tab` by one), so the id is
    // resolved by name at match time. Package-agnostic because R8 repackages the home-tabbed
    // composables across unrelated packages (e.g. `com/x/subscriptions/` in 12.54.2).
    filters = listOf(literal({ resourceId(ResourceType.STRING, ADD_TAB_STRING_RESOURCE_NAME) })),
    custom = { method, _ -> method.isTimelineAddTabButton() },
)

@Suppress("unused")
val newXHideTimelineTabsBarPatch =
    patch(
        name = "NewX: Hide timeline tabs bar",
        description = "Removes the For You and Following tabs bar from NewX home timelines, with an option to hide the add-tab (+) button.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)

        val (hideTimelineTabsBar, hideTimelineAddTab) =
            newXSettings {
                category(Categories.TIMELINE) {
                    group(Groups.TIMELINE_TABS) {
                        val hideTabsBar =
                            toggle(
                                id = "newx.timeline.hide_tabs_bar",
                                strings = settingStrings("piko_newx_hide_timeline_tabs_title", summary = "piko_newx_hide_timeline_tabs_summary"),
                                order = 200,
                                defaultValue = false,
                                rebootApp = true,
                            )
                        val hideAddTab =
                            toggle(
                                id = "newx.timeline.hide_add_tab_button",
                                strings = settingStrings("piko_newx_hide_timeline_add_tab_title", summary = "piko_newx_hide_timeline_add_tab_summary"),
                                order = 300,
                                defaultValue = false,
                                rebootApp = true,
                            )
                        hideTabsBar to hideAddTab
                    }
                }
            }

        execute {
            val addTabButton =
                requireExactlyOne(
                    label = "NewX timeline add-tab button",
                    candidates = NewXTimelineAddTabButtonFingerprint.matchAllOrNull().orEmpty(),
                )
            val matches = NewXTimelineTabsBarFingerprint.matchAll(addTabButton.originalClassDef)
            matches.requireTimelineTabsRenderers()
            matches.forEach { match ->
                hideTimelineTabsBar.returnVoidIfEnabled(match.method, 0)
            }

            hideTimelineAddTab.returnVoidIfEnabled(addTabButton.method, 0)
        }
}

private fun Method.isTimelineAddTabButton(): Boolean {
    if (!AccessFlags.STATIC.isSet(accessFlags)) return false
    val (auxiliary, objects) =
        parameterDescriptors().partition { it == INTEGER_DESCRIPTOR || it == BOOLEAN_DESCRIPTOR }
    return objects.size == 2 && objects.toSet() == TIMELINE_ADD_TAB_OBJECTS && INTEGER_DESCRIPTOR in auxiliary
}

private fun Method.isTimelineTabsRenderer(): Boolean = timelineTabsVariant() != null

/**
 * Returns the renderer variant when this method is a timeline tabs renderer, or null.
 *
 * A renderer is a static `@Composable` that takes the pages model,
 * the page-select callbacks, at least one flag, an action callback and a `Modifier`, and which
 * draws exactly one app-owned tabs composable. The pager variant is the one taking a
 * Compose pager state that it forwards to that composable.
 */
private fun Method.timelineTabsVariant(): TimelineTabsVariant? {
    if (!AccessFlags.STATIC.isSet(accessFlags)) return null

    val parameters = parameterTypes.map(CharSequence::toString)
    if (!parameters.hasTimelineTabsParameters()) return null

    val tabsCalls =
        implementation?.instructions?.mapNotNull(Instruction::timelineTabsComposeCall) ?: return null
    if (tabsCalls.size != 1) return null
    val tabsCall = tabsCalls[0]

    val pagerStates = parameters.filter { it.startsWith(COMPOSE_PAGER_SCOPE) }
    return when (pagerStates.size) {
        0 -> TimelineTabsVariant.STATIC
        1 ->
            TimelineTabsVariant.PAGER.takeIf {
                tabsCall.parameterTypes.any { it.toString() == pagerStates.single() }
            }
        else -> null
    }
}

/** The app models a renderer takes: the pages model, and tab styling in some releases. */
private fun List<String>.modelDescriptors(): List<String> =
    filter { type ->
        type.isObjectDescriptor() && !type.startsWith(COMPOSE_PAGER_SCOPE) && type !in RENDERER_SLOT_DESCRIPTORS
    }

private val RENDERER_SLOT_DESCRIPTORS =
    setOf(FUNCTION_ZERO_DESCRIPTOR, FUNCTION_ONE_DESCRIPTOR, MODIFIER_DESCRIPTOR, COMPOSER_DESCRIPTOR)

private fun List<String>.hasTimelineTabsParameters(): Boolean {
    if (modelDescriptors().isEmpty()) return false

    // Composer followed only by change masks closes every lowered composable.
    val composerIndex = indexOf(COMPOSER_DESCRIPTOR)
    if (composerIndex < 0 || composerIndex != lastIndexOf(COMPOSER_DESCRIPTOR)) return false
    val masks = subList(composerIndex + 1, size)
    if (masks.isEmpty() || masks.any { it != INTEGER_DESCRIPTOR }) return false

    val semantic = subList(0, composerIndex)
    return semantic.count { it == FUNCTION_ONE_DESCRIPTOR } >= TIMELINE_TABS_MIN_PAGE_CALLBACKS &&
        semantic.count { it == BOOLEAN_DESCRIPTOR } >= TIMELINE_TABS_MIN_FLAGS &&
        FUNCTION_ZERO_DESCRIPTOR in semantic &&
        semantic.count { it == MODIFIER_DESCRIPTOR } == 1
}

private fun Instruction.timelineTabsComposeCall(): MethodReference? {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return null

    val reference = getReference<MethodReference>() ?: return null
    // The tabs composable is the app's own; Compose layouts share its parameter roles.
    if (reference.definingClass.startsWith(COMPOSE_PACKAGE_SCOPE)) return null
    if (reference.returnType != "V") return null

    val parameters = reference.parameterTypes.map(CharSequence::toString)
    val composerIndex = parameters.indexOfLast { it == COMPOSER_DESCRIPTOR }
    if (composerIndex < 0) return null
    if (parameters.count { it == COMPOSER_DESCRIPTOR } != 1) return null
    if (MODIFIER_DESCRIPTOR !in parameters || FUNCTION_ONE_DESCRIPTOR !in parameters) return null

    val flags = parameters.drop(composerIndex + 1)
    return reference.takeIf { flags.size >= 2 && flags.all { it == INTEGER_DESCRIPTOR } }
}

private fun String.isObjectDescriptor(): Boolean = startsWith('L') && endsWith(';')

private fun List<Match>.requireTimelineTabsRenderers() {
    val variants =
        map { match ->
            match.originalMethod.timelineTabsVariant()
                ?: throw PatchException("Matched timeline tabs renderer lost its shape: ${match.originalMethod}")
        }
    val actualVariantCounts = variants.groupingBy { it }.eachCount()
    val expectedVariantCounts = TimelineTabsVariant.entries.associateWith { 1 }
    val owners = map { it.originalMethod.definingClass }.distinct()
    // Both variants draw the same pages model; styling models may belong to one of them only.
    val pagesDescriptors =
        map { it.originalMethod.parameterDescriptors().modelDescriptors().toSet() }.reduceOrNull(Set<String>::intersect).orEmpty()

    if (
        size == expectedVariantCounts.values.sum() &&
        actualVariantCounts == expectedVariantCounts &&
        owners.size == 1 &&
        pagesDescriptors.isNotEmpty()
    ) {
        return
    }

    throw PatchException(
        "Expected one NewX timeline tabs renderer for each variant ${TimelineTabsVariant.entries} " +
            "in one owner with one shared pages type; found $size: " +
            "variants=$actualVariantCounts, owners=$owners, pages=$pagesDescriptors, " +
            "candidates=${joinToString { it.originalMethod.toString() }}",
    )
}
