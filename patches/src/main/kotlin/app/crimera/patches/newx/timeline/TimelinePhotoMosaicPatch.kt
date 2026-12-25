package app.crimera.patches.newx.timeline

import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.fieldReference
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.utils.DetachedNewXMethodBatch
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.newx.misc.inlineactions.parameterRegister
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.SettingsRegistrationState
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.injectRead
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val POST_DETAIL_RENDERER = "Lcom/x/urt/immersive/o;"
private const val NATIVE_GRID = "Lcom/x/ui/common/media/t1;"
private const val RENDERER = "Lcom/x/urt/items/post/h7;"
private const val POST_STATE = "Lcom/x/urt/items/post/y6;"
private const val POST_TYPE = "Lcom/x/models/e6;"
private const val CAROUSEL_STYLE = "Lcom/x/ui/common/media/s1;"
private const val REGULAR_MEDIA = "Lcom/x/urt/items/post/media/b1;"
private const val MEDIA_STATE = "Lcom/x/urt/items/post/media/e1;"
private const val DISPLAY_MEDIA_LIST = "Lkotlinx/collections/immutable/d;"
private const val MEDIA_STYLE = "Lcom/x/ui/common/media/z1;"
private const val DETAIL_INLINE_MEDIA = "Lcom/x/urt/items/post/quote/k;"
private const val QUOTE_CARD = "Lcom/x/ui/common/post/quote/a;"
private const val OBJECT = "Ljava/lang/Object;"
private const val MOSAIC = "Lapp/morphe/extension/newx/timeline/TimelinePhotoMosaic;"
private const val GRID_GUARD = "$MOSAIC->supportsGrid(Ljava/util/List;)Z"
private const val PER_ITEM_SENSITIVE = "$REGULAR_MEDIA->m:Lcom/x/urt/items/post/media/o0;"

private fun mediaModel(label: String) = Fingerprint(
    definingClass = "Lcom/x/models/",
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(string("MediaContent$label(mediaId=")),
)

private object PostDetailMediaRendererFingerprint : Fingerprint(
    definingClass = POST_DETAIL_RENDERER,
    name = "b",
    returnType = "V",
    parameters = listOf(
        "Landroidx/compose/runtime/o3;", "Z", "Landroidx/compose/ui/Modifier;",
        "Lcom/x/urt/items/post/quote/nested/r;", POST_STATE, "Z", "Landroidx/compose/runtime/Composer;", "I",
    ),
    filters = listOf(opcode(Opcode.NEW_INSTANCE)),
)

private fun Instruction.isNativeGrid(): Boolean = opcode == Opcode.SGET_OBJECT &&
    getReference<FieldReference>()?.let { it.definingClass == NATIVE_GRID && it.type == NATIVE_GRID } == true

private object PostMediaRendererFingerprint : Fingerprint(
    definingClass = RENDERER,
    name = "invoke",
    returnType = OBJECT,
    parameters = listOf(OBJECT, OBJECT),
    filters = listOf(opcode(Opcode.NEW_INSTANCE)),
)

@Suppress("unused")
val timelinePhotoMosaicPatch = patch(
    name = "Classic media grid",
    description = "Show two to four photos, videos, or GIFs together in the classic grid instead of a carousel on regular posts.",
    default = false,
) {
    unsupportedOnMount(default = false)
    compatibleWith(
        Compatibility(
            name = "NewX",
            packageName = "com.twitter.android",
            apkFileType = ApkFileType.APKM,
            appIconColor = 0x000000,
            targets = listOf(AppTarget(version = "12.53.0-prod.01", minSdk = 32)),
        ),
    )
    category("NewX patches")
    dependsOn(newXExtensionPatch)
    val showPhotoMosaic = newXToggle(
        id = "newx.timeline_photo_mosaic",
        category = Categories.POST_ACTIONS_MEDIA,
        strings = settingStrings("piko_newx_timeline_photo_mosaic"),
        order = 30,
        defaultValue = true,
    )

    execute {
        val types = listOf("Image", "Video", "Gif").map { label ->
            requireExactlyOne("NewX $label grid media model", mediaModel(label).scopedMatchAll())
                .originalMethod.definingClass
        }
        val nativeTile = requireExactlyOne("NewX common native media tile renderer", Fingerprint(
            definingClass = "Lcom/x/ui/common/media/l2;", name = "f", returnType = "V",
        ).scopedMatchAll()).method
        if (types.distinct().size != 3 || types.any { type -> nativeTile.instructions.none {
                it.opcode == Opcode.INSTANCE_OF && it.getReference<TypeReference>()?.type == type
            } }) throw PatchException("Native grid does not dispatch all three resolved media types")
        val batch = DetachedNewXMethodBatch()
        val feedMatch = requireExactlyOne("NewX post media renderer", PostMediaRendererFingerprint.scopedMatchAll())
        val method = batch.draft(feedMatch.classDef, feedMatch.method)
        val body = method.instructions
        val allocation = requireExactlyOne("NewX post carousel allocation", body.indices.filter { index ->
            body[index].opcode == Opcode.NEW_INSTANCE && body[index].getReference<TypeReference>()?.type == CAROUSEL_STYLE
        })
        val branchIndex = allocation - 1
        val branch = body.getOrNull(branchIndex) as? OneRegisterInstruction
            ?: throw PatchException("Missing NewX carousel layout branch")
        val ratioLoad = body.getOrNull(branchIndex - 1) as? TwoRegisterInstruction
            ?: throw PatchException("Missing NewX carousel post-state anchor")
        val ratioReference = body[branchIndex - 1].getReference<FieldReference>()
        if (branch.opcode != Opcode.IF_EQZ || ratioLoad.opcode != Opcode.IGET_OBJECT ||
            ratioReference?.definingClass != POST_STATE || ratioReference.type != "Ljava/lang/Float;"
        ) throw PatchException("NewX carousel branch or post state changed")
        val stateRegister = ratioLoad.registerB
        val nativeMediaHook = requireExactlyOne("NewX existing post media render call", body.indices.filter { index ->
            if (index !in allocation + 1..allocation + 55) return@filter false
            val invoke = body[index] as? Instruction35c ?: return@filter false
            val reference = invoke.getReference<MethodReference>() ?: return@filter false
            invoke.opcode == Opcode.INVOKE_STATIC && invoke.registerCount == 4 &&
                reference.definingClass.startsWith("Lcom/x/urt/items/post/media/") &&
                reference.parameterTypes.firstOrNull() == MEDIA_STATE && reference.returnType == "V"
        })
        val mediaRegister = (body[nativeMediaHook] as Instruction35c).registerC
        val referenceMediaLoad = body.take(branchIndex).any { instruction ->
            instruction.opcode == Opcode.INSTANCE_OF &&
                (instruction as? TwoRegisterInstruction)?.registerB == mediaRegister &&
                instruction.getReference<TypeReference>()?.type == REGULAR_MEDIA
        }
        val nativeRegularMediaList = body.take(branchIndex).mapNotNull { instruction ->
            instruction.getReference<FieldReference>()?.takeIf { reference ->
                instruction.opcode == Opcode.IGET_OBJECT && reference.definingClass == REGULAR_MEDIA &&
                    reference.type == "Lkotlinx/collections/immutable/d;"
            }
        }.distinctBy { it.toString() }
        if (!referenceMediaLoad || nativeRegularMediaList.size != 1) {
            throw PatchException("NewX regular post media data moved")
        }
        val nativeGridIndex = requireExactlyOne("NewX feed native grid fallback", body.indices.filter { index ->
            index in allocation + 1..allocation + 35 && body[index].isNativeGrid()
        })
        val layoutRegister = branch.registerA
        val keep = listOf(layoutRegister, mediaRegister, stateRegister)
        val setting = showPhotoMosaic.injectRead(
            method = method,
            index = branchIndex,
            excludedRegisters = keep,
            registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
        )
        method.insertHook(
            index = setting.nextIndex,
            excludedRegisters = keep + setting.register,
            relocateBranchTargets = false,
        ) {
            // Only replace a selected carousel on regular posts. The native non-carousel
            // branch renders the count-based tiles, with native player and click callbacks.
            val work = setting.register
            val value = scratchRegister(RegisterLimit.FOUR_BIT)
            ifEqz(layoutRegister, Target.Original)
            ifEqz(work, Target.Original)
            iget(work, stateRegister, fieldReference("$POST_STATE->d:$POST_TYPE"))
            sget(value, fieldReference("$POST_TYPE->Post:$POST_TYPE"))
            ifNe(work, value, Target.Original)
            instanceOf(work, mediaRegister, REGULAR_MEDIA)
            ifEqz(work, Target.Original)
            move(work, mediaRegister, OBJECT)
            checkCast(work, REGULAR_MEDIA)
            iget(value, work, fieldReference(PER_ITEM_SENSITIVE))
            ifNez(value, Target.Original)
            iget(work, work, nativeRegularMediaList.single())
            invokeStatic(methodReference(GRID_GUARD), work)
            moveResult(work, "Z")
            ifEqz(work, Target.Original)
            // The stock branch at this hook already has the grid fallback among its successors.
            // Let the app build the default layout directly, without other photo/card styles.
            goto(Target.AfterOriginal(nativeGridIndex - branchIndex))
        }

        val detailMatch = requireExactlyOne("NewX primary post detail renderer", PostDetailMediaRendererFingerprint.scopedMatchAll())
        val detail = batch.draft(detailMatch.classDef, detailMatch.method)
        val detailBody = detail.instructions
        val detailAllocation = requireExactlyOne("NewX detail initial carousel layout", detailBody.indices.filter { index ->
            detailBody[index].opcode == Opcode.NEW_INSTANCE && detailBody[index].getReference<TypeReference>()?.type == CAROUSEL_STYLE
        })
        val constructorCall = requireExactlyOne("NewX detail carousel constructor", detailBody.indices.filter { index ->
            if (index !in detailAllocation + 1..detailAllocation + 12) return@filter false
            val ref = detailBody[index].getReference<MethodReference>()
            detailBody[index] is Instruction3rc && ref?.definingClass == CAROUSEL_STYLE && ref.name == "<init>"
        })
        val constructor = detailBody[constructorCall] as Instruction3rc
        val nativeLayout = constructor.startRegister
        val layoutJoin = constructorCall + 1
        val join = detailBody[layoutJoin] as? TwoRegisterInstruction
        if (join?.opcode != Opcode.MOVE_OBJECT_FROM16 || join.registerB != nativeLayout) {
            throw PatchException("NewX detail style join changed")
        }
        val detailAllocInsn = detailBody[detailAllocation] as? OneRegisterInstruction
        if (detailAllocInsn?.registerA != nativeLayout) throw PatchException("NewX detail layout register changed")
        val listUse = requireExactlyOne("NewX detail pre-layout list size", detailBody.indices.filter { index ->
            if (index !in detailAllocation - 16 until detailAllocation) return@filter false
            val ref = detailBody[index].getReference<MethodReference>()
            val insn = detailBody[index] as? Instruction3rc
            insn?.registerCount == 1 && ref?.definingClass == "Ljava/util/List;" && ref.name == "size" && ref.returnType == "I"
        })
        val photoList = (detailBody[listUse] as Instruction3rc).startRegister
        val listOrigin = requireExactlyOne("NewX detail display list after native fallback", detailBody.indices.filter { index ->
            if (index !in listUse - 8 until listUse) return@filter false
            val insn = detailBody[index] as? TwoRegisterInstruction
            insn?.opcode == Opcode.MOVE_OBJECT_FROM16 && insn.registerA == photoList
        })
        if (!detail.provesValueFromInstruction(listOrigin, photoList, listUse, photoList)) {
            throw PatchException("NewX detail media count no longer consumes the resolved display list")
        }
        val photoGuardSite = layoutJoin + 1
        if (!detail.provesValueFromInstruction(listOrigin, photoList, photoGuardSite, photoList)) {
            throw PatchException("NewX detail shared photo guard no longer sees the resolved display list")
        }
        // The callback consumes its own captured style/list and the outer Post separately consumes
        // both. Prove the shared incoming objects at both calls before rewriting the style join.
        for ((owner, name) in listOf(DETAIL_INLINE_MEDIA to "<init>", QUOTE_CARD to "e")) {
            val consumer = requireExactlyOne("NewX detail display consumer $owner->$name", detailBody.indices.filter { index ->
                if (index <= layoutJoin) return@filter false
                val insn = detailBody[index] as? Instruction3rc ?: return@filter false
                val ref = insn.getReference<MethodReference>() ?: return@filter false
                ref.definingClass == owner && ref.name == name && ref.returnType == "V" &&
                    ref.parameterTypes.count { it.toString() == DISPLAY_MEDIA_LIST } == 1 &&
                    ref.parameterTypes.count { it.toString() == MEDIA_STYLE } == 1
            })
            val call = detailBody[consumer] as Instruction3rc
            val ref = call.getReference<MethodReference>() ?: throw PatchException("Missing NewX detail media consumer")
            val signature = ref.parameterTypes.map(CharSequence::toString)
            fun argument(type: String): Int = call.startRegister + (if (name == "<init>") 1 else 0) +
                signature.takeWhile { it != type }.fold(0) { words, parameter -> words + if (parameter == "J" || parameter == "D") 2 else 1 }
            if (!detail.provesValueFromInstruction(listOrigin, photoList, consumer, argument(DISPLAY_MEDIA_LIST)) ||
                !detail.provesValueFromInstruction(layoutJoin, join.registerA, consumer, argument(MEDIA_STYLE))) {
                throw PatchException("NewX detail style or display list no longer reaches $owner->$name")
            }
        }
        val nativeGrid = requireExactlyOne("NewX detail native grid type", detailBody.mapNotNull { instruction ->
            instruction.getReference<FieldReference>()?.takeIf { instruction.isNativeGrid() }
        }.distinctBy { it.toString() })
        val detailState = detail.parameterRegister(4)
        val detailMedia = requireExactlyOne("NewX detail regular media state field", detailBody.take(photoGuardSite)
            .mapNotNull { it.getReference<FieldReference>() }.filter { it.definingClass == POST_STATE && it.type == MEDIA_STATE }
            .distinctBy { it.toString() })
        // After the stock style join, leave single, special and already-default layouts alone.
        val keepDetail = listOf(photoList, join.registerA, detailState)
        val detailSetting = showPhotoMosaic.injectRead(method = detail, index = photoGuardSite,
            excludedRegisters = keepDetail, registerConstraint = SettingReadRegisterConstraint.FOUR_BIT)
        detail.insertHook(index = detailSetting.nextIndex, excludedRegisters = keepDetail + detailSetting.register,
            relocateBranchTargets = false) {
            val flag = detailSetting.register
            val work = scratchRegister(RegisterLimit.FOUR_BIT)
            ifEqz(flag, Target.Original)
            move(work, join.registerA, OBJECT)
            instanceOf(flag, work, CAROUSEL_STYLE)
            ifEqz(flag, Target.Original)
            move(work, detailState, POST_STATE)
            iget(flag, work, detailMedia)
            instanceOf(work, flag, REGULAR_MEDIA)
            ifEqz(work, Target.Original)
            checkCast(flag, REGULAR_MEDIA)
            iget(work, flag, fieldReference(PER_ITEM_SENSITIVE))
            ifNez(work, Target.Original)
            move(work, photoList, "Ljava/util/List;")
            invokeStatic(methodReference(GRID_GUARD), work)
            moveResult(work, "Z")
            ifEqz(work, Target.Original)
            // This is before the inline media callback is constructed. The callback and its
            // outer post card must capture the same native grid style, not just the outer card.
            sget(work, nativeGrid)
            move(join.registerA, work, MEDIA_STYLE)
        }
        // Alternate Post (separate from the nested quote above): l2.c creates the Post arm
        // of this merged lambda, which builds its own style and passes it to ordinary media.
        // Anchor the final Post-only call, never change the shared renderer or other lambda arms.
        val alternateOwner = "Lcom/x/cards/impl/unified/components/media/o;"
        val standardMedia = "Lcom/x/urt/items/post/media/n0;"
        val alternateMatch = requireExactlyOne("NewX alternate Post body renderer", Fingerprint(
            definingClass = alternateOwner, name = "invoke", returnType = OBJECT,
            parameters = listOf(OBJECT, OBJECT), filters = listOf(opcode(Opcode.NEW_INSTANCE)),
        ).scopedMatchAll())
        val alternatePost = batch.draft(alternateMatch.classDef, alternateMatch.method)
        val alternateBody = alternatePost.instructions
        val alternateTerminal = requireExactlyOne("NewX alternate Post native media call", alternateBody.indices.filter { i ->
            val ref = alternateBody[i].getReference<MethodReference>()
            alternateBody[i] is Instruction3rc && ref?.definingClass == standardMedia && ref.name == "a" &&
                ref.parameterTypes.count { it.toString() == MEDIA_STATE } == 1 &&
                ref.parameterTypes.count { it.toString() == MEDIA_STYLE } == 1 && ref.returnType == "V"
        })
        val alternateCall = alternateBody[alternateTerminal] as Instruction3rc
        val alternateRef = alternateCall.getReference<MethodReference>() ?: throw PatchException("Missing alternate Post media reference")
        fun alternateArg(type: String) = alternateCall.startRegister + alternateRef.parameterTypes
            .map(CharSequence::toString).takeWhile { it != type }.fold(0) { words, parameter ->
                words + if (parameter == "J" || parameter == "D") 2 else 1
            }
        val alternateMedia = alternateArg(MEDIA_STATE)
        val alternateStyle = alternateArg(MEDIA_STYLE)
        val alternateMediaLoad = requireExactlyOne("NewX alternate Post state media load", alternateBody.indices.filter { i ->
            val ref = alternateBody[i].getReference<FieldReference>()
            i < alternateTerminal && alternateBody[i].opcode == Opcode.IGET_OBJECT &&
                ref?.definingClass == POST_STATE && ref.type == MEDIA_STATE
        })
        val alternateOrigin = (alternateBody[alternateMediaLoad] as TwoRegisterInstruction).registerA
        if (!alternatePost.provesValueFromInstruction(alternateMediaLoad, alternateOrigin, alternateTerminal, alternateMedia)) {
            throw PatchException("NewX alternate renderer no longer passes Post state media to the native call")
        }
        val alternateGrid = requireExactlyOne("NewX alternate Post native grid style", alternateBody.mapNotNull { instruction ->
            instruction.getReference<FieldReference>()?.takeIf { instruction.isNativeGrid() }
        }.distinctBy { it.toString() })
        val nativeArguments = (alternateCall.startRegister until alternateCall.startRegister + alternateCall.registerCount).toList()
        val alternateSetting = showPhotoMosaic.injectRead(method = alternatePost, index = alternateTerminal,
            excludedRegisters = nativeArguments, registerConstraint = SettingReadRegisterConstraint.FOUR_BIT)
        alternatePost.insertHook(index = alternateSetting.nextIndex, excludedRegisters = nativeArguments + alternateSetting.register,
            relocateBranchTargets = false) {
            val work = alternateSetting.register
            val media = scratchRegister(RegisterLimit.FOUR_BIT)
            ifEqz(work, Target.Original)
            move(media, alternateStyle, OBJECT)
            instanceOf(work, media, CAROUSEL_STYLE)
            ifEqz(work, Target.Original)
            move(media, alternateMedia, OBJECT)
            instanceOf(work, media, REGULAR_MEDIA)
            ifEqz(work, Target.Original)
            checkCast(media, REGULAR_MEDIA)
            iget(work, media, fieldReference(PER_ITEM_SENSITIVE))
            ifNez(work, Target.Original)
            iget(media, media, nativeRegularMediaList.single())
            invokeStatic(methodReference(GRID_GUARD), media)
            moveResult(work, "Z")
            ifEqz(work, Target.Original)
            sget(work, alternateGrid)
            move(alternateStyle, work, MEDIA_STYLE)
        }

        batch.commit {
            SettingsRegistrationState.inject {
                val photo = scratchRegister(RegisterLimit.FOUR_BIT)
                val video = scratchRegister(RegisterLimit.FOUR_BIT)
                val gif = scratchRegister(RegisterLimit.FOUR_BIT)
                constClass(photo, types[0]); constClass(video, types[1]); constClass(gif, types[2])
                invokeStatic(methodReference("$MOSAIC->registerGridMediaTypes(Ljava/lang/Class;Ljava/lang/Class;Ljava/lang/Class;)V"),
                    photo, video, gif)
            }
        }
    }
}
