/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.actionBar.inboxActionBarButton

import app.crimera.patches.instagram.utils.Constants.ACTIONBAR_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.FRAGMENT_ACTIVITY
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.checkCast
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.registersUsed

object InboxActionBarBuilderFingerprint : Fingerprint(
    name = "onCreateView",
    filters = listOf(
        checkCast("Lcom/instagram/igds/components/actionbar/IgdsActionBar;"),
        string("PrebindActionBar"),
        methodCall(smali = "Landroidx/fragment/app/Fragment;->getActivity()$FRAGMENT_ACTIVITY"),
    ),
)

val inboxActionBarButtonPatch =
    patch(
        description = "Adds support for buttons on the inbox action bar.",
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)

        execute {
            val match = InboxActionBarBuilderFingerprint.match()
            val (barCast, _, getActivity) = match.instructionMatches
            val bar = barCast.instruction.registersUsed.single()

            // A preinflated inbox can have an application context. Its fragment owns the actual host.
            match.method.addInstructions(
                barCast.index + 1,
                """
                invoke-virtual/range {p0 .. p0}, ${getActivity.methodReference}
                move-result-object t0
                move-object/from16 t1, v$bar
                invoke-static {t0, t1}, $ACTIONBAR_DESCRIPTOR->inboxActionBarButton(Landroid/app/Activity;Landroid/view/ViewGroup;)V
                """.trimIndent(),
            )
        }
    }
