/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.download

import app.crimera.patches.instagram.entity.decoder.MEDIA_CLASS_NAME
import app.crimera.patches.instagram.entity.mediadata.mediaDataEntity
import app.crimera.patches.instagram.entity.userdata.ProfileUserRequestFingerprint
import app.crimera.patches.instagram.misc.improveImageViewing.SetDPIMetricsFingerprint
import app.crimera.patches.instagram.utils.Constants.DOWNLOAD_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.typeReference
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

private const val CAROUSEL_IMAGE_DOWNLOAD = "$DOWNLOAD_DESCRIPTOR/CarouselImageDownload;"

internal val carouselImageDownloadPatch = patch {
    dependsOn(mediaDataEntity)

    execute {
        val request = Fingerprint(
            isStatic = true,
            parameters = listOf(USER_SESSION_CLASS, "Ljava/lang/String;", "Ljava/lang/String;", "Z"),
            filters = listOf(
                fieldAccess(opcode = Opcode.SGET_OBJECT, type = "Ljava/lang/Integer;"),
                methodCall(opcode = Opcode.INVOKE_STATIC, parameters = listOf(USER_SESSION_CLASS, "Ljava/lang/Integer;", "Ljava/lang/String;")),
                string("ad_id"),
                methodCall(opcode = Opcode.INVOKE_VIRTUAL, parameters = listOf("Ljava/lang/String;", "Ljava/lang/String;")),
                string("include_can_viewer_add_media_to_grid"),
                methodCall(opcode = Opcode.INVOKE_VIRTUAL, parameters = emptyList(), returnType = "L"),
            ),
        ).match()
        val policy = request.instructionMatches[0].fieldReference
        val create = request.instructionMatches[1].methodReference
        val builder = request.instructionMatches[3].methodReference.definingClass
        val build = request.instructionMatches[5].methodReference
        check(create.definingClass == request.originalMethod.definingClass && build.returnType == request.originalMethod.returnType)
        val header = Fingerprint(
            definingClass = builder,
            parameters = listOf("Ljava/lang/String;", "Ljava/lang/String;"),
            returnType = "V",
            filters = listOf(
                fieldAccess(opcode = Opcode.IGET_OBJECT, type = "Ljava/util/List;"),
                methodCall(name = "<init>", parameters = listOf("Ljava/lang/String;", "Ljava/lang/String;")),
                methodCall(smali = "Ljava/util/List;->add(Ljava/lang/Object;)Z"),
            ),
        ).originalMethod
        val agent = Fingerprint(
            isStatic = true,
            parameters = emptyList(),
            returnType = "Ljava/lang/String;",
            filters = listOf(
                fieldAccess(opcode = Opcode.SGET_OBJECT, type = "Ljava/lang/String;"),
                methodCall(smali = SetDPIMetricsFingerprint.originalMethod.toString()),
                fieldAccess(opcode = Opcode.SPUT_OBJECT, type = "Ljava/lang/String;"),
            ),
        ).originalMethod

        val response = Fingerprint(
            parameters = listOf("Ljava/lang/Object;"),
            returnType = "V",
            filters = listOf(
                opcode(Opcode.CHECK_CAST),
                fieldAccess(opcode = Opcode.IGET_OBJECT, type = "Ljava/util/List;"),
                opcode(Opcode.CHECK_CAST),
                string("openActivityCenterMediaReel got empty items for mediaId="),
            ),
        ).match()
        val items = response.instructionMatches[1].fieldReference
        check(response.instructionMatches[0].typeReference == items.definingClass)
        check(response.instructionMatches[2].typeReference == MEDIA_CLASS_NAME)
        val callback = requireNotNull(response.originalClassDef.superclass)

        // Use the same inline request sequence as the synchronous profile lookup.
        val profile = ProfileUserRequestFingerprint
        val read = profile.instructionMatches.last().index
        val attach = profile.method.getInstruction(read - 2).getReference<MethodReference>()!!
        val schedule = profile.method.getInstruction(read - 1).getReference<MethodReference>()!!
        check(classDefBy(build.returnType).superclass == attach.definingClass && attach.parameterTypes.single().toString() == callback)
        check(attach.returnType == "V" && schedule.returnType == "V" && schedule.parameterTypes.size == 1)

        val result = Fingerprint(definingClass = CAROUSEL_IMAGE_DOWNLOAD, name = "onResult").match()
        val fetch = Fingerprint(definingClass = CAROUSEL_IMAGE_DOWNLOAD, name = "fetch").method
        Fingerprint(definingClass = CAROUSEL_IMAGE_DOWNLOAD, name = "currentUserAgent").method.addInstructions(
            0,
            """
            invoke-static {}, $agent
            move-result-object v0
            return-object v0
            """.trimIndent(),
        )
        val downloadClass = result.classDef
        downloadClass.setSuperClass(callback)
        val onResult = result.method
        onResult.setName(response.originalMethod.name)
        onResult.addInstructions(
            0,
            """
            check-cast p1, ${items.definingClass}
            iget-object p1, p1, $items
            iput-object p1, p0, $CAROUSEL_IMAGE_DOWNLOAD->posts:Ljava/util/List;
            """.trimIndent(),
        )
        // Mirror the no-ad media info request with a header on this builder only.
        val replacement = ImmutableMethod(
            fetch.definingClass, fetch.name, fetch.parameters, fetch.returnType,
            fetch.accessFlags, fetch.annotations, fetch.hiddenApiRestrictions,
            MutableMethodImplementation(5),
        ).toMutable()
        replacement.addInstructions(
            0,
            """
            sget-object v0, $policy
            invoke-static {p1, v0, p2}, $create
            move-result-object p1
            const-string v0, "User-Agent"
            invoke-virtual {p1, v0, p3}, $header
            invoke-virtual {p1}, $build
            move-result-object p1
            invoke-virtual {p1, p0}, $attach
            invoke-static {p1}, $schedule
            return-void
            """.trimIndent(),
        )
        downloadClass.methods.apply {
            remove(fetch)
            add(replacement)
        }
    }
}
