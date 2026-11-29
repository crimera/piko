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
import app.crimera.patches.newx.models.ResolvedNewXInlineActionModels
import app.crimera.patches.newx.models.ResolvedNewXPostModels
import app.crimera.patches.newx.models.fieldForToStringLabel
import app.crimera.patches.newx.models.newXInlineActionModelResolutionPatch
import app.crimera.patches.newx.models.newXPostMediaModelResolutionPatch
import app.crimera.patches.newx.models.newXPostModelResolutionPatch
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
private const val CONTEXT_DESCRIPTOR = "Landroid/content/Context;"
private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
private const val NAV_BAR_CATALOG_DESCRIPTOR = "Lapp/morphe/extension/newx/misc/NavBarCatalog;"
private const val NAV_BAR_REPLACEMENT_DESCRIPTOR = "Lapp/morphe/extension/newx/misc/NavBarReplacement;"
private const val DRAWER_SHORTCUT_BOOKMARK_FOLDERS = "DRAWER_SHORTCUT_BOOKMARK_FOLDERS"
private const val NAV_BAR_DESTINATION_BOOKMARK_FOLDERS = "BOOKMARK_FOLDERS"

private val STATIC_INVOKES = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)
private val DIRECT_INVOKES = setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE)

private object BookmarkTrayEnabledFingerprint : Fingerprint(
    returnType = "Z",
    filters = listOf(string("bookmarks_tray_android_enabled")),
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

            val eventHandlerMatch = resolveInlineActionEventHandler()
            val eventHandler = eventHandlerMatch.method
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
                presenterDescriptor = presenterDescriptor,
                presenterPostField = presenterPostField,
                presenterActionRepoField = presenterActionRepoField,
                addToBookmarksField = addToBookmarksField,
                removeFromBookmarksField = removeFromBookmarksField,
            )
            hookInlineActionLongPress(
                eventHandler = eventHandler,
                bookmarkTrayCallIndex = eventHandlerMatch.instructionMatches.single().index,
                presenterDescriptor = presenterDescriptor,
                inlineActionEntryDescriptor = inlineActionModels.inlineActionEntryDescriptor,
            )

            patchPostSnapshotBridges(
                bridgeClass = bridgeClass,
                postModels = postModels,
                canonicalPostMediaField = postMediaModels.canonicalPostMediaField,
                imageMediaDescriptor = inlineMediaModels.imageMediaDescriptor,
                imageUrlField = inlineMediaModels.imageUrlField,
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

private fun resolveInlineActionEventHandler(): app.morphe.patcher.Match {
    val trayEnabledMatch = requireExactlyOne(
        "NewX bookmarkTrayEnabled method",
        BookmarkTrayEnabledFingerprint.scopedMatchAll(),
    )
    val trayEnabled = trayEnabledMatch.originalMethod
    return requireExactlyOne(
        "NewX inlineActionEventHandler calling $trayEnabled",
        Fingerprint(
            returnType = "V",
            filters = listOf(
                methodCall(
                    definingClass = trayEnabled.definingClass,
                    name = trayEnabled.name,
                    parameters = trayEnabled.parameterDescriptors(),
                    returnType = "Z",
                ),
            ),
            custom = { method, _ ->
                AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.isNotEmpty()
            },
        ).scopedMatchAll(),
    )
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

private fun hookInlineActionLongPress(
    eventHandler: MutableMethod,
    bookmarkTrayCallIndex: Int,
    presenterDescriptor: String,
    inlineActionEntryDescriptor: String,
) {
    val code = eventHandler.instructions.toList()
    // Locate the preceding isBookmarkAction(InlineActionEntry)Z gate within the same handler block.
    val isBookmarkCandidates =
        (0 until bookmarkTrayCallIndex).filter { index ->
            val insn = code[index]
            if (insn.opcode !in STATIC_INVOKES) return@filter false
            val ref = insn.getReference<MethodReference>() ?: return@filter false
            ref.returnType == "Z" && ref.parameterTypes.map(CharSequence::toString) == listOf(inlineActionEntryDescriptor)
        }
    val isBookmarkCallIndex =
        isBookmarkCandidates
            .filter { candidate -> bookmarkTrayCallIndex - candidate in 1..12 }
            .let { nearby ->
                requireExactlyOne(
                    "NewX isBookmarkAction gate before bookmarkTrayEnabled in $eventHandler",
                    nearby,
                )
            }
    val entryRegister = requireExactlyOne(
        "NewX isBookmarkAction entry argument register in $eventHandler",
        code[isBookmarkCallIndex].registersUsed,
    )

    // Prove which register holds the presenter (p0) at isBookmarkCallIndex by locating the
    // presenter field read immediately feeding bookmarkTrayEnabled and verifying all-path provenance.
    val presenterRegCandidates =
        ((isBookmarkCallIndex + 1) until bookmarkTrayCallIndex).mapNotNull { index ->
            val insn = code[index]
            if (insn.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
            val field = insn.getReference<FieldReference>() ?: return@mapNotNull null
            if (field.definingClass != presenterDescriptor) return@mapNotNull null
            val receiverReg = (insn as TwoRegisterInstruction).registerB
            receiverReg.takeIf {
                eventHandler.provesParameterValue(isBookmarkCallIndex, receiverReg, eventHandler.p0Register)
            }
        }.distinct()
    val presenterRegister = requireExactlyOne(
        "NewX proven presenter register at bookmark long-press gate in $eventHandler",
        presenterRegCandidates,
    )

    // Hook immediately before isBookmarkAction(entry) so handleLongPressEntry sees the untouched
    // entry and presenter registers; if not a bookmark action or disabled in settings, fall straight
    // through to X's original code.
    eventHandler.insertHook(
        index = isBookmarkCallIndex,
        relocateBranchTargets = true,
    ) {
        val resultRegister = scratchRegister(RegisterLimit.FOUR_BIT)
        val presenterArg =
            if (presenterRegister <= 15) {
                presenterRegister
            } else {
                scratchRegister(RegisterLimit.FOUR_BIT).also {
                    move(it, presenterRegister, presenterDescriptor)
                }
            }
        val entryArg =
            if (entryRegister <= 15) {
                entryRegister
            } else {
                scratchRegister(RegisterLimit.FOUR_BIT).also {
                    move(it, entryRegister, inlineActionEntryDescriptor)
                }
            }
        invokeStatic(
            methodReference(
                "$BOOKMARK_FOLDERS_DESCRIPTOR->handleLongPressEntry($OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR)Z",
            ),
            presenterArg,
            entryArg,
        )
        moveResult(resultRegister, "Z")
        ifEqz(resultRegister, Target.Original)
        returnVoid()
    }
}

private fun patchPostSnapshotBridges(
    bridgeClass: MutableClass,
    postModels: ResolvedNewXPostModels,
    canonicalPostMediaField: FieldReference,
    imageMediaDescriptor: String,
    imageUrlField: FieldReference,
) {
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

    // 7. extractMediaPhotoUrl(Object mediaItem): String
    replaceBridgeMethod(bridgeClass, "extractMediaPhotoUrl", listOf(OBJECT_DESCRIPTOR), STRING_DESCRIPTOR, minLocals = 2).apply {
        val paramReg = p0Register
        insertHook(0, relocateBranchTargets = false) {
            move(0, paramReg, OBJECT_DESCRIPTOR)
            instanceOf(1, 0, imageMediaDescriptor)
            ifEqz(1, Target.Local("piko_bm_photo_null"))
            checkCast(0, imageMediaDescriptor)
            iget(0, 0, imageUrlField)
            returnObject(0)
            label("piko_bm_photo_null")
            constInt(0, 0)
            returnObject(0)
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
                labelRegister in code[index].registersUsed
        },
    )
    val args = code[helperIndex].registersUsed
    val labelArgPos = args.indexOf(labelRegister)
    val valueRegister = args.getOrNull(labelArgPos + 1)
        ?: throw PatchException("NewX toString helper for '$label' has no following value arg in $this")
    val reads =
        (0 until helperIndex).mapNotNull { index ->
            val insn = code[index]
            if (insn.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
            val field = insn.getReference<FieldReference>() ?: return@mapNotNull null
            val read = insn as? TwoRegisterInstruction ?: return@mapNotNull null
            field.takeIf { read.registerA == valueRegister && field.definingClass == definingClass }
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
