/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.mediatab

import app.morphe.patcher.patch.classDefByOrNull
import com.android.tools.smali.dexlib2.iface.Method
import app.morphe.patcher.fieldAccess
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.misc.featureflags.featureFlagPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.settings.newXSingleChoice
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.MEDIA_TAB_RESOLVER_DESCRIPTOR
import app.crimera.patches.newx.utils.setNewXFeatureFlag
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAllOrNull
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"

/** `MediaTabResolver.getEnumDefault`: returns the configured default for a media sub-tab enum. */
private const val MEDIA_TAB_RESOLVER_METHOD_DESCRIPTOR =
    "$MEDIA_TAB_RESOLVER_DESCRIPTOR->getEnumDefault($OBJECT_DESCRIPTOR)$OBJECT_DESCRIPTOR"

/**
 * Targets the NewX combined profile timeline component constructor
 * (`com/x/profile/timeline/a` — used for the combined Posts+Highlights tab and the
 * combined Photos+Videos media tab). It seeds the selected sub-tab state with
 * `MutableStateFlow(initialSubTab)` — Videos for the combined media tab — which drives
 * both the header tab label/dropdown and the displayed media grid.
 *
 * The seed value is routed through [MediaTabResolver.getEnumDefault] so the configured
 * default (Photos) wins while every other tab keeps its stock primary type.
 *
 * 12.29 adds a second tab-type store: when the requested initial sub-tab is not yet in the
 * loaded tab list the constructor stages it in a plain field that the tab-types collector
 * applies once the tab becomes available. That store is routed through the same resolver so the
 * configured default also wins on the deferred path.
 */

/**
 * True for the profile timeline component's constructor `(tabTypes, initialSubTab, ...)`, the only one
 * that takes a list and a selection of it, seeds a post-sorting Boolean and keeps the selection.
 */
internal fun Method.isProfileTimelineConstructor(): Boolean {
    if (name != "<init>" || parameterTypes.size < 3 || parameterTypes[0].toString() != "Ljava/util/List;") return false
    val tabType = parameterTypes[1].toString()
    if (!tabType.startsWith("L") || classDefByOrNull(tabType) == null) return false
    val instructions = implementation?.instructions?.toList() ?: return false
    return instructions.any(::isBooleanFalse) && instructions.any { isPendingSubTabStore(it, tabType) }
}

/** True when [instruction] is the `MutableStateFlow(seedValue)` factory call. */
private fun isFlowSeed(instruction: Instruction) =
    (instruction.opcode == Opcode.INVOKE_STATIC || instruction.opcode == Opcode.INVOKE_STATIC_RANGE) &&
        instruction.getReference<MethodReference>()?.let { reference ->
            reference.definingClass.startsWith("Lkotlinx/coroutines/flow/") &&
                reference.parameterTypes == listOf("Ljava/lang/Object;")
        } == true

/** True when [instruction] reads the `Boolean.FALSE` post-sorting default. */
private fun isBooleanFalse(instruction: Instruction) =
    instruction.opcode == Opcode.SGET_OBJECT &&
        instruction.getReference<FieldReference>()?.let { field ->
            field.definingClass == "Ljava/lang/Boolean;" && field.name == "FALSE"
        } == true

/**
 * True when the flow seed at [index] is the selected sub-tab state. The post-sorting state is also
 * a `MutableStateFlow`, but it is seeded with `Boolean.FALSE`; the sub-tab seed never is.
 */
private fun isInitialSubTabSeed(
    instructions: List<Instruction>,
    index: Int,
): Boolean {
    if (!isFlowSeed(instructions[index])) return false
    val previous = instructions.getOrNull(index - 1) ?: return true
    return !isBooleanFalse(previous)
}

/**
 * True when [instruction] stores the pending initial sub-tab (12.29 shape): a plain tab-type
 * field written when the requested initial sub-tab is not yet in the loaded tab list. The
 * tab-types collector applies that field once the tab becomes available.
 */
private fun isPendingSubTabStore(
    instruction: Instruction,
    tabTypeDescriptor: String,
): Boolean =
    instruction.opcode == Opcode.IPUT_OBJECT &&
        instruction.getReference<FieldReference>()?.type == tabTypeDescriptor

/** Uses `/range` when the selected register cannot be encoded by the 35c invoke form. */
private fun resolverInvoke(register: Int) =
    if (register <= 15) {
        "invoke-static {v$register}, $MEDIA_TAB_RESOLVER_METHOD_DESCRIPTOR"
    } else {
        "invoke-static/range {v$register .. v$register}, $MEDIA_TAB_RESOLVER_METHOD_DESCRIPTOR"
    }

/** The combined component seeds its selected-sub-tab flow from the initial-sub-tab parameter. */
private object NewXCombinedProfileTimelineInitialSubTabFingerprint : Fingerprint(
    name = "<init>",
    filters = listOf(
        fieldAccess(opcode = Opcode.SGET_OBJECT, smali = "Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;"),
    ),
    custom = { method, _ ->
        method.isProfileTimelineConstructor() &&
            method.implementation?.let { implementation ->
                val instructions = implementation.instructions.toList()
                instructions.indices.any { index -> isInitialSubTabSeed(instructions, index) }
            } == true
    },
)

@Suppress("unused")
val newXDefaultMediaTabPatch =
    patch(
        name = "NewX: Set default media tab",
        description = "Lets you choose the default sub-tab (Photos or Videos) for the NewX profile media tab.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(featureFlagPatch)

        newXSingleChoice(
            id = "newx.post_actions_media.media_tab_default",
            category = Categories.POST_ACTIONS_MEDIA,
            strings = settingStrings("piko_newx_media_tab_default_title", summary = "piko_newx_media_tab_default_summary"),
            order = 100,
            defaultValue = "Photos",
            options =
                listOf(
                    choice("Photos", "piko_newx_media_tab_photos"),
                    choice("Videos", "piko_newx_media_tab_videos"),
                ),
        )

        execute {
            setNewXFeatureFlag("x_lite_profile_photos_videos_tabs_enabled", enabled = true)

            val matches =
                NewXCombinedProfileTimelineInitialSubTabFingerprint.scopedMatchAllOrNull().orEmpty()
            val combinedMatch =
                requireExactlyOne(
                    label = "combined profile timeline seed",
                    candidates = matches,
                )
            val method = combinedMatch.method
            val tabTypeDescriptor = method.parameterTypes[1].toString()

            val methodInstructions = method.instructions
            val seedCandidates =
                methodInstructions.withIndex().filter { (index, _) ->
                    isInitialSubTabSeed(methodInstructions, index)
                }
            val seedInvokeIndex =
                requireExactlyOne(
                    label = "combined profile timeline sub-tab seed",
                    candidates = seedCandidates,
                ).index

            val seedValueRegister =
                methodInstructions[seedInvokeIndex].registersUsed.singleOrNull()
                    ?: throw PatchException(
                        "Combined profile timeline seed is not a one-register invoke: " +
                            methodInstructions[seedInvokeIndex],
                    )

            // 12.29 can stage an initial sub-tab that is not yet in the loaded tab list in a
            // plain tab-type field, which the tab-types collector applies once the tab becomes
            // available. Route that pending store through the same resolver so the configured
            // default also wins on the deferred path. The store sits at a branch merge (the stock
            // value bypasses anything placed immediately before it), so re-read the stored field
            // after the iput and write the resolved value back; every path through the constructor
            // executes that sequence exactly once. The pending injection goes in first (higher
            // index) so the seed index below stays valid.
            val pendingStoreCandidates =
                methodInstructions.withIndex().filter { (index, instruction) ->
                    index > seedInvokeIndex && isPendingSubTabStore(instruction, tabTypeDescriptor)
                }
            val pendingStore =
                requireExactlyOne(
                    label = "combined profile timeline pending sub-tab store",
                    candidates = pendingStoreCandidates,
                )
            val pendingStoreInstruction =
                pendingStore.value as? TwoRegisterInstruction
                    ?: throw PatchException(
                        "Combined profile timeline pending sub-tab store is not a " +
                            "two-register iput: ${pendingStore.value}",
                    )
            val pendingField =
                pendingStore.value.getReference<FieldReference>()
                    ?: throw PatchException(
                        "Combined profile timeline pending sub-tab store has no field " +
                            "reference: ${pendingStore.value}",
                    )
            val pendingValueRegister = pendingStoreInstruction.registerA
            val pendingObjectRegister = pendingStoreInstruction.registerB

            method.insertHook(
                index = pendingStore.index + 1,
                // The old plain insertion left any incoming label on the instruction behind the
                // store, so a branch that targeted it kept skipping the rewrite.
                relocateBranchTargets = false,
            ) {
                iget(pendingValueRegister, pendingObjectRegister, pendingField)
                invokeStatic(
                    methodReference(MEDIA_TAB_RESOLVER_METHOD_DESCRIPTOR),
                    pendingValueRegister,
                )
                moveResult(pendingValueRegister, OBJECT_DESCRIPTOR)
                checkCast(pendingValueRegister, tabTypeDescriptor)
                iput(pendingValueRegister, pendingObjectRegister, pendingField)
            }

            // The 12.29 seed instruction is the `:cond_3` branch target for the "initial sub-tab
            // is in the tab list" path, so a plain insert would land before the label and be
            // bypassed. Inject at the control-flow label so both the branch and the fall-through
            // reach the resolver. The typed hook's label relocation is unreliable here (it left a
            // label unplaced on 12.28.0-prod.01, see docs/newx-typed-api-port.md), so this one site
            // keeps the library helper that is proven in production.
            method.addInstructionsAtControlFlowLabel(
                seedInvokeIndex,
                """
                    ${resolverInvoke(seedValueRegister)}
                    move-result-object v$seedValueRegister
                    check-cast v$seedValueRegister, $tabTypeDescriptor
                """.trimIndent(),
            )
        }
    }
