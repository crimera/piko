/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.drawer

import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.models.toStringModelFingerprint
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.SETTINGS_REGISTRY_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
private const val GESTURES_PACKAGE_PREFIX = "Landroidx/compose/foundation/gestures/"
private const val MAIN_PACKAGE_PREFIX = "Lcom/x/main/"
private const val MATERIAL3_PACKAGE_PREFIX = "Landroidx/compose/material3/"
private const val MODIFIER_DESCRIPTOR = "Landroidx/compose/ui/Modifier;"

private val modalNavigationDrawerHostFingerprint =
    Fingerprint(
        returnType = "V",
        custom = { method, classDef ->
            classDef.type.startsWith(MAIN_PACKAGE_PREFIX) &&
                method.implementation?.instructions?.any { insn ->
                    val ref = insn.getReference<MethodReference>() ?: return@any false
                    insn.opcode in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE) &&
                        ref.definingClass.startsWith(MATERIAL3_PACKAGE_PREFIX) &&
                        ref.returnType == "V" &&
                        ref.isModalNavigationDrawerSignature()
                } == true
        },
    )

private fun MethodReference.isModalNavigationDrawerSignature(): Boolean {
    val params = parameterTypes.map(CharSequence::toString)
    return params.size == 8 &&
        params[1] == MODIFIER_DESCRIPTOR &&
        params[2].startsWith(MATERIAL3_PACKAGE_PREFIX) &&
        params[3] == "Z" &&
        params[4] == "J" &&
        params[6] == COMPOSER_DESCRIPTOR &&
        params[7] == "I"
}

private val underlayDrawerColorsFingerprint =
    toStringModelFingerprint("UnderlayDrawerColors", "background")

private val underlayDrawerLabelsFingerprint =
    toStringModelFingerprint("UnderlayDrawerLabels", "paneTitle")

private fun underlayDrawerFingerprint(
    colorsDescriptor: String,
    labelsDescriptor: String,
): Fingerprint =
    Fingerprint(
        returnType = "V",
        filters = listOf(
            fieldAccess(
                opcode = Opcode.SGET_OBJECT,
                definingClass = GESTURES_PACKAGE_PREFIX,
                name = "Horizontal",
            ),
        ),
        custom = { method, _ ->
            val params = method.parameterDescriptors()
            AccessFlags.STATIC.isSet(method.accessFlags) &&
                params.size >= 10 &&
                params[1] == "Z" &&
                colorsDescriptor in params &&
                labelsDescriptor in params &&
                COMPOSER_DESCRIPTOR in params &&
                params.last() == "I" &&
                params.count { it == "Z" } == 3
        },
    )

@Suppress("unused")
val newXDisableDrawerSwipeGesturePatch =
    patch(
        name = "NewX: Disable swipe to open drawer",
        description = "Prevents swiping right on timelines from opening the navigation drawer.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)

        val disableSwipe =
            newXToggle(
                id = "newx.navigation.disable_drawer_swipe_gesture",
                category = Categories.NAVIGATION,
                strings = settingStrings(
                    "piko_newx_disable_drawer_swipe_gesture_title",
                    summary = "piko_newx_disable_drawer_swipe_gesture_summary",
                ),
                order = 300,
                defaultValue = false,
            )

        execute {
            val colorsDescriptor =
                requireExactlyOne(
                    "NewX UnderlayDrawerColors.toString",
                    underlayDrawerColorsFingerprint.matchAllOrNull().orEmpty(),
                ) { it.originalClassDef.type }.originalClassDef.type
            val labelsDescriptor =
                requireExactlyOne(
                    "NewX UnderlayDrawerLabels.toString",
                    underlayDrawerLabelsFingerprint.matchAllOrNull().orEmpty(),
                ) { it.originalClassDef.type }.originalClassDef.type
            val drawerMethod =
                requireExactlyOne(
                    "NewX UnderlayDrawer composable",
                    underlayDrawerFingerprint(colorsDescriptor, labelsDescriptor).matchAllOrNull().orEmpty(),
                ) { it.originalMethod.toString() }.method

            val gesturesReg = drawerMethod.p0Register + 1
            if (drawerMethod.p0Register < 1) {
                throw PatchException("NewX UnderlayDrawer has no free scratch local before p0: $drawerMethod")
            }
            // Parameter 1 is the drawer's gesturesEnabled boolean; forcing it false when enabled
            // leaves programmatic open (avatar tap) and scrim/back dismiss intact.
            drawerMethod.insertHook(index = 0, relocateBranchTargets = false) {
                val scratchReg = 0
                constString(scratchReg, disableSwipe.id)
                invokeStatic(
                    methodReference("$SETTINGS_REGISTRY_DESCRIPTOR->getBooleanOrDefault(Ljava/lang/String;)Z"),
                    scratchReg,
                )
                moveResult(scratchReg, "Z")
                ifEqz(scratchReg, Target.Original)
                constInt(scratchReg, 0)
                move(gesturesReg, scratchReg, "Z")
            }

            // Default NewX accounts use Material3 ModalNavigationDrawer instead of UnderlayDrawer
            // (x_android_navigation_drawer_underlay_enabled=false), so gate gesturesEnabled there too.
            val m3HostMatch =
                requireExactlyOne(
                    "NewX Material3 ModalNavigationDrawer host",
                    modalNavigationDrawerHostFingerprint.matchAllOrNull().orEmpty(),
                ) { it.originalMethod.toString() }
            val m3HostMethod = m3HostMatch.method
            val m3Code = m3HostMethod.instructions.toList()
            val drawerCallIndex =
                requireExactlyOne(
                    "NewX Material3 ModalNavigationDrawer call in $m3HostMethod",
                    m3Code.indices.filter { idx ->
                        val ref = m3Code[idx].getReference<MethodReference>() ?: return@filter false
                        m3Code[idx].opcode in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE) &&
                            ref.definingClass.startsWith(MATERIAL3_PACKAGE_PREFIX) &&
                            ref.returnType == "V" &&
                            ref.isModalNavigationDrawerSignature()
                    },
                )
            val drawerCall = m3Code[drawerCallIndex]
            val drawerRef = drawerCall.getReference<MethodReference>()!!
            val drawerStateDescriptor = drawerRef.parameterTypes[2].toString()
            val drawerStateClass = classDefByOrNull(drawerStateDescriptor)
                ?: throw PatchException("Missing Material3 DrawerState class: $drawerStateDescriptor")
            val isOpenMethod =
                requireExactlyOne(
                    "Material3 DrawerState.isOpen() in $drawerStateDescriptor",
                    drawerStateClass.methods.filter { method ->
                        !AccessFlags.STATIC.isSet(method.accessFlags) &&
                            method.parameterTypes.isEmpty() &&
                            method.returnType == "Z"
                    },
                ) { it.name }
            val (drawerStateReg, m3GesturesReg) =
                if (drawerCall is RegisterRangeInstruction) {
                    (drawerCall.startRegister + 2) to (drawerCall.startRegister + 3)
                } else {
                    val regs = drawerCall.registersUsed
                    regs[2] to regs[3]
                }
            if (drawerStateReg > 15 || m3GesturesReg > 15) {
                throw PatchException(
                    "ModalNavigationDrawer registers exceed 4-bit limit (state=v$drawerStateReg, gestures=v$m3GesturesReg) in $m3HostMethod",
                )
            }
            val isOpenRef = methodReference("$drawerStateDescriptor->${isOpenMethod.name}()Z")
            val getBoolRef = methodReference("$SETTINGS_REGISTRY_DESCRIPTOR->getBooleanOrDefault(Ljava/lang/String;)Z")
            // Reuse gesturesReg as scratch: when the toggle is ON, allow drag gestures only while
            // the drawer is already open (swipe-left/scrim dismiss stays intact, swipe-right open is blocked).
            m3HostMethod.insertHook(index = drawerCallIndex, relocateBranchTargets = true) {
                ifEqz(m3GesturesReg, Target.Original)
                constString(m3GesturesReg, disableSwipe.id)
                invokeStatic(getBoolRef, m3GesturesReg)
                moveResult(m3GesturesReg, "Z")
                ifEqz(m3GesturesReg, Target.Local("keep_gestures_enabled"))
                invokeVirtual(isOpenRef, drawerStateReg)
                moveResult(m3GesturesReg, "Z")
                goto(Target.Original)
                label("keep_gestures_enabled")
                constInt(m3GesturesReg, 1)
            }
        }
    }
