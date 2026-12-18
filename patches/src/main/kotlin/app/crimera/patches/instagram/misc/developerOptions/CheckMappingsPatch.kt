/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.developerOptions

import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.DOWNLOAD_DESCRIPTOR
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction

const val QE_FRAGMENT_DESCRIPTOR = "Lcom/instagram/debug/quickexperiment/QuickExperimentCategoriesFragment;"

internal object QuickExperimentCategoriesFragmentOnViewCreateFingerprint : Fingerprint(
    name = "onViewCreated",
    definingClass = QE_FRAGMENT_DESCRIPTOR,
    parameters = listOf("Landroid/view/View;", "Landroid/os/Bundle;"),
    returnType = "V",
    filters = listOf(
        opcode(Opcode.IF_GEZ),
        methodCall(
            smali = "Landroidx/fragment/app/Fragment;->requireContext()Landroid/content/Context;",
            location = MatchAfterImmediately(),
        ),
        string("Loading configs, please wait..."),
    ),
)

@Suppress("unused")
val checkMappingsPatch =
    patch(
        description = "This patch is used to check if the mappings file exists and if not alert the user",
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        execute {
            val match = QuickExperimentCategoriesFragmentOnViewCreateFingerprint.match()
            val (ready, context) = match.instructionMatches
            val fragment = context.instruction.registersUsed.single()
            // The loading dialog is now inline. Resume at the same UI setup as the ready branch.
            val resume = match.method.getInstruction<BuilderOffsetInstruction>(ready.index).target.location.index
            match.method.addInstructions(
                context.index,
                """
                invoke-static/range {v$fragment .. v$fragment}, $DOWNLOAD_DESCRIPTOR/DownloadMapping;->checkMappings(Landroidx/fragment/app/Fragment;)V
                goto/16 :ready
                """.trimIndent(),
                ExternalLabel("ready", match.method.getInstruction(resume)),
            )
        }
    }
