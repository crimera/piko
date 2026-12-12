/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.actionBar.chatActionBarButton

import app.crimera.patches.instagram.misc.extension.sharedExtensionPatch
import app.crimera.patches.instagram.utils.Constants.ACTIONBAR_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.checkCast
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.removeInstructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.resourceLiteral
import app.morphe.patcher.string
import app.morphe.patcher.util.addFreeRegisters
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode

private const val FIND_VIEW = "Landroid/view/View;->findViewById(I)Landroid/view/View;"
private const val JUMP_OLDEST = "$PATCHES_DESCRIPTOR/dm/JumpToOldestMessage;"

private object ThreadLoaderFingerprint : Fingerprint(
    filters = listOf(string("DirectThreadViewDataLoader"), string("InboxLoad.onSnapshotRequestComplete")),
)

private object OlderPageStateFingerprint : Fingerprint(
    classFingerprint = ThreadLoaderFingerprint,
    isStatic = true,
    parameters = listOf("L"),
    returnType = "V",
    filters = listOf(
        methodCall(definingClass = "this", parameters = emptyList(), returnType = "Z", opcode = Opcode.INVOKE_VIRTUAL),
        opcode(Opcode.MOVE_RESULT, location = MatchAfterImmediately()),
        opcode(Opcode.NEW_INSTANCE, location = MatchAfterImmediately()),
        methodCall(name = "<init>", parameters = List(4) { "Z" }, location = MatchAfterImmediately()),
        fieldAccess(definingClass = "this", opcode = Opcode.IPUT_OBJECT, location = MatchAfterImmediately()),
        opcode(Opcode.RETURN_VOID, location = MatchAfterImmediately()),
    ),
)

private object HistoryEndExtensionFingerprint : Fingerprint(definingClass = JUMP_OLDEST, name = "historyComplete")

object ChatActionBarBuilderFingerprint : Fingerprint(
    returnType = "V",
    filters =
        listOf(
            fieldAccess(definingClass = "this", type = "Landroid/view/View;", opcode = Opcode.IGET_OBJECT),
            resourceLiteral(ResourceType.ID, "direct_thread_header"),
            methodCall(smali = FIND_VIEW, location = MatchAfterImmediately()),
            opcode(Opcode.MOVE_RESULT_OBJECT, location = MatchAfterImmediately()),
            checkCast("Landroid/widget/LinearLayout;", location = MatchAfterImmediately()),
            resourceLiteral(ResourceType.LAYOUT, "layout_direct_thread_header_preinflated"),
            methodCall(smali = "Landroid/view/ViewGroup;->addView(Landroid/view/View;)V"),
            resourceLiteral(ResourceType.LAYOUT, "layout_direct_thread_header"),
            methodCall(opcode = Opcode.INVOKE_VIRTUAL_RANGE, returnType = "Landroid/view/View;"),
            opcode(Opcode.MOVE_RESULT_OBJECT, location = MatchAfterImmediately()),
            opcode(Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
            methodCall(name = "<init>", parameters = listOf("Landroid/content/Context;", "L", USER_SESSION_CLASS, "L")),
        ),
)

val chatActionBarButtonPatch =
    patch(
        description = "This patch is adds support for adding buttons inside chat action bar.",
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        dependsOn(sharedExtensionPatch)

        execute {
            ChatActionBarBuilderFingerprint.match().let { match ->
                val rootRead = match.instructionMatches.first()
                val (root, builder) = rootRead.instruction.registersUsed
                val join = match.instructionMatches[10]
                val contextBuilder = match.instructionMatches[11]
                val thread = contextBuilder.instruction.registersUsed.last()
                val threadType = contextBuilder.methodReference.parameterTypes.last().toString()
                val (scratch, receiver) = join.instruction.registersUsed
                if (builder != receiver || root != match.instructionMatches[2].instruction.registersUsed.first() ||
                    thread > 15 || root in listOf(receiver, thread) || scratch in listOf(root, receiver, thread)
                ) {
                    throw PatchException("Expected a free destination at the chat header layout join")
                }
                val headerId = resourceId(ResourceType.ID, "direct_thread_header")

                val state = OlderPageStateFingerprint.instructionMatches
                val hasOlder = state[0].methodReference
                val page = state[4].fieldReference
                // The thread stores two loaders. Its lazy accessor returns the one used by the action bar.
                val loader = Fingerprint(
                    definingClass = threadType,
                    isStatic = true,
                    parameters = listOf("Lkotlin/jvm/functions/Function0;"),
                    returnType = hasOlder.definingClass,
                    filters = listOf(
                        fieldAccess(definingClass = "this", type = hasOlder.definingClass, opcode = Opcode.IGET_OBJECT),
                        opcode(Opcode.RETURN_OBJECT, location = MatchAfterImmediately()),
                    ),
                ).instructionMatches.first().fieldReference
                val flags = classDefBy(page.type).instanceFields.filter { it.type == "Z" }
                if (page.type != state[3].methodReference.definingClass || flags.size != 4) {
                    throw PatchException("Expected the four older-page state flags")
                }
                val historyEnd = HistoryEndExtensionFingerprint.method.addFreeRegisters(1).first
                historyEnd.removeInstructions(0, historyEnd.instructions.size)
                // Loading, retry and local or remote pages must all be exhausted.
                val checkFlags = flags.joinToString("\n") { "iget-boolean v0, p0, $it\nif-nez v0, :pending" }
                historyEnd.addInstructions(0, """
                    check-cast p0, $threadType
                    iget-object p0, p0, $loader
                    invoke-virtual {p0}, $hasOlder
                    move-result v0
                    if-nez v0, :pending
                    iget-object p0, p0, $page
                    $checkFlags
                    const/4 v0, 0x1
                    return v0
                    :pending
                    const/4 v0, 0x0
                    return v0
                """.trimIndent())

                // The preinflated branch reuses the root register for the inflater. Reload the root at the join.
                match.method.addInstructionsAtControlFlowLabel(
                    join.index,
                    """
                    iget-object v$root, v$builder, ${rootRead.fieldReference}
                    const v$scratch, $headerId
                    invoke-virtual {v$root, v$scratch}, $FIND_VIEW
                    move-result-object v$scratch
                    check-cast v$scratch, Landroid/widget/LinearLayout;
                    invoke-static {v$scratch, v$root, v$thread}, $ACTIONBAR_DESCRIPTOR->chatActionBarButton(Landroid/view/ViewGroup;Landroid/view/View;Ljava/lang/Object;)V
                    """.trimIndent(),
                )
            }
        }
    }
