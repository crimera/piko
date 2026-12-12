/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.distractionFree

import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.getMutableMethod
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode

private const val EXTENSION_CLASS_DESCRIPTOR =
    "$PATCHES_DESCRIPTOR/feed/LimitFeedToFollowingProfiles;"

private object FeedCacheWriterCallFingerprint : Fingerprint(
    isStatic = true,
    filters = listOf(
        string("feed/timeline/"),
        string("pagination_source"),
        methodCall(smali = "Ljava/util/Map;->get(Ljava/lang/Object;)Ljava/lang/Object;", location = MatchAfterImmediately()),
        methodCall(parameters = listOf(USER_SESSION_CLASS, "Z"), returnType = "L", opcode = Opcode.INVOKE_STATIC),
    ),
)

private object MainFeedRequestParametersFingerprint : Fingerprint(
    returnType = "V",
    filters = listOf(
        string("pagination_source"),
        methodCall(
            parameters = listOf("Ljava/lang/String;", "Ljava/lang/String;"),
            returnType = "V",
            opcode = Opcode.INVOKE_VIRTUAL,
            location = MatchAfterImmediately(),
        ),
        fieldAccess(type = "Ljava/util/Map;", opcode = Opcode.IGET_OBJECT),
        string("is_retry_request", location = MatchAfterImmediately()),
    ),
)

@Suppress("unused")
val limitFeedToFollowingProfiles =
    patch(
        name = "Limit feed to following profiles",
        description = "Filters the home feed to display only content from profiles you follow.",
    ) {
        dependsOn(settingsPatch)
        compatibleWith(COMPATIBILITY_INSTAGRAM)

        execute {
            val writer = FeedCacheWriterCallFingerprint.instructionMatches.last().methodReference.getMutableMethod()
            writer.addInstructions(
                0,
                """
                invoke-static/range {p1 .. p1}, $EXTENSION_CLASS_DESCRIPTOR->allowHomeFeedCache(Z)Z
                move-result p1
                """,
            )

            val match = MainFeedRequestParametersFingerprint.match()
            val method = match.method
            val (_, sourceWrite, requestParams) = match.instructionMatches
            val source = sourceWrite.instruction.registersUsed.last()
            val overrides = requestParams.instruction.registersUsed.first()
            // Keep the resolved feed until Instagram reads the parameters that can override it.
            val occupied = (sourceWrite.index..requestParams.index).flatMap { index ->
                // Reserve the second word too, so a native wide operand cannot clobber the saved source.
                method.getInstruction(index).registersUsed.flatMap { listOf(it, it + 1) }
            }
            val savedFeed = method.findFreeRegister(sourceWrite.index, occupied)
            if (savedFeed !in 0..15 || overrides !in 0..15) {
                throw PatchException("No encodable registers for the main feed parameters")
            }
            method.addInstructions(
                requestParams.index + 1,
                """
                invoke-static {v$savedFeed, v$overrides}, $EXTENSION_CLASS_DESCRIPTOR->filterRequestParameters(Ljava/lang/String;Ljava/util/Map;)Ljava/util/Map;
                move-result-object v$overrides
                """,
            )
            method.addInstructionsAtControlFlowLabel(sourceWrite.index, "move-object/from16 v$savedFeed, v$source")

            enableSettings("limitFollowingFeed")
        }
    }
