/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.profilesorting

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.misc.featureflags.featureFlagPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.choice
import app.crimera.patches.newx.settings.newXSingleChoice
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.PROFILE_POST_SORTING_RESOLVER_DESCRIPTOR
import app.crimera.patches.newx.utils.setNewXFeatureFlag
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAllOrNull
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private fun isProfileTimelineComponent(classDef: ClassDef) =
    classDef.interfaces.any { it.startsWith("Lcom/x/profile/timeline/") }

/** Targets the profile timeline component's Boolean state that selects latest versus popular posts. */
private object NewXProfilePostSortingStateFingerprint : Fingerprint(
    definingClass = "Lcom/x/profile/timeline/",
    name = "<init>",
    filters = listOf(
        fieldAccess(opcode = Opcode.SGET_OBJECT, smali = "Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;"),
        // Flow seeded with the Boolean.
        methodCall(
            definingClass = "Lkotlinx/coroutines/flow/",
            parameters = listOf("Ljava/lang/Object;"),
            location = MatchAfterImmediately(),
        ),
    ),
    custom = { method, classDef ->
        isProfileTimelineComponent(classDef) &&
            method.parameterTypes.firstOrNull() == "Ljava/util/List;" &&
            method.parameterTypes.getOrNull(1).toString().startsWith("Lcom/x/profile/")
    },
)

@Suppress("unused")
val newXDefaultProfilePostSortingPatch =
    patch(
        name = "NewX: Set default profile post sorting",
        description = "Lets you choose whether profile posts open sorted by the most recent or popular posts.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(featureFlagPatch)

        newXSingleChoice(
            id = "newx.post_actions_media.profile_post_sort_default",
            category = Categories.POST_ACTIONS_MEDIA,
            strings = settingStrings("piko_newx_profile_post_sort_default_title", summary = "piko_newx_profile_post_sort_default_summary"),
            order = 150,
            defaultValue = "Latest",
            options =
                listOf(
                    choice("Latest", "piko_newx_profile_post_sort_latest"),
                    choice("Popular", "piko_newx_profile_post_sort_popular"),
                ),
        )

        execute {
            setNewXFeatureFlag("x_lite_profile_timeline_sorting_enabled", enabled = true)
            setNewXFeatureFlag("x_lite_profile_all_posts_tab_enabled", enabled = true)

            val match = requireExactlyOne(
                "profile post sorting state initializer",
                NewXProfilePostSortingStateFingerprint.scopedMatchAllOrNull().orEmpty(),
            )
            val method = match.method
            val (falseAnchor, flowAnchor) = match.instructionMatches
            val falseSgetInstruction = falseAnchor.instruction as? OneRegisterInstruction
                ?: throw PatchException("Profile post sorting Boolean.FALSE seed has no destination register")

            method.insertHook(
                index = flowAnchor.index,
                // The old plain insertion left any incoming label on the flow seed behind the
                // rewrite, so a branch targeting it kept skipping the replacement. Keep that
                // policy instead of making those paths run the hook.
                relocateBranchTargets = false,
            ) {
                invokeStatic(
                    methodReference(
                        "$PROFILE_POST_SORTING_RESOLVER_DESCRIPTOR->getDefault()Ljava/lang/Boolean;",
                    ),
                )
                // The seed register feeds the flow factory behind the seed, so the replacement has
                // to land in the same register rather than a scratch one.
                moveResult(falseSgetInstruction.registerA, "Ljava/lang/Boolean;")
            }
        }
    }
