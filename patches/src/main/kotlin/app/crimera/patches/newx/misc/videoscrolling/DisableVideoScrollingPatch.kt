/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.videoscrolling

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.ToggleSettingDefinition
import app.crimera.patches.settings.injectRead
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.patches.common.hasComposeShape
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.scopedMatchAllOrNull
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.Match
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.p0Register
import app.crimera.patches.common.requireExactlyOne
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction23x

private const val MODIFIER_DESCRIPTOR = "Landroidx/compose/ui/Modifier;"
private const val FUNCTION1_DESCRIPTOR = "Lkotlin/jvm/functions/Function1;"
private const val FUNCTION4_DESCRIPTOR = "Lkotlin/jvm/functions/Function4;"
private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"

private const val PAGER_PARAMETER_PREFIX = "Landroidx/compose/foundation/pager/"
private const val SNAPPING_PARAMETER_PREFIX = "Landroidx/compose/foundation/gestures/snapping/"
private const val GESTURES_CLASS_PREFIX = "Landroidx/compose/foundation/gestures/"

// R8 merges Compose's PagerKt into a repackaged library holder whose generated package and method
// name move between releases (12.28: Lcom/google/android/play/core/appupdate/b;, 12.29:
// Lcom/bumptech/glide/e;, 12.52: Lcom/x/main/largescreen/t;), and Compose upgrades add optional
// parameters (17 -> 18 in 12.52). Match the non-obfuscated Orientation.Vertical read and stable
// semantic parameter roles without fixing parameter count or position.
private object VerticalPagerFingerprint : Fingerprint(
    returnType = "V",
    filters = listOf(
        // Orientation.Vertical
        fieldAccess(
            opcode = Opcode.SGET_OBJECT,
            definingClass = GESTURES_CLASS_PREFIX,
            name = "Vertical",
        ),
    ),
    custom = { method, _ ->
        val parameters = method.parameterDescriptors()
        AccessFlags.STATIC.isSet(method.accessFlags) &&
            parameters.firstOrNull()?.startsWith(PAGER_PARAMETER_PREFIX) == true &&
            parameters.hasComposeShape(
                required = listOf(
                    MODIFIER_DESCRIPTOR,
                    FUNCTION1_DESCRIPTOR,
                    FUNCTION4_DESCRIPTOR,
                    COMPOSER_DESCRIPTOR,
                ),
                last = "I",
            ) &&
            parameters.count { it == "Z" } == 1 &&
            parameters.any { it.startsWith(SNAPPING_PARAMETER_PREFIX) } &&
            // Excludes the internal Pager(..., Orientation, ...) helper which accepts Orientation directly.
            parameters.none {
                it.startsWith(GESTURES_CLASS_PREFIX) && !it.startsWith(SNAPPING_PARAMETER_PREFIX)
            }
    },
)

private fun patchVerticalPager(
    match: Match,
    setting: ToggleSettingDefinition,
) {
    val method = match.method
    if (method.instructions.isEmpty()) {
        throw PatchException("NewX VerticalPager target has no instructions: ${match.originalMethod}")
    }
    val p0Register = method.p0Register
    val booleanParamIndex = requireExactlyOne(
        "NewX VerticalPager userScrollEnabled parameter",
        method.parameterTypes.indices.filter { method.parameterTypes[it].toString() == "Z" },
    )
    val userScrollEnabledRegister = p0Register + booleanParamIndex
    val defaultMaskRegister = p0Register + method.parameterTypes.lastIndex
    if (userScrollEnabledRegister > 255 || defaultMaskRegister > 255) {
        throw PatchException(
            "NewX VerticalPager parameter registers exceed bytecode encoding limits: " +
                "userScrollEnabled=v$userScrollEnabledRegister, defaultMask=v$defaultMaskRegister",
        )
    }

    val read =
        setting.injectRead(
            method = method,
            index = 0,
            registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
        )
    if (read.register == userScrollEnabledRegister || read.register == defaultMaskRegister) {
        throw PatchException(
            "NewX VerticalPager setting register aliases a parameter: v${read.register}",
        )
    }

    // The old external label was anchored on the method's original first instruction, which is
    // exactly the instruction the injected read left behind its own block, so
    // `Target.Original` addresses it. The plain insertion kept incoming labels on that
    // instruction, so the branch policy stays `false`.
    method.insertHook(
        index = read.nextIndex,
        relocateBranchTargets = false,
    ) {
        ifEqz(read.register, Target.Original)
        // Clears `userScrollEnabled` and drops the `UserScrollEnabled` bit (0x100) from the
        // Compose default-parameter mask of the trailing parameters.
        constInt(userScrollEnabledRegister, 0)
        constInt(read.register, -0x101)
        add(
            BuilderInstruction23x(
                Opcode.AND_INT,
                defaultMaskRegister,
                defaultMaskRegister,
                read.register,
            ),
        )
    }
}

@Suppress("unused")
val newXDisableVideoScrollingPatch =
    patch(
        name = "NewX: Disable video player scrolling",
        description =
            "Disables vertical swipes in the NewX video player while keeping playback controls and other gestures available.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        val disableVideoScrolling =
            newXToggle(
                id = "newx.post_actions_media.disable_video_scrolling",
                category = Categories.TIMELINE,
                strings = settingStrings("piko_newx_disable_video_scrolling_title", summary = "piko_newx_disable_video_scrolling_summary"),
                order = 101,
                defaultValue = false,
            )

        execute {
            val match =
                requireExactlyOne(
                    "NewX VerticalPager implementation",
                    VerticalPagerFingerprint.scopedMatchAllOrNull().orEmpty(),
                ) { it.originalMethod.toString() }
            patchVerticalPager(match, disableVideoScrolling)
        }
    }
