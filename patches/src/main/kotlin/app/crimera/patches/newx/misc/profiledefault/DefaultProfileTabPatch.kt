/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.profiledefault

import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.declaredParameterRegister
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.featureflags.featureFlagPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXSingleChoice
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.PROFILE_DEFAULT_TAB_RESOLVER_DESCRIPTOR
import app.crimera.patches.newx.utils.setNewXFeatureFlag
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.patch

private const val PROFILE_TIMELINE_SCOPE = "Lcom/x/profile/timeline/"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"

/** The component behind a profile tab with a dropdown. It takes `(tabTypes, initialTabType, ...)`. */
private object CombinedProfileTimelineFingerprint : Fingerprint(
    definingClass = PROFILE_TIMELINE_SCOPE,
    name = "<init>",
    returnType = "V",
    custom = { method, classDef ->
        classDef.interfaces.any { it.startsWith(PROFILE_TIMELINE_SCOPE) } &&
            method.parameterTypes.size >= 3 &&
            method.parameterTypes[0].toString() == LIST_DESCRIPTOR &&
            method.parameterTypes[1].startsWith("Lcom/x/profile/")
    },
)

@Suppress("unused")
val newXDefaultProfileTabPatch =
    patch(
        name = "NewX: Set default profile posts",
        description = "Lets you choose whether a profile opens on All, Posts or Highlights.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(featureFlagPatch)

        newXSingleChoice(
            id = "newx.post_actions_media.profile_default_tab",
            category = Categories.POST_ACTIONS_MEDIA,
            strings =
                settingStrings(
                    "piko_newx_profile_default_tab_title",
                    summary = "piko_newx_profile_default_tab_summary",
                ),
            order = 145,
            defaultValue = "Posts",
            options =
                listOf(
                    choice("All", "piko_newx_profile_default_tab_all"),
                    choice("Posts", "piko_newx_profile_default_tab_posts"),
                    choice("Highlights", "piko_newx_profile_default_tab_highlights"),
                ),
        )

        execute {
            // X only offers All in the dropdown while this flag is on.
            setNewXFeatureFlag("x_lite_profile_all_posts_tab_enabled", enabled = true)

            val method =
                requireExactlyOne(
                    "NewX combined profile timeline constructor",
                    CombinedProfileTimelineFingerprint.scopedMatchAll(),
                ) { it.originalMethod.toString() }.method
            val tabTypes = declaredParameterRegister(method, 0)
            val initialTabType = declaredParameterRegister(method, 1)

            method.insertHook(index = 0) {
                invokeStatic(
                    methodReference(
                        "$PROFILE_DEFAULT_TAB_RESOLVER_DESCRIPTOR->" +
                            "resolve($LIST_DESCRIPTOR$OBJECT_DESCRIPTOR)$OBJECT_DESCRIPTOR",
                    ),
                    tabTypes,
                    initialTabType,
                )
                moveResult(initialTabType, OBJECT_DESCRIPTOR)
                checkCast(initialTabType, method.parameterTypes[1].toString())
            }
        }
    }
