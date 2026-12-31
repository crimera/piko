package app.crimera.patches.newx.misc.bookmarks

import app.crimera.patches.common.isObjectDescriptor
import app.crimera.patches.common.isAssignableTo
import app.crimera.bytecode.Block
import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.drawer.DrawerRowContent
import app.crimera.patches.newx.misc.drawer.DrawerRowIcon
import app.crimera.patches.newx.misc.drawer.IconGatedRowBlock
import app.crimera.patches.newx.misc.drawer.newXDrawerRowInjectionPatch
import app.crimera.patches.newx.misc.drawer.registerDrawerRowBlock
import app.crimera.patches.newx.misc.drawer.resolveDrawerAnchorIconType
import app.crimera.patches.newx.misc.drawer.resolvedDrawerItemModel
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.misc.extension.newXInitHook
import app.crimera.patches.newx.misc.inlineactions.findLiveParameterRegister
import app.crimera.patches.newx.misc.inlineactions.normalControlFlowSuccessors
import app.crimera.patches.newx.misc.inlineactions.parameterRegister
import app.crimera.patches.newx.misc.inlineactions.provesParameterValue
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstructionOnSourcePaths
import app.crimera.patches.newx.misc.inlineactions.reachableIndicesFrom
import app.crimera.patches.newx.misc.inlineactions.switchEntries
import app.crimera.patches.newx.models.ModelFieldAccessor
import app.crimera.patches.newx.models.ResolvedNewXInlineActionModels
import app.crimera.patches.newx.models.ResolvedNewXInlineMediaModels
import app.crimera.patches.newx.models.ResolvedNewXPostModels
import app.crimera.patches.newx.models.fieldForOutlinedToStringLabel
import app.crimera.patches.newx.models.fieldForToStringLabel
import app.crimera.patches.newx.models.newXInlineActionModelResolutionPatch
import app.crimera.patches.newx.models.newXPostMediaModelResolutionPatch
import app.crimera.patches.newx.models.newXPostModelResolutionPatch
import app.crimera.patches.newx.models.readModelAccessor
import app.crimera.patches.newx.models.replaceBridge
import app.crimera.patches.newx.models.resolveFieldAccessor
import app.crimera.patches.newx.models.resolvedNewXInlineActionModels
import app.crimera.patches.newx.models.resolvedNewXInlineMediaModels
import app.crimera.patches.newx.models.resolvedNewXPostMediaModels
import app.crimera.patches.newx.models.resolvedNewXPostModels
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.Groups
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.settings.resolveNewXIconField
import app.crimera.patches.newx.utils.Constants.BOOKMARK_FOLDERS_DESCRIPTOR
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.DRAWER_CATALOG_DESCRIPTOR
import app.crimera.patches.newx.utils.Constants.EXPORT_BOOKMARK_FOLDERS_ACTION_DESCRIPTOR
import app.crimera.patches.newx.utils.Constants.IMPORT_BOOKMARK_FOLDERS_ACTION_DESCRIPTOR
import app.crimera.patches.newx.utils.Constants.OPEN_BOOKMARK_FOLDERS_ACTION_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.SettingsRegistrationState
import app.crimera.patches.settings.action
import app.crimera.patches.settings.group
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.methodCall
import app.morphe.patcher.newInstance
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.hasResourceId
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val ITERABLE_DESCRIPTOR = "Ljava/lang/Iterable;"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val CONTEXT_DESCRIPTOR = "Landroid/content/Context;"
private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
private const val ESSENTY_BACK_HANDLER_PACKAGE = "Lcom/arkivanov/essenty/backhandler/"
private const val POST_NOT_FOUND_EXCEPTION_DESCRIPTOR = "Lcom/x/repositories/post/PostNotFoundException;"
private const val ROOT_NAVIGATION_ARGS_DESCRIPTOR = "Lcom/x/navigation/RootNavigationArgs;"
private const val METRO_PACKAGE_PREFIX = "Ldev/zacsweers/metro/"
private const val CONTINUATION_IMPL_DESCRIPTOR = "Lkotlin/coroutines/jvm/internal/ContinuationImpl;"
private const val EMPTY_COROUTINE_CONTEXT_DESCRIPTOR = "Lkotlin/coroutines/EmptyCoroutineContext;"
private const val COROUTINE_CONTEXT_DESCRIPTOR = "Lkotlin/coroutines/CoroutineContext;"
private const val NAV_BAR_CATALOG_DESCRIPTOR = "Lapp/morphe/extension/newx/misc/NavBarCatalog;"
private const val NAV_BAR_REPLACEMENT_DESCRIPTOR = "Lapp/morphe/extension/newx/misc/NavBarReplacement;"
private const val DRAWER_SHORTCUT_BOOKMARK_FOLDERS = "DRAWER_SHORTCUT_BOOKMARK_FOLDERS"
private const val NAV_BAR_DESTINATION_BOOKMARK_FOLDERS = "BOOKMARK_FOLDERS"

private val STATIC_INVOKES = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)
private val DIRECT_INVOKES = setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE)
private val DISCRIMINATOR_READS = setOf(Opcode.IGET, Opcode.IGET_BYTE, Opcode.IGET_SHORT, Opcode.IGET_CHAR)
private val DISCRIMINATOR_WRITES = setOf(Opcode.IPUT, Opcode.IPUT_BYTE, Opcode.IPUT_SHORT, Opcode.IPUT_CHAR)

private const val DID_LONG_CLICK_INLINE_ACTION_LABEL = "DidLongClickInlineActionEntry(inlineActionEntry="
private const val DID_CLICK_INLINE_ACTION_LABEL = "DidClickInlineActionEntry(inlineActionEntry="

private object DidLongClickInlineActionEntryFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string(DID_LONG_CLICK_INLINE_ACTION_LABEL)),
)

private object DidClickInlineActionEntryFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string(DID_CLICK_INLINE_ACTION_LABEL)),
)

private object SafeNavigateToFingerprint : Fingerprint(
    returnType = "V",
    filters = listOf(
        string("safeNavigateTo"),
        string("Unsupported screen: "),
    ),
)

private object PostDetailFromIdSerializerFingerprint : Fingerprint(
    name = "<clinit>",
    filters = listOf(string("com.x.navigation.PostDetailArgs.FromId")),
)

private object MediaGalleryArgsSerializerFingerprint : Fingerprint(
    name = "<clinit>",
    filters = listOf(string("com.x.navigation.MediaGalleryArgs")),
)

private object MediaGalleryReferrerSerializerFingerprint : Fingerprint(
    name = "<clinit>",
    filters = listOf(string("com.x.navigation.MediaGalleryArgs.Referrer")),
)

/** The root component's trace label for its child factory; the per-tab stacks use other args. */
private object RootChildFactoryFingerprint : Fingerprint(
    filters = listOf(string(ROOT_NAVIGATION_ARGS_DESCRIPTOR, comparison = StringComparisonType.CONTAINS)),
)

private object PostDetailRepositoryFingerprint : Fingerprint(
    filters = listOf(newInstance(POST_NOT_FOUND_EXCEPTION_DESCRIPTOR)),
)

private object NotePostContentFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("NotePost(postEntityList=")),
)

private object MinimalUserFingerprint : Fingerprint(
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("MinimalUser(id=")),
)

@Suppress("unused")
val newXBookmarkFoldersPatch =
    patch(
        name = "NewX: Client-side bookmark folders",
        description = "Organize posts into local bookmark folders by long-pressing the bookmark icon, without X Premium.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(
            newXExtensionPatch,
            newXPostModelResolutionPatch,
            newXPostMediaModelResolutionPatch,
            newXInlineActionModelResolutionPatch,
            newXDrawerRowInjectionPatch,
        )

        newXSettings {
            category(Categories.POST_ACTIONS_MEDIA) {
                group(Groups.BOOKMARK_FOLDERS) {
                    toggle(
                        id = "newx.bookmarks.enabled",
                        strings = settingStrings("piko_newx_bookmark_folders_title", summary = "piko_newx_bookmark_folders_summary"),
                        order = 100,
                        defaultValue = true,
                    )
                    toggle(
                        id = "newx.bookmarks.auto_bookmark",
                        strings = settingStrings("piko_newx_bookmark_folders_auto_bookmark_title"),
                        order = 200,
                        defaultValue = true,
                    )
                    toggle(
                        id = "newx.bookmarks.auto_download",
                        strings = settingStrings("piko_newx_bookmark_folders_auto_download_title", summary = "piko_newx_bookmark_folders_auto_download_summary"),
                        order = 225,
                        defaultValue = false,
                    )
                    toggle(
                        id = "newx.bookmarks.show_in_drawer",
                        strings = settingStrings("piko_newx_bookmark_folders_show_in_drawer_title", summary = "piko_newx_bookmark_folders_show_in_drawer_summary"),
                        order = 250,
                        defaultValue = true,
                    )
                    action(
                        id = "newx.bookmarks.open_folders",
                        strings = settingStrings("piko_newx_open_bookmark_folders_title", summary = "piko_newx_open_bookmark_folders_summary"),
                        order = 300,
                        handlerClassDescriptor = OPEN_BOOKMARK_FOLDERS_ACTION_DESCRIPTOR,
                    )
                }
            }
            category(Categories.ADVANCED) {
                group(Groups.BACKUP_RESTORE) {
                    action(
                        id = "newx.advanced.backup_restore.export_bookmarks",
                        strings = settingStrings("piko_newx_export_bookmark_folders_title"),
                        order = 300,
                        handlerClassDescriptor = EXPORT_BOOKMARK_FOLDERS_ACTION_DESCRIPTOR,
                    )
                    action(
                        id = "newx.advanced.backup_restore.import_bookmarks",
                        strings = settingStrings(
                            "piko_newx_import_bookmark_folders_title",
                            summary = "piko_newx_import_bookmark_folders_summary",
                        ),
                        order = 400,
                        handlerClassDescriptor = IMPORT_BOOKMARK_FOLDERS_ACTION_DESCRIPTOR,
                    )
                }
            }
        }

        execute {
            val postModels = resolvedNewXPostModels()
            val postMediaModels = resolvedNewXPostMediaModels()
            val inlineActionModels = resolvedNewXInlineActionModels()
            val inlineMediaModels = resolvedNewXInlineMediaModels()
            val bridgeClass = mutableClassDefBy(BOOKMARK_FOLDERS_DESCRIPTOR)

            hookApplicationInit()

            val postActionDispatch = resolvePostActionDispatch(postModels, inlineActionModels)
            val postActionRepoDescriptor = postActionDispatch.parameterTypes[0].toString()
            val addToBookmarksField = resolveEnumField(
                inlineActionModels.postActionTypeDescriptor,
                "AddToBookmarks",
            )
            val removeFromBookmarksField = resolveEnumField(
                inlineActionModels.postActionTypeDescriptor,
                "RemoveFromBookmarks",
            )

            patchPerformBookmarkBridge(
                bridgeClass = bridgeClass,
                postActionDispatch = postActionDispatch,
                postActionRepoDescriptor = postActionRepoDescriptor,
                contextualPostDescriptor = postModels.contextualPostDescriptor,
                postActionTypeDescriptor = inlineActionModels.postActionTypeDescriptor,
                addToBookmarksField = addToBookmarksField,
            )

            val safeNavigateTo = resolveSafeNavigateTo()
            val postDetailFromIdCtor = resolvePostDetailFromIdConstructor()
            // The route argument is the one a concrete route can be passed as; the other is the navigator.
            val (navArgsTypes, navigatorTypes) =
                safeNavigateTo.parameterTypes.map(CharSequence::toString).filter(String::isObjectDescriptor)
                    .partition { type -> isAssignableTo(postDetailFromIdCtor.definingClass, type) }
            val navArgsInterface = requireExactlyOne("NewX safeNavigateTo route parameter in $safeNavigateTo", navArgsTypes)
            val navigatorInterface =
                requireExactlyOne("NewX safeNavigateTo navigator parameter in $safeNavigateTo", navigatorTypes)
            patchNavigateToPostBridge(
                bridgeClass = bridgeClass,
                safeNavigateTo = safeNavigateTo,
                navigatorInterface = navigatorInterface,
                navArgsInterface = navArgsInterface,
                postDetailFromIdCtor = postDetailFromIdCtor,
            )

            val postDetailRepo = resolvePostDetailRepository()
            hookPostDetailRepositoryConstructor(postDetailRepo.repoDescriptor)
            val postDetailRepoProvider = resolvePostDetailRepositoryProvider(postDetailRepo.repoDescriptor)
            hookPostDetailRepositoryProviderConstructors(postDetailRepoProvider)
            patchInvokePostDetailRepoProviderBridge(
                bridgeClass = bridgeClass,
                provider = postDetailRepoProvider,
            )
            patchFetchPostFromRepoBridge(
                bridgeClass = bridgeClass,
                postDetailRepo = postDetailRepo,
            )
            patchIsContextualPostBridge(
                bridgeClass = bridgeClass,
                contextualPostDescriptor = postModels.contextualPostDescriptor,
            )
            patchEmptyCoroutineContextBridge(
                bridgeClass = bridgeClass,
                emptyContextField = resolveEmptyCoroutineContextField(),
            )

            val imageMediaCtor = resolveImageMediaSerializationConstructor(inlineMediaModels.imageMediaDescriptor)
            patchCreateImageMediaBridge(
                bridgeClass = bridgeClass,
                imageMediaCtor = imageMediaCtor,
            )
            val mediaGalleryArgsCtor = resolveMediaGalleryArgsSerializationConstructor()
            patchNavigateToMediaGalleryBridge(
                bridgeClass = bridgeClass,
                safeNavigateTo = safeNavigateTo,
                navigatorInterface = navigatorInterface,
                navArgsInterface = navArgsInterface,
                mediaGalleryArgsCtor = mediaGalleryArgsCtor,
            )
            val referrerCtor = resolveMediaGalleryReferrerConstructor(postModels.contextualPostDescriptor)
            patchNavigateToFullMediaGalleryBridge(
                bridgeClass = bridgeClass,
                safeNavigateTo = safeNavigateTo,
                navigatorInterface = navigatorInterface,
                navArgsInterface = navArgsInterface,
                contextualPostDescriptor = postModels.contextualPostDescriptor,
                referrerCtor = referrerCtor,
                mediaGalleryArgsCtor = mediaGalleryArgsCtor,
            )

            val mediaGalleryFactory = resolveScreenFactory(
                label = "MediaGallery",
                argsDescriptors = setOf(mediaGalleryArgsCtor.definingClass),
                navigatorInterface = navigatorInterface,
            )
            hookScreenCreated(mediaGalleryFactory, "onMediaGalleryCreated")
            val postDetailFactory = resolveScreenFactory(
                label = "PostDetail",
                argsDescriptors = resolvePostDetailArgsDescriptors(postDetailFromIdCtor.definingClass, navArgsInterface),
                navigatorInterface = navigatorInterface,
            )
            if (postDetailFactory.componentContextDescriptor != mediaGalleryFactory.componentContextDescriptor) {
                throw PatchException(
                    "NewX PostDetail and MediaGallery factories use different ComponentContext types: " +
                        "${postDetailFactory.componentContextDescriptor}, ${mediaGalleryFactory.componentContextDescriptor}",
                )
            }
            hookScreenCreated(postDetailFactory, "onPostDetailCreated")
            hookBack(postDetailFactory.match.originalMethod.returnType, navigatorInterface)
            hookRootNavigatorCreated(navigatorInterface, mediaGalleryFactory.componentContextDescriptor)
            val essentyLifecycle = resolveEssentyLifecycleSupport(mediaGalleryFactory.componentContextDescriptor)
            patchSubscribeComponentLifecycleBridge(
                bridgeClass = bridgeClass,
                lifecycle = essentyLifecycle,
            )

            val longClickMatch = requireExactlyOne(
                "NewX DidLongClickInlineActionEntry model",
                DidLongClickInlineActionEntryFingerprint.scopedMatchAll(),
            )
            if (!AccessFlags.PUBLIC.isSet(longClickMatch.originalClassDef.accessFlags)) {
                throw PatchException(
                    "NewX DidLongClickInlineActionEntry model is not public: ${longClickMatch.originalClassDef.type}",
                )
            }
            val longClickEventDescriptor = longClickMatch.originalClassDef.type
            val longClickEntryField =
                longClickMatch.originalMethod.fieldForOutlinedToStringLabel(DID_LONG_CLICK_INLINE_ACTION_LABEL)
            if (longClickEntryField.type != inlineActionModels.inlineActionEntryDescriptor) {
                throw PatchException(
                    "NewX DidLongClickInlineActionEntry field type ${longClickEntryField.type} " +
                        "does not match ${inlineActionModels.inlineActionEntryDescriptor}",
                )
            }
            val longClickEntryAccessor =
                mutableClassDefBy(longClickEventDescriptor).resolveFieldAccessor(
                    longClickEntryField,
                    "DidLongClickInlineActionEntry.inlineActionEntry",
                )
            val eventHandler = resolveInlineActionEventHandler(longClickEventDescriptor)
            val presenterDescriptor = eventHandler.parameterTypes[0].toString()
            val presenterClass = classDefByOrNull(presenterDescriptor)
                ?: throw PatchException("NewX inline action presenter class not found: $presenterDescriptor")

            val presenterPostField = requireExactlyOne(
                "NewX inline action presenter post field in $presenterDescriptor",
                presenterClass.instanceFields.filter { it.type == postModels.contextualPostDescriptor },
            )
            val presenterActionRepoField = requireExactlyOne(
                "NewX inline action presenter action repo field in $presenterDescriptor",
                presenterClass.instanceFields.filter { it.type == postActionRepoDescriptor },
            )

            patchHandleLongPressEntryBridge(
                bridgeClass = bridgeClass,
                inlineActionModels = inlineActionModels,
                longClickEventDescriptor = longClickEventDescriptor,
                longClickEntryAccessor = longClickEntryAccessor,
                presenterDescriptor = presenterDescriptor,
                presenterPostField = presenterPostField,
                presenterActionRepoField = presenterActionRepoField,
                addToBookmarksField = addToBookmarksField,
                removeFromBookmarksField = removeFromBookmarksField,
            )
            hookInlineActionLongPress(
                eventHandler = eventHandler,
                longClickEventDescriptor = longClickEventDescriptor,
                presenterDescriptor = presenterDescriptor,
            )

            val clickMatch = requireExactlyOne(
                "NewX DidClickInlineActionEntry model",
                DidClickInlineActionEntryFingerprint.scopedMatchAll(),
            )
            if (!AccessFlags.PUBLIC.isSet(clickMatch.originalClassDef.accessFlags)) {
                throw PatchException(
                    "NewX DidClickInlineActionEntry model is not public: ${clickMatch.originalClassDef.type}",
                )
            }
            val clickEventDescriptor = clickMatch.originalClassDef.type
            val clickEntryField =
                clickMatch.originalMethod.fieldForOutlinedToStringLabel(DID_CLICK_INLINE_ACTION_LABEL)
            if (clickEntryField.type != inlineActionModels.inlineActionEntryDescriptor) {
                throw PatchException(
                    "NewX DidClickInlineActionEntry field type ${clickEntryField.type} " +
                        "does not match ${inlineActionModels.inlineActionEntryDescriptor}",
                )
            }
            val clickEntryAccessor =
                mutableClassDefBy(clickEventDescriptor).resolveFieldAccessor(
                    clickEntryField,
                    "DidClickInlineActionEntry.inlineActionEntry",
                )
            patchHandleClickEntryBridge(
                bridgeClass = bridgeClass,
                inlineActionModels = inlineActionModels,
                clickEventDescriptor = clickEventDescriptor,
                clickEntryAccessor = clickEntryAccessor,
                presenterDescriptor = presenterDescriptor,
                presenterPostField = presenterPostField,
                removeFromBookmarksField = removeFromBookmarksField,
            )
            hookInlineActionClick(
                eventHandler = eventHandler,
                clickEventDescriptor = clickEventDescriptor,
                presenterDescriptor = presenterDescriptor,
            )

            patchPostSnapshotBridges(
                bridgeClass = bridgeClass,
                postModels = postModels,
                canonicalPostMediaField = postMediaModels.canonicalPostMediaField,
                inlineMediaModels = inlineMediaModels,
            )

            registerBookmarkFoldersDrawerRow()
        }
    }

private fun hookApplicationInit() {
    val applicationOnCreate = newXInitHook.fingerprint.method
    applicationOnCreate.insertHook(0, relocateBranchTargets = false) {
        invokeStatic(
            methodReference("$BOOKMARK_FOLDERS_DESCRIPTOR->init($CONTEXT_DESCRIPTOR)V"),
            applicationOnCreate.p0Register,
        )
    }
}

private fun resolvePostActionDispatch(
    postModels: ResolvedNewXPostModels,
    inlineActionModels: ResolvedNewXInlineActionModels,
): MethodReference {
    val ensureBookmarkedMatch = requireExactlyOne(
        "NewX bookmark ensureBookmarked method",
        Fingerprint(
            returnType = "V",
            filters = listOf(string("BOOKMARK")),
            custom = { method, _ ->
                method.parameterDescriptors().firstOrNull() == postModels.contextualPostDescriptor
            },
        ).scopedMatchAll(),
    )
    val calls = ensureBookmarkedMatch.originalMethod.instructions.mapNotNull { instruction ->
        if (instruction.opcode !in STATIC_INVOKES) return@mapNotNull null
        val ref = instruction.getReference<MethodReference>() ?: return@mapNotNull null
        val params = ref.parameterTypes.map(CharSequence::toString)
        if (ref.returnType == "V" &&
            postModels.contextualPostDescriptor in params &&
            inlineActionModels.postActionTypeDescriptor in params &&
            STRING_DESCRIPTOR in params
        ) {
            ref
        } else {
            null
        }
    }.distinctBy(MethodReference::toString)
    return requireExactlyOne(
        "NewX bookmark postActionDispatch call in ${ensureBookmarkedMatch.originalMethod}",
        calls,
    )
}

private fun resolveEnumField(enumDescriptor: String, constantName: String): FieldReference {
    val enumClass = classDefByOrNull(enumDescriptor)
        ?: throw PatchException("NewX enum class not found: $enumDescriptor")
    return requireExactlyOne(
        "NewX enum constant $enumDescriptor->$constantName",
        enumClass.staticFields.filter { it.name == constantName && it.type == enumDescriptor },
    )
}

private fun patchPerformBookmarkBridge(
    bridgeClass: MutableClass,
    postActionDispatch: MethodReference,
    postActionRepoDescriptor: String,
    contextualPostDescriptor: String,
    postActionTypeDescriptor: String,
    addToBookmarksField: FieldReference,
) {
    val params = postActionDispatch.parameterTypes.map(CharSequence::toString)
    if (params.any { it == "J" || it == "D" }) {
        throw PatchException("NewX postActionDispatch has unexpected wide parameters: $postActionDispatch")
    }
    val stringIdx = params.indexOf(STRING_DESCRIPTOR)
    val maskIdx = params.lastIndex
    val hasDefaultMask = params.lastOrNull() == "I" && maskIdx > stringIdx
    var defaultMask = 0
    val limit = if (hasDefaultMask) maskIdx else params.size
    for (i in (stringIdx + 1) until limit) {
        defaultMask = defaultMask or (1 shl (i - 1))
    }

    bridgeClass.replaceBridge(
        name = "performBookmark",
        parameters = "$OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR",
        returnType = "V",
        minLocals = params.size,
    ) { bridge ->
        val actionRepoParam = bridge.p0Register
        val postParam = bridge.p0Register + 1
        params.forEachIndexed { i, type ->
            when {
                i == 0 -> {
                    move(i, actionRepoParam, OBJECT_DESCRIPTOR)
                    checkCast(i, postActionRepoDescriptor)
                }
                type == contextualPostDescriptor -> {
                    move(i, postParam, OBJECT_DESCRIPTOR)
                    checkCast(i, contextualPostDescriptor)
                }
                type == postActionTypeDescriptor -> sget(i, addToBookmarksField)
                type == STRING_DESCRIPTOR -> constString(i, "BOOKMARK")
                hasDefaultMask && i == maskIdx -> constInt(i, defaultMask)
                else -> constInt(i, 0)
            }
        }
        invokeStatic(postActionDispatch, *IntArray(params.size) { it })
        returnVoid()
    }
}

private fun resolveSafeNavigateTo(): MethodReference {
    val match = requireExactlyOne(
        "NewX safeNavigateTo method",
        SafeNavigateToFingerprint.scopedMatchAll(),
    )
    val method = match.originalMethod
    // The bridges call this method themselves, so a parameter without a known role fails closed.
    val (objects, flags) = method.parameterDescriptors().partition(String::isObjectDescriptor)
    if (!AccessFlags.STATIC.isSet(method.accessFlags) || objects.size != 2 || flags != listOf("Z")) {
        throw PatchException("NewX safeNavigateTo has unexpected signature: $method")
    }
    return ImmutableMethodReference.of(method)
}

private fun resolvePostDetailFromIdConstructor(): MethodReference {
    val serializerMatch = requireExactlyOne(
        "NewX PostDetailArgs.FromId serializer",
        PostDetailFromIdSerializerFingerprint.scopedMatchAll(),
    )
    val postDetailFromIdType = resolveSerializerTargetType(serializerMatch.originalClassDef, "PostDetailArgs.FromId")
    val fromIdClass = classDefByOrNull(postDetailFromIdType)
        ?: throw PatchException("NewX PostDetailArgs.FromId class not found: $postDetailFromIdType")
    val ctor = requireExactlyOne(
        "NewX PostDetailArgs.FromId default-mask constructor in $postDetailFromIdType",
        fromIdClass.methods.filter { method ->
            method.name == "<init>" &&
                method.returnType == "V" &&
                method.parameterDescriptors().firstOrNull() == "J" &&
                method.parameterDescriptors().lastOrNull() == "I"
        },
    )
    return ImmutableMethodReference.of(ctor)
}

private fun Block.emitConstructWithZeroDefaults(
    ctor: MethodReference,
    params: List<String>,
    overrideArg: (index: Int, reg: Int) -> Boolean,
) {
    newInstance(0, ctor.definingClass)
    var reg = 1
    params.forEachIndexed { i, type ->
        val isWide = type == "J" || type == "D"
        if (!overrideArg(i, reg)) {
            if (isWide) constLong(reg, 0L) else constInt(reg, 0)
        }
        reg += if (isWide) 2 else 1
    }
    invokeDirect(ctor, *IntArray(reg) { it })
}

private fun Block.emitSafeNavigateTo(
    navigatorParam: Int,
    safeNavigateTo: MethodReference,
    navigatorInterface: String,
    navArgsInterface: String,
) {
    // Route sits in v0; copy navigator into v1, false into v2, and invoke safeNavigateTo.
    move(1, navigatorParam, OBJECT_DESCRIPTOR)
    checkCast(1, navigatorInterface)
    checkCast(0, navArgsInterface)
    constInt(2, 0)
    val arguments = mapOf(navigatorInterface to 1, navArgsInterface to 0, "Z" to 2)
    invokeStatic(safeNavigateTo, *safeNavigateTo.parameterTypes.map { arguments.getValue(it.toString()) }.toIntArray())
    returnVoid()
}

private fun patchNavigateToPostBridge(
    bridgeClass: MutableClass,
    safeNavigateTo: MethodReference,
    navigatorInterface: String,
    navArgsInterface: String,
    postDetailFromIdCtor: MethodReference,
) {
    val params = postDetailFromIdCtor.parameterTypes.map(CharSequence::toString)
    val maskIdx = params.lastIndex
    var defaultMask = 0
    for (i in 1 until maskIdx) {
        defaultMask = defaultMask or (1 shl i)
    }
    val totalCtorWords = 1 + params.sumOf { if (it == "J" || it == "D") 2 else 1 }

    bridgeClass.replaceBridge(
        name = "navigateToPost",
        parameters = "${OBJECT_DESCRIPTOR}J",
        returnType = "V",
        minLocals = maxOf(totalCtorWords, 3),
    ) { bridge ->
        val navigatorParam = bridge.p0Register
        val postIdParam = bridge.p0Register + 1
        emitConstructWithZeroDefaults(postDetailFromIdCtor, params) { i, reg ->
            when (i) {
                0 -> {
                    move(reg, postIdParam, "J")
                    true
                }
                maskIdx -> {
                    constInt(reg, defaultMask)
                    true
                }
                else -> false
            }
        }
        emitSafeNavigateTo(navigatorParam, safeNavigateTo, navigatorInterface, navArgsInterface)
    }
}

private fun resolveImageMediaSerializationConstructor(imageMediaDescriptor: String): MethodReference {
    val imageClass = classDefByOrNull(imageMediaDescriptor)
        ?: throw PatchException("NewX MediaContentImage class not found: $imageMediaDescriptor")
    val ctor = requireExactlyOne(
        "NewX MediaContentImage kotlinx.serialization constructor in $imageMediaDescriptor",
        imageClass.methods.filter { method ->
            val params = method.parameterDescriptors()
            method.name == "<init>" &&
                params.size >= 3 &&
                params[0] == "I" &&
                params[1] == STRING_DESCRIPTOR &&
                params[2] == STRING_DESCRIPTOR
        },
    )
    return ImmutableMethodReference.of(ctor)
}

private fun patchCreateImageMediaBridge(
    bridgeClass: MutableClass,
    imageMediaCtor: MethodReference,
) {
    val params = imageMediaCtor.parameterTypes.map(CharSequence::toString)
    val totalCtorWords = 1 + params.sumOf { if (it == "J" || it == "D") 2 else 1 }

    bridgeClass.replaceBridge(
        name = "createImageMedia",
        parameters = "$STRING_DESCRIPTOR$STRING_DESCRIPTOR",
        returnType = OBJECT_DESCRIPTOR,
        minLocals = maxOf(totalCtorWords, 4),
    ) { bridge ->
        val mediaIdParam = bridge.p0Register
        val imageUrlParam = bridge.p0Register + 1
        emitConstructWithZeroDefaults(imageMediaCtor, params) { i, reg ->
            when (i) {
                // Serialization seen-bitmask: bits 0 (mediaId) and 1 (imageUrl) are supplied.
                0 -> {
                    constInt(reg, 3)
                    true
                }
                1 -> {
                    move(reg, mediaIdParam, STRING_DESCRIPTOR)
                    true
                }
                2 -> {
                    move(reg, imageUrlParam, STRING_DESCRIPTOR)
                    true
                }
                else -> false
            }
        }
        returnObject(0)
    }
}

private data class ResolvedPostDetailRepository(
    val repoDescriptor: String,
    val getPostMethod: MethodReference,
    val postIdDescriptor: String,
    val postIdCtor: MethodReference,
)

private data class ResolvedPostDetailRepoProvider(
    val providerDescriptor: String,
    val invokeMethod: MethodReference,
    val discriminatorField: FieldReference,
    /** Explicit switch case key, or null when R8 folded the case into the switch default arm. */
    val caseKey: Int?,
    val excludedKeys: Set<Int>,
)

private fun resolveSerializerTargetType(serializerClass: ClassDef, label: String): String {
    val serializeMethod = requireExactlyOne(
        "NewX $label serialize method in ${serializerClass.type}",
        serializerClass.methods.filter { method ->
            method.name == "serialize" && method.parameterTypes.size == 2
        },
    )
    val valueParamRegister = serializeMethod.p0Register + 2
    val targetTypes = serializeMethod.implementation?.instructions?.toList().orEmpty().mapIndexedNotNull { index, instruction ->
        if (instruction.opcode != Opcode.CHECK_CAST) return@mapIndexedNotNull null
        val castReg = (instruction as? OneRegisterInstruction)?.registerA ?: return@mapIndexedNotNull null
        if (!serializeMethod.provesParameterValue(index, castReg, valueParamRegister)) return@mapIndexedNotNull null
        instruction.getReference<TypeReference>()?.toString()
    }.distinct()
    return requireExactlyOne(
        "NewX $label target type from ${serializerClass.type}",
        targetTypes,
    )
}

private fun resolvePostDetailRepository(): ResolvedPostDetailRepository {
    val repoClass = requireExactlyOne(
        "NewX PostDetailRepositoryImpl class",
        PostDetailRepositoryFingerprint.scopedMatchAll()
            .map { it.originalClassDef }
            .distinctBy { it.type },
        describe = { it.type },
    )
    val getPostMethod = requireExactlyOne(
        "NewX PostDetailRepositoryImpl getPost(PostIdentifier, Z, ContinuationImpl) in ${repoClass.type}",
        repoClass.methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) &&
                method.returnType == OBJECT_DESCRIPTOR &&
                method.parameterTypes.size == 3 &&
                method.parameterTypes[1].toString() == "Z" &&
                method.parameterTypes[2].toString() == CONTINUATION_IMPL_DESCRIPTOR
        },
    )
    val postIdDescriptor = getPostMethod.parameterTypes[0].toString()
    val postIdClass = classDefByOrNull(postIdDescriptor)
        ?: throw PatchException("NewX PostIdentifier class not found: $postIdDescriptor")
    val postIdCtor = requireExactlyOne(
        "NewX PostIdentifier(J) constructor in $postIdDescriptor",
        postIdClass.methods.filter { method ->
            method.name == "<init>" && method.parameterDescriptors() == listOf("J")
        },
    )
    return ResolvedPostDetailRepository(
        repoDescriptor = repoClass.type,
        getPostMethod = ImmutableMethodReference.of(getPostMethod),
        postIdDescriptor = postIdDescriptor,
        postIdCtor = ImmutableMethodReference.of(postIdCtor),
    )
}

private fun hookPostDetailRepositoryConstructor(repoDescriptor: String) {
    val mutableRepoClass = mutableClassDefBy(repoDescriptor)
    val ctor = requireExactlyOne(
        "NewX PostDetailRepositoryImpl constructor in $repoDescriptor",
        mutableRepoClass.methods.filter { it.name == "<init>" },
    )
    val returnIndices = ctor.instructions
        .withIndex()
        .filter { (_, insn) -> insn.opcode == Opcode.RETURN_VOID }
        .map { (index, _) -> index }
    if (returnIndices.isEmpty()) {
        throw PatchException("NewX PostDetailRepositoryImpl constructor has no return-void: $repoDescriptor")
    }
    val trackRef = methodReference("$BOOKMARK_FOLDERS_DESCRIPTOR->trackPostDetailRepo($OBJECT_DESCRIPTOR)V")
    val liveThisByReturn = returnIndices.associateWith { returnIndex ->
        ctor.findLiveParameterRegister(returnIndex, ctor.p0Register)
            ?: throw PatchException("NewX PostDetailRepositoryImpl receiver is not live at return: $ctor")
    }
    for (returnIndex in returnIndices.asReversed()) {
        val thisReg = liveThisByReturn.getValue(returnIndex)
        ctor.insertHook(returnIndex, relocateBranchTargets = true) {
            invokeStatic(trackRef, thisReg)
        }
    }
}

/** R8 merges Metro's provider interfaces between releases, so the Metro type may be inherited. */
private fun ClassDef.implementsMetroInterface(): Boolean {
    val visited = mutableSetOf<String>()
    val pending = ArrayDeque(interfaces.map { it.toString() })
    while (pending.isNotEmpty()) {
        val descriptor = pending.removeFirst()
        if (descriptor.startsWith(METRO_PACKAGE_PREFIX)) return true
        if (!visited.add(descriptor)) continue
        classDefByOrNull(descriptor)?.interfaces?.forEach { pending.add(it.toString()) }
    }
    return false
}

private fun resolvePostDetailRepositoryProvider(repoDescriptor: String): ResolvedPostDetailRepoProvider {
    // The DM graph builds its own repository in a plain Function0; only the user-scope binding is a Metro provider.
    val factories = Fingerprint(
        name = "invoke",
        returnType = OBJECT_DESCRIPTOR,
        parameters = emptyList(),
        filters = listOf(newInstance(repoDescriptor)),
        custom = { method, _ -> !AccessFlags.STATIC.isSet(method.accessFlags) },
    ).scopedMatchAll()
    val providerMatch = requireExactlyOne(
        "NewX PostDetailRepositoryImpl Metro provider for $repoDescriptor among " +
            factories.joinToString { it.originalClassDef.type },
        factories.filter { it.originalClassDef.implementsMetroInterface() },
        describe = { it.originalClassDef.type },
    )
    val providerClass = providerMatch.originalClassDef
    val invokeMethod = providerMatch.originalMethod
    val instructions = invokeMethod.implementation?.instructions?.toList()
        ?: throw PatchException("NewX Metro provider invoke() has no implementation: ${providerClass.type}")
    val newInstanceIndex = requireExactlyOne(
        "NewX PostDetailRepositoryImpl new-instance in ${providerClass.type}->invoke()",
        instructions.indices.filter { index ->
            instructions[index].opcode == Opcode.NEW_INSTANCE &&
                instructions[index].getReference<TypeReference>()?.type == repoDescriptor
        },
    )
    val successors = invokeMethod.normalControlFlowSuccessors()
        ?: throw PatchException("Could not build CFG for ${providerClass.type}->invoke()")

    // The arm must return the repository itself, not another binding that builds one as a dependency.
    val repoRegister = (instructions[newInstanceIndex] as OneRegisterInstruction).registerA
    val returnIndices = successors.reachableIndicesFrom(newInstanceIndex).orEmpty()
        .filter { instructions[it].opcode == Opcode.RETURN_OBJECT }
    if (returnIndices.isEmpty() || returnIndices.any { returnIndex ->
            !invokeMethod.provesValueFromInstructionOnSourcePaths(
                newInstanceIndex,
                repoRegister,
                returnIndex,
                (instructions[returnIndex] as OneRegisterInstruction).registerA,
            )
        }
    ) {
        throw PatchException("NewX Metro provider does not return its PostDetailRepositoryImpl: ${providerClass.type}")
    }

    // An arm may hold its own switch, so the merged-class switch is the one fed by a field of `this`.
    val discriminatorReads = instructions.indices.filter { index ->
        val read = instructions[index]
        read.opcode in DISCRIMINATOR_READS &&
            read.getReference<FieldReference>()?.definingClass == providerClass.type &&
            invokeMethod.provesParameterValue(
                index,
                (read as TwoRegisterInstruction).registerB,
                invokeMethod.p0Register,
            )
    }
    val (switchIndex, discriminatorReadIndex) = requireExactlyOne(
        "NewX Metro provider discriminator switch in ${providerClass.type}->invoke()",
        instructions.indices
            .filter { index ->
                instructions[index].opcode == Opcode.PACKED_SWITCH || instructions[index].opcode == Opcode.SPARSE_SWITCH
            }
            .flatMap { index ->
                val switchRegister = (instructions[index] as OneRegisterInstruction).registerA
                discriminatorReads.filter { readIndex ->
                    invokeMethod.provesValueFromInstruction(
                        readIndex,
                        (instructions[readIndex] as TwoRegisterInstruction).registerA,
                        index,
                        switchRegister,
                    )
                }.map { readIndex -> index to readIndex }
            },
    )
    val discField = instructions[discriminatorReadIndex].getReference<FieldReference>()!!
    val entries = invokeMethod.switchEntries(switchIndex)
        ?: throw PatchException("Could not decode switch entries in ${providerClass.type}->invoke()")
    val matchingKeys = entries.byKey.entries
        .filter { (_, targetIndex) -> successors.reachableIndicesFrom(targetIndex)?.contains(newInstanceIndex) == true }
        .map { it.key }
    val reachesFromDefault =
        successors.reachableIndicesFrom(entries.fallthrough)?.contains(newInstanceIndex) == true
    val armCandidates = buildList<Int?> {
        addAll(matchingKeys)
        if (reachesFromDefault) add(null)
    }
    val matchedCaseKey = requireExactlyOne(
        "NewX PostDetailRepositoryImpl switch arm in ${providerClass.type}->invoke()",
        armCandidates,
        describe = { it?.toString() ?: "default" },
    )
    return ResolvedPostDetailRepoProvider(
        providerDescriptor = providerClass.type,
        invokeMethod = ImmutableMethodReference.of(invokeMethod),
        discriminatorField = discField,
        caseKey = matchedCaseKey,
        excludedKeys = if (matchedCaseKey == null) entries.byKey.keys else emptySet(),
    )
}

/** True when this constructor writes [field] on `this`, so the hook can read it back at return. */
private fun Method.writesOwnField(field: FieldReference): Boolean =
    implementation?.instructions?.toList().orEmpty().withIndex().any { (index, instruction) ->
        val target = instruction.takeIf { it.opcode in DISCRIMINATOR_WRITES }?.getReference<FieldReference>()
        target?.definingClass == field.definingClass && target.name == field.name && target.type == field.type &&
            provesParameterValue(index, (instruction as TwoRegisterInstruction).registerB, p0Register)
    }

/** True for a `this(...)` constructor; the constructor it calls carries the hook. */
private fun Method.delegatesToOwnConstructor(): Boolean =
    implementation?.instructions?.toList().orEmpty().withIndex().any { (index, instruction) ->
        val target = instruction.takeIf { it.opcode in DIRECT_INVOKES }?.getReference<MethodReference>()
        target?.name == "<init>" && target.definingClass == definingClass &&
            provesParameterValue(index, instruction.registersUsed.first(), p0Register)
    }

private fun hookPostDetailRepositoryProviderConstructors(provider: ResolvedPostDetailRepoProvider) {
    val ctors = mutableClassDefBy(provider.providerDescriptor).methods
        .filter { it.name == "<init>" && !it.delegatesToOwnConstructor() }
    if (ctors.isEmpty()) {
        throw PatchException("NewX Metro provider has no constructors: ${provider.providerDescriptor}")
    }
    val trackRef = methodReference("$BOOKMARK_FOLDERS_DESCRIPTOR->trackPostDetailRepoProvider($OBJECT_DESCRIPTOR)V")
    for (ctor in ctors) {
        if (!ctor.writesOwnField(provider.discriminatorField)) {
            throw PatchException("NewX Metro provider constructor does not write its discriminator: $ctor")
        }
        val returnIndices = ctor.instructions
            .withIndex()
            .filter { (_, insn) -> insn.opcode == Opcode.RETURN_VOID }
            .map { (index, _) -> index }
        if (returnIndices.isEmpty()) {
            throw PatchException("NewX Metro provider constructor has no return-void: $ctor")
        }
        // R8 may move `this` to a local and reuse its parameter register before the return.
        val liveThisByReturn = returnIndices.associateWith { returnIndex ->
            ctor.findLiveParameterRegister(returnIndex, ctor.p0Register)
                ?: throw PatchException("NewX Metro provider receiver is not live at return: $ctor")
        }
        for (returnIndex in returnIndices.asReversed()) {
            val liveThis = liveThisByReturn.getValue(returnIndex)
            ctor.insertHook(
                returnIndex,
                excludedRegisters = listOf(liveThis),
                relocateBranchTargets = true,
            ) {
                val thisReg = if (liveThis <= RegisterLimit.FOUR_BIT.maximum) {
                    liveThis
                } else {
                    scratchRegister(RegisterLimit.FOUR_BIT).also { move(it, liveThis, OBJECT_DESCRIPTOR) }
                }
                val discReg = scratchRegister(RegisterLimit.FOUR_BIT)
                val keyReg = scratchRegister(RegisterLimit.FOUR_BIT)
                iget(discReg, thisReg, provider.discriminatorField)
                if (provider.caseKey != null) {
                    constInt(keyReg, provider.caseKey)
                    ifNe(discReg, keyReg, Target.Local("skip"))
                } else {
                    for (excludedKey in provider.excludedKeys.sorted()) {
                        constInt(keyReg, excludedKey)
                        ifEq(discReg, keyReg, Target.Local("skip"))
                    }
                }
                invokeStatic(trackRef, thisReg)
                label("skip")
            }
        }
    }
}

private fun patchInvokePostDetailRepoProviderBridge(
    bridgeClass: MutableClass,
    provider: ResolvedPostDetailRepoProvider,
) {
    bridgeClass.replaceBridge(
        name = "invokePostDetailRepoProvider",
        parameters = OBJECT_DESCRIPTOR,
        returnType = OBJECT_DESCRIPTOR,
        minLocals = 1,
    ) { bridge ->
        move(0, bridge.p0Register, OBJECT_DESCRIPTOR)
        checkCast(0, provider.providerDescriptor)
        invokeVirtual(provider.invokeMethod, 0)
        moveResult(0, OBJECT_DESCRIPTOR)
        returnObject(0)
    }
}

private fun resolveEmptyCoroutineContextField(): FieldReference {
    val emptyContextClass = classDefByOrNull(EMPTY_COROUTINE_CONTEXT_DESCRIPTOR)
        ?: throw PatchException("Kotlin EmptyCoroutineContext class not found: $EMPTY_COROUTINE_CONTEXT_DESCRIPTOR")
    return requireExactlyOne(
        "Kotlin EmptyCoroutineContext singleton field",
        emptyContextClass.staticFields.filter { it.type == EMPTY_COROUTINE_CONTEXT_DESCRIPTOR },
    )
}

private fun patchFetchPostFromRepoBridge(
    bridgeClass: MutableClass,
    postDetailRepo: ResolvedPostDetailRepository,
) {
    bridgeClass.replaceBridge(
        name = "fetchPostFromRepo",
        parameters = "${OBJECT_DESCRIPTOR}J$OBJECT_DESCRIPTOR",
        returnType = OBJECT_DESCRIPTOR,
        minLocals = 4,
    ) { bridge ->
        val repoParam = bridge.p0Register
        val postIdParam = bridge.p0Register + 1
        val contParam = bridge.p0Register + 3
        newInstance(1, postDetailRepo.postIdDescriptor)
        move(2, postIdParam, "J")
        invokeDirect(postDetailRepo.postIdCtor, 1, 2, 3)
        move(0, repoParam, OBJECT_DESCRIPTOR)
        checkCast(0, postDetailRepo.repoDescriptor)
        constInt(2, 0)
        move(3, contParam, OBJECT_DESCRIPTOR)
        checkCast(3, CONTINUATION_IMPL_DESCRIPTOR)
        invokeVirtual(postDetailRepo.getPostMethod, 0, 1, 2, 3)
        moveResult(0, OBJECT_DESCRIPTOR)
        returnObject(0)
    }
}

private fun patchIsContextualPostBridge(
    bridgeClass: MutableClass,
    contextualPostDescriptor: String,
) {
    bridgeClass.replaceBridge(
        name = "isContextualPost",
        parameters = OBJECT_DESCRIPTOR,
        returnType = "Z",
        minLocals = 1,
    ) { bridge ->
        instanceOf(0, bridge.p0Register, contextualPostDescriptor)
        returnValue(0)
    }
}

private fun patchEmptyCoroutineContextBridge(
    bridgeClass: MutableClass,
    emptyContextField: FieldReference,
) {
    bridgeClass.replaceBridge(
        name = "emptyCoroutineContext",
        parameters = "",
        returnType = COROUTINE_CONTEXT_DESCRIPTOR,
        minLocals = 1,
    ) {
        sget(0, emptyContextField)
        returnObject(0)
    }
}

private fun resolveMediaGalleryArgsSerializationConstructor(): MethodReference {
    val serializerMatch = requireExactlyOne(
        "NewX MediaGalleryArgs serializer",
        MediaGalleryArgsSerializerFingerprint.scopedMatchAll(),
    )
    val galleryArgsType = resolveSerializerTargetType(serializerMatch.originalClassDef, "MediaGalleryArgs")
    val galleryArgsClass = classDefByOrNull(galleryArgsType)
        ?: throw PatchException("NewX MediaGalleryArgs class not found: $galleryArgsType")
    val ctor = requireExactlyOne(
        "NewX MediaGalleryArgs kotlinx.serialization constructor in $galleryArgsType",
        galleryArgsClass.methods.filter { method ->
            val params = method.parameterDescriptors()
            method.name == "<init>" &&
                params.size >= 3 &&
                params[0] == "I" &&
                params[1] == LIST_DESCRIPTOR &&
                params[2] == "I"
        },
    )
    return ImmutableMethodReference.of(ctor)
}

private fun resolveMediaGalleryReferrerConstructor(contextualPostDescriptor: String): MethodReference {
    val serializerMatch = requireExactlyOne(
        "NewX MediaGalleryArgs.Referrer serializer",
        MediaGalleryReferrerSerializerFingerprint.scopedMatchAll(),
    )
    val referrerType = resolveSerializerTargetType(serializerMatch.originalClassDef, "MediaGalleryArgs.Referrer")
    val referrerClass = classDefByOrNull(referrerType)
        ?: throw PatchException("NewX MediaGalleryArgs.Referrer class not found: $referrerType")
    val ctor = requireExactlyOne(
        "NewX MediaGalleryArgs.Referrer constructor in $referrerType",
        referrerClass.methods.filter { method ->
            val params = method.parameterDescriptors()
            method.name == "<init>" &&
                !AccessFlags.SYNTHETIC.isSet(method.accessFlags) &&
                params.firstOrNull() == contextualPostDescriptor
        },
    )
    return ImmutableMethodReference.of(ctor)
}

private fun patchNavigateToMediaGalleryBridge(
    bridgeClass: MutableClass,
    safeNavigateTo: MethodReference,
    navigatorInterface: String,
    navArgsInterface: String,
    mediaGalleryArgsCtor: MethodReference,
) {
    val params = mediaGalleryArgsCtor.parameterTypes.map(CharSequence::toString)
    val totalCtorWords = 1 + params.sumOf { if (it == "J" || it == "D") 2 else 1 }

    bridgeClass.replaceBridge(
        name = "navigateToMediaGallery",
        parameters = "$OBJECT_DESCRIPTOR${LIST_DESCRIPTOR}I",
        returnType = "V",
        minLocals = maxOf(totalCtorWords, 4),
    ) { bridge ->
        val navigatorParam = bridge.p0Register
        val mediaListParam = bridge.p0Register + 1
        val startIndexParam = bridge.p0Register + 2
        emitConstructWithZeroDefaults(mediaGalleryArgsCtor, params) { i, reg ->
            when (i) {
                // Serialization seen-bitmask: bits 0 (media) and 1 (startIndex) are supplied.
                0 -> {
                    constInt(reg, 3)
                    true
                }
                1 -> {
                    move(reg, mediaListParam, LIST_DESCRIPTOR)
                    true
                }
                2 -> {
                    move(reg, startIndexParam, "I")
                    true
                }
                else -> false
            }
        }
        emitSafeNavigateTo(navigatorParam, safeNavigateTo, navigatorInterface, navArgsInterface)
    }
}

private fun patchNavigateToFullMediaGalleryBridge(
    bridgeClass: MutableClass,
    safeNavigateTo: MethodReference,
    navigatorInterface: String,
    navArgsInterface: String,
    contextualPostDescriptor: String,
    referrerCtor: MethodReference,
    mediaGalleryArgsCtor: MethodReference,
) {
    val referrerParams = referrerCtor.parameterTypes.map(CharSequence::toString)
    val referrerTotalWords = 1 + referrerParams.sumOf { if (it == "J" || it == "D") 2 else 1 }

    val argsParams = mediaGalleryArgsCtor.parameterTypes.map(CharSequence::toString)
    if (argsParams.size < 4 || argsParams[3] != referrerCtor.definingClass) {
        throw PatchException(
            "NewX MediaGalleryArgs referrer parameter mismatch: expected ${referrerCtor.definingClass} at index 3 in $mediaGalleryArgsCtor",
        )
    }
    val argsTotalWords = 1 + argsParams.sumOf { if (it == "J" || it == "D") 2 else 1 }

    bridgeClass.replaceBridge(
        name = "navigateToFullMediaGallery",
        parameters = "$OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR${LIST_DESCRIPTOR}I",
        returnType = "V",
        minLocals = maxOf(referrerTotalWords, argsTotalWords, 5),
    ) { bridge ->
        val navigatorParam = bridge.p0Register
        val contextualPostParam = bridge.p0Register + 1
        val mediaListParam = bridge.p0Register + 2
        val startIndexParam = bridge.p0Register + 3

        // 1. Construct MediaGalleryArgs.Referrer(contextualPost, null, ...) in v0.
        emitConstructWithZeroDefaults(referrerCtor, referrerParams) { i, reg ->
            if (i == 0) {
                move(reg, contextualPostParam, OBJECT_DESCRIPTOR)
                checkCast(reg, contextualPostDescriptor)
                true
            } else {
                false
            }
        }

        // 2. Preserve Referrer in v4 (MediaGalleryArgs param index 3) and construct MediaGalleryArgs
        //    with seen-bitmask 7 (media + startIndex + referrer).
        move(4, 0, referrerCtor.definingClass)
        emitConstructWithZeroDefaults(mediaGalleryArgsCtor, argsParams) { i, reg ->
            when (i) {
                0 -> {
                    constInt(reg, 7)
                    true
                }
                1 -> {
                    move(reg, mediaListParam, LIST_DESCRIPTOR)
                    true
                }
                2 -> {
                    move(reg, startIndexParam, "I")
                    true
                }
                // Referrer is already staged in v4.
                3 -> true
                else -> false
            }
        }
        emitSafeNavigateTo(navigatorParam, safeNavigateTo, navigatorInterface, navArgsInterface)
    }
}

private data class ResolvedScreenFactory(
    val match: app.morphe.patcher.Match,
    val componentContextParamIndex: Int,
    val componentContextDescriptor: String,
)

private data class ResolvedEssentyLifecycle(
    val lifecycleOwnerInterface: String,
    val getLifecycleMethod: MethodReference,
    val lifecycleInterface: String,
    val callbacksInterface: String,
    val subscribeMethod: MethodReference,
    val callbacksCtor: MethodReference,
    val onResumeParamIndex: Int,
    val onPauseParamIndex: Int,
    val onDestroyParamIndex: Int,
)

/**
 * X's post detail factory takes the sealed parent of the FromId route, so the route's own type
 * and its parents are accepted.
 */
private fun resolvePostDetailArgsDescriptors(fromIdDescriptor: String, navArgsInterface: String): Set<String> {
    val fromIdClass = classDefByOrNull(fromIdDescriptor)
        ?: throw PatchException("NewX PostDetailArgs.FromId class not found: $fromIdDescriptor")
    return (listOfNotNull(fromIdDescriptor, fromIdClass.superclass) + fromIdClass.interfaces)
        .filter { it != navArgsInterface && classDefByOrNull(it) != null }
        .toSet()
}

private fun resolveScreenFactory(
    label: String,
    argsDescriptors: Set<String>,
    navigatorInterface: String,
): ResolvedScreenFactory {
    val candidates = Fingerprint(
        custom = { method, _ ->
            if (AccessFlags.STATIC.isSet(method.accessFlags)) return@Fingerprint false
            if (method.name == "<init>" || method.returnType == "V") return@Fingerprint false
            val params = method.parameterDescriptors()
            params.any { it in argsDescriptors } &&
                navigatorInterface in params &&
                params.any { param -> param.startsWith("Lcom/arkivanov/decompose/") }
        },
    ).scopedMatchAll()
    // 12.48.1 wraps the post detail factory in a helper of the same shape; hook the factory itself.
    val candidateMethods = candidates.map { it.originalMethod.toString() }.toSet()
    val match = requireExactlyOne(
        "NewX $label component factory taking ($argsDescriptors, $navigatorInterface)",
        candidates.filter { candidate ->
            candidate.originalMethod.implementation?.instructions?.toList().orEmpty().none { instruction ->
                instruction.getReference<MethodReference>()?.toString() in candidateMethods
            }
        },
    )
    val params = match.originalMethod.parameterDescriptors()
    val componentContextParamIndex = requireExactlyOne(
        "NewX $label ComponentContext parameter in ${match.originalMethod}",
        params.indices.filter { index -> params[index].startsWith("Lcom/arkivanov/decompose/") },
    )
    return ResolvedScreenFactory(
        match = match,
        componentContextParamIndex = componentContextParamIndex,
        componentContextDescriptor = params[componentContextParamIndex],
    )
}

private fun hookScreenCreated(factory: ResolvedScreenFactory, callbackName: String) {
    val method = factory.match.method
    val componentContextReg = method.parameterRegister(factory.componentContextParamIndex)

    method.insertHook(0, relocateBranchTargets = false) {
        val argReg =
            if (componentContextReg <= 15) {
                componentContextReg
            } else {
                scratchRegister(RegisterLimit.FOUR_BIT).also {
                    move(it, componentContextReg, factory.componentContextDescriptor)
                }
            }
        invokeStatic(
            methodReference("$BOOKMARK_FOLDERS_DESCRIPTOR->$callbackName($OBJECT_DESCRIPTOR)V"),
            argReg,
        )
    }
}

/**
 * Marks the two ways a user goes back from a post: the system back, which Essenty's BackDispatcher
 * hands to its callbacks, and the back arrow, which closes the post through its navigator.
 */
private fun hookBack(postDetailDescriptor: String, navigatorInterface: String) {
    val onBack = methodReference("$BOOKMARK_FOLDERS_DESCRIPTOR->onBack()V")

    val dispatcherBack = requireExactlyOne(
        "NewX Essenty BackDispatcher.back()",
        Fingerprint(
            definingClass = ESSENTY_BACK_HANDLER_PACKAGE,
            returnType = "Z",
            parameters = emptyList(),
            custom = { method, _ ->
                method.implementation?.instructions?.toList().orEmpty().any { instruction ->
                    val call = instruction.getReference<MethodReference>()
                    call != null &&
                        call.definingClass.startsWith(ESSENTY_BACK_HANDLER_PACKAGE) &&
                        call.parameterTypes.isEmpty() &&
                        call.returnType == "V"
                }
            },
        ).scopedMatchAll(),
    )
    dispatcherBack.method.insertHook(0, relocateBranchTargets = false) { invokeStatic(onBack) }

    val (closeMethod, closeIndex) = requireExactlyOne(
        "NewX navigator close call in $postDetailDescriptor",
        mutableClassDefBy(postDetailDescriptor).methods.flatMap { method ->
            method.implementation?.instructions?.toList().orEmpty().mapIndexedNotNull { index, instruction ->
                val call = instruction.getReference<MethodReference>() ?: return@mapIndexedNotNull null
                if (call.definingClass == navigatorInterface && call.parameterTypes.isEmpty() && call.returnType == "V") {
                    method to index
                } else {
                    null
                }
            }
        },
    )
    closeMethod.insertHook(closeIndex, relocateBranchTargets = true) { invokeStatic(onBack) }
}

private fun resolveEssentyLifecycleSupport(componentContextDescriptor: String): ResolvedEssentyLifecycle {
    val getLifecycleMethod = resolveInterfaceMethod(
        descriptor = componentContextDescriptor,
        name = "getLifecycle",
        parameterTypes = emptyList(),
    ) ?: throw PatchException(
        "NewX Decompose ComponentContext $componentContextDescriptor does not expose getLifecycle()",
    )
    val lifecycleOwnerInterface = getLifecycleMethod.definingClass
    val lifecycleInterface = getLifecycleMethod.returnType
    val lifecycleClass = classDefByOrNull(lifecycleInterface)
        ?: throw PatchException("NewX Essenty Lifecycle interface not found: $lifecycleInterface")

    val callbacksInterface = requireExactlyOne(
        "NewX Essenty Lifecycle callbacks parameter type in $lifecycleInterface",
        lifecycleClass.methods.mapNotNull { method ->
            val params = method.parameterDescriptors()
            if (method.returnType == "V" && params.size == 1) params[0] else null
        }.distinct(),
    )

    val subscribeImplMatch = requireExactlyOne(
        "NewX Essenty Lifecycle subscribe implementation for $lifecycleInterface($callbacksInterface)V",
        Fingerprint(
            definingClass = "Lcom/arkivanov/essenty/lifecycle/",
            parameters = listOf(callbacksInterface),
            returnType = "V",
            filters = listOf(
                methodCall(
                    definingClass = callbacksInterface,
                    name = "onCreate",
                    parameters = emptyList(),
                    returnType = "V",
                ),
            ),
            custom = { method, classDef ->
                !AccessFlags.STATIC.isSet(method.accessFlags) &&
                    lifecycleInterface in classDef.interfaces &&
                    callbacksInterface in classDef.interfaces
            },
        ).scopedMatchAll(),
    )
    val subscribeInterfaceMethod = resolveInterfaceMethod(
        descriptor = lifecycleInterface,
        name = subscribeImplMatch.originalMethod.name,
        parameterTypes = listOf(callbacksInterface),
        returnType = "V",
    ) ?: throw PatchException(
        "NewX Essenty Lifecycle interface $lifecycleInterface does not expose " +
            "${subscribeImplMatch.originalMethod.name}($callbacksInterface)V",
    )

    val callbacksCtorMatch = requireExactlyOne(
        "NewX Essenty Lifecycle.Callbacks lambda constructor for $callbacksInterface",
        Fingerprint(
            definingClass = "Lcom/arkivanov/essenty/lifecycle/",
            name = "<init>",
            returnType = "V",
            custom = { method, classDef ->
                val params = method.parameterDescriptors()
                callbacksInterface in classDef.interfaces &&
                    params.isNotEmpty() &&
                    params.all { it == FUNCTION0_DESCRIPTOR }
            },
        ).scopedMatchAll(),
    )
    val callbacksImplClass = callbacksCtorMatch.originalClassDef
    val callbacksCtor = callbacksCtorMatch.originalMethod
    val onResumeParamIndex = resolveEssentyCallbackParamIndex(callbacksImplClass, callbacksCtor, "onResume")
    val onPauseParamIndex = resolveEssentyCallbackParamIndex(callbacksImplClass, callbacksCtor, "onPause")
    val onDestroyParamIndex = resolveEssentyCallbackParamIndex(callbacksImplClass, callbacksCtor, "onDestroy")

    return ResolvedEssentyLifecycle(
        lifecycleOwnerInterface = lifecycleOwnerInterface,
        getLifecycleMethod = getLifecycleMethod,
        lifecycleInterface = lifecycleInterface,
        callbacksInterface = callbacksInterface,
        subscribeMethod = subscribeInterfaceMethod,
        callbacksCtor = ImmutableMethodReference.of(callbacksCtor),
        onResumeParamIndex = onResumeParamIndex,
        onPauseParamIndex = onPauseParamIndex,
        onDestroyParamIndex = onDestroyParamIndex,
    )
}

private fun resolveEssentyCallbackParamIndex(
    callbacksImplClass: ClassDef,
    callbacksCtor: Method,
    methodName: String,
): Int {
    val callbackMethod = requireExactlyOne(
        "NewX Essenty Callbacks $methodName()V in ${callbacksImplClass.type}",
        callbacksImplClass.methods.filter { method ->
            method.name == methodName && method.parameterTypes.isEmpty() && method.returnType == "V"
        },
    )
    val callbackField = requireExactlyOne(
        "NewX Essenty Callbacks $methodName field read in $callbackMethod",
        callbackMethod.implementation?.instructions?.toList().orEmpty().mapNotNull { insn ->
            if (insn.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
            insn.getReference<FieldReference>()?.takeIf { it.definingClass == callbacksImplClass.type }
        }.distinctBy(FieldReference::toString),
    )

    val ctorInstructions = callbacksCtor.implementation?.instructions?.toList().orEmpty()
    val fieldWriteIndex = requireExactlyOne(
        "NewX Essenty Callbacks $methodName field write in $callbacksCtor",
        ctorInstructions.indices.filter { index ->
            val insn = ctorInstructions[index]
            insn.opcode == Opcode.IPUT_OBJECT &&
                insn.getReference<FieldReference>()?.toString() == callbackField.toString()
        },
    )
    val writeValueReg = (ctorInstructions[fieldWriteIndex] as? TwoRegisterInstruction)?.registerA
        ?: throw PatchException("NewX Essenty Callbacks $methodName field write has no value reg in $callbacksCtor")
    val ctorParams = callbacksCtor.parameterDescriptors()
    return requireExactlyOne(
        "NewX Essenty Callbacks $methodName ctor parameter index in $callbacksCtor",
        ctorParams.indices.filter { paramIdx ->
            callbacksCtor.provesParameterValue(
                fieldWriteIndex,
                writeValueReg,
                callbacksCtor.parameterRegister(paramIdx),
            )
        },
    )
}

private fun patchSubscribeComponentLifecycleBridge(
    bridgeClass: MutableClass,
    lifecycle: ResolvedEssentyLifecycle,
) {
    val ctorParamCount = lifecycle.callbacksCtor.parameterTypes.size
    val totalCtorWords = 1 + ctorParamCount
    bridgeClass.replaceBridge(
        name = "subscribeComponentLifecycle",
        parameters = "$OBJECT_DESCRIPTOR$FUNCTION0_DESCRIPTOR$FUNCTION0_DESCRIPTOR$FUNCTION0_DESCRIPTOR",
        returnType = "V",
        minLocals = maxOf(totalCtorWords, 3),
    ) { bridge ->
        val componentContextParam = bridge.p0Register
        val onResumeParam = bridge.p0Register + 1
        val onPauseParam = bridge.p0Register + 2
        val onDestroyParam = bridge.p0Register + 3
        newInstance(0, lifecycle.callbacksCtor.definingClass)
        for (i in 0 until ctorParamCount) {
            val reg = i + 1
            when (i) {
                lifecycle.onResumeParamIndex -> move(reg, onResumeParam, FUNCTION0_DESCRIPTOR)
                lifecycle.onPauseParamIndex -> move(reg, onPauseParam, FUNCTION0_DESCRIPTOR)
                lifecycle.onDestroyParamIndex -> move(reg, onDestroyParam, FUNCTION0_DESCRIPTOR)
                else -> constInt(reg, 0)
            }
        }
        invokeDirect(lifecycle.callbacksCtor, *IntArray(totalCtorWords) { it })

        move(1, componentContextParam, OBJECT_DESCRIPTOR)
        checkCast(1, lifecycle.lifecycleOwnerInterface)
        invokeInterface(lifecycle.getLifecycleMethod, 1)
        moveResult(1, lifecycle.lifecycleInterface)
        checkCast(0, lifecycle.callbacksInterface)
        invokeInterface(lifecycle.subscribeMethod, 1, 0)
        returnVoid()
    }
}

private fun resolveInlineActionEventHandler(longClickEventDescriptor: String): MutableMethod {
    val matches =
        Fingerprint(
            returnType = "V",
            custom = { method, _ ->
                AccessFlags.STATIC.isSet(method.accessFlags) &&
                    method.parameterTypes.isNotEmpty() &&
                    method.implementation?.instructions?.any { insn ->
                        insn.opcode == Opcode.CHECK_CAST &&
                            insn.getReference<TypeReference>()?.type == longClickEventDescriptor
                    } == true
            },
        ).scopedMatchAll()
    return requireExactlyOne(
        "NewX inlineActionEventHandler checking $longClickEventDescriptor",
        matches,
    ).method
}

/**
 * Captures X's root navigator. Navigators handed to inline action presenters belong to one stack
 * entry, and X silently drops navigation from them once that entry is closed. The root navigator
 * outlives every entry and opens a post in the current tab, or above the tabs when they are covered.
 */
private fun hookRootNavigatorCreated(
    navigatorInterface: String,
    componentContextDescriptor: String,
) {
    val rootDescriptor = requireExactlyOne(
        "NewX root navigator implementing $navigatorInterface and $componentContextDescriptor",
        RootChildFactoryFingerprint.scopedMatchAll()
            .map { it.originalClassDef }
            .filter { classDef ->
                val interfaces = classDef.interfaces.map(CharSequence::toString)
                navigatorInterface in interfaces && componentContextDescriptor in interfaces
            }
            .map { it.type }
            .distinct(),
    )
    val rootClass = mutableClassDefBy(rootDescriptor)
    val ctor = requireExactlyOne(
        "NewX root navigator constructor in $rootDescriptor",
        rootClass.methods.filter { it.name == "<init>" },
    )
    // R8 copies the receiver to a low register before super.<init>, so prove it instead of using p0.
    val (superInitIndex, thisReg) = requireExactlyOne(
        "NewX root navigator super.<init> in $ctor",
        ctor.instructions.toList().mapIndexedNotNull { index, insn ->
            if (insn.opcode !in DIRECT_INVOKES) return@mapIndexedNotNull null
            val ref = insn.getReference<MethodReference>() ?: return@mapIndexedNotNull null
            if (ref.name != "<init>" || ref.definingClass != rootClass.superclass) return@mapIndexedNotNull null
            val receiver = insn.registersUsed.first()
            if (!ctor.provesParameterValue(index, receiver, ctor.p0Register)) return@mapIndexedNotNull null
            index to receiver
        },
    )
    ctor.insertHook(superInitIndex + 1, relocateBranchTargets = true) {
        invokeStatic(
            methodReference("$BOOKMARK_FOLDERS_DESCRIPTOR->trackNavigator($OBJECT_DESCRIPTOR)V"),
            thisReg,
        )
    }
}

private fun patchHandleLongPressEntryBridge(
    bridgeClass: MutableClass,
    inlineActionModels: ResolvedNewXInlineActionModels,
    longClickEventDescriptor: String,
    longClickEntryAccessor: ModelFieldAccessor,
    presenterDescriptor: String,
    presenterPostField: FieldReference,
    presenterActionRepoField: FieldReference,
    addToBookmarksField: FieldReference,
    removeFromBookmarksField: FieldReference,
) {
    bridgeClass.replaceBridge(
        name = "handleLongPressEntry",
        parameters = "$OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR",
        returnType = "Z",
        minLocals = 4,
    ) { bridge ->
        val presenterParam = bridge.p0Register
        val entryParam = bridge.p0Register + 1
        move(0, entryParam, OBJECT_DESCRIPTOR)
        ifEqz(0, Target.Local("piko_bm_not_handled"))
        checkCast(0, longClickEventDescriptor)
        readModelAccessor(longClickEntryAccessor, 0, 0)
        ifEqz(0, Target.Local("piko_bm_not_handled"))
        checkCast(0, inlineActionModels.inlineActionEntryDescriptor)
        iget(1, 0, inlineActionModels.inlineActionEnabledField)
        ifEqz(1, Target.Local("piko_bm_not_handled"))
        iget(1, 0, inlineActionModels.inlineActionTypeField)
        sget(2, addToBookmarksField)
        ifNe(1, 2, Target.Local("piko_bm_check_remove"))
        constInt(3, 0)
        goto(Target.Local("piko_bm_dispatch"))
        label("piko_bm_check_remove")
        sget(2, removeFromBookmarksField)
        ifNe(1, 2, Target.Local("piko_bm_not_handled"))
        constInt(3, 1)
        label("piko_bm_dispatch")
        move(0, presenterParam, OBJECT_DESCRIPTOR)
        ifEqz(0, Target.Local("piko_bm_not_handled"))
        checkCast(0, presenterDescriptor)
        iget(1, 0, presenterPostField)
        iget(2, 0, presenterActionRepoField)
        invokeStatic(
            methodReference(
                "$BOOKMARK_FOLDERS_DESCRIPTOR->onLongPress($OBJECT_DESCRIPTOR${OBJECT_DESCRIPTOR}Z)Z",
            ),
            1,
            2,
            3,
        )
        moveResult(0, "Z")
        returnValue(0)
        label("piko_bm_not_handled")
        constInt(0, 0)
        returnValue(0)
    }
}

private data class InlineActionEventHookSite(
    val hookIndex: Int,
    val castRegister: Int,
    val presenterRegister: Int,
)

private fun resolveInlineActionEventHookSite(
    eventHandler: Method,
    eventDescriptor: String,
    eventLabel: String,
): InlineActionEventHookSite {
    val impl =
        eventHandler.implementation
            ?: throw PatchException("NewX inlineActionEventHandler has no implementation: $eventHandler")
    val code = impl.instructions.toList()
    val checkCastIndices =
        code.indices.filter { index ->
            val insn = code[index]
            insn.opcode == Opcode.CHECK_CAST &&
                insn.getReference<TypeReference>()?.type == eventDescriptor
        }
    val checkCastIndex =
        requireExactlyOne(
            "NewX $eventLabel check-cast in $eventHandler",
            checkCastIndices,
        )
    val castRegister =
        (code[checkCastIndex] as? OneRegisterInstruction)?.registerA
            ?: throw PatchException(
                "NewX $eventLabel check-cast has no register at $checkCastIndex in $eventHandler",
            )
    val hookIndex = checkCastIndex + 1
    // Every proven register holds the same presenter, so several live copies are not ambiguous.
    val presenterRegister =
        eventHandler.findLiveParameterRegister(hookIndex, eventHandler.p0Register)
            ?: throw PatchException("NewX presenter is not live at the $eventLabel hook in $eventHandler")
    return InlineActionEventHookSite(
        hookIndex = hookIndex,
        castRegister = castRegister,
        presenterRegister = presenterRegister,
    )
}

private fun hookInlineActionLongPress(
    eventHandler: MutableMethod,
    longClickEventDescriptor: String,
    presenterDescriptor: String,
) {
    val site = resolveInlineActionEventHookSite(
        eventHandler = eventHandler,
        eventDescriptor = longClickEventDescriptor,
        eventLabel = "DidLongClickInlineActionEntry",
    )

    // Hook immediately after check-cast on DidLongClickInlineActionEntry, before R8 unpacks or
    // overwrites the InlineActionEntry register; keep castRegister untouched on fall-through.
    // Unwrap the payload inside handleLongPressEntry rather than in k1.d so downstream patches
    // (such as InlineDownloadButtonPatch) still see a single payload consumer in k1.d.
    eventHandler.insertHook(
        index = site.hookIndex,
        excludedRegisters = listOf(site.castRegister, site.presenterRegister),
        relocateBranchTargets = false,
    ) {
        val presenterScratch = scratchRegister(RegisterLimit.FOUR_BIT)
        val eventRegister = scratchRegister(RegisterLimit.FOUR_BIT)
        move(presenterScratch, site.presenterRegister, presenterDescriptor)
        move(eventRegister, site.castRegister, longClickEventDescriptor)
        invokeStatic(
            methodReference(
                "$BOOKMARK_FOLDERS_DESCRIPTOR->handleLongPressEntry($OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR)Z",
            ),
            presenterScratch,
            eventRegister,
        )
        moveResult(presenterScratch, "Z")
        ifEqz(presenterScratch, Target.Original)
        returnVoid()
    }
}

private fun patchHandleClickEntryBridge(
    bridgeClass: MutableClass,
    inlineActionModels: ResolvedNewXInlineActionModels,
    clickEventDescriptor: String,
    clickEntryAccessor: ModelFieldAccessor,
    presenterDescriptor: String,
    presenterPostField: FieldReference,
    removeFromBookmarksField: FieldReference,
) {
    bridgeClass.replaceBridge(
        name = "handleClickEntry",
        parameters = "$OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR",
        returnType = "V",
        minLocals = 3,
    ) { bridge ->
        val presenterParam = bridge.p0Register
        val entryParam = bridge.p0Register + 1
        move(0, entryParam, OBJECT_DESCRIPTOR)
        ifEqz(0, Target.Local("piko_bm_click_skip"))
        checkCast(0, clickEventDescriptor)
        readModelAccessor(clickEntryAccessor, 0, 0)
        ifEqz(0, Target.Local("piko_bm_click_skip"))
        checkCast(0, inlineActionModels.inlineActionEntryDescriptor)
        iget(1, 0, inlineActionModels.inlineActionEnabledField)
        ifEqz(1, Target.Local("piko_bm_click_skip"))
        iget(1, 0, inlineActionModels.inlineActionTypeField)
        sget(2, removeFromBookmarksField)
        ifNe(1, 2, Target.Local("piko_bm_click_skip"))
        move(0, presenterParam, OBJECT_DESCRIPTOR)
        ifEqz(0, Target.Local("piko_bm_click_skip"))
        checkCast(0, presenterDescriptor)
        iget(1, 0, presenterPostField)
        invokeStatic(
            methodReference(
                "$BOOKMARK_FOLDERS_DESCRIPTOR->onInlineUnbookmark($OBJECT_DESCRIPTOR)V",
            ),
            1,
        )
        label("piko_bm_click_skip")
        returnVoid()
    }
}

private fun hookInlineActionClick(
    eventHandler: MutableMethod,
    clickEventDescriptor: String,
    presenterDescriptor: String,
) {
    val site = resolveInlineActionEventHookSite(
        eventHandler = eventHandler,
        eventDescriptor = clickEventDescriptor,
        eventLabel = "DidClickInlineActionEntry",
    )
    eventHandler.insertHook(
        index = site.hookIndex,
        excludedRegisters = listOf(site.castRegister, site.presenterRegister),
        relocateBranchTargets = false,
    ) {
        val presenterScratch = scratchRegister(RegisterLimit.FOUR_BIT)
        val eventRegister = scratchRegister(RegisterLimit.FOUR_BIT)
        move(presenterScratch, site.presenterRegister, presenterDescriptor)
        move(eventRegister, site.castRegister, clickEventDescriptor)
        invokeStatic(
            methodReference(
                "$BOOKMARK_FOLDERS_DESCRIPTOR->handleClickEntry($OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR)V",
            ),
            presenterScratch,
            eventRegister,
        )
    }
}

private fun patchPostSnapshotBridges(
    bridgeClass: MutableClass,
    postModels: ResolvedNewXPostModels,
    canonicalPostMediaField: FieldReference,
    inlineMediaModels: ResolvedNewXInlineMediaModels,
) {
    val imageMediaDescriptor = inlineMediaModels.imageMediaDescriptor
    val imageUrlField = inlineMediaModels.imageUrlField
    val gifMediaDescriptor = inlineMediaModels.gifMediaDescriptor
    val videoMediaDescriptor = inlineMediaModels.videoMediaDescriptor

    val gifClass = classDefByOrNull(gifMediaDescriptor)
        ?: throw PatchException("NewX GIF media class not found: $gifMediaDescriptor")
    val gifToString = requireExactlyOne(
        "NewX GIF media toString in $gifMediaDescriptor",
        gifClass.methods.filter { it.name == "toString" && it.parameterTypes.isEmpty() },
    )
    val gifPreviewUrlField = gifToString.fieldForOutlinedToStringLabel(", previewUrl=")
    if (gifPreviewUrlField.type != STRING_DESCRIPTOR) {
        throw PatchException("NewX GIF previewUrl field is not String: $gifPreviewUrlField")
    }

    val videoClass = classDefByOrNull(videoMediaDescriptor)
        ?: throw PatchException("NewX video media class not found: $videoMediaDescriptor")
    val videoToString = requireExactlyOne(
        "NewX video media toString in $videoMediaDescriptor",
        videoClass.methods.filter { it.name == "toString" && it.parameterTypes.isEmpty() },
    )
    val videoPreviewImageField = videoToString.fieldForOutlinedToStringLabel(", previewImage=")
    if (videoPreviewImageField.type != imageMediaDescriptor) {
        throw PatchException(
            "NewX video previewImage field type mismatch: ${videoPreviewImageField.type} != $imageMediaDescriptor",
        )
    }

    val canonicalClass = classDefByOrNull(postModels.canonicalPostDescriptor)
        ?: throw PatchException("NewX canonical post class not found: ${postModels.canonicalPostDescriptor}")
    val canonicalToString = requireExactlyOne(
        "NewX canonical post toString in ${canonicalClass.type}",
        canonicalClass.methods.filter { it.name == "toString" && it.parameterTypes.isEmpty() },
    )

    val idField = canonicalToString.fieldForToStringLabel("CanonicalPost(id=")
    val idClass = classDefByOrNull(idField.type)
        ?: throw PatchException("NewX PostIdentifier class not found: ${idField.type}")
    val idLongField = requireExactlyOne(
        "NewX PostIdentifier long field in ${idClass.type}",
        idClass.instanceFields.filter { it.type == "J" },
    )

    val textField = canonicalToString.fieldForToStringLabel(", text=")
    if (textField.type != STRING_DESCRIPTOR) {
        throw PatchException("NewX canonical post text field is not String: $textField")
    }

    val notePostField = canonicalToString.fieldForToStringLabel(", notePost=")
    val notePostClass = classDefByOrNull(notePostField.type)
        ?: throw PatchException("NewX NotePost class not found: ${notePostField.type}")
    val notePostToString = requireExactlyOne(
        "NewX NotePost toString in ${notePostClass.type}",
        notePostClass.methods.filter { it.name == "toString" && it.parameterTypes.isEmpty() },
    )
    val noteResultField = notePostToString.fieldForToStringLabel(", noteTweetResult=")
    val noteContentMatch = requireExactlyOne(
        "NewX NotePost content model",
        NotePostContentFingerprint.scopedMatchAll(),
    )
    val noteContentDescriptor = noteContentMatch.originalClassDef.type
    val noteContentTextField = requireExactlyOne(
        "NewX NotePost content String field in $noteContentDescriptor",
        noteContentMatch.originalClassDef.instanceFields.filter { it.type == STRING_DESCRIPTOR },
    )

    val timestampField = canonicalToString.fieldForToStringLabel(", timestamp=")
    val instantClass = classDefByOrNull(timestampField.type)
        ?: throw PatchException("NewX timestamp class not found: ${timestampField.type}")
    val instantSecondsField = requireExactlyOne(
        "NewX timestamp epoch-seconds field in ${instantClass.type}",
        instantClass.instanceFields.filter { it.type == "J" },
    )

    val authorField = canonicalToString.fieldForToStringLabel(", author=")
    val authorNameGetter = resolveInterfaceMethod(
        descriptor = authorField.type,
        name = "getName",
        parameterTypes = emptyList(),
        returnType = STRING_DESCRIPTOR,
    ) ?: throw PatchException("NewX author interface ${authorField.type} has no getName()String")

    val minimalUserMatch = requireExactlyOne(
        "NewX MinimalUser model for bookmark snapshot",
        MinimalUserFingerprint.scopedMatchAll(),
    )
    val minimalUserClass = minimalUserMatch.originalClassDef
    fun resolveAuthorGetter(label: String): MethodReference {
        val field = minimalUserMatch.originalMethod.fieldForOutlinedToStringLabel(label)
        val implGetter = requireExactlyOne(
            "NewX MinimalUser getter for $label in ${minimalUserClass.type}",
            minimalUserClass.methods.filter { method -> method.isDirectObjectGetter(field) },
        )
        return resolveInterfaceMethod(
            descriptor = authorField.type,
            name = implGetter.name,
            parameterTypes = emptyList(),
            returnType = STRING_DESCRIPTOR,
        ) ?: throw PatchException(
            "NewX author interface ${authorField.type} does not expose ${implGetter.name}()String",
        )
    }
    val authorScreenNameGetter = resolveAuthorGetter(", screenName=")
    val authorAvatarUrlGetter = resolveAuthorGetter(", profileImageUrl=")

    fun patchPostWideFieldBridge(
        name: String,
        tag: String,
        outerField: FieldReference,
        innerLongField: FieldReference,
    ) = bridgeClass.replaceBridge(name, OBJECT_DESCRIPTOR, "J", minLocals = 3) { bridge ->
        val zeroLabel = "piko_bm_${tag}_zero"
        emitEffectiveCanonicalPost(0, 1, bridge.p0Register, postModels, tag)
        ifEqz(0, Target.Local(zeroLabel))
        iget(0, 0, outerField)
        ifEqz(0, Target.Local(zeroLabel))
        iget(0, 0, innerLongField)
        returnWide(0)
        label(zeroLabel)
        constLong(0, 0L)
        returnWide(0)
    }

    fun patchAuthorStringBridge(name: String, tag: String, getter: MethodReference) =
        bridgeClass.replaceBridge(name, OBJECT_DESCRIPTOR, STRING_DESCRIPTOR, minLocals = 2) { bridge ->
            val nullLabel = "piko_bm_${tag}_null"
            emitEffectiveCanonicalPost(0, 1, bridge.p0Register, postModels, tag)
            ifEqz(0, Target.Local(nullLabel))
            iget(0, 0, authorField)
            ifEqz(0, Target.Local(nullLabel))
            invokeInterface(getter, 0)
            moveResult(0, STRING_DESCRIPTOR)
            returnObject(0)
            label(nullLabel)
            constInt(0, 0)
            returnObject(0)
        }

    // 1. extractPostId(Object post): long
    patchPostWideFieldBridge("extractPostId", "id", idField, idLongField)

    // 2. extractPostText(Object post): String (prefers NotePost full text when present)
    bridgeClass.replaceBridge("extractPostText", OBJECT_DESCRIPTOR, STRING_DESCRIPTOR, minLocals = 3) { bridge ->
        emitEffectiveCanonicalPost(0, 1, bridge.p0Register, postModels, "text")
        ifEqz(0, Target.Local("piko_bm_text_null"))
        iget(1, 0, notePostField)
        ifEqz(1, Target.Local("piko_bm_plain_text"))
        iget(1, 1, noteResultField)
        instanceOf(2, 1, noteContentDescriptor)
        ifEqz(2, Target.Local("piko_bm_plain_text"))
        checkCast(1, noteContentDescriptor)
        iget(1, 1, noteContentTextField)
        ifEqz(1, Target.Local("piko_bm_plain_text"))
        returnObject(1)
        label("piko_bm_plain_text")
        iget(0, 0, textField)
        returnObject(0)
        label("piko_bm_text_null")
        constInt(0, 0)
        returnObject(0)
    }

    // 3. extractAuthorName / 4. extractAuthorUsername / 4b. extractAuthorAvatarUrl
    patchAuthorStringBridge("extractAuthorName", "aname", authorNameGetter)
    patchAuthorStringBridge("extractAuthorUsername", "auser", authorScreenNameGetter)
    patchAuthorStringBridge("extractAuthorAvatarUrl", "aavatar", authorAvatarUrlGetter)

    // 5. extractPostedAtSeconds(Object post): long
    patchPostWideFieldBridge("extractPostedAtSeconds", "ts", timestampField, instantSecondsField)

    // 6. extractPostMedia(Object post): Iterable
    bridgeClass.replaceBridge("extractPostMedia", OBJECT_DESCRIPTOR, ITERABLE_DESCRIPTOR, minLocals = 2) { bridge ->
        emitEffectiveCanonicalPost(0, 1, bridge.p0Register, postModels, "media")
        ifEqz(0, Target.Local("piko_bm_media_null"))
        iget(0, 0, canonicalPostMediaField)
        checkCast(0, ITERABLE_DESCRIPTOR)
        returnObject(0)
        label("piko_bm_media_null")
        constInt(0, 0)
        returnObject(0)
    }

    // 7. extractMediaPreviewUrl(Object mediaItem): String (image, GIF preview, or video poster)
    bridgeClass.replaceBridge("extractMediaPreviewUrl", OBJECT_DESCRIPTOR, STRING_DESCRIPTOR, minLocals = 2) { bridge ->
        move(0, bridge.p0Register, OBJECT_DESCRIPTOR)
        instanceOf(1, 0, imageMediaDescriptor)
        ifEqz(1, Target.Local("piko_bm_check_gif"))
        checkCast(0, imageMediaDescriptor)
        iget(0, 0, imageUrlField)
        returnObject(0)

        label("piko_bm_check_gif")
        instanceOf(1, 0, gifMediaDescriptor)
        ifEqz(1, Target.Local("piko_bm_check_video"))
        checkCast(0, gifMediaDescriptor)
        iget(0, 0, gifPreviewUrlField)
        returnObject(0)

        label("piko_bm_check_video")
        instanceOf(1, 0, videoMediaDescriptor)
        ifEqz(1, Target.Local("piko_bm_photo_null"))
        checkCast(0, videoMediaDescriptor)
        iget(0, 0, videoPreviewImageField)
        ifEqz(0, Target.Local("piko_bm_photo_null"))
        iget(0, 0, imageUrlField)
        returnObject(0)

        label("piko_bm_photo_null")
        constInt(0, 0)
        returnObject(0)
    }

    // 8. extractMediaKind(Object mediaItem): int (0=photo, 1=video, 2=gif, -1=unknown)
    bridgeClass.replaceBridge("extractMediaKind", OBJECT_DESCRIPTOR, "I", minLocals = 2) { bridge ->
        move(0, bridge.p0Register, OBJECT_DESCRIPTOR)
        instanceOf(1, 0, imageMediaDescriptor)
        ifEqz(1, Target.Local("piko_bm_kind_video"))
        constInt(0, 0)
        returnValue(0)

        label("piko_bm_kind_video")
        instanceOf(1, 0, videoMediaDescriptor)
        ifEqz(1, Target.Local("piko_bm_kind_gif"))
        constInt(0, 1)
        returnValue(0)

        label("piko_bm_kind_gif")
        instanceOf(1, 0, gifMediaDescriptor)
        ifEqz(1, Target.Local("piko_bm_kind_unknown"))
        constInt(0, 2)
        returnValue(0)

        label("piko_bm_kind_unknown")
        constInt(0, -1)
        returnValue(0)
    }
}

private fun Block.emitEffectiveCanonicalPost(
    destReg: Int,
    tempReg: Int,
    postParamReg: Int,
    postModels: ResolvedNewXPostModels,
    tag: String,
) {
    move(tempReg, postParamReg, OBJECT_DESCRIPTOR)
    ifEqz(tempReg, Target.Local("piko_bm_${tag}_empty"))
    checkCast(tempReg, postModels.contextualPostDescriptor)
    iget(destReg, tempReg, postModels.contextualRepostedPostField)
    ifEqz(destReg, Target.Local("piko_bm_${tag}_direct"))
    iget(destReg, destReg, postModels.repostedCanonicalPostField)
    goto(Target.Local("piko_bm_${tag}_done"))
    label("piko_bm_${tag}_direct")
    iget(destReg, tempReg, postModels.contextualCanonicalPostField)
    goto(Target.Local("piko_bm_${tag}_done"))
    label("piko_bm_${tag}_empty")
    constInt(destReg, 0)
    label("piko_bm_${tag}_done")
}

private fun registerBookmarkFoldersDrawerRow() {
    val model = resolvedDrawerItemModel()
    val iconType = resolveDrawerAnchorIconType(model)
    // Gate on Profile rather than Bookmarks: X routes Bookmarks/History through a separate
    // tooltip wrapper composable that bypasses the shared anchor row call in the drawer.
    val profileTitleId = resourceId(ResourceType.STRING, "drawer_profile_title").toInt()
    val profileGateIcon = model.uniqueIconFieldForTitle(profileTitleId, "drawer_profile_title")
    val rowIconName =
        if (hasResourceId(ResourceType.DRAWABLE, "ic_vector_bookmark_collections_stroke")) {
            "ic_vector_bookmark_collections_stroke"
        } else {
            "ic_vector_bookmark_stroke"
        }
    val rowIconField = resolveNewXIconField(iconType, rowIconName, "bookmark folders")
    val rowIconDrawable = resourceId(ResourceType.DRAWABLE, rowIconName).toInt()

    registerDrawerRowBlock(
        IconGatedRowBlock(
            gateIcon = profileGateIcon,
            rows = listOf(
                DrawerRowContent(
                    icon = DrawerRowIcon.Field(rowIconField),
                    titleDescriptor = "$BOOKMARK_FOLDERS_DESCRIPTOR->getDrawerTitle()$STRING_DESCRIPTOR",
                    clickDescriptor = "$BOOKMARK_FOLDERS_DESCRIPTOR->getDrawerClickHandler()$FUNCTION0_DESCRIPTOR",
                ),
            ),
            labelPrefix = "piko_drawer_bookmark_folders",
        ),
    )

    SettingsRegistrationState.inject {
        constString(0, DRAWER_SHORTCUT_BOOKMARK_FOLDERS)
        constInt(1, rowIconDrawable)
        invokeStatic(
            methodReference("$DRAWER_CATALOG_DESCRIPTOR->registerItem($STRING_DESCRIPTOR" + "I)V"),
            0,
            1,
        )

        constString(0, NAV_BAR_DESTINATION_BOOKMARK_FOLDERS)
        constString(1, "piko_newx_bookmark_folders_title")
        sget(2, rowIconField)
        constInt(3, rowIconDrawable)
        invokeStatic(
            methodReference(
                "$NAV_BAR_CATALOG_DESCRIPTOR->registerDestination(" +
                    "$STRING_DESCRIPTOR$STRING_DESCRIPTOR$OBJECT_DESCRIPTOR" + "I)V",
            ),
            0,
            1,
            2,
            3,
        )

        constString(0, NAV_BAR_DESTINATION_BOOKMARK_FOLDERS)
        invokeStatic(
            methodReference("$BOOKMARK_FOLDERS_DESCRIPTOR->getDrawerClickHandler()$FUNCTION0_DESCRIPTOR"),
        )
        moveResult(1, FUNCTION0_DESCRIPTOR)
        invokeStatic(
            methodReference(
                "$NAV_BAR_REPLACEMENT_DESCRIPTOR->setDestinationClick(" +
                    "$STRING_DESCRIPTOR$FUNCTION0_DESCRIPTOR)V",
            ),
            0,
            1,
        )
    }
}

private fun Method.isDirectObjectGetter(field: FieldReference): Boolean {
    val code = implementation?.instructions?.toList() ?: return false
    return code.size == 2 &&
        code[0].opcode == Opcode.IGET_OBJECT &&
        code[0].getReference<FieldReference>()?.toString() == field.toString() &&
        code[1].opcode == Opcode.RETURN_OBJECT
}

private fun resolveInterfaceMethod(
    descriptor: String,
    name: String,
    parameterTypes: List<String>,
    returnType: String? = null,
    visited: MutableSet<String> = mutableSetOf(),
): MethodReference? {
    if (!visited.add(descriptor)) return null
    val classDef: ClassDef = classDefByOrNull(descriptor) ?: return null
    val matches = classDef.methods.filter { method ->
        method.name == name &&
            method.parameterDescriptors() == parameterTypes &&
            (returnType == null || method.returnType == returnType)
    }
    if (matches.isNotEmpty()) {
        val resolved = requireExactlyOne("NewX interface method $descriptor->$name", matches)
        return ImmutableMethodReference.of(resolved)
    }
    for (iface in classDef.interfaces) {
        resolveInterfaceMethod(iface.toString(), name, parameterTypes, returnType, visited)?.let { return it }
    }
    return null
}
