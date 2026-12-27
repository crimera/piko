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
import app.morphe.patcher.newInstance
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patcher.util.smali.toInstruction
import app.morphe.util.indexOfFirstInstructionOrThrow
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val LIST = "Ljava/util/List;"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val EXTENSION = "$PATCHES_DESCRIPTOR/navigation/NavigationBarPatch;"
private const val INTENT = "Landroid/content/Intent;"
private const val ACTIVITY = "Landroid/app/Activity;"
private const val BUNDLE = "Landroid/os/Bundle;"
private const val FRAGMENT = "Landroidx/fragment/app/Fragment;"
private const val STARTUP_TAB_EXTRA = "MainActivityAccountHelper.STARTUP_TAB"
private const val FRAME_LAYOUT_PARAMS = "Landroid/widget/FrameLayout\$LayoutParams;"
private const val FRAGMENT_NAME_BRIDGE = "navigationFragmentName"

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
        methodCall(parameters = listOf("L"), returnType = FRAGMENT, opcode = Opcode.INVOKE_STATIC),
        opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
        methodCall(parameters = listOf("L"), returnType = FRAGMENT, opcode = Opcode.INVOKE_STATIC),
        opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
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

private object TabBarVisibilityFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/mainactivity/InstagramMainActivity;",
    isStatic = false,
    parameters = listOf("I", "I"),
    returnType = "V",
    filters = listOf(
        // Whether the tab bar floats over the content.
        methodCall(parameters = listOf(ACTIVITY), returnType = "Z", opcode = Opcode.INVOKE_STATIC),
        // Applies the content layout for a visible tab bar.
        methodCall(parameters = listOf(FRAME_LAYOUT_PARAMS), returnType = "V", opcode = Opcode.INVOKE_VIRTUAL),
    ),
)

private object ContentLayoutFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/mainactivity/InstagramMainActivity;",
    isStatic = false,
    parameters = listOf("Z"),
    returnType = "V",
    filters = listOf(
        methodCall(parameters = listOf(FRAME_LAYOUT_PARAMS), returnType = "V", opcode = Opcode.INVOKE_VIRTUAL),
    ),
)

private object OpenReelsTabFingerprint : Fingerprint(
    parameters = listOf(BUNDLE, FRAGMENT_ACTIVITY, USER_SESSION_CLASS),
    returnType = "Z",
    strings = listOf("instagram://explore", "target_comment_id"),
    filters = listOf(
        // Whether the Reels tab can open the link. Otherwise, Instagram uses the standalone viewer.
        methodCall(parameters = listOf("I"), returnType = "Z", opcode = Opcode.INVOKE_STATIC),
        opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
        opcode(Opcode.IF_NEZ, MatchAfterImmediately()),
        string("instagram://clips_home"),
    ),
)

private fun installReelLinks() {
    OpenReelsTabFingerprint.let {
        val check = it.instructionMatches[2]
        val register = check.getInstruction<OneRegisterInstruction>().registerA
        it.method.addInstructions(
            check.index,
            """
                invoke-static/range {v$register .. v$register}, $EXTENSION->canOpenReelsTab(Z)Z
                move-result v$register
            """.trimIndent(),
        )
    }
}

private fun installTabBarMargin() {
    fun Fingerprint.syncMargin(extraRegister: String, extraParameter: String) {
        val setLayout = instructionMatches.last()
        val layoutRegister = setLayout.instruction.registersUsed.last()
        method.addInstructions(
            setLayout.index,
            "invoke-static {p0, v$layoutRegister$extraRegister}, " +
                "$EXTENSION->syncTabBarMargin($ACTIVITY$FRAME_LAYOUT_PARAMS$extraParameter)V",
        )
    }
    TabBarVisibilityFingerprint.syncMargin("", "")
    // The parameter is false for a full-bleed layout, which must not get a margin.
    ContentLayoutFingerprint.syncMargin(", p1", "Z")
}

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
    val calls = factory.instructionMatches.drop(2).chunked(2)
    val createHome = calls.first().first().methodReference
    if (calls.any { it.first().methodReference != createHome }) {
        throw PatchException("Expected both Home tabs to share a fragment factory")
    }

    // The two Home tabs delegate to a static factory without an Activity or Bundle.
    // Keep its native switcher setup, including the container mode, for a requested startup feed.
    val home = Fingerprint(
        definingClass = createHome.definingClass,
        name = createHome.name,
        parameters = createHome.parameterTypes,
        returnType = FRAGMENT,
        filters = listOf(
            methodCall(parameters = listOf(USER_SESSION_CLASS), returnType = "Z", opcode = Opcode.INVOKE_VIRTUAL),
            opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
            opcode(Opcode.IF_EQZ, MatchAfterImmediately()),
            newInstance(switcher.originalClassDef.type),
            string("main_feed_feed_switcher_container_mode"),
        ),
    ).match()
    val createSwitcher = MutableMethod(home.originalMethod).apply {
        name = "pikoCreateFeedSwitcher"
        replaceInstruction(home.instructionMatches[2].index, "nop")
    }
    mutableClassDefBy(createHome.definingClass).methods.add(createSwitcher)

    val method = factory.method
    for ((call, result) in calls.asReversed()) {
        val receiver = call.instruction.registersUsed.single()
        val fragment = result.instruction.registersUsed.single()
        val args = method.findFreeRegister(call.index, listOf(receiver, fragment))
        requireLocalRegisters(method, listOf(receiver, fragment, args))
        method.addInstructions(
            call.index,
            """
            move-object/from16 v$fragment, p0
            iget-object v$fragment, v$fragment, $activity
            move-object/from16 v$args, p1
            invoke-static {v$fragment, v$args}, $EXTENSION->startupFeedArguments($ACTIVITY$BUNDLE)$BUNDLE
            move-result-object v$args
            if-eqz v$args, :native_home
            move-object/from16 p1, v$args
            invoke-static {v$receiver}, $createSwitcher
            move-result-object v$fragment
            goto :home_ready
            """.trimIndent(),
            ExternalLabel("native_home", method.getInstruction(call.index)),
            ExternalLabel("home_ready", method.getInstruction(result.index + 1)),
        )
    }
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
        parameters = constructorReference.parameterTypes,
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
        description = "Choose and reorder bottom navigation tabs and the Saved shortcut",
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
            installTabBarMargin()
            installReelLinks()
            installSavedShortcut()
            enableSettings("customizeNavigationBar")
        }
    }
