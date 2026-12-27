/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.distractionFree.suggestedProfiles

import app.crimera.patches.instagram.misc.extension.sharedExtensionPatch
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.HOOK_FLAGS_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.enableSettings
import app.crimera.patches.instagram.utils.returnOfflineRequestIf
import app.morphe.patcher.Match
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val SUGGESTED_PROFILES = "$PATCHES_DESCRIPTOR/SuggestedProfiles;"

private fun Match.filterSuggestionFlag() {
    val result = instructionMatches.last()
    val register = result.instruction.registersUsed.single()
    method.addInstructions(
        result.index + 1,
        """
        invoke-static/range {v$register .. v$register}, $SUGGESTED_PROFILES->showSuggestedUsers(Z)Z
        move-result v$register
        """.trimIndent(),
    )
}

private fun MutableMethod.filterSuggestedSection(index: Int, register: Int) {
    addInstructions(index, """
        invoke-static/range {v$register .. v$register}, $SUGGESTED_PROFILES->filterSuggestedSection(Ljava/lang/String;)Ljava/lang/String;
        move-result-object v$register
    """.trimIndent())
}

internal val inboxSuggestionsPatch = patch {
    dependsOn(sharedExtensionPatch)
    execute {
        // Both cached and fresh inbox results use this predicate before building account rows.
        val category = InboxSuggestionCategoryFingerprint.match()
        val name = category.instructionMatches.first().instruction.registersUsed.single()
        if (name != category.method.implementation!!.registerCount - 1) {
            throw PatchException("Expected the inbox category name in p1")
        }
        category.method.addInstructions(
            0,
            """
            invoke-static/range {p1 .. p1}, $HOOK_FLAGS_DESCRIPTOR->hideInboxSuggestions(Ljava/lang/String;)Z
            move-result t0
            if-eqz t0, :original
            const/4 t0, 0x0
            return t0
            """.trimIndent(),
            ExternalLabel("original", category.method.getInstruction(0)),
        )
    }
}

@Suppress("unused")
val disableDiscoverPeoplePatch =
    patch(
        name = "Disable discover people",
        description = "Hides suggested accounts",
    ) {
        dependsOn(settingsPatch, inboxSuggestionsPatch)
        compatibleWith(COMPATIBILITY_INSTAGRAM)

        execute {
            // Reject these requests before the HTTP cache can return saved recommendations.
            ApiRequestBuilderFingerprint.let {
                val pathCheck = it.instructionMatches[1]
                val path = pathCheck.instruction.registersUsed.single()
                if (it.instructionMatches[3].instruction.registersUsed.last() != path) {
                    throw PatchException("Request constructor does not receive the checked path")
                }
                it.method.returnOfflineRequestIf(
                    pathCheck.index + 1,
                    "invoke-static/range {v$path .. v$path}, $SUGGESTED_PROFILES->hideAdditionalAccounts(Ljava/lang/String;)Z",
                )
            }
            hideActivityFeedSuggestions()
            hideReelsSuggestions()

            MutualFollowersResponseFingerprint.let {
                val keyIndex = it.instructionMatches[1].index
                val register = it.instructionMatches[1].getInstruction<OneRegisterInstruction>().registerA
                it.method.filterSuggestedSection(keyIndex + 1, register)
            }

            FollowListSuggestionsFingerprint.match().filterSuggestionFlag()
            FollowRequestSuggestionsFingerprint.matchAll(2..2).forEach { it.filterSuggestionFlag() }

            FriendingCenterResponseParserFingerprint.let {
                val index = it.instructionMatches.first().index
                val register = it.instructionMatches.first().instruction.registersUsed.first()
                it.method.filterSuggestedSection(index, register)
            }

            enableSettings("disableDiscoverPeople")
        }
    }
