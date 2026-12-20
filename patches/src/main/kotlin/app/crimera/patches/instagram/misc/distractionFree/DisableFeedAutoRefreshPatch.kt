/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.distractionFree

import app.crimera.patches.instagram.misc.settings.MainFeedFragmentOnCreateFingerprint
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PREF_CALL_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.crimera.patches.instagram.utils.typeReference
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.checkCast
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

private const val INTEGER = "Ljava/lang/Integer;"
private const val KEEP_FEED = "pikoShouldKeepFeed"

@Suppress("unused")
val disableFeedAutoRefreshPatch = patch(
    name = "Disable feed auto-refresh",
    description = "Keeps your place when you return to the home feed. Pull down to refresh.",
) {
    dependsOn(settingsPatch)
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    execute {
        val fragment = MainFeedFragmentOnCreateFingerprint.originalClassDef.type
        addFeedContentCheck(fragment)
        preventWarmStartRefresh(fragment)
        preventAutomaticNewPosts(fragment)
        preventBackgroundRefresh(fragment)
        preventAwayScroll(fragment)
        preventBackRefresh(fragment)
        enableSettings("disableFeedAutoRefresh")
    }
}

// The visible-media getter requires a mostly visible post, which a paused tab need not have.
// Use its adapter type and inspect the bound rows instead. A header or shimmer alone must still load.
private fun addFeedContentCheck(fragment: String) {
    val media = Fingerprint(
        definingClass = fragment,
        parameters = emptyList(),
        returnType = "L",
        filters = listOf(
            string("The attached view is null when getMedia() gets called."),
            opcode(Opcode.CHECK_CAST),
        ),
    ).match()
    val adapter = media.instructionMatches.last().typeReference
    val parent = classDefBy(fragment).superclass!!
    val (cast, bind) = Fingerprint(
        definingClass = fragment,
        name = "onViewCreated",
        filters = listOf(
            checkCast(adapter),
            methodCall(definingClass = parent, parameters = listOf("L"), returnType = "V",
                opcode = Opcode.INVOKE_VIRTUAL, location = MatchAfterImmediately()),
        ),
    ).instructionMatches
    val adapterType = bind.methodReference.parameterTypes.single().toString()
    val field = classDefBy(parent).instanceFields.singleOrNull { it.type == adapterType }
    if (field == null || !AccessFlags.PUBLIC.isSet(field.accessFlags) ||
        cast.instruction.registersUsed.single() != bind.instruction.registersUsed.last() ||
        adapterType !in classDefBy(adapter).interfaces
    ) {
        throw PatchException("Could not resolve the bound home feed adapter")
    }
    val post = Fingerprint(
        definingClass = adapter,
        isStatic = true,
        parameters = listOf("Ljava/lang/Object;"),
        returnType = media.originalMethod.returnType,
    ).originalMethod
    val owner = mutableClassDefBy(fragment)
    if (!AccessFlags.PUBLIC.isSet(post.accessFlags) || owner.methods.any { it.name == KEEP_FEED }) {
        throw PatchException("Cannot add home feed content check")
    }
    val check = MutableMethod(
        ImmutableMethod(
            fragment, KEEP_FEED, emptyList(), "Z", AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
            emptySet(), emptySet(), MutableMethodImplementation(5),
        ),
    )
    check.addInstructions(
        0,
        """
        $PREF_CALL_DESCRIPTOR->disableFeedAutoRefresh()Z
        move-result v0
        if-eqz v0, :load
        iget-object v0, p0, $field
        instance-of v1, v0, $adapter
        if-eqz v1, :load
        check-cast v0, $adapter
        invoke-interface {v0}, Landroid/widget/Adapter;->getCount()I
        move-result v1
        const/4 v2, 0x0
        :next
        if-ge v2, v1, :load
        invoke-interface {v0, v2}, Landroid/widget/Adapter;->getItem(I)Ljava/lang/Object;
        move-result-object v3
        invoke-static {v3}, $post
        move-result-object v3
        add-int/lit8 v2, v2, 0x1
        if-eqz v3, :next
        const/4 v0, 0x1
        return v0
        :load
        const/4 v0, 0x0
        return v0
        """.trimIndent(),
    )
    owner.methods.add(check)
}

private fun preventWarmStartRefresh(fragment: String) {
    val hotStart = Fingerprint(
        definingClass = fragment,
        isStatic = false,
        parameters = listOf(INTEGER),
        returnType = "V",
        filters = listOf(
            string("MainFeedFragment.onHotStart"),
            methodCall(parameters = listOf("L", INTEGER, "J", "Z", "Z"), returnType = "L"),
            opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
            methodCall(parameters = listOf("L", "L", INTEGER, "J"), returnType = "Z",
                opcode = Opcode.INVOKE_STATIC, location = MatchAfterImmediately()),
            opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
            string("WARM_START_AUTO_SCROLL_ATTEMPT"),
            fieldAccess(type = INTEGER, opcode = Opcode.IGET_OBJECT),
            fieldAccess(type = INTEGER, opcode = Opcode.SGET_OBJECT, location = MatchAfterImmediately()),
            opcode(Opcode.IF_NE, MatchAfterImmediately()),
            fieldAccess(type = INTEGER, opcode = Opcode.SGET_OBJECT, location = MatchAfterImmediately()),
            string("guard_skipped"),
            opcode(Opcode.INVOKE_STATIC, MatchAfterImmediately()),
            opcode(Opcode.INVOKE_STATIC, MatchAfterImmediately()),
            opcode(Opcode.IF_EQ),
            methodCall(parameters = listOf(INTEGER), returnType = "Z", location = MatchAfterImmediately()),
            string("not_dispatched"),
            methodCall(parameters = listOf("L", "L", "L", INTEGER), returnType = "Z", opcode = Opcode.INVOKE_STATIC),
        ),
    ).match()
    val hits = hotStart.instructionMatches
    val method = hotStart.method
    val decision = hits[2].instruction.registersUsed.single()
    val scratch = hits[4].instruction.registersUsed.single()
    val (action, receiver) = hits[6].instruction.registersUsed
    val (origin, home) = hits[13].instruction.registersUsed
    val dispatch = method.getInstruction<BuilderOffsetInstruction>(hits[13].index).target.location.index
    val refresh = hits[16].instruction.registersUsed.last()
    if (receiver != decision || hits[6].fieldReference.definingClass != hits[1].methodReference.returnType ||
        hits[8].instruction.registersUsed != listOf(action, scratch) ||
        listOf(action, scratch, decision, refresh, origin, home).distinct().size != 6 ||
        dispatch !in hits[15].index + 1 until hits[16].index
    ) {
        throw PatchException("Unexpected home feed refresh decision")
    }

    // Before the instant-feed and scroll fallbacks, take the native no-refresh exit. A combined
    // home + stories decision still needs the stories-only dispatch. Both paths finish the lifecycle.
    method.addInstructions(
        hits[3].index,
        """
        invoke-virtual/range {p0 .. p0}, $fragment->$KEEP_FEED()Z
        move-result v$scratch
        if-eqz v$scratch, :original
        if-ne v$origin, v$home, :skip
        iget-object v$action, v$decision, ${hits[6].fieldReference}
        sget-object v$refresh, ${hits[7].fieldReference}
        if-eq v$action, v$refresh, :stories
        sget-object v$scratch, ${hits[9].fieldReference}
        if-eq v$action, v$scratch, :stories
        goto/32 :skip
        """.trimIndent(),
        ExternalLabel("original", method.getInstruction(hits[3].index)),
        ExternalLabel("skip", method.getInstruction(hits[12].index)),
        ExternalLabel("stories", method.getInstruction(dispatch)),
    )
}

// The new-posts pill also applies prefetched posts when leaving, returning or waiting off-tab.
// Only skip those callers. A real tap or pull-to-refresh uses the same delivery method.
private fun preventAutomaticNewPosts(fragment: String) {
    val showPosts = Fingerprint(
        isStatic = true,
        parameters = listOf("L", INTEGER),
        returnType = "V",
        filters = listOf(string("NEW_POSTS_PILL_CLICKED_")),
    ).originalMethod
    val filters = listOf(
        fieldAccess(definingClass = fragment, type = showPosts.definingClass, opcode = Opcode.IGET_OBJECT),
        opcode(Opcode.IF_EQZ, MatchAfterImmediately()),
        methodCall(reference = showPosts),
    )
    val callers = listOf(
        Fingerprint(definingClass = fragment, filters = listOf(string("ENTERED_HOME")) + filters),
        Fingerprint(name = "onAppBackgrounded", filters = listOf(string("MainFeedFragment.onAppBackgrounded")) + filters),
        Fingerprint(name = "run", parameters = emptyList(), returnType = "V", filters = filters),
    )
    for (caller in callers) {
        val (read, missing, show) = caller.instructionMatches.takeLast(3)
        val (pill, screen) = read.instruction.registersUsed
        val method = caller.method
        val skip = method.getInstruction<BuilderOffsetInstruction>(missing.index).target.location.index
        if (pill == screen || missing.instruction.registersUsed.single() != pill ||
            show.instruction.registersUsed.first() != pill || skip <= show.index
        ) {
            throw PatchException("Unexpected automatic new posts path in $method")
        }
        method.addInstructionsAtControlFlowLabel(
            read.index,
            """
            invoke-virtual {v$screen}, $fragment->$KEEP_FEED()Z
            move-result v$pill
            if-nez v$pill, :skip
            """.trimIndent(),
            ExternalLabel("skip", method.getInstruction(skip)),
        )
    }
}

// An alarm can consume an instant feed while the app is still in the background, before onHotStart.
private fun preventBackgroundRefresh(fragment: String) {
    val screen = Fingerprint(
        name = "onAppBackgrounded",
        filters = listOf(
            string("MainFeedFragment.onAppBackgrounded"),
            fieldAccess(type = "Landroidx/fragment/app/Fragment;", opcode = Opcode.IGET_OBJECT),
            checkCast(fragment, location = MatchAfterImmediately()),
        ),
    ).instructionMatches[1].fieldReference
    val alarm = Fingerprint(
        name = "onAlarm",
        parameters = emptyList(),
        returnType = "V",
        filters = listOf(
            string("not_consumable"),
            methodCall(parameters = listOf("L"), returnType = "J", opcode = Opcode.INVOKE_STATIC),
            fieldAccess(opcode = Opcode.IGET_OBJECT),
            fieldAccess(type = "J", opcode = Opcode.IGET_WIDE, location = MatchAfterImmediately()),
            string("bg_refresh_fired"),
        ),
    ).match()
    val controllerRead = alarm.instructionMatches[2]
    val scope = classDefBy(controllerRead.fieldReference.type).instanceFields.singleOrNull {
        it.type == screen.definingClass && AccessFlags.PUBLIC.isSet(it.accessFlags)
    } ?: throw PatchException("Missing home feed controller scope")
    val controller = controllerRead.instruction.registersUsed.first()
    val time = alarm.instructionMatches[3]
    val scratch = time.instruction.registersUsed.first()
    if (controller in scratch..scratch + 1 || scratch >= 15) {
        throw PatchException("Unexpected background refresh registers")
    }
    alarm.method.addInstructions(
        time.index,
        """
        iget-object v$scratch, v$controller, $scope
        iget-object v$scratch, v$scratch, $screen
        instance-of v${scratch + 1}, v$scratch, $fragment
        if-eqz v${scratch + 1}, :original
        check-cast v$scratch, $fragment
        invoke-virtual {v$scratch}, $fragment->$KEEP_FEED()Z
        move-result v$scratch
        if-eqz v$scratch, :original
        return-void
        """.trimIndent(),
        ExternalLabel("original", alarm.method.getInstruction(time.index)),
    )
}

private fun preventAwayScroll(fragment: String) {
    val scroll = Fingerprint(
        isStatic = true,
        parameters = listOf(USER_SESSION_CLASS, "L", fragment, "L"),
        returnType = "Z",
        filters = listOf(string("no_scroll_target"), string("getNextItemStartIndexAfterMostVisibleItem")),
    ).method
    scroll.addInstructions(
        0,
        """
        invoke-virtual/range {p2 .. p2}, $fragment->$KEEP_FEED()Z
        move-result v0
        if-eqz v0, :original
        const/4 v0, 0x0
        return v0
        """.trimIndent(),
        ExternalLabel("original", scroll.getInstruction(0)),
    )
}

// Back, the logo and a second tap on Home can all request AUTO_REFRESH. Bypass only the two
// back calls, and let the normal back handler run instead of consuming a press with no effect.
private fun preventBackRefresh(fragment: String) {
    val scrollToTop = Fingerprint(
        definingClass = fragment,
        parameters = listOf("L"),
        returnType = "V",
        filters = listOf(string("MainFeedFragment.scrollToTopWithReason.")),
    ).originalMethod
    val reason = fieldAccess(type = scrollToTop.parameterTypes.single().toString(), opcode = Opcode.SGET_OBJECT)
    val back = Fingerprint(
        definingClass = fragment,
        name = "onBackPressed",
        parameters = emptyList(),
        returnType = "Z",
        filters = listOf(string("back"), opcode(Opcode.IF_EQZ), reason, methodCall(reference = scrollToTop)),
    ).match()
    val atTop = Fingerprint(
        definingClass = fragment,
        parameters = listOf("Z"),
        returnType = "Z",
        filters = listOf(opcode(Opcode.IF_EQZ), reason, methodCall(reference = scrollToTop), opcode(Opcode.RETURN)),
    ).match()
    for (caller in listOf(back, atTop)) {
        val method = caller.method
        val (load, call) = caller.instructionMatches.drop(if (caller == back) 2 else 1)
        val skip = if (caller == back) {
            method.getInstruction<BuilderOffsetInstruction>(caller.instructionMatches[1].index).target.location.index
        } else {
            caller.instructionMatches.last().index
        }
        val scratch = load.instruction.registersUsed.single()
        if (skip <= call.index || call.instruction.registersUsed.last() != scratch) {
            throw PatchException("Unexpected feed back action in $method")
        }
        method.addInstructionsAtControlFlowLabel(
            load.index,
            """
            invoke-virtual/range {p0 .. p0}, $fragment->$KEEP_FEED()Z
            move-result v$scratch
            if-nez v$scratch, :skip
            """.trimIndent(),
            ExternalLabel("skip", method.getInstruction(skip)),
        )
    }
}
