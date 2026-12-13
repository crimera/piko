/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.entity.directItem

import app.crimera.patches.instagram.entity.decoder.MEDIA_CLASS_NAME
import app.crimera.patches.instagram.entity.decoder.decoderEntity
import app.crimera.utils.changeFirstString
import app.crimera.utils.changeString
import app.crimera.utils.classNameToExtension
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import app.morphe.util.indexOfFirstInstructionOrThrow
import app.morphe.util.indexOfFirstInstructionReversedOrThrow
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

/**
 * Field assigned with the value of the JSON [key] by the parser of [parserClass].
 */
private fun jsonKeyField(key: String, parserClass: String) =
    jsonKeyFieldFingerprint(key, parserClass).instructionMatches.last().fieldReference

/**
 * Index where the shared value assignment of the JSON [key] starts in the parser of [parserClass].
 */
private fun jsonSharedKeyTarget(key: String, parserClass: String) =
    jsonSharedKeyFingerprint(key, parserClass).let {
        it.method to it.method.getInstruction<BuilderOffsetInstruction>(it.instructionMatches.last().index)
            .target.location.index
    }

/**
 * Field of the shared value assignment of the JSON [key] by the parser of [parserClass].
 */
private fun jsonSharedKeyField(key: String, parserClass: String): FieldReference {
    val (parser, target) = jsonSharedKeyTarget(key, parserClass)
    return parser.getInstruction(parser.indexOfFirstInstructionOrThrow(target, Opcode.IPUT_OBJECT))
        .getReference<FieldReference>()!!
}

/**
 * Resolves every obfuscated DirectItem field name at patch time and bakes it into the
 * {@code DirectItem} extension entity, so the runtime never has to discover field/method
 * names by reflection. See {@code mediaDataEntity} for the reference pattern.
 */
val directItemEntity =
    patch(
        description = "Decodes obfuscated DirectItem (DM) field names at patch time.",
    ) {
        dependsOn(decoderEntity)
        execute {
            val parserClass = DirectItemJsonParserFingerprint.originalClassDef.type
            val baseParserClass = DirectItemJsonParserFingerprint.instructionMatches[3].methodReference.definingClass

            val itemId = jsonKeyField("item_id", baseParserClass)
            GetItemIdExtension.changeFirstString(itemId.name)
            GetClientContextExtension.changeFirstString(jsonKeyField("client_context", baseParserClass).name)
            GetBaseClassNameExtension.changeFirstString(classNameToExtension(itemId.definingClass))

            GetUserIdExtension.changeFirstString(jsonKeyField("user_id", baseParserClass).name)

            // Text and reaction share their assignment.
            val textField = jsonSharedKeyField("text", baseParserClass)
            GetTextExtension.changeString("baseTextField", textField.name)
            SetTextExtension.changeString("baseTextField", textField.name)

            GetTimestampRawExtension.changeFirstString(jsonKeyField("timestamp", baseParserClass).name)

            val hideField = jsonKeyField("hide_in_thread", baseParserClass).name
            IsHideInThreadExtension.changeFirstString(hideField)
            SetHideInThreadExtension.changeFirstString(hideField)

            IsSentByViewerExtension.changeFirstString(
                sentByViewerFieldFingerprint(baseParserClass, itemId.definingClass).instructionMatches[2].fieldReference.name,
            )

            GetThreadKeyExtension.changeFirstString(jsonKeyField("thread_key", baseParserClass).name)

            val itemTypeField = jsonSharedKeyField("item_type", baseParserClass)
            GetItemTypeExtension.changeFirstString(itemTypeField.name)

            // getDeclaredField needs the concrete item class because the base class has no media fields.
            val mediaField = jsonKeyField("media", parserClass)
            val itemClass = mediaField.definingClass
            GetMediaClassNameExtension.changeFirstString(classNameToExtension(itemClass))
            FieldMediaExtension.changeFirstString(mediaField.name)
            FieldMediaShareExtension.changeFirstString(jsonKeyField("media_share", parserClass).name)
            FieldRavenMediaExtension.changeFirstString(jsonKeyField("raven_media", parserClass).name)

            // Both the field and its Media type can be obfuscated. Match the type resolved from this APK.
            // Wrappers like animated_media lack a unique URL field and cannot use this lookup.
            listOf(
                Triple("clip", FieldClipExtension, FieldClipMediaExtension),
                Triple("reel_share", FieldReelExtension, FieldReelMediaExtension),
                Triple("voice_media", FieldVoiceExtension, FieldVoiceMediaExtension),
                // Disappearing media: carries the payload that raven_media leaves null.
                Triple("visual_media", FieldVisualExtension, FieldVisualMediaExtension),
            ).forEach { (key, wrapperExtension, mediaExtension) ->
                val wrapperField = jsonKeyField(key, parserClass)
                wrapperExtension.changeFirstString(wrapperField.name)
                mediaExtension.changeFirstString(
                    classDefBy(wrapperField.type).instanceFields.single { it.type == MEDIA_CLASS_NAME }.name,
                )
            }

            // MQTT items store text in an Object field on the item class, set after the item type.
            directItemSubTextFingerprint(itemClass, itemTypeField.type).instructionMatches.last().fieldReference.let {
                GetTextExtension.changeString("subTextField", it.name)
                SetTextExtension.changeString("subTextField", it.name)
            }

            // xma reshare permalink. An xma reshare (shared post/reel) has no Media object, instead the item
            // holds a List of xma elements whose permalink is a String under JSON key "target_url".
            // All xma keys share the assignment of the xma List field.
            val (parser, xmaTarget) = jsonSharedKeyTarget("xma_media_share", parserClass)
            val xmaField = parser.getInstruction(
                parser.indexOfFirstInstructionOrThrow(
                    xmaTarget,
                    fieldAccess(type = "Ljava/util/List;", opcode = Opcode.IPUT_OBJECT),
                ),
            ).getReference<FieldReference>()!!
            // The parse call is declared on the abstract base, so take the element parser class from the sget.
            val xmaElementParser = parser.getInstruction(
                parser.indexOfFirstInstructionReversedOrThrow(
                    parser.indexOfFirstInstructionOrThrow(xmaTarget, methodCall(name = "parseFromJsonParser")),
                    Opcode.SGET_OBJECT,
                ),
            ).getReference<FieldReference>()!!.type
            FieldXmaExtension.changeFirstString(xmaField.name)
            FieldXmaLinkExtension.changeFirstString(jsonKeyField("target_url", xmaElementParser).name)

            GetThreadIdExtension.changeFirstString(
                DirectThreadKeyToStringFingerprint.instructionMatches.first().fieldReference.name,
            )
        }
    }
