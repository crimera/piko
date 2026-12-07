/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.navigation

import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.FRAGMENT_ACTIVITY
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.Match
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.toInstruction
import app.morphe.util.indexOfFirstInstructionOrThrow
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MethodImplementationBuilder
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

private const val LIST = "Ljava/util/List;"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val EXTENSION = "$PATCHES_DESCRIPTOR/navigation/NavigationBarPatch;"
private const val INTENT = "Landroid/content/Intent;"
private const val ACTIVITY = "Landroid/app/Activity;"
private const val BUNDLE = "Landroid/os/Bundle;"
private const val FRAGMENT = "Landroidx/fragment/app/Fragment;"
private const val STARTUP_TAB_EXTRA = "MainActivityAccountHelper.STARTUP_TAB"
private const val FRAGMENT_NAME_BRIDGE = "navigationFragmentName"
private const val SAVED_EXTENSION = "$PATCHES_DESCRIPTOR/navigation/SavedShortcut;"
private const val VIEW_GROUP = "Landroid/view/ViewGroup;"

private object NavigationBarFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf(USER_SESSION_CLASS, "Z"),
    returnType = LIST,
    filters = listOf(
        opcode(Opcode.IF_EQZ),
        // All navigation candidates.
        methodCall(
            definingClass = "this",
            parameters = emptyList(),
            returnType = LIST,
            opcode = Opcode.INVOKE_STATIC,
            location = MatchAfterImmediately(),
        ),
        opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
        opcode(Opcode.RETURN_OBJECT, MatchAfterImmediately()),
    ),
)

private object NavigationEnumFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.CONSTRUCTOR),
    strings = listOf("SEARCH", "fragment_search"),
    filters = listOf(
        string("FEED"),
        string("fragment_feed", MatchAfterWithin(2)),
        methodCall(definingClass = "this", name = "<init>", location = MatchAfterWithin(2)),
    ),
)

private object CreateTabButtonsFingerprint : Fingerprint(
    strings = listOf("InstagramMainActivity.createTabButtons"),
    filters = listOf(
        // Lays out the bar after the tab buttons are added; also called after the bar is rebuilt.
        methodCall(
            definingClass = "this",
            parameters = listOf(VIEW_GROUP),
            returnType = "V",
            opcode = Opcode.INVOKE_VIRTUAL,
        ),
    ),
)

private object SavedOpenerFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/urlhandlers/settings/SettingsUrlHandlerActivity;",
    strings = listOf("settings_saved"),
    filters = listOf(
        string("settings_saved"),
        // The opener the settings menu uses for Saved.
        methodCall(
            parameters = listOf(FRAGMENT_ACTIVITY, USER_SESSION_CLASS, "Z"),
            returnType = "V",
            opcode = Opcode.INVOKE_VIRTUAL,
            location = MatchAfterWithin(16),
        ),
    ),
)

private object StartupFingerprint : Fingerprint(
    strings = listOf(STARTUP_TAB_EXTRA),
    parameters = listOf(INTENT, USER_SESSION_CLASS, "Z"),
    returnType = "V",
)

private object TabFragmentFactoryFingerprint : Fingerprint(
    isStatic = false,
    parameters = listOf(BUNDLE, "L", "L", STRING, STRING),
    returnType = "V",
    filters = listOf(
        string("IgTabHostFragmentFactory.loadTabFragment"),
        string("fragment_feed_switcher"),
        methodCall(parameters = listOf(USER_SESSION_CLASS), returnType = "Z", opcode = Opcode.INVOKE_VIRTUAL),
        opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
        opcode(Opcode.IF_EQZ, MatchAfterImmediately()),
        opcode(Opcode.NEW_INSTANCE, MatchAfterImmediately()),
    ),
)

private object FeedSwitcherCreateFingerprint : Fingerprint(
    name = "onCreate",
    parameters = listOf(BUNDLE),
    returnType = "V",
    filters = listOf(
        string("main_feed_feed_switcher_selected_following_feed"),
        methodCall(name = "getString", parameters = listOf(STRING), location = MatchAfterImmediately()),
        opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
        methodCall(parameters = listOf(STRING), opcode = Opcode.INVOKE_STATIC, location = MatchAfterImmediately()),
    ),
)

private object InitialTabPositionFingerprint : Fingerprint(
    isStatic = false,
    parameters = listOf("L", STRING, "Z"),
    returnType = "V",
    strings = listOf("feed_viewpager_empty_tabs"),
    filters = listOf(
        methodCall(
            definingClass = "Lcom/facebook/mobileconfig/factory/MobileConfigUnsafeContext;",
            parameters = listOf("J"),
            returnType = "Z",
        ),
        opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
        opcode(Opcode.IF_EQZ, MatchAfterImmediately()),
        opcode(Opcode.IGET_OBJECT, MatchAfterImmediately()),
        methodCall(definingClass = LIST, name = "indexOf", location = MatchAfterImmediately()),
        opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
        opcode(Opcode.IF_LEZ, MatchAfterImmediately()),
        methodCall(
            definingClass = "Landroidx/viewpager2/widget/ViewPager2;",
            parameters = listOf("I", "Z"),
            returnType = "V",
            location = MatchAfterImmediately(),
        ),
    ),
)

private fun installInitialTabPosition() {
    InitialTabPositionFingerprint.let {
        // FEED -> FEED skips normal tab changes, so a reordered pager must be positioned during initialization.
        it.method.replaceInstruction(it.instructionMatches[2].index, "nop")
    }
}

private fun installStartupFeeds() {
    val switcher = FeedSwitcherCreateFingerprint.match()

    // Both restored and fresh fragments reach this conversion of the child feed name.
    val parseChild = switcher.instructionMatches.last()
    val child = parseChild.instruction.registersUsed.single()
    switcher.method.addInstructionsAtControlFlowLabel(
        parseChild.index,
        """
            invoke-static {v$child, p0, p1}, $EXTENSION->initialFollowingFeed($STRING$FRAGMENT$BUNDLE)$STRING
            move-result-object v$child
        """.trimIndent(),
    )

    val factory = TabFragmentFactoryFingerprint.match()
    val activity = factory.originalClassDef.instanceFields.singleOrNull { it.type == ACTIVITY }
        ?: throw PatchException("Navigation fragment factory must have one owning Activity")
    val allocation = factory.instructionMatches.last()
    if (allocation.instruction.getReference<TypeReference>()?.type != switcher.originalClassDef.type) {
        throw PatchException("Home tab factory does not construct the expected feed switcher")
    }
    val branch = factory.instructionMatches[4]
    val useSwitcher = branch.instruction.registersUsed.single()
    val method = factory.method
    val scratch = method.findFreeRegister(branch.index, listOf(useSwitcher, method.p0Register, method.p0Register + 1))
    requireLocalRegisters(method, listOf(scratch, useSwitcher))
    if (method.p0Register + 1 > 0xf) throw PatchException("Home tab factory arguments exceed invoke register range")
    method.addInstructionsAtControlFlowLabel(
        branch.index,
        """
            iget-object v$scratch, p0, $activity
            invoke-static {v$scratch, p1}, $EXTENSION->startupFeedArguments($ACTIVITY$BUNDLE)$BUNDLE
            move-result-object v$scratch
            if-eqz v$scratch, :native_home
            move-object p1, v$scratch
            const/4 v$useSwitcher, 0x1
            :native_home
            nop
        """.trimIndent(),
    )
}

/**
 * Fragment name field of the navigation enum, which the constructor stores from the fragment literal parameter.
 */
private fun navigationFragmentField(enumMatch: Match): FieldReference {
    val literalRegister = enumMatch.instructionMatches[1].getInstruction<OneRegisterInstruction>().registerA
    val constructorCall = enumMatch.instructionMatches[2]
    val constructorReference = constructorCall.methodReference
    val constructor = Fingerprint(
        definingClass = constructorReference.definingClass,
        name = constructorReference.name,
        parameters = constructorReference.parameterTypes.map(CharSequence::toString),
    ).originalMethod
    val parameterRegister = constructor.p0Register + constructorCall.instruction.registersUsed.indexOf(literalRegister)

    return constructor.getInstruction(
        constructor.indexOfFirstInstructionOrThrow {
            opcode == Opcode.IPUT_OBJECT && (this as TwoRegisterInstruction).registerA == parameterRegister
        },
    ).getReference<FieldReference>()!!
}

private fun requireLocalRegisters(method: MutableMethod, registers: List<Int>) {
    if (registers.distinct().size != registers.size ||
        registers.any { it !in 0 until method.p0Register || it > 0xf }
    ) {
        throw PatchException("Navigation bridge has no safe local registers: $registers")
    }
}

private fun installFragmentNameBridge(fragmentField: FieldReference) {
    Fingerprint(
        definingClass = EXTENSION,
        name = FRAGMENT_NAME_BRIDGE,
    ).method.addInstructions(
        0,
        """
            check-cast v0, ${fragmentField.definingClass}
            iget-object v0, v0, $fragmentField
            return-object v0
        """
    )
}

/**
 * Replaces the private static native [name] stub of [extension] with a method running [instructions].
 * Parameters occupy the last registers of [registerCount], so the locals are v0 until the first parameter.
 */
private fun installNativeBridge(
    extension: String,
    name: String,
    parameters: List<String>,
    returnType: String,
    registerCount: Int,
    instructions: List<String>,
) {
    val extensionClass = mutableClassDefBy(extension)
    val bridgeCandidates =
        extensionClass.methods.filter { method ->
            method.name == name &&
                method.parameterTypes.map(CharSequence::toString) == parameters &&
                method.returnType == returnType
        }
    if (bridgeCandidates.size != 1) {
        throw PatchException("Expected one $name bridge, found ${bridgeCandidates.size}")
    }
    val bridgeStub = bridgeCandidates.single()
    if (!AccessFlags.PRIVATE.isSet(bridgeStub.accessFlags) ||
        !AccessFlags.STATIC.isSet(bridgeStub.accessFlags) ||
        !AccessFlags.NATIVE.isSet(bridgeStub.accessFlags)
    ) {
        throw PatchException("The $name bridge has an invalid signature")
    }

    val implementation =
        MethodImplementationBuilder(registerCount).apply {
            instructions.forEach { addInstruction(it.toInstruction()) }
        }.methodImplementation
    extensionClass.methods.remove(bridgeStub)
    extensionClass.methods.add(
        MutableMethod(
            ImmutableMethod(
                extension,
                name,
                parameters.map { ImmutableMethodParameter(it, emptySet(), null) },
                returnType,
                AccessFlags.PRIVATE.value or AccessFlags.STATIC.value,
                emptySet(),
                emptySet(),
                implementation,
            ),
        ),
    )
}

private fun requirePublic(member: String, accessFlags: Int) {
    if (!AccessFlags.PUBLIC.isSet(accessFlags)) throw PatchException("$member is not public")
}

/**
 * Adds the Saved shortcut: a hook after the tab bar is laid out, and bridges that read the activity's
 * user session and open Saved like the settings menu does.
 */
private fun installSavedShortcut() {
    val layoutCall = CreateTabButtonsFingerprint.match().instructionMatches.single().methodReference
    val layoutTabBar = Fingerprint(
        definingClass = layoutCall.definingClass,
        name = layoutCall.name,
        parameters = listOf(VIEW_GROUP),
        returnType = "V",
    ).method
    if (AccessFlags.STATIC.isSet(layoutTabBar.accessFlags)) {
        throw PatchException("Tab bar layout method is static")
    }

    // Main activity: the class that lays out the bar.
    val mainActivity = classDefBy(layoutCall.definingClass)
    requirePublic(mainActivity.type, mainActivity.accessFlags)
    val sessionFields = mainActivity.fields.filter {
        it.type == USER_SESSION_CLASS && !AccessFlags.STATIC.isSet(it.accessFlags)
    }
    if (sessionFields.size != 1) {
        throw PatchException("Expected one user session field in ${mainActivity.type}, found ${sessionFields.size}")
    }
    val sessionField = sessionFields.single()
    requirePublic("User session field", sessionField.accessFlags)

    val openSaved = SavedOpenerFingerprint.match().instructionMatches.last().methodReference
    val opener = classDefBy(openSaved.definingClass)
    requirePublic(opener.type, opener.accessFlags)
    val openerMethod = Fingerprint(
        definingClass = openSaved.definingClass,
        name = openSaved.name,
        parameters = listOf(FRAGMENT_ACTIVITY, USER_SESSION_CLASS, "Z"),
        returnType = "V",
    ).originalMethod
    if (AccessFlags.STATIC.isSet(openerMethod.accessFlags)) throw PatchException("Saved opener is static")
    requirePublic("Saved opener", openerMethod.accessFlags)
    val openerConstructor = Fingerprint(
        definingClass = openSaved.definingClass,
        name = "<init>",
        parameters = emptyList(),
        returnType = "V",
    ).originalMethod
    if (openerConstructor.parameterTypes.isNotEmpty()) {
        throw PatchException("Saved opener has no no-argument constructor")
    }
    requirePublic("Saved opener constructor", openerConstructor.accessFlags)

    // p0 = activity.
    installNativeBridge(
        SAVED_EXTENSION,
        "activitySession",
        listOf(OBJECT),
        OBJECT,
        registerCount = 1,
        instructions = listOf(
            "check-cast v0, ${mainActivity.type}",
            "iget-object v0, v0, ${sessionField.definingClass}->${sessionField.name}:${sessionField.type}",
            "return-object v0",
        ),
    )
    // v0 = opener, v1 = false, p0 (v2) = activity, p1 (v3) = session.
    installNativeBridge(
        SAVED_EXTENSION,
        "openSavedBridge",
        listOf(OBJECT, OBJECT),
        "V",
        registerCount = 4,
        instructions = listOf(
            "new-instance v0, ${openSaved.definingClass}",
            "invoke-direct {v0}, ${openSaved.definingClass}-><init>()V",
            "check-cast v2, $FRAGMENT_ACTIVITY",
            "check-cast v3, $USER_SESSION_CLASS",
            "const/4 v1, 0x0",
            "invoke-virtual {v0, v2, v3, v1}, $openSaved",
            "return-void",
        ),
    )

    layoutTabBar.addInstructions(
        0,
        "invoke-static {p0, p1}, $SAVED_EXTENSION->onTabBarLaidOut(Landroid/app/Activity;$VIEW_GROUP)V",
    )
}

private fun installTransform(navigationMatch: Match) {
    val method = navigationMatch.method
    val allCandidates = navigationMatch.instructionMatches[1].methodReference
    val returnMatch = navigationMatch.instructionMatches.last()
    val tabsRegister = returnMatch.getInstruction<OneRegisterInstruction>().registerA
    if (tabsRegister !in 0..0xf) {
        throw PatchException("Navigation transform requires 4-bit registers")
    }

    method.addInstructionsAtControlFlowLabel(
        returnMatch.index,
        """
            invoke-static {}, $allCandidates
            move-result-object t0
            invoke-static {v$tabsRegister, t0}, $EXTENSION->transformNavigationTabs(Ljava/util/List;Ljava/util/List;)Ljava/util/List;
            move-result-object v$tabsRegister
        """.trimIndent(),
    )
}

private fun installStartup(
    method: MutableMethod,
    allCandidates: MethodReference,
) {
    val firstParameter =
        method.p0Register + if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1
    val intentRegister = firstParameter
    val sessionRegister = firstParameter + 1
    val coldRegister = firstParameter + 2
    val candidatesRegister =
        method.findFreeRegister(0, listOf(intentRegister, sessionRegister, coldRegister))
    requireLocalRegisters(method, listOf(candidatesRegister))
    if (listOf(intentRegister, sessionRegister, coldRegister).any { it !in 0..0xf }) {
        throw PatchException("Navigation startup requires 4-bit parameter registers")
    }

    val implementation =
        method.implementation ?: throw PatchException("Navigation startup has no implementation")
    val nativeStart = method.getInstruction(0)
    val resumeNative = nativeStart.location.addNewLabel()
    val candidateStart = "invoke-static {}, $allCandidates".toInstruction(method)
    val candidateEnd =
        "invoke-static {v$intentRegister, v$coldRegister, v$candidatesRegister}, $EXTENSION->applyStartupTab(Landroid/content/Intent;ZLjava/util/List;)V"
            .toInstruction(method)
    val candidateFailure = "move-exception v$candidatesRegister".toInstruction(method)
    method.addInstructions(
        0,
        listOf(
            "invoke-static {v$intentRegister, v$coldRegister}, $EXTENSION->preflightStartup(Landroid/content/Intent;Z)Z"
                .toInstruction(method),
            "move-result v$candidatesRegister".toInstruction(method),
            BuilderInstruction21t(Opcode.IF_EQZ, candidatesRegister, resumeNative),
            candidateStart,
            "move-result-object v$candidatesRegister".toInstruction(method),
            candidateEnd,
            BuilderInstruction10t(Opcode.GOTO, resumeNative),
            candidateFailure,
            BuilderInstruction10t(Opcode.GOTO, resumeNative),
        ),
    )
    implementation.addCatch(
        candidateStart.location.addNewLabel(),
        candidateEnd.location.addNewLabel(),
        candidateFailure.location.addNewLabel(),
    )
}

@Suppress("unused")
val navigationBarPatch =
    patch(
        name = "Customize navigation bar",
        description = "Choose which tabs appear in the bottom navigation bar, reorder them and add a Saved shortcut",
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        dependsOn(settingsPatch)

        execute {
            val navigationMatch = NavigationBarFingerprint.match()
            val allCandidates = navigationMatch.instructionMatches[1].methodReference
            // The startup hook calls the candidates provider from another class.
            Fingerprint(
                definingClass = allCandidates.definingClass,
                name = allCandidates.name,
                accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
                parameters = emptyList(),
                returnType = LIST,
            ).match()
            val fragmentField = navigationFragmentField(NavigationEnumFingerprint.match())

            installFragmentNameBridge(fragmentField)
            installStartup(StartupFingerprint.method, allCandidates)
            installStartupFeeds()
            installTransform(navigationMatch)
            installInitialTabPosition()
            installSavedShortcut()
            enableSettings("hideNavigationButtons")
        }
    }
