package app.crimera.patches.newx.misc.navigation

import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.injectRead
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.numberOfParameterRegisters
import app.morphe.patcher.util.p0Register
import app.morphe.util.cloneMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val BACKGROUND_TIMESTAMP_PREF_KEY = "last_app_background_epoch_millis"
private const val WARM_RESET_LOG = "Resetting stack to the Home landing screen after a long background"
private const val COLD_RESET_LOG = "Resetting restored stack to the Home landing screen after app restart"

private object BackgroundTimestampStoreClinitFingerprint : Fingerprint(
    name = "<clinit>",
    parameters = emptyList(),
    returnType = "V",
    strings = listOf(BACKGROUND_TIMESTAMP_PREF_KEY),
)

private object WarmForegroundResetFingerprint : Fingerprint(
    strings = listOf(WARM_RESET_LOG),
)

private object ColdRestoreResetFingerprint : Fingerprint(
    strings = listOf(COLD_RESET_LOG),
)

private fun Method.listPredicateCalls(): Set<String> =
    implementation?.instructions?.mapNotNullTo(linkedSetOf()) { instruction ->
        when (instruction.opcode) {
            Opcode.INVOKE_VIRTUAL,
            Opcode.INVOKE_VIRTUAL_RANGE,
            Opcode.INVOKE_DIRECT,
            Opcode.INVOKE_DIRECT_RANGE,
            -> Unit
            else -> return@mapNotNullTo null
        }
        val ref = instruction.getReference<MethodReference>() ?: return@mapNotNullTo null
        if (ref.returnType != "Z") return@mapNotNullTo null
        if (ref.parameterTypes.map(CharSequence::toString) != listOf(LIST_DESCRIPTOR)) {
            return@mapNotNullTo null
        }
        "${ref.definingClass}->${ref.name}($LIST_DESCRIPTOR)Z"
    }.orEmpty()

@Suppress("unused")
val disableAutoReturnHomePatch =
    patch(
        name = "NewX: Disable auto-return to Home",
        description =
            "Prevents NewX from resetting open posts, media viewers, and other screens back to the Home timeline after being in the background.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        val disableAutoReturnHome =
            newXToggle(
                id = "newx.timeline.disable_auto_return_home",
                category = Categories.TIMELINE,
                strings = settingStrings("piko_newx_disable_auto_return_home_title"),
                order = 105,
                defaultValue = true,
            )

        execute {
            val timestampStoreType =
                requireExactlyOne(
                    "NewX background timestamp store <clinit>",
                    BackgroundTimestampStoreClinitFingerprint.matchAllOrNull().orEmpty(),
                ).originalClassDef.type

            val warmCaller =
                requireExactlyOne(
                    "NewX warm-foreground home-reset caller",
                    WarmForegroundResetFingerprint.matchAllOrNull().orEmpty(),
                ).originalMethod

            val coldCaller =
                requireExactlyOne(
                    "NewX cold-restore home-reset caller",
                    ColdRestoreResetFingerprint.matchAllOrNull().orEmpty(),
                ).originalMethod

            val sharedCalls = warmCaller.listPredicateCalls() intersect coldCaller.listPredicateCalls()
            val gateCandidates =
                sharedCalls.mapNotNull { signature ->
                    val ownerType = signature.substringBefore("->")
                    val methodName = signature.substringAfter("->").substringBefore("(")
                    val ownerClass = classDefByOrNull(ownerType) ?: return@mapNotNull null
                    if (ownerClass.instanceFields.none { it.type == timestampStoreType }) {
                        return@mapNotNull null
                    }
                    ownerClass.methods.singleOrNull { method ->
                        !AccessFlags.STATIC.isSet(method.accessFlags) &&
                            method.implementation != null &&
                            method.name == methodName &&
                            method.returnType == "Z" &&
                            method.parameterTypes.map(CharSequence::toString) == listOf(LIST_DESCRIPTOR)
                    }
                }

            val gateMethod =
                requireExactlyOne(
                    "NewX background home-reset gate",
                    gateCandidates,
                )

            val gateClass = mutableClassDefBy(gateMethod.definingClass)
            val originalTarget =
                requireExactlyOne(
                    "NewX mutable background home-reset gate",
                    gateClass.methods.filter { candidate ->
                        candidate.name == gateMethod.name &&
                            candidate.returnType == gateMethod.returnType &&
                            candidate.parameterTypes.map(CharSequence::toString) ==
                            gateMethod.parameterTypes.map(CharSequence::toString)
                    },
                )

            val implementation =
                originalTarget.implementation
                    ?: throw PatchException("NewX background home-reset gate has no implementation: $originalTarget")
            val locals = implementation.registerCount - originalTarget.numberOfParameterRegisters
            val target =
                if (locals < 1) {
                    originalTarget.cloneMutable(additionalRegisters = 1).also { widened ->
                        gateClass.methods.remove(originalTarget)
                        gateClass.methods.add(widened)
                    }
                } else {
                    originalTarget
                }

            val receiverRegister = target.p0Register
            val parameterRegisters =
                (receiverRegister until receiverRegister + target.numberOfParameterRegisters).toList()
            val read =
                disableAutoReturnHome.injectRead(
                    method = target,
                    index = 0,
                    excludedRegisters = parameterRegisters,
                    registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
                )
            target.insertHook(
                index = read.nextIndex,
                relocateBranchTargets = false,
            ) {
                ifEqz(read.register, Target.Original)
                constInt(read.register, 0)
                returnValue(read.register)
            }
        }
    }
