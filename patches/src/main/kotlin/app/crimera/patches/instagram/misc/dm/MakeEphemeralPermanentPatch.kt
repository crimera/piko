/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.dm

import app.crimera.patches.instagram.entity.decoder.USER_MODEL_CLASS_NAME
import app.crimera.patches.instagram.entity.directItem.directItemEntity
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.crimera.patches.instagram.utils.typeReference
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.newInstance
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resourceLiteral
import app.morphe.patcher.string
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.util.indexOfFirstInstructionReversedOrThrow
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val EXTENSION = "$PATCHES_DESCRIPTOR/dm/EphemeralMediaPatch;"

internal object EphemeralMediaJsonParserFingerprint : Fingerprint(
    name = "unsafeParseFromJson",
    returnType = "Ljava/lang/Object;",
    parameters = listOf("L"),
    filters = listOf(
        string("seen_count"),
        string("view_mode"),
        fieldAccess(opcode = Opcode.IPUT_OBJECT, type = "Ljava/lang/String;"),
        string("tap_models"),
        string("url_expire_at_secs"),
        fieldAccess(opcode = Opcode.IPUT_OBJECT, type = "Ljava/lang/Long;"),
        opcode(Opcode.RETURN_OBJECT),
    ),
)

// The binder of photo and video messages, found by the bubble it inflates.
private object VisualMessageBinderFingerprint : Fingerprint(
    filters = listOf(resourceLiteral(ResourceType.ID, "message_content_visual_thumbnail_bubble_container")),
)

// Fills the views of a photo or video message with the message; it is the binder's only method with two object parameters.
private object VisualMessageBindFingerprint : Fingerprint(
    classFingerprint = VisualMessageBinderFingerprint,
    isStatic = false,
    returnType = "V",
    parameters = listOf("L", "L"),
)

@Suppress("unused")
val makeEphemeralPermanentPatch =
    patch(
        name = "Make ephemeral media permanent",
        description = "Changes unexpired view once, view twice media to permanent view.",
        default = true,
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        dependsOn(settingsPatch, enableSaveOptionPatch, directItemEntity)
        execute {

            suppressEphemeralMediaReceipts()

            EphemeralMediaJsonParserFingerprint.let {
                markServerResponseParsers(it.method.parameterTypes.single().toString())
                val viewModeField = it.instructionMatches[2].fieldReference
                val expireAtField = it.instructionMatches[5].fieldReference
                val result = it.instructionMatches.last()
                val ephemeralMediaRegister = result.instruction.registersUsed.single()
                if (it.method.implementation!!.registerCount > 16 || ephemeralMediaRegister < 2) {
                    throw PatchException("Expected two free low registers at the ephemeral parser return")
                }

                // The parser jumps to the populated object return and has an earlier null return.
                it.method.addInstructionsAtControlFlowLabel(
                    result.index,
                    """

                    iget-object v0, v$ephemeralMediaRegister, $expireAtField
                    iget-object v1, v$ephemeralMediaRegister, $viewModeField

                    invoke-static {v0, v1, p1}, $EXTENSION->makeEphemeralMediaPermanent(Ljava/lang/Long;Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/String;
                    move-result-object v1

                    iput-object v1, v$ephemeralMediaRegister, $viewModeField
                    """.trimIndent(),
                )
            }
            VisualMessageBindFingerprint.method.addInstruction(
                0,
                "invoke-static {p1, p2}, $PATCHES_DESCRIPTOR/dm/EphemeralMediaCaption;->onBind(Ljava/lang/Object;Ljava/lang/Object;)V",
            )

            enableSettings("unlimitedReplaysOnEphemeralMedia")
        }
    }

private fun markServerResponseParsers(parserType: String) {
    val match = Fingerprint(
        filters = listOf(
            string("AutoResponseParserUtil.wrapStream"),
            methodCall(parameters = listOf("Ljava/io/InputStream;"), returnType = parserType),
            opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
        ),
    ).match()
    val result = match.instructionMatches.last()
    val register = result.instruction.registersUsed.single()
    // Mark the HTTP parser itself; local message deserializers create different instances.
    match.method.addInstructions(
        result.index + 1,
        "invoke-static/range {v$register .. v$register}, $PATCHES_DESCRIPTOR/dm/EphemeralMediaCaption;->markServerParser(Ljava/lang/Object;)V",
    )
}

private object EphemeralMediaSeenReceiptFingerprint : Fingerprint(
    filters = listOf(
        // The receipt event type.
        opcode(Opcode.CHECK_CAST),
        string("direct_v2/visual_threads/%s/item_seen/"),
        string("raven_media"),
    ),
)

private fun ephemeralMediaReceiptProducerFingerprint(eventType: String) = Fingerprint(
    definingClass = "Linstagram/features/direct/visual/internal/DirectVisualMessageViewerController;",
    returnType = "V",
    filters = listOf(
        string("directVisualViewerSummaryLogger"),
        // Unread predicate of the viewed item.
        methodCall(opcode = Opcode.INVOKE_VIRTUAL, parameters = listOf(USER_MODEL_CLASS_NAME), returnType = "Z"),
        newInstance(eventType),
        methodCall(name = "<init>", location = MatchAfterImmediately()),
    ),
)

// Unread check of a photo or video message: not sent by the viewer, never seen, and with media.
// Instagram inlines it into the chat's unread state, the inbox row and the message list.
private fun ephemeralMediaUnreadFingerprint(itemType: String, mediaType: String) = Fingerprint(
    filters = listOf(
        // Whether the viewer sent the message.
        methodCall(opcode = Opcode.INVOKE_STATIC, parameters = listOf(itemType, "Ljava/lang/String;"), returnType = "Z"),
        opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
        opcode(Opcode.IF_NEZ, MatchAfterImmediately()),
        // Seen count.
        fieldAccess(opcode = Opcode.IGET, definingClass = mediaType, type = "I", location = MatchAfterWithin(3)),
        opcode(Opcode.IF_NEZ, MatchAfterImmediately()),
        fieldAccess(opcode = Opcode.IGET_OBJECT, definingClass = mediaType, location = MatchAfterImmediately()),
    ),
)

private fun treatViewedEphemeralMediaAsRead(unseenReference: MethodReference) {
    val mediaType = EphemeralMediaJsonParserFingerprint.instructionMatches[2].fieldReference.definingClass
    val matches = ephemeralMediaUnreadFingerprint(unseenReference.definingClass, mediaType).matchAll()
    if (matches.none {
            it.originalMethod.definingClass == unseenReference.definingClass && it.originalMethod.name == unseenReference.name
        }
    ) {
        throw PatchException("Unread predicate does not inspect the ephemeral seen count")
    }

    matches.forEach {
        val (itemRegister, viewerIdRegister) = it.instructionMatches[0].instruction.registersUsed
        val result = it.instructionMatches[1]
        val sentRegister = result.instruction.registersUsed.single()
        if (sentRegister > 15 || sentRegister == itemRegister || sentRegister == viewerIdRegister) {
            throw PatchException("Unexpected registers in the ephemeral unread check")
        }
        it.method.addInstructions(
            result.index + 1,
            """
            invoke-static {v$sentRegister, v$itemRegister, v$viewerIdRegister}, $EXTENSION->isSentOrViewed(ZLjava/lang/Object;Ljava/lang/String;)Z
            move-result v$sentRegister
            """.trimIndent(),
        )
    }
}

private fun suppressEphemeralMediaReceipts() {
    val eventType = EphemeralMediaSeenReceiptFingerprint.instructionMatches.first().typeReference
    val producerMatch = ephemeralMediaReceiptProducerFingerprint(eventType).match()
    val producer = producerMatch.method
    val unseenCall = producerMatch.instructionMatches[1]
    val unseenReference = unseenCall.methodReference
    val creationIndex = producerMatch.instructionMatches[2].index
    // The last item getter replaces its receiver with the client-context String on 451.
    // Suppress the receipt while the receiver still contains the DirectItem.
    val index = producer.indexOfFirstInstructionReversedOrThrow(creationIndex) {
        opcode == Opcode.INVOKE_VIRTUAL && getReference<MethodReference>()?.let {
            it.definingClass == unseenReference.definingClass &&
                it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/String;"
        } == true
    }
    val itemRegister = producer.getInstruction(index).registersUsed.single()
    val sessionRegister = producer.getInstruction(
        producer.indexOfFirstInstructionReversedOrThrow(index) {
            opcode == Opcode.INVOKE_STATIC &&
                getReference<MethodReference>()?.parameterTypes?.firstOrNull()?.toString() == USER_SESSION_CLASS
        },
    ).registersUsed.first()
    if (itemRegister > 15 || sessionRegister > 15) throw PatchException("Receipt arguments require range invoke")

    treatViewedEphemeralMediaAsRead(unseenReference)

    // Stop before enqueueing: returning from the network handler would leave its queued task unfinished.
    producer.addInstructions(
        index,
        """
        invoke-static {v$sessionRegister, v$itemRegister}, $EXTENSION->shouldSuppressEphemeralMediaReceipt(${USER_SESSION_CLASS}Ljava/lang/Object;)Z
        move-result t0
        if-eqz t0, :piko_send_receipt
        return-void
        """.trimIndent(),
        ExternalLabel("piko_send_receipt", producer.getInstruction(index)),
    )
}
