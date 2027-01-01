package app.crimera.patches.newx.misc.inlineactions

import app.crimera.patches.common.argumentRegistersByType
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.misc.extension.newXInitHook
import app.crimera.patches.newx.models.ResolvedNewXInlineActionBarModels
import app.crimera.patches.newx.models.ResolvedNewXInlineActionKindOverride
import app.crimera.patches.newx.models.ResolvedNewXInlineActionModels
import app.crimera.patches.newx.models.ResolvedNewXInlineDownloadModels
import app.crimera.patches.newx.models.ResolvedNewXInlineMediaModels
import app.crimera.patches.newx.models.ResolvedNewXPostMediaModels
import app.crimera.patches.newx.models.ResolvedNewXPostModels
import app.crimera.patches.newx.models.fieldForToStringLabel
import app.crimera.patches.newx.models.ResolvedNewXTimelineModels
import app.crimera.patches.newx.models.newXTimelineModelResolutionPatch
import app.crimera.patches.newx.models.patchBridge
import app.crimera.patches.newx.models.readModelAccessor
import app.crimera.patches.newx.models.replaceBridge
import app.crimera.patches.newx.models.requireBridge
import app.crimera.patches.newx.models.requirePublicFields
import app.crimera.patches.newx.models.resolveFieldAccessor
import app.crimera.patches.newx.models.resolvedNewXTimelineModels
import app.crimera.patches.newx.models.resolveMutableMethodOwner
import app.crimera.patches.newx.models.resolvedNewXInlineActionBarModels
import app.crimera.patches.newx.models.resolvedNewXInlineActionKindOverride
import app.crimera.patches.newx.models.resolvedNewXInlineActionModels
import app.crimera.patches.newx.models.resolvedNewXInlineDownloadModels
import app.crimera.patches.newx.models.resolvedNewXInlineMediaModels
import app.crimera.patches.newx.models.resolvedNewXPostMediaModels
import app.crimera.patches.newx.models.resolvedNewXPostModels
import app.crimera.patches.newx.models.newXInlineDownloadModelResolutionPatch
import app.crimera.patches.newx.models.newXPostMediaModelResolutionPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.Groups
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.customScreen
import app.crimera.patches.settings.group
import app.crimera.patches.settings.input
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.singleChoice
import app.crimera.patches.settings.toggle
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.settings.resolveNewXIconField
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.bytecode.Target
import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.newx.utils.Constants.DOWNLOAD_OPTIONS_FRAGMENT_DESCRIPTOR
import app.crimera.patches.common.OBJECT_MOVE_OPCODES
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.common.scopedMatchAllOrNull
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.methodCall
import app.morphe.patcher.newInstance
import app.crimera.patches.downloader.downloaderManifestPatch
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.numberOfParameterRegisters
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val MODIFIER = "Landroidx/compose/ui/Modifier;"
private const val COMPOSER = "Landroidx/compose/runtime/Composer;"
private const val EXTENSION = "Lapp/morphe/extension/newx/misc/InlineDownloadButton;"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val PRESENTER_POST_HELPER = "getPresenterPost"
private const val CANONICAL_POST_HELPER = "getCanonicalPost"
private const val CONTEXTUAL_POST_HELPER = "getContextualPost"
private const val NO_CONTEXTUAL_POST_LABEL = "no_contextual_post"
private const val POST_MEDIA_HELPER = "getPostMedia"
private const val COMPOSITION_MEDIA_HELPER = "isCompositionDownloadableMedia"
private const val REPOSTED_POST_HELPER = "getRepostedPost"
private const val REPOSTED_CANONICAL_POST_HELPER = "getRepostedCanonicalPost"
private const val CREATE_ACTION_HELPER = "createDownloadAction"
private const val NEWX_DOWNLOADER = "Lapp/morphe/extension/newx/misc/NewXDownloader;"
private const val DOWNLOADER_INSTALL = "$NEWX_DOWNLOADER->install(Landroid/content/Context;)V"
private const val SKIP_MARK_ICON_SIZE_LABEL = "piko_skip_mark_icon_size"

private fun MutableMethod.requireStatic(label: String) {
    if (AccessFlags.STATIC.isSet(accessFlags)) return
    throw PatchException("$label is no longer static: $this")
}

@Suppress("unused")
val newXInlineDownloadButtonPatch =
    patch(
        name = "NewX: Inline download button",
        description =
            "Adds a Download button below NewX posts and saves media to a folder you choose, " +
                "with a customizable filename template.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(
            customizeNewXInlineActionsPatch,
            newXPostMediaModelResolutionPatch,
            newXTimelineModelResolutionPatch,
            newXInlineDownloadModelResolutionPatch,
            newXThumbnailCachePatch,
            newXInAppNotificationPatch,
            downloaderManifestPatch,
            newXExtensionPatch,
        )

        newXSettings {
            category(Categories.POST_ACTIONS_MEDIA) {
                group(Groups.INLINE_DOWNLOAD) {
                    toggle(
                        id = "newx.content.inline_download_button",
                        strings = settingStrings("piko_newx_inline_download_button_title", summary = "piko_newx_inline_download_button_summary"),
                        order = 100,
                        defaultValue = true,
                    )
                    toggle(
                        id = "newx.content.inline_download_hide_no_media",
                        strings = settingStrings("piko_newx_inline_download_hide_no_media_title", summary = "piko_newx_inline_download_hide_no_media_summary"),
                        order = 150,
                        defaultValue = true,
                    )
                    toggle(
                        id = "newx.content.media_picker_copy_link",
                        strings = settingStrings("piko_newx_media_picker_copy_link_title", summary = "piko_newx_media_picker_copy_link_summary"),
                        order = 200,
                        defaultValue = true,
                    )
                    toggle(
                        id = "newx.content.media_picker_resolution_button",
                        strings = settingStrings("piko_newx_media_picker_resolution_button_title", summary = "piko_newx_media_picker_resolution_button_summary"),
                        order = 250,
                        defaultValue = true,
                    )
                    toggle(
                        id = "newx.content.media_picker_thumbnails",
                        strings = settingStrings("piko_newx_media_picker_thumbnails_title", summary = "piko_newx_media_picker_thumbnails_summary"),
                        order = 300,
                        defaultValue = true,
                    )
                    singleChoice(
                        id = "newx.content.media_picker_layout",
                        strings = settingStrings("piko_newx_media_picker_layout_title", summary = "piko_newx_media_picker_layout_summary"),
                        order = 325,
                        defaultValue = "staggered",
                        options =
                            listOf(
                                choice("list", "piko_newx_media_picker_layout_list"),
                                choice("grid", "piko_newx_media_picker_layout_grid"),
                                choice("staggered", "piko_newx_media_picker_layout_staggered"),
                            ),
                    )
                    singleChoice(
                        id = "newx.content.media_picker_grid_columns",
                        strings = settingStrings("piko_newx_media_picker_grid_columns_title", summary = "piko_newx_media_picker_grid_columns_summary"),
                        order = 330,
                        defaultValue = "auto",
                        options =
                            listOf(
                                choice("auto", "piko_newx_media_picker_grid_columns_auto"),
                                choice("2", "piko_newx_media_picker_grid_columns_2"),
                                choice("3", "piko_newx_media_picker_grid_columns_3"),
                                choice("4", "piko_newx_media_picker_grid_columns_4"),
                            ),
                    )
                    toggle(
                        id = "newx.content.media_picker_merge_button",
                        strings = settingStrings("piko_newx_media_picker_merge_button_title", summary = "piko_newx_media_picker_merge_button_summary"),
                        order = 350,
                        defaultValue = true,
                    )
                    // Preferred quality for downloads that skip the picker. "ask" keeps the
                    // resolution chooser; any other value auto-selects the matching option.
                    singleChoice(
                        id = "newx.content.inline_download.image_resolution",
                        strings = settingStrings("piko_newx_inline_download_image_resolution_title", summary = "piko_newx_inline_download_image_resolution_summary"),
                        order = 360,
                        defaultValue = "original",
                        options =
                            listOf(
                                choice("ask", "piko_newx_inline_download_quality_ask"),
                                choice("original", "piko_newx_inline_download_quality_original"),
                                choice("4096x4096", "piko_newx_inline_download_quality_4096"),
                                choice("large", "piko_newx_inline_download_quality_large"),
                                choice("medium", "piko_newx_inline_download_quality_medium"),
                                choice("small", "piko_newx_inline_download_quality_small"),
                            ),
                    )
                    // Videos and GIFs share the same variant model, so one policy covers both.
                    singleChoice(
                        id = "newx.content.inline_download.video_quality",
                        strings = settingStrings("piko_newx_inline_download_video_quality_title", summary = "piko_newx_inline_download_video_quality_summary"),
                        order = 370,
                        defaultValue = "highest",
                        options =
                            listOf(
                                choice("ask", "piko_newx_inline_download_quality_ask"),
                                choice("highest", "piko_newx_inline_download_quality_highest"),
                                choice("1080p", "piko_newx_inline_download_quality_1080p"),
                                choice("720p", "piko_newx_inline_download_quality_720p"),
                                choice("480p", "piko_newx_inline_download_quality_480p"),
                                choice("360p", "piko_newx_inline_download_quality_360p"),
                                choice("lowest", "piko_newx_inline_download_quality_lowest"),
                            ),
                    )
                    // X stores GIFs as MP4; this converts them on the device after download.
                    toggle(
                        id = "newx.content.inline_download.gif_as_gif",
                        strings = settingStrings("piko_newx_inline_download_gif_as_gif_title", summary = "piko_newx_inline_download_gif_as_gif_summary"),
                        order = 375,
                        defaultValue = false,
                    )
                    // GIF size grows with pixels x frames; smaller presets cap both.
                    singleChoice(
                        id = "newx.content.inline_download.gif_size",
                        strings = settingStrings("piko_newx_inline_download_gif_size_title", summary = "piko_newx_inline_download_gif_size_summary"),
                        order = 376,
                        defaultValue = "medium",
                        options =
                            listOf(
                                choice("original", "piko_newx_inline_download_gif_size_original"),
                                choice("medium", "piko_newx_inline_download_gif_size_medium"),
                                choice("small", "piko_newx_inline_download_gif_size_small"),
                            ),
                    )
                    singleChoice(
                        id = "newx.content.inline_download_conflict",
                        strings = settingStrings("piko_newx_inline_download_conflict_title", summary = "piko_newx_inline_download_conflict_summary"),
                        order = 400,
                        defaultValue = "skip",
                        options =
                            listOf(
                                choice("overwrite", "piko_newx_inline_download_conflict_overwrite"),
                                choice("rename", "piko_newx_inline_download_conflict_rename"),
                                choice("skip", "piko_newx_inline_download_conflict_skip"),
                            ),
                    )
                    // Folders and the filename template need richer editors than a settings row, so
                    // they live in the Download options screen.
                    customScreen(
                        id = "newx.content.inline_download.options",
                        strings = settingStrings("piko_newx_inline_download_options_title", summary = "piko_newx_inline_download_options_summary"),
                        order = 410,
                        fragmentClassDescriptor = DOWNLOAD_OPTIONS_FRAGMENT_DESCRIPTOR,
                    )
                    // The template is edited only from the Download options screen, which owns the
                    // token chips and live preview. It stays registered as a setting so
                    // "back up settings" carries it, but is hidden from the list.
                    input(
                        id = "newx.content.inline_download.filename_template",
                        strings = settingStrings("piko_newx_inline_download_filename_template_title", summary = "piko_newx_inline_download_filename_template_summary"),
                        order = 600,
                        defaultValue = "{screenName}_{id}",
                        visible = false,
                    )
                    // Hidden nodes store the SAF destination for each media type. They are declared
                    // as registry settings so "back up settings" carries them between installs.
                    input(
                        id = "newx.content.inline_download.images_tree_uri",
                        strings = settingStrings("piko_newx_inline_download_images_tree_uri_title", summary = "piko_newx_inline_download_images_tree_uri_summary"),
                        order = 700,
                        defaultValue = "",
                        visible = false,
                    )
                    input(
                        id = "newx.content.inline_download.videos_tree_uri",
                        strings = settingStrings("piko_newx_inline_download_videos_tree_uri_title", summary = "piko_newx_inline_download_videos_tree_uri_summary"),
                        order = 710,
                        defaultValue = "",
                        visible = false,
                    )
                    input(
                        id = "newx.content.inline_download.images_display_path",
                        strings = settingStrings("piko_newx_inline_download_images_display_path_title", summary = "piko_newx_inline_download_images_display_path_summary"),
                        order = 720,
                        defaultValue = "",
                        visible = false,
                    )
                    input(
                        id = "newx.content.inline_download.videos_display_path",
                        strings = settingStrings("piko_newx_inline_download_videos_display_path_title", summary = "piko_newx_inline_download_videos_display_path_summary"),
                        order = 730,
                        defaultValue = "",
                        visible = false,
                    )
                }
            }
        }

        execute {
            val entryModels = resolvedNewXInlineActionModels()
            val barModels = resolvedNewXInlineActionBarModels()
            val mediaModels = resolvedNewXPostMediaModels()
            val inlineMediaModels = resolvedNewXInlineMediaModels()
            val downloadModels = resolvedNewXInlineDownloadModels()
            val kindOverrideModels = resolvedNewXInlineActionKindOverride()
            patchPostModelBridges(
                resolvedNewXPostModels(),
                entryModels,
                barModels,
                mediaModels,
                inlineMediaModels,
                downloadModels,
                resolvedNewXTimelineModels(),
            )
            patchInlineActionKindOverride(entryModels, kindOverrideModels)
            patchGalleryActionRailDownload(entryModels, downloadModels)
            val applicationOnCreate = newXInitHook.fingerprint.method
            applicationOnCreate.insertHook(0, relocateBranchTargets = false) {
                invokeStatic(
                    methodReference("$EXTENSION->initialize(Landroid/content/Context;)V"),
                    applicationOnCreate.p0Register,
                )
                invokeStatic(
                    methodReference(DOWNLOADER_INSTALL),
                    applicationOnCreate.p0Register,
                )
            }

            val capturedCandidate = requireExactlyOne(
                "NewX captured inline-action entry renderer",
                capturedInlineActionRendererCandidates(entryModels),
            )
            val mutableRenderer = requireExactlyOne(
                "NewX mutable captured inline-action renderer",
                mutableClassDefBy(capturedCandidate.owner.type).methods.filter { method ->
                    method.name == capturedCandidate.method.name &&
                        method.parameterTypes == capturedCandidate.method.parameterTypes &&
                        method.returnType == capturedCandidate.method.returnType
                },
            )
            val capturedRenderer =
                resolveCapturedInlineActionEntryRenderer(
                    mutableRenderer,
                    capturedCandidate.owner,
                    entryModels,
                )
            val iconSizeReadIndex = capturedRenderer.iconSizeReadIndex
                ?: throw PatchException("NewX captured inline-action icon-size read was not resolved")
            val iconSizeRegister = capturedRenderer.iconSizeRegister
                ?: throw PatchException("NewX captured inline-action icon-size register was not resolved")
            val hookIndex = iconSizeReadIndex + 1
            if (!capturedRenderer.method.hasOnlyFallThroughInto(hookIndex)) {
                throw PatchException(
                    "NewX captured inline-action size hook has an unproven incoming edge: " +
                        "${capturedRenderer.method} at $hookIndex",
                )
            }
            capturedRenderer.method.insertMarkIconSizeHook(
                index = hookIndex,
                actionRegister = capturedRenderer.entryRegister,
                sizeRegister = iconSizeRegister,
                actionTypeField = entryModels.inlineActionTypeField,
                twitterShareActionField = downloadModels.twitterShareActionField,
                excludedRegisters = listOf(capturedRenderer.method.p0Register),
            )

            // The injected entry deliberately carries TwitterShare, which maps to exactly this
            // ic_vector_share branch. Share/ic_vector_share_android is a separate native action
            // and must remain untouched. The sign of the captured size is the complete download
            // discriminator; normalize it before layout and read the original sign at icon choice.
            val shareIconField = resolveNewXIconField(drawableName = "ic_vector_share", label = "inline share")
            val incomingIconField =
                resolveNewXIconField(drawableName = "ic_vector_incoming_stroke", label = "inline download")
            if (shareIconField.type != incomingIconField.type) {
                throw PatchException("NewX inline icon types differ")
            }
            val iconRenderer = requireExactlyOne(
                "NewX TwitterShare icon lambda",
                Fingerprint(
                    filters =
                        listOf(
                            fieldAccess(opcode = Opcode.IGET, definingClass = "this", type = "F"),
                            fieldAccess(opcode = Opcode.SGET_OBJECT, reference = shareIconField),
                        ),
                ).scopedMatchAll(),
            )
            iconRenderer.method.apply {
                val iconAccess = requireExactlyOne(
                    "NewX TwitterShare icon access",
                    iconRenderer.instructionMatches.filter { match ->
                        match.instruction.opcode == Opcode.SGET_OBJECT &&
                            match.instruction.getReference<FieldReference>()?.toString() ==
                            shareIconField.toString()
                    },
                )
                val matchedSizeAccess = requireExactlyOne(
                    "NewX TwitterShare icon size field access",
                    iconRenderer.instructionMatches.filter { match ->
                        val field = match.instruction.getReference<FieldReference>()
                        match.instruction.opcode == Opcode.IGET && field?.type == "F"
                    },
                )
                val sizeField =
                    matchedSizeAccess.instruction.getReference<FieldReference>()
                        ?: throw PatchException("NewX share icon size field was not found")
                // Each packed-switch icon branch is a self-contained block ending in return-object.
                val branchStart =
                    instructions
                        .subList(0, iconAccess.index)
                        .indexOfLast { instruction -> instruction.opcode == Opcode.RETURN_OBJECT } + 1
                val branchLocalSizeAccesses = instructions.mapIndexedNotNull { index, instruction ->
                    index.takeIf {
                        index in branchStart until iconAccess.index &&
                            instruction.opcode == Opcode.IGET &&
                            instruction.getReference<FieldReference>()?.toString() ==
                            sizeField.toString()
                    }?.let { accessIndex -> accessIndex to instruction }
                }
                val packedSwitchIndexes = instructions.mapIndexedNotNull { index, instruction ->
                    index.takeIf {
                        index < iconAccess.index && instruction.opcode == Opcode.PACKED_SWITCH
                    }
                }
                val preSwitchHoistedSizeAccesses = packedSwitchIndexes.flatMap { switchIndex ->
                    instructions.mapIndexedNotNull { index, instruction ->
                        index.takeIf {
                            index < switchIndex &&
                                instruction.opcode == Opcode.IGET &&
                                instruction.getReference<FieldReference>()?.toString() ==
                                sizeField.toString()
                        }?.let { accessIndex -> accessIndex to instruction }
                    }
                }
                val sizeAccess = requireExactlyOne(
                    "NewX TwitterShare branch-local or pre-switch-hoisted size access",
                    branchLocalSizeAccesses + preSwitchHoistedSizeAccesses,
                )
                val sizeRegister =
                    (sizeAccess.second as? OneRegisterInstruction)?.registerA
                        ?: throw PatchException("NewX share icon size access has no register")
                val sizeModifierCalls = instructions.mapIndexedNotNull { index, instruction ->
                    if (index in branchStart until iconAccess.index &&
                        instruction.opcode == Opcode.INVOKE_STATIC
                    ) {
                        val method = instruction.getReference<MethodReference>()
                        if (method?.parameterTypes?.map { it.toString() } == listOf(MODIFIER, "F") &&
                            method.returnType == MODIFIER
                        ) {
                            index to instruction
                        } else null
                    } else null
                }
                val sizeModifierCall = requireExactlyOne(
                    "NewX TwitterShare branch size modifier call",
                    sizeModifierCalls,
                )
                val iconRegister =
                    (iconAccess.instruction as? OneRegisterInstruction)?.registerA
                        ?: throw PatchException("NewX TwitterShare icon access has no register")
                val lambdaRegister = findLiveParameterRegister(iconAccess.index, p0Register)
                    ?: throw PatchException(
                        "NewX TwitterShare icon lambda receiver is overwritten before icon selection in $this",
                    )
                val parameterRegisterStart = p0Register
                val parameterRegisters =
                    parameterRegisterStart until
                        (parameterRegisterStart + numberOfParameterRegisters)

                // Mutate from the higher index first so the earlier size-modifier index remains valid.
                insertHook(
                    index = iconAccess.index + 1,
                    excludedRegisters = parameterRegisters + iconRegister + lambdaRegister,
                    relocateBranchTargets = false,
                ) {
                    val receiverRegister = scratchRegister(RegisterLimit.FOUR_BIT)
                    val markedSizeRegister = scratchRegister(RegisterLimit.FOUR_BIT)
                    val incomingIconRegister = scratchRegister()
                    move(receiverRegister, lambdaRegister, OBJECT_DESCRIPTOR)
                    iget(markedSizeRegister, receiverRegister, sizeField)
                    sget(incomingIconRegister, incomingIconField)
                    invokeStatic(
                        methodReference(
                            "$EXTENSION->selectIcon(Ljava/lang/Object;FLjava/lang/Object;)Ljava/lang/Object;",
                        ),
                        iconRegister,
                        markedSizeRegister,
                        incomingIconRegister,
                    )
                    moveResult(iconRegister, OBJECT_DESCRIPTOR)
                    checkCast(iconRegister, shareIconField.type)
                }

                insertHook(
                    index = sizeModifierCall.first,
                    excludedRegisters = parameterRegisters + sizeRegister,
                    relocateBranchTargets = false,
                ) {
                    val displaySizeRegister = scratchRegister()
                    move(displaySizeRegister, sizeRegister, "F")
                    invokeStatic(
                        methodReference("Ljava/lang/Math;->abs(F)F"),
                        displaySizeRegister,
                    )
                    moveResult(displaySizeRegister, "F")
                    move(sizeRegister, displaySizeRegister, "F")
                }
            }

            val inlinePresenterType = barModels.inlineActionBarDescriptor
            val inlineEventHandler = requireExactlyOne(
                "NewX inline-action event handler",
                Fingerprint(
                    definingClass = inlinePresenterType,
                    returnType = "V",
                    filters =
                        listOf(
                            fieldAccess(
                                opcode = Opcode.IGET_OBJECT,
                                definingClass = entryModels.inlineActionEntryDescriptor,
                                type = entryModels.postActionTypeDescriptor,
                            ),
                            methodCall(
                                definingClass = "Ljava/lang/Enum;",
                                name = "ordinal",
                                parameters = emptyList(),
                                returnType = "I",
                            ),
                        ),
                ).scopedMatchAll(),
            )
            val longPressEventType = resolveInlineLongPressEventType(
                inlineEventHandler.originalMethod,
                entryModels.inlineActionEntryDescriptor,
            )
            inlineEventHandler.method.apply {
                requireStatic("NewX inline-action event handler")
                if (parameterTypes.firstOrNull().toString() != inlinePresenterType) {
                    throw PatchException("NewX inline event handler presenter parameter changed: $this")
                }
                val eventRegister = parameterRegister(parameterTypes.lastIndex)
                // The presenter receives a distinct event type for long press, but it carries the
                // same action entry. Classify the gesture from that native event identity so the
                // extension can download every media item without opening the picker.
                insertHook(0, relocateBranchTargets = false) {
                    val presenterRegister = scratchRegister()
                    val eventScratch = scratchRegister()
                    move(presenterRegister, p0Register, OBJECT_DESCRIPTOR)
                    move(eventScratch, eventRegister, OBJECT_DESCRIPTOR)
                    // `instance-of` needs both a four-bit destination and a four-bit reference.
                    val longPressRegister = scratchRegister()
                    instanceOf(longPressRegister, eventScratch, longPressEventType)
                    invokeStatic(
                        methodReference(
                            "$EXTENSION->handleEvent(Ljava/lang/Object;Ljava/lang/Object;Z)Z",
                        ),
                        presenterRegister,
                        eventScratch,
                        longPressRegister,
                    )
                    moveResult(presenterRegister, "Z")
                    ifEqz(presenterRegister, Target.Original)
                    returnVoid()
                }
            }
        }
    }

/** Run signed-size classification only for the action type whose icon branch consumes the marker. */
private fun MutableMethod.insertMarkIconSizeHook(
    index: Int,
    actionRegister: Int,
    sizeRegister: Int,
    actionTypeField: FieldReference,
    twitterShareActionField: FieldReference,
    excludedRegisters: Collection<Int>,
) {
    if (actionTypeField.type != twitterShareActionField.definingClass) {
        throw PatchException(
            "NewX inline-action type and TwitterShare field disagree: " +
                "$actionTypeField vs $twitterShareActionField",
        )
    }

    insertHook(
        index,
        excludedRegisters = excludedRegisters + actionRegister + sizeRegister,
        relocateBranchTargets = false,
    ) {
        val actionTypeRegister = scratchRegister(RegisterLimit.FOUR_BIT)
        val twitterShareRegister = scratchRegister(RegisterLimit.FOUR_BIT)
        move(actionTypeRegister, actionRegister, OBJECT_DESCRIPTOR)
        iget(actionTypeRegister, actionTypeRegister, actionTypeField)
        sget(twitterShareRegister, twitterShareActionField)
        ifNe(actionTypeRegister, twitterShareRegister, Target.Local(SKIP_MARK_ICON_SIZE_LABEL))

        // Stage the invoke arguments separately because the action and size can be in high registers.
        val entryRegister = scratchRegister(RegisterLimit.BYTE)
        val workRegister = scratchRegister(RegisterLimit.BYTE)
        move(entryRegister, actionRegister, OBJECT_DESCRIPTOR)
        move(workRegister, sizeRegister, "F")
        invokeStatic(
            methodReference("$EXTENSION->markIconSize(Ljava/lang/Object;F)F"),
            entryRegister,
            workRegister,
        )
        moveResult(workRegister, "F")
        move(sizeRegister, workRegister, "F")
        label(SKIP_MARK_ICON_SIZE_LABEL)
    }
}

/**
 * The shared inline-action-bar layout lambda builds one kind model per entry and classifies
 * TwitterShare as Countless because this release's native kind switch has no TwitterShare arm.
 * That reserves a wider slot than the icon-only layout and leaves a trailing gap after the
 * injected download button. Identity-gate the injected action immediately before the kind model
 * constructor and rewrite only its kind register to IconOnly, leaving native actions untouched.
 */
private fun patchInlineActionKindOverride(
    entryModels: ResolvedNewXInlineActionModels,
    kindModels: ResolvedNewXInlineActionKindOverride,
) {
    val (_, layoutMethod) = kindModels.layoutLambda.resolveMutableMethodOwner(
        "NewX inline-action kind layout lambda",
    )

    // The action-type field read is the only place the layout lambda touches an action entry; its
    // object register is that entry. This grounds the register instead of assuming a v-name.
    val actionTypeReads = layoutMethod.instructions.mapIndexedNotNull { index, instruction ->
        index.takeIf {
            instruction.opcode == Opcode.IGET_OBJECT &&
                instruction.getReference<FieldReference>()?.toString() ==
                entryModels.inlineActionTypeField.toString()
        }
    }
    val actionTypeReadIndex = requireExactlyOne(
        "NewX inline-action kind action-type read in $layoutMethod",
        actionTypeReads,
    )
    val entryRegister =
        layoutMethod.getInstruction<TwoRegisterInstruction>(actionTypeReadIndex).registerB

    // The same register must be the checked-cast entry the collection iterator produced, proving
    // it is the per-composition action object rather than an unrelated value.
    val entryCasts = layoutMethod.instructions.mapIndexedNotNull { index, instruction ->
        index.takeIf {
            instruction.opcode == Opcode.CHECK_CAST &&
                instruction.getReference<TypeReference>()?.type ==
                entryModels.inlineActionEntryDescriptor &&
                (instruction as? OneRegisterInstruction)?.registerA == entryRegister
        }
    }
    requireExactlyOne(
        "NewX inline-action entry cast for v$entryRegister in $layoutMethod",
        entryCasts,
    )

    val constructorIndex = requireExactlyOne(
        "NewX inline-action kind model construction in $layoutMethod",
        layoutMethod.instructions.mapIndexedNotNull { index, instruction ->
            index.takeIf {
                instruction.opcode == Opcode.INVOKE_DIRECT &&
                    instruction.getReference<MethodReference>()?.toString() ==
                    kindModels.kindModelConstructor.toString()
            }
        },
    )
    val constructorInstruction = layoutMethod.getInstruction<Instruction>(constructorIndex)
    // The kind is the last constructor parameter in this contract, and enum values are not wide.
    val kindRegister = constructorInstruction.registersUsed.last()
    if (kindRegister == entryRegister) {
        throw PatchException(
            "NewX inline-action entry and kind registers collide in $layoutMethod",
        )
    }

    // Render arguments can be staged through object moves when the layout gains a receiver.
    // Follow the entry value rather than requiring the render's register to keep its number.
    resolveInlineActionKindRenderCall(
        layoutMethod,
        constructorIndex,
        entryRegister,
        entryModels.inlineActionEntryDescriptor,
    )

    val parameterRegisters = layoutMethod.p0Register until
        (layoutMethod.p0Register + layoutMethod.numberOfParameterRegisters)
    layoutMethod.insertHook(
        index = constructorIndex,
        excludedRegisters = parameterRegisters + entryRegister + kindRegister,
        relocateBranchTargets = false,
    ) {
        val scratchRegister = scratchRegister()
        move(scratchRegister, entryRegister, OBJECT_DESCRIPTOR)
        invokeStatic(
            methodReference("$EXTENSION->isDownloadAction(Ljava/lang/Object;)Z"),
            scratchRegister,
        )
        moveResult(scratchRegister, "Z")
        ifEqz(scratchRegister, Target.Original)
        sget(kindRegister, kindModels.iconOnlyField)
    }
}

/** Proves the entry's staging window without assuming register identity or linearizing joins. */
private fun resolveInlineActionKindRenderCall(
    method: Method,
    constructorIndex: Int,
    entryRegister: Int,
    entryDescriptor: String,
): Int {
    val impl = method.implementation
        ?: throw PatchException("NewX inline-action layout lambda has no implementation: $method")
    val instructions = impl.instructions.toList()
    val edges = instructions.controlFlowEdges(impl.tryBlocks)
        ?: throw PatchException("NewX inline-action layout lambda has unsupported control flow: $method")
    val offsets = instructions.runningFold(0) { offset, instruction -> offset + instruction.codeUnits }
    val nonFallthroughTargets = buildSet {
        edges.forEachIndexed { source, edgeList ->
            edgeList.forEach { edge ->
                if (edge.exceptional || edge.target != source + 1) add(edge.target)
            }
        }
    }
    return requireExactlyOne(
        "NewX inline-action render call for v$entryRegister in $method",
        instructions.mapIndexedNotNull { index, instruction ->
            val reference = instruction.getReference<MethodReference>() ?: return@mapIndexedNotNull null
            if (index <= constructorIndex ||
                instruction.opcode !in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)
            ) return@mapIndexedNotNull null
            val entryArgs = instruction.argumentRegistersByType(reference, entryDescriptor)
            if (entryArgs.isEmpty()) return@mapIndexedNotNull null
            // Incoming edges to the original constructor are allowed by the hook's label policy;
            // any edge into the staging window, including directly to render, needs a CFG proof.
            if (nonFallthroughTargets.any { it in (constructorIndex + 1)..index }) {
                return@mapIndexedNotNull null
            }
            if (impl.tryBlocks.any { block ->
                    block.startCodeAddress < offsets[index] &&
                        block.startCodeAddress + block.codeUnitCount > offsets[constructorIndex]
                }
            ) return@mapIndexedNotNull null
            val aliases = mutableSetOf(entryRegister)
            for (position in constructorIndex + 1 until index) {
                val current = instructions[position]
                if (current is OffsetInstruction || !current.opcode.canContinue()) return@mapIndexedNotNull null
                if (current.opcode in OBJECT_MOVE_OPCODES) {
                    val move = current as TwoRegisterInstruction
                    val carriesEntry = move.registerB in aliases
                    aliases.remove(move.registerA)
                    if (carriesEntry) aliases += move.registerA
                } else if (current.opcode.setsRegister() && current.opcode != Opcode.CHECK_CAST) {
                    val destination = current.destinationRegisterOrNull() ?: return@mapIndexedNotNull null
                    aliases.remove(destination)
                    if (current.opcode.setsWideRegister()) aliases.remove(destination + 1)
                }
            }
            index.takeIf { entryArgs.any { arg -> arg in aliases } }
        },
    )
}

/**
 * Press-state events can carry the same entry as long clicks. Resolve the semantic long-click
 * payload, its consumption by this handler, and its construction/dispatch through Function1.
 */
private fun resolveInlineLongPressEventType(
    eventHandler: Method,
    actionEntryDescriptor: String,
): String {
    val eventInterfaceDescriptor = eventHandler.parameterTypes.lastOrNull()?.toString()
        ?: throw PatchException("NewX inline event handler has no event parameter: $eventHandler")
    val instructions = eventHandler.implementation?.instructions?.toList()
        ?: throw PatchException("NewX inline event handler has no implementation: $eventHandler")

    val label = "DidLongClickInlineActionEntry(inlineActionEntry="
    val eventClass = requireExactlyOne(
        "NewX inline-action long-press event",
        instructions
            .filter { instruction -> instruction.opcode == Opcode.INSTANCE_OF }
            .mapNotNull { instruction -> instruction.getReference<TypeReference>()?.type }
            .distinct()
            .mapNotNull { type -> classDefByOrNull(type) }
            .filter { candidate ->
                candidate.interfaces.any { descriptor ->
                    descriptor.toString() == eventInterfaceDescriptor
                } && candidate.methods.any { method ->
                    method.name == "toString" && method.parameterTypes.isEmpty() &&
                        method.implementation?.instructions?.any {
                            it.getReference<StringReference>()?.string == label
                        } == true
                }
            },
    )
    val description = requireExactlyOne(
        "NewX inline-action long-press description in ${eventClass.type}",
        eventClass.methods.filter { it.name == "toString" && it.parameterTypes.isEmpty() },
    )
    val entryField = description.fieldForToStringLabel(label)
    if (entryField.type != actionEntryDescriptor) {
        throw PatchException("NewX inline-action long-press payload is not an action entry: $entryField")
    }
    val entryGetters = eventClass.methods.filter { method ->
        if (method.parameterTypes.isNotEmpty() || method.returnType != actionEntryDescriptor ||
            AccessFlags.STATIC.isSet(method.accessFlags)
        ) return@filter false
        val code = method.implementation?.instructions?.toList().orEmpty()
        val returned = code.indices.singleOrNull { code[it].opcode == Opcode.RETURN_OBJECT } ?: return@filter false
        val returnRegister = (code[returned] as OneRegisterInstruction).registerA
        code.withIndex().any { (index, instruction) ->
            val read = instruction as? TwoRegisterInstruction
            instruction.opcode == Opcode.IGET_OBJECT && read != null &&
                instruction.getReference<FieldReference>()?.toString() == entryField.toString() &&
                method.provesParameterValue(index, read.registerB, method.p0Register) &&
                method.provesValueFromInstruction(index, read.registerA, returned, returnRegister)
        }
    }.map { it.toString() }.toSet()
    requireExactlyOne(
        "NewX inline-action long-press payload consumer in $eventHandler",
        instructions.mapIndexedNotNull { index, instruction ->
            index.takeIf {
                (instruction.opcode == Opcode.IGET_OBJECT &&
                    instruction.getReference<FieldReference>()?.toString() == entryField.toString()) ||
                    (instruction.opcode in setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE) &&
                        instruction.getReference<MethodReference>()?.toString() in entryGetters)
            }
        },
    )
    val constructor = requireExactlyOne(
        "NewX inline-action long-press constructor in ${eventClass.type}",
        eventClass.methods.filter {
            it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == listOf(actionEntryDescriptor)
        },
    )
    // Multiple native renderers can dispatch the same event. The dispatch is asserted non-empty here
    // so a missing construct-then-Function1 shape fails with the event class named, not a generic miss.
    val dispatches = Fingerprint(
        filters = listOf(
            newInstance(constructor.definingClass),
            methodCall(reference = constructor, location = MatchAfterImmediately()),
            methodCall(
                smali = "Lkotlin/jvm/functions/Function1;->invoke(Ljava/lang/Object;)Ljava/lang/Object;",
                location = MatchAfterImmediately(),
            ),
        ),
    ).scopedMatchAllOrNull().orEmpty()
    if (dispatches.isEmpty()) {
        throw PatchException(
            "NewX inline-action long-press event ${eventClass.type} is constructed but never dispatched " +
                "through Function1.invoke",
        )
    }
    return eventClass.type
}

private fun patchPostModelBridges(
    postModels: ResolvedNewXPostModels,
    entryModels: ResolvedNewXInlineActionModels,
    barModels: ResolvedNewXInlineActionBarModels,
    mediaModels: ResolvedNewXPostMediaModels,
    inlineMediaModels: ResolvedNewXInlineMediaModels,
    downloadModels: ResolvedNewXInlineDownloadModels,
    timelineModels: ResolvedNewXTimelineModels,
) {
    val contextualCanonicalPostField = postModels.contextualCanonicalPostField
    val contextualRepostedPostField = postModels.contextualRepostedPostField
    val repostedCanonicalPostField = postModels.repostedCanonicalPostField
    val canonicalPostMediaField = mediaModels.canonicalPostMediaField

    val presenterClass = mutableClassDefBy(barModels.inlineActionBarDescriptor)
    val presenterPostField = requireExactlyOne(
        "NewX inline presenter contextual-post field",
        presenterClass.fields.filter { field ->
            !AccessFlags.STATIC.isSet(field.accessFlags) &&
                field.type == postModels.contextualPostDescriptor
        },
    )
    presenterClass.requirePublicFields(listOf(presenterPostField))

    val extensionClass = mutableClassDefBy(EXTENSION)
    extensionClass.portHelperBody(
        PRESENTER_POST_HELPER,
        listOf(OBJECT_DESCRIPTOR),
        barModels.inlineActionBarDescriptor,
        presenterPostField,
    )
    patchContextualPostHelper(extensionClass, postModels, timelineModels)
    extensionClass.portHelperBody(
        CANONICAL_POST_HELPER,
        listOf(OBJECT_DESCRIPTOR),
        postModels.contextualPostDescriptor,
        contextualCanonicalPostField,
    )
    extensionClass.portHelperBody(
        POST_MEDIA_HELPER,
        listOf(OBJECT_DESCRIPTOR),
        postModels.canonicalPostDescriptor,
        canonicalPostMediaField,
    )
    extensionClass.patchCompositionMediaPredicate(COMPOSITION_MEDIA_HELPER, inlineMediaModels)
    extensionClass.portHelperBody(
        REPOSTED_POST_HELPER,
        listOf(OBJECT_DESCRIPTOR),
        postModels.contextualPostDescriptor,
        contextualRepostedPostField,
    )
    extensionClass.portHelperBody(
        REPOSTED_CANONICAL_POST_HELPER,
        listOf(OBJECT_DESCRIPTOR),
        postModels.contextualRepostedPostField.type,
        repostedCanonicalPostField,
    )

    extensionClass.replaceBridge(
        name = CREATE_ACTION_HELPER,
        parameters = "",
        returnType = OBJECT_DESCRIPTOR,
        minLocals = 4,
    ) {
        newInstance(0, entryModels.inlineActionEntryDescriptor)
        sget(1, downloadModels.twitterShareActionField)
        constInt(2, 0)
        constInt(3, 1)
        invokeDirect(downloadModels.inlineActionEntryConstructor, 0, 1, 2, 3)
        returnObject(0)
    }
}

/**
 * Unwraps a timeline post item to its contextual post. The item's result is a union, so anything
 * that is not a contextual post yields null.
 */
private fun patchContextualPostHelper(
    extensionClass: MutableClass,
    postModels: ResolvedNewXPostModels,
    timelineModels: ResolvedNewXTimelineModels,
) {
    val resultAccessor =
        mutableClassDefBy(timelineModels.postDescriptor)
            .resolveFieldAccessor(timelineModels.postResultField, "timeline post result")
    extensionClass.replaceBridge(
        name = CONTEXTUAL_POST_HELPER,
        parameters = OBJECT_DESCRIPTOR,
        returnType = OBJECT_DESCRIPTOR,
        minLocals = 2,
    ) { helper ->
        val post = helper.p0Register
        if (post < 2) {
            throw PatchException("NewX contextual-post helper has no spare registers: $helper")
        }
        checkCast(post, timelineModels.postDescriptor)
        readModelAccessor(resultAccessor, post)
        instanceOf(1, post, postModels.contextualPostDescriptor)
        ifEqz(1, Target.Local(NO_CONTEXTUAL_POST_LABEL))
        returnObject(post)
        label(NO_CONTEXTUAL_POST_LABEL)
        constInt(0, 0)
        returnObject(0)
    }
}

/**
 * Fills an extension helper stub with `check-cast`, the field read and `return-object` on `p0`.
 * The stub keeps its own trailing return; the injected body runs before it.
 */
private fun MutableClass.portHelperBody(
    name: String,
    parameters: List<String>,
    type: String,
    field: FieldReference,
) {
    val helper = requireBridge(name, parameters.joinToString(""), OBJECT_DESCRIPTOR)
    helper.patchBridge {
        val value = helper.p0Register
        checkCast(value, type)
        iget(value, value, field)
        returnObject(value)
    }
}
