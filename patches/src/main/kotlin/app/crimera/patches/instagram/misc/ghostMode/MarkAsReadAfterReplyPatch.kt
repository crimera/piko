/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.ghostMode

import app.crimera.patches.instagram.entity.directItem.DirectThreadKeyToStringFingerprint
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.crimera.patches.instagram.utils.typeReference
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

@Suppress("unused")
val markAsReadAfterReplyPatch = patch(
    name = "Mark as read after reply",
    description = "Adds an option to mark chats as read after replying or reacting while viewing DMs anonymously.",
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)
    dependsOn(viewDmAnonymouslyPatch)

    execute {
        val seen = DMSeenFingerprint.method
        if (seen.parameterTypes.size != 5 || seen.parameterTypes[0] != USER_SESSION_CLASS ||
            !seen.parameterTypes[1].startsWith("L") ||
            seen.parameterTypes.drop(2).any { it != "Ljava/lang/String;" }
        ) {
            throw PatchException("Unexpected DM seen request parameters")
        }
        seen.addInstructions(
            0,
            "invoke-static/range {p0 .. p4}, $REPLY_READ_EXTENSION->onSeenRequest(${USER_SESSION_CLASS}Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
        )
        ReplyReadSendReceiptFingerprint.method.addInstructions(
            0,
            """
            check-cast p1, ${seen.parameterTypes[1]}
            invoke-static/range {p0 .. p4}, $seen
            """.trimIndent(),
        )

        val threadId = DirectThreadKeyToStringFingerprint.instructionMatches.first().fieldReference
        ReplyReadThreadIdFingerprint.method.addInstructions(
            0,
            """
            iget-object p0, p0, $threadId
            return-object p0
            """.trimIndent(),
        )

        val textSendClass = DmTextSendNameFingerprint.originalClassDef
        val sendClass = classDefBy(textSendClass.superclass
            ?: throw PatchException("Could not resolve the DM send mutation class"))
        val threadsGetter = sendClass.methods.singleOrNull { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) &&
                method.parameterTypes.isEmpty() && method.returnType == "Ljava/util/List;" &&
                // One subtype returns an unmodifiable list before the direct field return.
                method.implementation?.instructions?.toList()?.takeLast(2)?.let { instructions ->
                    instructions.size == 2 && instructions[0].opcode == Opcode.IGET_OBJECT &&
                        instructions[0].getReference<FieldReference>()?.type == "Ljava/util/List;" &&
                        instructions[1].opcode == Opcode.RETURN_OBJECT
                } == true
        } ?: throw PatchException("Could not uniquely resolve the DM send thread list getter")

        val reaction = DmReactionSendFingerprint.instructionMatches
        val reactionClass = classDefBy(reaction.first().typeReference)
        val reactionStatus = reaction[3].fieldReference
        fun reactionField(type: String) = reactionClass.fields.singleOrNull {
            it.type == type && !AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: throw PatchException("Could not uniquely resolve the DM reaction field of type $type")

        val reactionData = reactionField(reactionStatus.definingClass)
        val reactionThread = reactionField(threadId.definingClass)
        DmMutationSuccessFingerprint.let { success ->
            if (reactionClass.superclass != success.method.parameterTypes[1]) {
                throw PatchException("Unexpected DM reaction mutation type")
            }
            val sessionField = success.originalClassDef.fields.singleOrNull {
                it.type == USER_SESSION_CLASS && !AccessFlags.STATIC.isSet(it.accessFlags)
            } ?: throw PatchException("Could not uniquely resolve the DM success session field")
            success.method.apply {
                addInstructions(
                    0,
                    """
                    move-object/from16 t1, p2
                    instance-of t0, t1, ${sendClass.type}
                    if-eqz t0, :piko_check_reaction
                    check-cast t1, ${sendClass.type}
                    invoke-virtual {t1}, $threadsGetter
                    move-result-object t1
                    move-object/from16 t0, p0
                    iget-object t0, t0, $sessionField
                    invoke-static {t0, t1}, $REPLY_READ_EXTENSION->onReplySent(${USER_SESSION_CLASS}Ljava/util/List;)V
                    goto :piko_continue

                    :piko_check_reaction
                    instance-of t0, t1, ${reactionClass.type}
                    if-eqz t0, :piko_continue
                    check-cast t1, ${reactionClass.type}
                    iget-object t2, t1, $reactionData
                    if-eqz t2, :piko_continue
                    iget-object t2, t2, $reactionStatus
                    iget-object t1, t1, $reactionThread
                    move-object/from16 t0, p0
                    iget-object t0, t0, $sessionField
                    invoke-static {t0, t1, t2}, $REPLY_READ_EXTENSION->onReactionSent(${USER_SESSION_CLASS}${reactionThread.type}Ljava/lang/String;)V
                    """.trimIndent(),
                    ExternalLabel("piko_continue", getInstruction(0)),
                )
            }
        }
        enableSettings("markAsReadAfterReply")
    }
}
