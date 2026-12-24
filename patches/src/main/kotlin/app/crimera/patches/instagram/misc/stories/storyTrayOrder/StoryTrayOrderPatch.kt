/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.stories.storyTrayOrder

import app.crimera.bytecode.fieldReference
import app.crimera.bytecode.methodReference
import app.crimera.patches.instagram.entity.reelResponseItem.REEL_RESPONSE_ITEM_INTF
import app.crimera.patches.instagram.entity.reelResponseItem.reelResponseItemEntity
import app.crimera.patches.instagram.entity.userdata.userDataEntity
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.crimera.utils.changeFirstString
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val EXTENSION_CLASS_DESCRIPTOR = "$PATCHES_DESCRIPTOR/story/StoryTrayOrder;"

internal object PopulateStoryTrayFingerprint : Fingerprint(
    returnType = "Z",
    strings = listOf("ReelStore.populateReelsFromReelTrayResponse"),
    filters = listOf(
        fieldAccess(definingClass = "this", type = "Z", opcode = Opcode.IPUT_BOOLEAN),
        // Says whether the tray is sorted. Instagram resets it here for all but the second part of a
        // streamed response.
        fieldAccess(definingClass = "this", type = "Z", opcode = Opcode.IPUT_BOOLEAN),
        fieldAccess(
            definingClass = "this",
            type = "Ljava/util/concurrent/atomic/AtomicBoolean;",
            opcode = Opcode.IGET_OBJECT,
            location = MatchAfterImmediately(),
        ),
        // Both parts get here once their stories are in the tray, before it is shown.
        methodCall(smali = "Ljava/util/AbstractCollection;->clear()V"),
        methodCall(smali = "Ljava/lang/Boolean;->valueOf(Z)Ljava/lang/Boolean;", location = MatchAfterImmediately()),
        opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
    ),
)

internal object SortStoryTrayFingerprint : Fingerprint(
    classFingerprint = PopulateStoryTrayFingerprint,
    returnType = "L",
    parameters = listOf("L", "Ljava/util/Collection;", "Z"),
    filters = listOf(
        // Ranks the stories. Instagram also ranks the highlights on profiles with this method.
        methodCall(opcode = Opcode.INVOKE_STATIC, parameters = listOf(USER_SESSION_CLASS, "Ljava/util/List;")),
        opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
        fieldAccess(type = "Ljava/util/Map;", opcode = Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
    ),
)

internal object AddNextStoryTrayPageFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Ljava/lang/Object;"),
    strings = listOf("on_reel_tray_response_tailload"),
    filters = listOf(
        // Takes the IDs that the page was asked for off the list of remaining ones.
        methodCall(smali = "Ljava/util/AbstractCollection;->removeAll(Ljava/util/Collection;)Z"),
        // Sorts only the new page.
        methodCall(opcode = Opcode.INVOKE_STATIC, parameters = listOf("L", "Ljava/util/Collection;", "Z")),
        // Adds it to the end of the tray.
        methodCall(opcode = Opcode.INVOKE_VIRTUAL, parameters = listOf("Ljava/util/Collection;"), returnType = "V"),
        opcode(Opcode.IGET_OBJECT, MatchAfterImmediately()),
    ),
)

internal object StoryTrayResponseFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("ReelTrayManager.onReelTrayResponseReady - useCache: "),
    filters = listOf(
        fieldAccess(definingClass = "this", type = "Ljava/util/ArrayList;", opcode = Opcode.IGET_OBJECT),
        methodCall(smali = "Ljava/util/AbstractCollection;->clear()V", location = MatchAfterImmediately()),
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            parameters = listOf(USER_SESSION_CLASS),
            returnType = "Z",
            location = MatchAfterImmediately(),
        ),
    ),
)

internal object RequestNextStoryTrayPageFingerprint : Fingerprint(
    classFingerprint = StoryTrayResponseFingerprint,
    returnType = "V",
    parameters = listOf("Ljava/lang/String;"),
    filters = listOf(
        fieldAccess(opcode = Opcode.IGET_OBJECT),
        fieldAccess(type = "Ljava/util/Map;", opcode = Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
        string("reel_ids_to_fetch"),
    ),
)

internal object StoryTrayRequestFinishedFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("L"),
    strings = listOf("instagram_stories_request_completed", "REEL_TRAY_RESPONSE_RECEIVED"),
)

internal object GetServerItemExtensionFingerprint : Fingerprint(
    name = "getServerItem",
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
)

internal object RequestNextPageExtensionFingerprint : Fingerprint(
    name = "requestNextPage",
    definingClass = EXTENSION_CLASS_DESCRIPTOR,
)

private fun MutableMethod.changeSorted(
    index: Int,
    freeRegister: Int,
    storeRegister: Int,
    sortedField: FieldReference,
) =
    addInstructions(
        index,
        """
        iget-boolean v$freeRegister, v$storeRegister, $sortedField
        invoke-static { v$freeRegister }, $EXTENSION_CLASS_DESCRIPTOR->keepSorted(Z)Z
        move-result v$freeRegister
        iput-boolean v$freeRegister, v$storeRegister, $sortedField
        """.trimIndent(),
    )

@Suppress("unused")
val storyTrayOrderPatch =
    patch(
        name = "Story tray order",
        description = "Choose which stories come first in the story tray",
    ) {
        dependsOn(settingsPatch, reelResponseItemEntity, userDataEntity)

        compatibleWith(COMPATIBILITY_INSTAGRAM)

        execute {
            SortStoryTrayFingerprint.let {
                val rankStories = it.instructionMatches[0].methodReference
                GetServerItemExtensionFingerprint.changeFirstString(
                    classDefBy(rankStories.definingClass).fields.single { field -> field.type == REEL_RESPONSE_ITEM_INTF }.name,
                )

                val comparator = rankStories.returnType
                val ranks = classDefBy(comparator).fields.single { field -> field.type == "Ljava/lang/Object;" }.name
                val comparatorRegister = (it.instructionMatches[1].instruction as OneRegisterInstruction).registerA
                val freeRegister = (it.instructionMatches[2].instruction as TwoRegisterInstruction).registerA

                it.method.addInstructions(
                    it.instructionMatches[2].index,
                    """
                    iget-object v$freeRegister, v$comparatorRegister, $comparator->$ranks:Ljava/lang/Object;
                    check-cast v$freeRegister, Ljava/util/Map;
                    invoke-static { v$freeRegister }, $EXTENSION_CLASS_DESCRIPTOR->reorder(Ljava/util/Map;)V
                    """.trimIndent(),
                )
            }

            val (loadedStories, loadedStoriesMap) = RequestNextStoryTrayPageFingerprint.instructionMatches
            val sortedField = PopulateStoryTrayFingerprint.instructionMatches[1].fieldReference
            PopulateStoryTrayFingerprint.let {
                val match = it.instructionMatches[0]
                val instruction = match.instruction as TwoRegisterInstruction
                val freeRegister = (it.instructionMatches[5].instruction as OneRegisterInstruction).registerA

                it.method.addInstructions(
                    it.instructionMatches[4].index,
                    """
                    iget-object v$freeRegister, v${instruction.registerB}, ${loadedStories.fieldReference}
                    iget-object v$freeRegister, v$freeRegister, ${loadedStoriesMap.fieldReference}
                    invoke-static { v${instruction.registerB}, v$freeRegister }, $EXTENSION_CLASS_DESCRIPTOR->onTrayStored(Ljava/lang/Object;Ljava/util/Map;)V
                    """.trimIndent(),
                )
                it.method.changeSorted(match.index + 1, instruction.registerA, instruction.registerB, sortedField)
            }
            AddNextStoryTrayPageFingerprint.let {
                val match = it.instructionMatches[3]
                val instruction = match.instruction as TwoRegisterInstruction
                it.method.changeSorted(match.index, instruction.registerA, instruction.registerB, sortedField)

                val removeIds = it.instructionMatches[0]
                val requestedIdsRegister = (removeIds.instruction as FiveRegisterInstruction).registerD
                it.method.addInstructions(
                    removeIds.index + 1,
                    "invoke-static { v$requestedIdsRegister }, $EXTENSION_CLASS_DESCRIPTOR->onPageReceived(Ljava/util/Collection;)V",
                )
            }

            StoryTrayResponseFingerprint.let {
                val (getRemainingIds, _, sessionCall) = it.instructionMatches
                val remainingIds = getRemainingIds.instruction as TwoRegisterInstruction
                val sessionRegister = (sessionCall.instruction as FiveRegisterInstruction).registerC

                it.method.addInstructions(
                    sessionCall.index,
                    "invoke-static { v${remainingIds.registerB}, v$sessionRegister, v${remainingIds.registerA} }, $EXTENSION_CLASS_DESCRIPTOR->onTrayResponse(Ljava/lang/Object;${USER_SESSION_CLASS}Ljava/util/List;)V",
                )
            }
            RequestNextPageExtensionFingerprint.changeFirstString(RequestNextStoryTrayPageFingerprint.originalMethod.name)
            val storiesRegister = (loadedStoriesMap.instruction as TwoRegisterInstruction).registerA
            RequestNextStoryTrayPageFingerprint.method.addInstructions(
                loadedStoriesMap.index + 1,
                """
                invoke-static { v$storiesRegister }, $EXTENSION_CLASS_DESCRIPTOR->withoutKept(Ljava/util/Map;)Ljava/util/Map;
                move-result-object v$storiesRegister
                """.trimIndent(),
            )
            StoryTrayRequestFinishedFingerprint.method.addInstructions(
                0,
                "invoke-static { }, $EXTENSION_CLASS_DESCRIPTOR->onTrayRequestFinished()V",
            )

            enableSettings("storyTrayOrder")
        }
    }
