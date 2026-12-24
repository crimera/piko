/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.userProfile

import app.crimera.patches.instagram.entity.decoder.USER_MODEL_CLASS_NAME
import app.crimera.patches.instagram.entity.decoder.decoderEntity
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionFilter
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.Match
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val BOXED_BOOLEAN = "Ljava/lang/Boolean;"
private const val BOOLEAN_VALUE = "$BOXED_BOOLEAN->booleanValue()Z"

/**
 * Followed-by update with a nullable value, where null updates the relationship to false.
 */
private fun nullableFollowedByUpdateFilters(updaterCall: InstructionFilter) = listOf(
    opcode(Opcode.IF_EQZ),
    methodCall(smali = BOOLEAN_VALUE, location = MatchAfterImmediately()),
    opcode(Opcode.MOVE_RESULT, location = MatchAfterImmediately()),
    updaterCall,
)

/**
 * Missing suggestion metadata must not overwrite an existing relationship with false.
 */
private fun Match.preserveNullableFollowedBy() {
    val guardIndex = instructionMatches.first().index
    val callIndex = instructionMatches.last().index
    val implementation = method.implementation!!
    implementation.replaceInstruction(
        guardIndex,
        BuilderInstruction21t(
            Opcode.IF_EQZ,
            instructionMatches.first().getInstruction<OneRegisterInstruction>().registerA,
            implementation.newLabelForIndex(callIndex + 1),
        ),
    )
}

val preserveUnknownFriendshipStatusPatch = patch(
    description = "Preserves friendship status when suggested-user metadata omits followed_by.",
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)
    dependsOn(decoderEntity)

    execute {
        val currentUserSetter = Fingerprint(
            definingClass = USER_MODEL_CLASS_NAME,
            parameters = listOf(BOXED_BOOLEAN),
            returnType = "V",
            filters = listOf(literal("is_following_current_user".hashCode())),
        ).originalMethod
        val updater = Fingerprint(
            isStatic = true,
            parameters = listOf(USER_MODEL_CLASS_NAME, "Z"),
            returnType = "V",
            filters = listOf(methodCall(reference = currentUserSetter)),
        ).originalMethod
        // Suggested-user updates read the cached field populated by the LiveTree refresh.
        val followedByField = Fingerprint(
            definingClass = USER_MODEL_CLASS_NAME,
            isStatic = true,
            parameters = listOf(USER_MODEL_CLASS_NAME, "[I"),
            returnType = "V",
            filters = listOf(
                literal("followed_by".hashCode()),
                methodCall(name = "getOptionalBooleanValueByHashCode", location = MatchAfterImmediately()),
                opcode(Opcode.MOVE_RESULT_OBJECT, location = MatchAfterImmediately()),
                fieldAccess(type = BOXED_BOOLEAN, opcode = Opcode.IPUT_OBJECT, location = MatchAfterImmediately()),
            ),
        ).instructionMatches.last().fieldReference

        fun updaterCall() = methodCall(reference = updater, location = MatchAfterImmediately())

        // A null followed-by keeps the existing relationship.
        Fingerprint(
            parameters = emptyList(),
            returnType = "Ljava/lang/Object;",
            filters = listOf(
                fieldAccess(reference = followedByField, opcode = Opcode.IGET_OBJECT),
                // Converts the nullable value to false.
                methodCall(
                    parameters = listOf("Ljava/lang/Object;"),
                    returnType = "Z",
                    opcode = Opcode.INVOKE_STATIC,
                    location = MatchAfterImmediately(),
                ),
                opcode(Opcode.MOVE_RESULT, location = MatchAfterImmediately()),
                updaterCall(),
            ),
        ).let {
            val converter = it.instructionMatches[1]
            val sourceRegister = converter.instruction.registersUsed.single()
            it.method.addInstructions(
                converter.index,
                "if-eqz v$sourceRegister, :preserve_friendship",
                ExternalLabel("preserve_friendship", it.method.getInstruction(it.instructionMatches.last().index + 1)),
            )
        }

        // Suggested user update.
        val legacySuggestedUserUpdate = Fingerprint(
            parameters = emptyList(),
            returnType = "V",
            filters = nullableFollowedByUpdateFilters(updaterCall()),
        )
        val suggestedUserUpdate = legacySuggestedUserUpdate.matchOrNull() ?:
            Fingerprint(
                parameters = listOf("L"),
                returnType = "Ljava/lang/Object;",
                filters = nullableFollowedByUpdateFilters(updaterCall()),
            ).match()
        suggestedUserUpdate.preserveNullableFollowedBy()

        // Older inbox suggestions update the shared User. Version 456 stores the flag on the list item.
        Fingerprint(
            parameters = listOf("Ljava/util/List;", "Ljava/lang/String;"),
            returnType = "V",
            filters = nullableFollowedByUpdateFilters(updaterCall()),
        ).matchOrNull()?.preserveNullableFollowedBy()
    }
}
