package app.crimera.patches.newx.misc.bookmarks

import app.crimera.bytecode.Block
import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.newx.misc.drawer.DrawerRowContent
import app.crimera.patches.newx.misc.drawer.DrawerRowIcon
import app.crimera.patches.newx.misc.drawer.IconGatedRowBlock
import app.crimera.patches.newx.misc.drawer.newXDrawerRowInjectionPatch
import app.crimera.patches.newx.misc.drawer.registerDrawerRowBlock
import app.crimera.patches.newx.misc.drawer.resolveDrawerAnchorIconType
import app.crimera.patches.newx.misc.drawer.resolvedDrawerItemModel
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.misc.extension.newXInitHook
import app.crimera.patches.newx.misc.inlineactions.provesParameterValue
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.newx.models.ModelFieldAccessor
import app.crimera.patches.newx.models.ResolvedNewXInlineActionModels
import app.crimera.patches.newx.models.ResolvedNewXInlineMediaModels
import app.crimera.patches.newx.models.ResolvedNewXPostModels
import app.crimera.patches.newx.models.fieldForToStringLabel
import app.crimera.patches.newx.models.newXInlineActionModelResolutionPatch
import app.crimera.patches.newx.models.newXPostMediaModelResolutionPatch
import app.crimera.patches.newx.models.newXPostModelResolutionPatch
import app.crimera.patches.newx.models.readModelAccessor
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
import app.crimera.patches.newx.utils.Constants.OPEN_BOOKMARK_FOLDERS_ACTION_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.SettingsRegistrationState
import app.crimera.patches.settings.action
import app.crimera.patches.settings.group
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.hasResourceId
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.numberOfParameterRegisters
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.util.cloneMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val ITERABLE_DESCRIPTOR = "Ljava/lang/Iterable;"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val CONTEXT_DESCRIPTOR = "Landroid/content/Context;"
private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
private const val KSERIALIZER_DESCRIPTOR = "Lkotlinx/serialization/KSerializer;"
private const val NAV_BAR_CATALOG_DESCRIPTOR = "Lapp/morphe/extension/newx/misc/NavBarCatalog;"
private const val NAV_BAR_REPLACEMENT_DESCRIPTOR = "Lapp/morphe/extension/newx/misc/NavBarReplacement;"
private const val DRAWER_SHORTCUT_BOOKMARK_FOLDERS = "DRAWER_SHORTCUT_BOOKMARK_FOLDERS"
private const val NAV_BAR_DESTINATION_BOOKMARK_FOLDERS = "BOOKMARK_FOLDERS"

private val STATIC_INVOKES = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)
private val DIRECT_INVOKES = setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE)

private const val DID_LONG_CLICK_INLINE_ACTION_LABEL = "DidLongClickInlineActionEntry(inlineActionEntry="

private object DidLongClickInlineActionEntryFingerprint : Fingerprint(
    definingClass = "Lcom/x/inlineactionbar/",
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string(DID_LONG_CLICK_INLINE_ACTION_LABEL)),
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

private object ContextualPostSerializerFingerprint : Fingerprint(
    name = "<clinit>",
    filters = listOf(string("com.x.models.ContextualPost")),
)

private object KotlinxJsonEncodeFingerprint : Fingerprint(
    definingClass = "Lkotlinx/serialization/json/",
    returnType = STRING_DESCRIPTOR,
    custom = { method, classDef ->
        AccessFlags.ABSTRACT.isSet(classDef.accessFlags) &&
            !AccessFlags.INTERFACE.isSet(classDef.accessFlags) &&
            !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.parameterTypes.size == 2 &&
            OBJECT_DESCRIPTOR in method.parameterDescriptors()
    },
)

private object CanonicalPostToStringFingerprint : Fingerprint(
    definingClass = "Lcom/x/models/",
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("CanonicalPost(id=")),
)

private object NotePostContentFingerprint : Fingerprint(
    definingClass = "Lcom/x/models/",
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(string("NotePost(postEntityList=")),
)

private object MinimalUserFingerprint : Fingerprint(
    definingClass = "Lcom/x/models/",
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
        category("NewX patches")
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
                        strings = settingStrings("piko_newx_bookmark_folders"),
                        order = 100,
                        defaultValue = true,
                    )
                    toggle(
                        id = "newx.bookmarks.auto_bookmark",
                        strings = settingStrings("piko_newx_bookmark_folders_auto_bookmark"),
                        order = 200,
                        defaultValue = true,
                    )
                    toggle(
                        id = "newx.bookmarks.auto_download",
                        strings = settingStrings("piko_newx_bookmark_folders_auto_download"),
                        order = 225,
                        defaultValue = false,
                    )
                    toggle(
                        id = "newx.bookmarks.show_in_drawer",
                        strings = settingStrings("piko_newx_bookmark_folders_show_in_drawer"),
                        order = 250,
                        defaultValue = true,
                    )
                    action(
                        id = "newx.bookmarks.open_folders",
                        strings = settingStrings("piko_newx_open_bookmark_folders"),
                        order = 300,
                        handlerClassDescriptor = OPEN_BOOKMARK_FOLDERS_ACTION_DESCRIPTOR,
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
            val navigatorInterface = safeNavigateTo.parameterTypes[0].toString()
            val navArgsInterface = safeNavigateTo.parameterTypes[1].toString()
            val postDetailFromIdCtor = resolvePostDetailFromIdConstructor()
            patchNavigateToPostBridge(
                bridgeClass = bridgeClass,
                safeNavigateTo = safeNavigateTo,
                navigatorInterface = navigatorInterface,
                navArgsInterface = navArgsInterface,
                postDetailFromIdCtor = postDetailFromIdCtor,
            )

            val kotlinxJson = resolveKotlinxJsonSupport()
            val contextualPostSerializerField = resolveContextualPostSerializer(postModels.contextualPostDescriptor)
            patchSerializePostBridge(
                bridgeClass = bridgeClass,
                kotlinxJson = kotlinxJson,
                contextualPostDescriptor = postModels.contextualPostDescriptor,
                contextualPostSerializerField = contextualPostSerializerField,
            )
            patchDeserializePostBridge(
                bridgeClass = bridgeClass,
                kotlinxJson = kotlinxJson,
                contextualPostDescriptor = postModels.contextualPostDescriptor,
                contextualPostSerializerField = contextualPostSerializerField,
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

            val mediaGalleryFactory = resolveMediaGalleryFactory(
                mediaGalleryArgsDescriptor = mediaGalleryArgsCtor.definingClass,
                navigatorInterface = navigatorInterface,
            )
            hookMediaGalleryCreated(mediaGalleryFactory)
            val essentyLifecycle = resolveEssentyLifecycleSupport(mediaGalleryFactory.componentContextDescriptor)
            patchSubscribeComponentOnDestroyBridge(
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
                longClickMatch.originalMethod.fieldForToStringLabelOrHelper(DID_LONG_CLICK_INLINE_ACTION_LABEL)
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

            hookPresenterNavigator(presenterDescriptor, navigatorInterface)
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

    val bridge = replaceBridgeMethod(
        owner = bridgeClass,
        name = "performBookmark",
        parameters = listOf(OBJECT_DESCRIPTOR, OBJECT_DESCRIPTOR),
        returnType = "V",
        minLocals = params.size,
    )
    val actionRepoParam = bridge.p0Register
    val postParam = bridge.p0Register + 1

    bridge.insertHook(0, relocateBranchTargets = false) {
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
    val params = method.parameterDescriptors()
    if (!AccessFlags.STATIC.isSet(method.accessFlags) || params.size != 3 || params[2] != "Z") {
        throw PatchException("NewX safeNavigateTo has unexpected signature: $method")
    }
    return ImmutableMethodReference(
        method.definingClass,
        method.name,
        params,
        method.returnType,
    )
}

private fun resolvePostDetailFromIdConstructor(): MethodReference {
    val serializerMatch = requireExactlyOne(
        "NewX PostDetailArgs.FromId serializer",
        PostDetailFromIdSerializerFingerprint.scopedMatchAll(),
    )
    val serializerClass = serializerMatch.originalClassDef
    val serializeMethod = requireExactlyOne(
        "NewX PostDetailArgs.FromId serialize method in ${serializerClass.type}",
        serializerClass.methods.filter { it.name == "serialize" && it.parameterTypes.size == 2 },
    )
    val valueParamRegister = serializeMethod.p0Register + 2
    val serializeInstructions = serializeMethod.instructions.toList()
    val castTypes = serializeInstructions.indices.mapNotNull { index ->
        val instruction = serializeInstructions[index]
        if (instruction.opcode != Opcode.CHECK_CAST) return@mapNotNull null
        val castReg = (instruction as? OneRegisterInstruction)?.registerA ?: return@mapNotNull null
        if (!serializeMethod.provesParameterValue(index, castReg, valueParamRegister)) {
            return@mapNotNull null
        }
        instruction.getReference<TypeReference>()?.type
    }.distinct()
    val postDetailFromIdType = requireExactlyOne(
        "NewX PostDetailArgs.FromId cast target in $serializeMethod",
        castTypes,
    )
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
    return ImmutableMethodReference(
        ctor.definingClass,
        ctor.name,
        ctor.parameterDescriptors(),
        ctor.returnType,
    )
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

    val bridge = replaceBridgeMethod(
        owner = bridgeClass,
        name = "navigateToPost",
        parameters = listOf(OBJECT_DESCRIPTOR, "J"),
        returnType = "V",
        minLocals = maxOf(totalCtorWords, 3),
    )
    val navigatorParam = bridge.p0Register
    val postIdParam = bridge.p0Register + 1

    bridge.insertHook(0, relocateBranchTargets = false) {
        newInstance(0, postDetailFromIdCtor.definingClass)
        var reg = 1
        params.forEachIndexed { i, type ->
            when {
                i == 0 -> {
                    move(reg, postIdParam, "J")
                    reg += 2
                }
                i == maskIdx -> {
                    constInt(reg, defaultMask)
                    reg += 1
                }
                type == "J" || type == "D" -> {
                    constLong(reg, 0L)
                    reg += 2
                }
                else -> {
                    constInt(reg, 0)
                    reg += 1
                }
            }
        }
        invokeDirect(postDetailFromIdCtor, *IntArray(totalCtorWords) { it })
        // Route sits in v0; copy navigator into v1, false into v2, and invoke safeNavigateTo.
        move(1, navigatorParam, OBJECT_DESCRIPTOR)
        checkCast(1, navigatorInterface)
        checkCast(0, navArgsInterface)
        constInt(2, 0)
        invokeStatic(safeNavigateTo, 1, 0, 2)
        returnVoid()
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
    return ImmutableMethodReference(
        ctor.definingClass,
        ctor.name,
        ctor.parameterDescriptors(),
        ctor.returnType,
    )
}

private fun patchCreateImageMediaBridge(
    bridgeClass: MutableClass,
    imageMediaCtor: MethodReference,
) {
    val params = imageMediaCtor.parameterTypes.map(CharSequence::toString)
    val totalCtorWords = 1 + params.sumOf { if (it == "J" || it == "D") 2 else 1 }

    val bridge = replaceBridgeMethod(
        owner = bridgeClass,
        name = "createImageMedia",
        parameters = listOf(STRING_DESCRIPTOR, STRING_DESCRIPTOR),
        returnType = OBJECT_DESCRIPTOR,
        minLocals = maxOf(totalCtorWords, 4),
    )
    val mediaIdParam = bridge.p0Register
    val imageUrlParam = bridge.p0Register + 1

    bridge.insertHook(0, relocateBranchTargets = false) {
        newInstance(0, imageMediaCtor.definingClass)
        var reg = 1
        params.forEachIndexed { i, type ->
            when {
                i == 0 -> {
                    // Serialization seen-bitmask: bits 0 (mediaId) and 1 (imageUrl) are supplied;
                    // all remaining optional fields fall back to their Kotlin defaults.
                    constInt(reg, 3)
                    reg += 1
                }
                i == 1 -> {
                    move(reg, mediaIdParam, STRING_DESCRIPTOR)
                    reg += 1
                }
                i == 2 -> {
                    move(reg, imageUrlParam, STRING_DESCRIPTOR)
                    reg += 1
                }
                type == "J" || type == "D" -> {
                    constLong(reg, 0L)
                    reg += 2
                }
                else -> {
                    constInt(reg, 0)
                    reg += 1
                }
            }
        }
        invokeDirect(imageMediaCtor, *IntArray(totalCtorWords) { it })
        returnObject(0)
    }
}

private data class ResolvedKotlinxJson(
    val defaultField: FieldReference,
    val encodeToString: MethodReference,
    val decodeFromString: MethodReference,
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

private fun collectInterfaceSupertypes(startDescriptor: String): Set<String> {
    val visited = linkedSetOf(startDescriptor)
    val stack = mutableListOf(startDescriptor)
    while (stack.isNotEmpty()) {
        val current = stack.removeAt(stack.lastIndex)
        val classDef = classDefByOrNull(current) ?: continue
        for (iface in classDef.interfaces) {
            val descriptor = iface.toString()
            if (visited.add(descriptor)) {
                stack.add(descriptor)
            }
        }
    }
    return visited
}

private fun resolveKotlinxJsonSupport(): ResolvedKotlinxJson {
    val serializerSupertypes = collectInterfaceSupertypes(KSERIALIZER_DESCRIPTOR)
    val candidates = KotlinxJsonEncodeFingerprint.scopedMatchAll().mapNotNull { match ->
        val jsonClass = match.originalClassDef
        val encodeMethod = match.originalMethod
        val encodeParams = encodeMethod.parameterDescriptors()
        val encodeSerializerParam = encodeParams.filter { it != OBJECT_DESCRIPTOR }
        if (encodeSerializerParam.size != 1 || encodeSerializerParam[0] !in serializerSupertypes) {
            return@mapNotNull null
        }

        val defaultFields = jsonClass.staticFields.filter { field ->
            classDefByOrNull(field.type)?.superclass == jsonClass.type
        }
        val defaultField = requireAtMostOne(
            "NewX kotlinx.serialization Json.Default field in ${jsonClass.type}",
            defaultFields,
        ) ?: return@mapNotNull null

        val decodeMethods = jsonClass.methods.filter { method ->
            if (AccessFlags.STATIC.isSet(method.accessFlags)) return@filter false
            if (method.returnType != OBJECT_DESCRIPTOR) return@filter false
            val params = method.parameterDescriptors()
            if (params.size != 2 || STRING_DESCRIPTOR !in params) return@filter false
            val deserializerParams = params.filter { it != STRING_DESCRIPTOR }
            deserializerParams.size == 1 && deserializerParams[0] in serializerSupertypes
        }
        val decodeMethod = requireAtMostOne(
            "NewX kotlinx.serialization Json.decodeFromString in ${jsonClass.type}",
            decodeMethods,
        ) ?: return@mapNotNull null

        ResolvedKotlinxJson(
            defaultField = defaultField,
            encodeToString = ImmutableMethodReference(
                encodeMethod.definingClass,
                encodeMethod.name,
                encodeParams,
                encodeMethod.returnType,
            ),
            decodeFromString = ImmutableMethodReference(
                decodeMethod.definingClass,
                decodeMethod.name,
                decodeMethod.parameterDescriptors(),
                decodeMethod.returnType,
            ),
        )
    }
    return requireExactlyOne("NewX kotlinx.serialization Json support", candidates)
}

private fun resolveContextualPostSerializer(contextualPostDescriptor: String): FieldReference {
    val serializerMatch = requireExactlyOne(
        "NewX ContextualPost serializer",
        ContextualPostSerializerFingerprint.scopedMatchAll(),
    )
    val serializerClass = serializerMatch.originalClassDef
    val targetType = resolveSerializerTargetType(serializerClass, "ContextualPost")
    if (targetType != contextualPostDescriptor) {
        throw PatchException(
            "NewX ContextualPost serializer target mismatch: $targetType != $contextualPostDescriptor",
        )
    }
    return requireExactlyOne(
        "NewX ContextualPost serializer singleton field in ${serializerClass.type}",
        serializerClass.staticFields.filter { it.type == serializerClass.type },
    )
}

private fun patchSerializePostBridge(
    bridgeClass: MutableClass,
    kotlinxJson: ResolvedKotlinxJson,
    contextualPostDescriptor: String,
    contextualPostSerializerField: FieldReference,
) {
    val encodeParams = kotlinxJson.encodeToString.parameterTypes.map(CharSequence::toString)
    val valueFirst = encodeParams[0] == OBJECT_DESCRIPTOR
    val bridge = replaceBridgeMethod(
        owner = bridgeClass,
        name = "serializePost",
        parameters = listOf(OBJECT_DESCRIPTOR),
        returnType = STRING_DESCRIPTOR,
        minLocals = 3,
    )
    val postParam = bridge.p0Register
    bridge.insertHook(0, relocateBranchTargets = false) {
        sget(0, kotlinxJson.defaultField)
        if (valueFirst) {
            move(1, postParam, OBJECT_DESCRIPTOR)
            checkCast(1, contextualPostDescriptor)
            sget(2, contextualPostSerializerField)
        } else {
            sget(1, contextualPostSerializerField)
            move(2, postParam, OBJECT_DESCRIPTOR)
            checkCast(2, contextualPostDescriptor)
        }
        invokeVirtual(kotlinxJson.encodeToString, 0, 1, 2)
        moveResult(0, STRING_DESCRIPTOR)
        returnObject(0)
    }
}

private fun patchDeserializePostBridge(
    bridgeClass: MutableClass,
    kotlinxJson: ResolvedKotlinxJson,
    contextualPostDescriptor: String,
    contextualPostSerializerField: FieldReference,
) {
    val decodeParams = kotlinxJson.decodeFromString.parameterTypes.map(CharSequence::toString)
    val stringFirst = decodeParams[0] == STRING_DESCRIPTOR
    val bridge = replaceBridgeMethod(
        owner = bridgeClass,
        name = "deserializePost",
        parameters = listOf(STRING_DESCRIPTOR),
        returnType = OBJECT_DESCRIPTOR,
        minLocals = 3,
    )
    val jsonParam = bridge.p0Register
    bridge.insertHook(0, relocateBranchTargets = false) {
        sget(0, kotlinxJson.defaultField)
        if (stringFirst) {
            move(1, jsonParam, STRING_DESCRIPTOR)
            sget(2, contextualPostSerializerField)
        } else {
            sget(1, contextualPostSerializerField)
            move(2, jsonParam, STRING_DESCRIPTOR)
        }
        invokeVirtual(kotlinxJson.decodeFromString, 0, 1, 2)
        moveResult(0, OBJECT_DESCRIPTOR)
        checkCast(0, contextualPostDescriptor)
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
    return ImmutableMethodReference(
        ctor.definingClass,
        ctor.name,
        ctor.parameterDescriptors(),
        ctor.returnType,
    )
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
    return ImmutableMethodReference(
        ctor.definingClass,
        ctor.name,
        ctor.parameterDescriptors(),
        ctor.returnType,
    )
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

    val bridge = replaceBridgeMethod(
        owner = bridgeClass,
        name = "navigateToMediaGallery",
        parameters = listOf(OBJECT_DESCRIPTOR, LIST_DESCRIPTOR, "I"),
        returnType = "V",
        minLocals = maxOf(totalCtorWords, 4),
    )
    val navigatorParam = bridge.p0Register
    val mediaListParam = bridge.p0Register + 1
    val startIndexParam = bridge.p0Register + 2

    bridge.insertHook(0, relocateBranchTargets = false) {
        newInstance(0, mediaGalleryArgsCtor.definingClass)
        var reg = 1
        params.forEachIndexed { i, type ->
            when {
                i == 0 -> {
                    // Serialization seen-bitmask: bits 0 (media) and 1 (startIndex) are supplied.
                    constInt(reg, 3)
                    reg += 1
                }
                i == 1 -> {
                    move(reg, mediaListParam, LIST_DESCRIPTOR)
                    reg += 1
                }
                i == 2 -> {
                    move(reg, startIndexParam, "I")
                    reg += 1
                }
                type == "J" || type == "D" -> {
                    constLong(reg, 0L)
                    reg += 2
                }
                else -> {
                    constInt(reg, 0)
                    reg += 1
                }
            }
        }
        invokeDirect(mediaGalleryArgsCtor, *IntArray(totalCtorWords) { it })
        move(1, navigatorParam, OBJECT_DESCRIPTOR)
        checkCast(1, navigatorInterface)
        checkCast(0, navArgsInterface)
        constInt(2, 0)
        invokeStatic(safeNavigateTo, 1, 0, 2)
        returnVoid()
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

    val bridge = replaceBridgeMethod(
        owner = bridgeClass,
        name = "navigateToFullMediaGallery",
        parameters = listOf(OBJECT_DESCRIPTOR, OBJECT_DESCRIPTOR, LIST_DESCRIPTOR, "I"),
        returnType = "V",
        minLocals = maxOf(referrerTotalWords, argsTotalWords, 5),
    )
    val navigatorParam = bridge.p0Register
    val contextualPostParam = bridge.p0Register + 1
    val mediaListParam = bridge.p0Register + 2
    val startIndexParam = bridge.p0Register + 3

    bridge.insertHook(0, relocateBranchTargets = false) {
        // 1. Construct MediaGalleryArgs.Referrer(contextualPost, null, ...) in v0.
        newInstance(0, referrerCtor.definingClass)
        var refReg = 1
        referrerParams.forEachIndexed { i, type ->
            when {
                i == 0 -> {
                    move(refReg, contextualPostParam, OBJECT_DESCRIPTOR)
                    checkCast(refReg, contextualPostDescriptor)
                    refReg += 1
                }
                type == "J" || type == "D" -> {
                    constLong(refReg, 0L)
                    refReg += 2
                }
                else -> {
                    constInt(refReg, 0)
                    refReg += 1
                }
            }
        }
        invokeDirect(referrerCtor, *IntArray(referrerTotalWords) { it })

        // 2. Preserve Referrer in v4 (MediaGalleryArgs param index 3) and construct MediaGalleryArgs
        //    with seen-bitmask 7 (media + startIndex + referrer).
        move(4, 0, referrerCtor.definingClass)
        newInstance(0, mediaGalleryArgsCtor.definingClass)
        var argReg = 1
        argsParams.forEachIndexed { i, type ->
            when {
                i == 0 -> {
                    constInt(argReg, 7)
                    argReg += 1
                }
                i == 1 -> {
                    move(argReg, mediaListParam, LIST_DESCRIPTOR)
                    argReg += 1
                }
                i == 2 -> {
                    move(argReg, startIndexParam, "I")
                    argReg += 1
                }
                i == 3 -> {
                    // Referrer is already staged in v4.
                    argReg += 1
                }
                type == "J" || type == "D" -> {
                    constLong(argReg, 0L)
                    argReg += 2
                }
                else -> {
                    constInt(argReg, 0)
                    argReg += 1
                }
            }
        }
        invokeDirect(mediaGalleryArgsCtor, *IntArray(argsTotalWords) { it })

        move(1, navigatorParam, OBJECT_DESCRIPTOR)
        checkCast(1, navigatorInterface)
        checkCast(0, navArgsInterface)
        constInt(2, 0)
        invokeStatic(safeNavigateTo, 1, 0, 2)
        returnVoid()
    }
}

private data class ResolvedMediaGalleryFactory(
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
    val onDestroyParamIndex: Int,
)

private fun resolveMediaGalleryFactory(
    mediaGalleryArgsDescriptor: String,
    navigatorInterface: String,
): ResolvedMediaGalleryFactory {
    val match = requireExactlyOne(
        "NewX MediaGallery component factory taking ($mediaGalleryArgsDescriptor, $navigatorInterface)",
        Fingerprint(
            definingClass = "Lcom/x/",
            custom = { method, _ ->
                if (AccessFlags.STATIC.isSet(method.accessFlags)) return@Fingerprint false
                if (method.name == "<init>" || method.returnType == "V") return@Fingerprint false
                val params = method.parameterDescriptors()
                mediaGalleryArgsDescriptor in params &&
                    navigatorInterface in params &&
                    params.any { param -> param.startsWith("Lcom/arkivanov/decompose/") }
            },
        ).scopedMatchAll(),
    )
    val params = match.originalMethod.parameterDescriptors()
    val componentContextParamIndex = requireExactlyOne(
        "NewX MediaGallery ComponentContext parameter in ${match.originalMethod}",
        params.indices.filter { index -> params[index].startsWith("Lcom/arkivanov/decompose/") },
    )
    return ResolvedMediaGalleryFactory(
        match = match,
        componentContextParamIndex = componentContextParamIndex,
        componentContextDescriptor = params[componentContextParamIndex],
    )
}

private fun hookMediaGalleryCreated(factory: ResolvedMediaGalleryFactory) {
    val method = factory.match.method
    val params = method.parameterDescriptors()
    val componentContextReg =
        method.p0Register + 1 +
            params.take(factory.componentContextParamIndex).sumOf { if (it == "J" || it == "D") 2 else 1 }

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
            methodReference("$BOOKMARK_FOLDERS_DESCRIPTOR->onMediaGalleryCreated($OBJECT_DESCRIPTOR)V"),
            argReg,
        )
    }
}

private fun resolveEssentyLifecycleSupport(componentContextDescriptor: String): ResolvedEssentyLifecycle {
    val getLifecycleMethod = resolveInterfaceMethodAnyReturn(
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
    val onDestroyMethod = requireExactlyOne(
        "NewX Essenty Callbacks onDestroy()V in ${callbacksImplClass.type}",
        callbacksImplClass.methods.filter { method ->
            method.name == "onDestroy" && method.parameterTypes.isEmpty() && method.returnType == "V"
        },
    )
    val onDestroyField = requireExactlyOne(
        "NewX Essenty Callbacks onDestroy field read in $onDestroyMethod",
        onDestroyMethod.implementation?.instructions?.toList().orEmpty().mapNotNull { insn ->
            if (insn.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
            insn.getReference<FieldReference>()?.takeIf { it.definingClass == callbacksImplClass.type }
        }.distinctBy(FieldReference::toString),
    )

    val ctorInstructions = callbacksCtor.implementation?.instructions?.toList().orEmpty()
    val onDestroyWriteIndex = requireExactlyOne(
        "NewX Essenty Callbacks onDestroy field write in $callbacksCtor",
        ctorInstructions.indices.filter { index ->
            val insn = ctorInstructions[index]
            insn.opcode == Opcode.IPUT_OBJECT &&
                insn.getReference<FieldReference>()?.toString() == onDestroyField.toString()
        },
    )
    val writeValueReg = (ctorInstructions[onDestroyWriteIndex] as? TwoRegisterInstruction)?.registerA
        ?: throw PatchException("NewX Essenty Callbacks onDestroy field write has no value reg in $callbacksCtor")
    val ctorParams = callbacksCtor.parameterDescriptors()
    val onDestroyParamIndex = requireExactlyOne(
        "NewX Essenty Callbacks onDestroy ctor parameter index in $callbacksCtor",
        ctorParams.indices.filter { paramIdx ->
            callbacksCtor.provesParameterValue(
                onDestroyWriteIndex,
                writeValueReg,
                callbacksCtor.p0Register + 1 + paramIdx,
            )
        },
    )

    return ResolvedEssentyLifecycle(
        lifecycleOwnerInterface = lifecycleOwnerInterface,
        getLifecycleMethod = getLifecycleMethod,
        lifecycleInterface = lifecycleInterface,
        callbacksInterface = callbacksInterface,
        subscribeMethod = subscribeInterfaceMethod,
        callbacksCtor = ImmutableMethodReference(
            callbacksCtor.definingClass,
            callbacksCtor.name,
            ctorParams,
            callbacksCtor.returnType,
        ),
        onDestroyParamIndex = onDestroyParamIndex,
    )
}

private fun patchSubscribeComponentOnDestroyBridge(
    bridgeClass: MutableClass,
    lifecycle: ResolvedEssentyLifecycle,
) {
    val ctorParamCount = lifecycle.callbacksCtor.parameterTypes.size
    val totalCtorWords = 1 + ctorParamCount
    val bridge = replaceBridgeMethod(
        owner = bridgeClass,
        name = "subscribeComponentOnDestroy",
        parameters = listOf(OBJECT_DESCRIPTOR, FUNCTION0_DESCRIPTOR),
        returnType = "V",
        minLocals = maxOf(totalCtorWords, 3),
    )
    val componentContextParam = bridge.p0Register
    val onDestroyParam = bridge.p0Register + 1

    bridge.insertHook(0, relocateBranchTargets = false) {
        newInstance(0, lifecycle.callbacksCtor.definingClass)
        for (i in 0 until ctorParamCount) {
            val reg = i + 1
            if (i == lifecycle.onDestroyParamIndex) {
                move(reg, onDestroyParam, FUNCTION0_DESCRIPTOR)
            } else {
                constInt(reg, 0)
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

private fun resolveInterfaceMethodAnyReturn(
    descriptor: String,
    name: String,
    parameterTypes: List<String>,
    visited: MutableSet<String> = mutableSetOf(),
): MethodReference? {
    if (!visited.add(descriptor)) return null
    val classDef: ClassDef = classDefByOrNull(descriptor) ?: return null
    val matches = classDef.methods.filter { method ->
        method.name == name && method.parameterDescriptors() == parameterTypes
    }
    if (matches.isNotEmpty()) {
        val resolved = requireExactlyOne("NewX interface method $descriptor->$name", matches)
        return ImmutableMethodReference(descriptor, name, parameterTypes, resolved.returnType)
    }
    for (iface in classDef.interfaces) {
        resolveInterfaceMethodAnyReturn(iface.toString(), name, parameterTypes, visited)?.let { return it }
    }
    return null
}

private fun resolveInlineActionEventHandler(longClickEventDescriptor: String): MutableMethod {
    val matches =
        Fingerprint(
            definingClass = "Lcom/x/inlineactionbar/",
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

private fun hookPresenterNavigator(
    presenterDescriptor: String,
    navigatorInterface: String,
) {
    val presenterClass = mutableClassDefBy(presenterDescriptor)
    val ctor = requireExactlyOne(
        "NewX inline action presenter constructor accepting $navigatorInterface",
        presenterClass.methods.filter { method ->
            method.name == "<init>" && navigatorInterface in method.parameterDescriptors()
        },
    )
    val params = ctor.parameterDescriptors()
    val navParamIndex = requireExactlyOne(
        "NewX navigator parameter in $ctor",
        params.indices.filter { params[it] == navigatorInterface },
    )
    val navParamReg = ctor.p0Register + 1 + params.take(navParamIndex).sumOf { if (it == "J" || it == "D") 2 else 1 }
    val superClass = presenterClass.superclass
        ?: throw PatchException("NewX inline action presenter has no superclass: $presenterDescriptor")
    val superInitIndex = requireExactlyOne(
        "NewX inline action presenter super.<init> in $ctor",
        ctor.instructions.indices.filter { index ->
            val insn = ctor.instructions[index]
            if (insn.opcode !in DIRECT_INVOKES) return@filter false
            val ref = insn.getReference<MethodReference>() ?: return@filter false
            ref.definingClass == superClass && ref.name == "<init>" && insn.registersUsed.firstOrNull() == ctor.p0Register
        },
    )
    ctor.insertHook(superInitIndex + 1, relocateBranchTargets = true) {
        val reg =
            if (navParamReg <= 15) {
                navParamReg
            } else {
                scratchRegister(RegisterLimit.FOUR_BIT).also { move(it, navParamReg, navigatorInterface) }
            }
        invokeStatic(
            methodReference("$BOOKMARK_FOLDERS_DESCRIPTOR->trackNavigator($OBJECT_DESCRIPTOR)V"),
            reg,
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
    val bridge = replaceBridgeMethod(
        owner = bridgeClass,
        name = "handleLongPressEntry",
        parameters = listOf(OBJECT_DESCRIPTOR, OBJECT_DESCRIPTOR),
        returnType = "Z",
        minLocals = 4,
    )
    val presenterParam = bridge.p0Register
    val entryParam = bridge.p0Register + 1

    bridge.insertHook(0, relocateBranchTargets = false) {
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

internal data class LongClickHookSite(
    val hookIndex: Int,
    val castRegister: Int,
    val presenterRegister: Int,
)

internal fun resolveInlineActionLongClickHookSite(
    eventHandler: Method,
    longClickEventDescriptor: String,
): LongClickHookSite {
    val impl =
        eventHandler.implementation
            ?: throw PatchException("NewX inlineActionEventHandler has no implementation: $eventHandler")
    val code = impl.instructions.toList()
    val checkCastIndices =
        code.indices.filter { index ->
            val insn = code[index]
            insn.opcode == Opcode.CHECK_CAST &&
                insn.getReference<TypeReference>()?.type == longClickEventDescriptor
        }
    val checkCastIndex =
        requireExactlyOne(
            "NewX DidLongClickInlineActionEntry check-cast in $eventHandler",
            checkCastIndices,
        )
    val castRegister =
        (code[checkCastIndex] as? OneRegisterInstruction)?.registerA
            ?: throw PatchException(
                "NewX DidLongClickInlineActionEntry check-cast has no register at $checkCastIndex in $eventHandler",
            )
    val hookIndex = checkCastIndex + 1
    val p0 = eventHandler.p0Register
    val presenterRegister =
        if (eventHandler.provesParameterValue(hookIndex, p0, p0)) {
            p0
        } else {
            requireExactlyOne(
                "NewX proven presenter alias at long-press hook in $eventHandler",
                (0 until impl.registerCount).filter { reg ->
                    reg != p0 && eventHandler.provesParameterValue(hookIndex, reg, p0)
                },
            )
        }
    return LongClickHookSite(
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
    val site = resolveInlineActionLongClickHookSite(eventHandler, longClickEventDescriptor)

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
    val gifPreviewUrlField = gifToString.fieldForToStringLabelOrHelper(", previewUrl=")
    if (gifPreviewUrlField.type != STRING_DESCRIPTOR) {
        throw PatchException("NewX GIF previewUrl field is not String: $gifPreviewUrlField")
    }

    val videoClass = classDefByOrNull(videoMediaDescriptor)
        ?: throw PatchException("NewX video media class not found: $videoMediaDescriptor")
    val videoToString = requireExactlyOne(
        "NewX video media toString in $videoMediaDescriptor",
        videoClass.methods.filter { it.name == "toString" && it.parameterTypes.isEmpty() },
    )
    val videoPreviewImageField = videoToString.fieldForToStringLabelOrHelper(", previewImage=")
    if (videoPreviewImageField.type != imageMediaDescriptor) {
        throw PatchException(
            "NewX video previewImage field type mismatch: ${videoPreviewImageField.type} != $imageMediaDescriptor",
        )
    }

    val canonicalToStringMatch = requireExactlyOne(
        "NewX canonical post toString for bookmark snapshot",
        CanonicalPostToStringFingerprint.scopedMatchAll(),
    )
    if (canonicalToStringMatch.originalClassDef.type != postModels.canonicalPostDescriptor) {
        throw PatchException(
            "NewX canonical post mismatch: ${canonicalToStringMatch.originalClassDef.type} != " +
                postModels.canonicalPostDescriptor,
        )
    }

    val idField = canonicalToStringMatch.fieldForToStringLabel("CanonicalPost(id=")
    val idClass = classDefByOrNull(idField.type)
        ?: throw PatchException("NewX PostIdentifier class not found: ${idField.type}")
    val idLongField = requireExactlyOne(
        "NewX PostIdentifier long field in ${idClass.type}",
        idClass.instanceFields.filter { it.type == "J" },
    )

    val textField = canonicalToStringMatch.fieldForToStringLabel(", text=")
    if (textField.type != STRING_DESCRIPTOR) {
        throw PatchException("NewX canonical post text field is not String: $textField")
    }

    val notePostField = canonicalToStringMatch.fieldForToStringLabel(", notePost=")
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

    val timestampField = canonicalToStringMatch.fieldForToStringLabel(", timestamp=")
    val instantClass = classDefByOrNull(timestampField.type)
        ?: throw PatchException("NewX timestamp class not found: ${timestampField.type}")
    val instantSecondsField = requireExactlyOne(
        "NewX timestamp epoch-seconds field in ${instantClass.type}",
        instantClass.instanceFields.filter { it.type == "J" },
    )

    val authorField = canonicalToStringMatch.fieldForToStringLabel(", author=")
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
    val screenNameField = minimalUserMatch.originalMethod.fieldForToStringLabelOrHelper(", screenName=")
    val minimalUserClass = classDefByOrNull(minimalUserMatch.originalClassDef.type)
        ?: throw PatchException("NewX MinimalUser class not found: ${minimalUserMatch.originalClassDef.type}")
    val screenNameImplGetter = requireExactlyOne(
        "NewX MinimalUser screenName getter in ${minimalUserClass.type}",
        minimalUserClass.methods.filter { method -> method.isDirectObjectGetter(screenNameField) },
    )
    val authorScreenNameGetter = resolveInterfaceMethod(
        descriptor = authorField.type,
        name = screenNameImplGetter.name,
        parameterTypes = emptyList(),
        returnType = STRING_DESCRIPTOR,
    ) ?: throw PatchException(
        "NewX author interface ${authorField.type} does not expose ${screenNameImplGetter.name}()String",
    )

    val profileImageUrlField = minimalUserMatch.originalMethod.fieldForToStringLabelOrHelper(", profileImageUrl=")
    val profileImageUrlImplGetter = requireExactlyOne(
        "NewX MinimalUser profileImageUrl getter in ${minimalUserClass.type}",
        minimalUserClass.methods.filter { method -> method.isDirectObjectGetter(profileImageUrlField) },
    )
    val authorAvatarUrlGetter = resolveInterfaceMethod(
        descriptor = authorField.type,
        name = profileImageUrlImplGetter.name,
        parameterTypes = emptyList(),
        returnType = STRING_DESCRIPTOR,
    ) ?: throw PatchException(
        "NewX author interface ${authorField.type} does not expose ${profileImageUrlImplGetter.name}()String",
    )

    // 1. extractPostId(Object post): long
    replaceBridgeMethod(bridgeClass, "extractPostId", listOf(OBJECT_DESCRIPTOR), "J", minLocals = 3).apply {
        val paramReg = p0Register
        insertHook(0, relocateBranchTargets = false) {
            emitEffectiveCanonicalPost(0, 1, paramReg, postModels, "id")
            ifEqz(0, Target.Local("piko_bm_id_zero"))
            iget(0, 0, idField)
            ifEqz(0, Target.Local("piko_bm_id_zero"))
            iget(0, 0, idLongField)
            returnWide(0)
            label("piko_bm_id_zero")
            constLong(0, 0L)
            returnWide(0)
        }
    }

    // 2. extractPostText(Object post): String (prefers NotePost full text when present)
    replaceBridgeMethod(bridgeClass, "extractPostText", listOf(OBJECT_DESCRIPTOR), STRING_DESCRIPTOR, minLocals = 3).apply {
        val paramReg = p0Register
        insertHook(0, relocateBranchTargets = false) {
            emitEffectiveCanonicalPost(0, 1, paramReg, postModels, "text")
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
    }

    // 3. extractAuthorName(Object post): String
    replaceBridgeMethod(bridgeClass, "extractAuthorName", listOf(OBJECT_DESCRIPTOR), STRING_DESCRIPTOR, minLocals = 2).apply {
        val paramReg = p0Register
        insertHook(0, relocateBranchTargets = false) {
            emitEffectiveCanonicalPost(0, 1, paramReg, postModels, "author_name")
            ifEqz(0, Target.Local("piko_bm_aname_null"))
            iget(0, 0, authorField)
            ifEqz(0, Target.Local("piko_bm_aname_null"))
            invokeInterface(authorNameGetter, 0)
            moveResult(0, STRING_DESCRIPTOR)
            returnObject(0)
            label("piko_bm_aname_null")
            constInt(0, 0)
            returnObject(0)
        }
    }

    // 4. extractAuthorUsername(Object post): String
    replaceBridgeMethod(bridgeClass, "extractAuthorUsername", listOf(OBJECT_DESCRIPTOR), STRING_DESCRIPTOR, minLocals = 2).apply {
        val paramReg = p0Register
        insertHook(0, relocateBranchTargets = false) {
            emitEffectiveCanonicalPost(0, 1, paramReg, postModels, "author_user")
            ifEqz(0, Target.Local("piko_bm_auser_null"))
            iget(0, 0, authorField)
            ifEqz(0, Target.Local("piko_bm_auser_null"))
            invokeInterface(authorScreenNameGetter, 0)
            moveResult(0, STRING_DESCRIPTOR)
            returnObject(0)
            label("piko_bm_auser_null")
            constInt(0, 0)
            returnObject(0)
        }
    }

    // 4b. extractAuthorAvatarUrl(Object post): String
    replaceBridgeMethod(bridgeClass, "extractAuthorAvatarUrl", listOf(OBJECT_DESCRIPTOR), STRING_DESCRIPTOR, minLocals = 2).apply {
        val paramReg = p0Register
        insertHook(0, relocateBranchTargets = false) {
            emitEffectiveCanonicalPost(0, 1, paramReg, postModels, "author_avatar")
            ifEqz(0, Target.Local("piko_bm_aavatar_null"))
            iget(0, 0, authorField)
            ifEqz(0, Target.Local("piko_bm_aavatar_null"))
            invokeInterface(authorAvatarUrlGetter, 0)
            moveResult(0, STRING_DESCRIPTOR)
            returnObject(0)
            label("piko_bm_aavatar_null")
            constInt(0, 0)
            returnObject(0)
        }
    }

    // 5. extractPostedAtSeconds(Object post): long
    replaceBridgeMethod(bridgeClass, "extractPostedAtSeconds", listOf(OBJECT_DESCRIPTOR), "J", minLocals = 3).apply {
        val paramReg = p0Register
        insertHook(0, relocateBranchTargets = false) {
            emitEffectiveCanonicalPost(0, 1, paramReg, postModels, "ts")
            ifEqz(0, Target.Local("piko_bm_ts_zero"))
            iget(0, 0, timestampField)
            ifEqz(0, Target.Local("piko_bm_ts_zero"))
            iget(0, 0, instantSecondsField)
            returnWide(0)
            label("piko_bm_ts_zero")
            constLong(0, 0L)
            returnWide(0)
        }
    }

    // 6. extractPostMedia(Object post): Iterable
    replaceBridgeMethod(bridgeClass, "extractPostMedia", listOf(OBJECT_DESCRIPTOR), ITERABLE_DESCRIPTOR, minLocals = 2).apply {
        val paramReg = p0Register
        insertHook(0, relocateBranchTargets = false) {
            emitEffectiveCanonicalPost(0, 1, paramReg, postModels, "media")
            ifEqz(0, Target.Local("piko_bm_media_null"))
            iget(0, 0, canonicalPostMediaField)
            checkCast(0, ITERABLE_DESCRIPTOR)
            returnObject(0)
            label("piko_bm_media_null")
            constInt(0, 0)
            returnObject(0)
        }
    }

    // 7. extractMediaPreviewUrl(Object mediaItem): String (image, GIF preview, or video poster)
    replaceBridgeMethod(bridgeClass, "extractMediaPreviewUrl", listOf(OBJECT_DESCRIPTOR), STRING_DESCRIPTOR, minLocals = 2).apply {
        val paramReg = p0Register
        insertHook(0, relocateBranchTargets = false) {
            move(0, paramReg, OBJECT_DESCRIPTOR)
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
    }

    // 8. extractMediaKind(Object mediaItem): int (0=photo, 1=video, 2=gif, -1=unknown)
    replaceBridgeMethod(bridgeClass, "extractMediaKind", listOf(OBJECT_DESCRIPTOR), "I", minLocals = 2).apply {
        val paramReg = p0Register
        insertHook(0, relocateBranchTargets = false) {
            move(0, paramReg, OBJECT_DESCRIPTOR)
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

private fun replaceBridgeMethod(
    owner: MutableClass,
    name: String,
    parameters: List<String>,
    returnType: String,
    minLocals: Int,
): MutableMethod {
    val original = requireExactlyOne(
        "NewX bookmark bridge ${owner.type}->$name(${parameters.joinToString("")})$returnType",
        owner.methods.filter { method ->
            method.name == name &&
                method.parameterDescriptors() == parameters &&
                method.returnType == returnType
        },
    )
    val originalImpl = original.implementation
        ?: throw PatchException("NewX bookmark bridge $original has no implementation")
    val existingLocals = originalImpl.registerCount - original.numberOfParameterRegisters
    val extra = (minLocals - existingLocals).coerceAtLeast(0)
    val target =
        if (extra > 0) {
            val cloned = original.cloneMutable(additionalRegisters = extra)
            owner.methods.remove(original)
            owner.methods.add(cloned)
            cloned
        } else {
            original
        }
    val impl = target.implementation
        ?: throw PatchException("NewX bookmark bridge $target has no implementation")
    while (impl.instructions.isNotEmpty()) {
        impl.removeInstruction(impl.instructions.lastIndex)
    }
    return target
}

private fun Method.isDirectObjectGetter(field: FieldReference): Boolean {
    val code = implementation?.instructions?.toList() ?: return false
    return code.size == 2 &&
        code[0].opcode == Opcode.IGET_OBJECT &&
        code[0].getReference<FieldReference>()?.toString() == field.toString() &&
        code[1].opcode == Opcode.RETURN_OBJECT
}

/**
 * Resolves a field from a data-class `toString()` that either appends the field directly after
 * [label] or passes [label] + field value to an R8-outlined helper method.
 */
private fun Method.fieldForToStringLabelOrHelper(label: String): FieldReference {
    runCatching { return fieldForToStringLabel(label) }
    val code = implementation?.instructions?.toList().orEmpty()
    val labelIndex = requireExactlyOne(
        "NewX toString label '$label' in $this",
        code.indices.filter { code[it].getReference<StringReference>()?.string == label },
    )
    val labelRegister = (code[labelIndex] as? OneRegisterInstruction)?.registerA
        ?: throw PatchException("NewX toString label '$label' has no register in $this")
    val helperIndex = requireExactlyOne(
        "NewX toString helper consuming '$label' in $this",
        ((labelIndex + 1) until code.size).filter { index ->
            code[index].getReference<MethodReference>() != null &&
                code[index].registersUsed.any { reg ->
                    provesValueFromInstruction(labelIndex, labelRegister, index, reg)
                }
        },
    )
    val args = code[helperIndex].registersUsed
    val labelArgPos = requireExactlyOne(
        "NewX toString helper label arg for '$label' in $this",
        args.indices.filter { pos ->
            provesValueFromInstruction(labelIndex, labelRegister, helperIndex, args[pos])
        },
    )
    val valueRegister = args.getOrNull(labelArgPos + 1)
        ?: throw PatchException("NewX toString helper for '$label' has no following value arg in $this")
    val reads =
        (0 until helperIndex).mapNotNull { index ->
            val insn = code[index]
            if (insn.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
            val field = insn.getReference<FieldReference>() ?: return@mapNotNull null
            val read = insn as? TwoRegisterInstruction ?: return@mapNotNull null
            field.takeIf {
                field.definingClass == definingClass &&
                    provesValueFromInstruction(index, read.registerA, helperIndex, valueRegister)
            }
        }.distinctBy(FieldReference::toString)
    return requireExactlyOne("NewX toString helper field for '$label' in $this", reads)
}

private fun resolveInterfaceMethod(
    descriptor: String,
    name: String,
    parameterTypes: List<String>,
    returnType: String,
    visited: MutableSet<String> = mutableSetOf(),
): MethodReference? {
    if (!visited.add(descriptor)) return null
    val classDef: ClassDef = classDefByOrNull(descriptor) ?: return null
    val matches = classDef.methods.filter { method ->
        method.name == name &&
            method.parameterDescriptors() == parameterTypes &&
            method.returnType == returnType
    }
    if (matches.isNotEmpty()) {
        requireExactlyOne("NewX interface method $descriptor->$name", matches)
        return ImmutableMethodReference(descriptor, name, parameterTypes, returnType)
    }
    for (iface in classDef.interfaces) {
        resolveInterfaceMethod(iface.toString(), name, parameterTypes, returnType, visited)?.let { return it }
    }
    return null
}
