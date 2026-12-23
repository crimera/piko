package app.crimera.patches.newx.timeline

import app.crimera.patches.common.requireExactlyOne
import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.inlineactions.hasOnlyFallThroughInto
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.SETTINGS_REGISTRY_DESCRIPTOR
import app.crimera.patches.newx.utils.editDetachedMethod
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction22t
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val UNIT = "Lkotlin/Unit;"
private const val CONTINUATION = "Lkotlin/coroutines/Continuation;"
private const val OBJECT = "Ljava/lang/Object;"

private object BottomTabReselectionEventFingerprint : Fingerprint(
    definingClass = "Lcom/x/main/api/",
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(string("BottomTabReselectedEvent(tabType=")),
)

private object HomeBottomTabCollectorFingerprint : Fingerprint(
    definingClass = "Lcom/x/home/tabbed/",
    name = "emit",
    returnType = OBJECT,
    parameters = listOf(OBJECT, CONTINUATION),
    filters = listOf(fieldAccess(opcode = Opcode.SGET_OBJECT, name = "HOME")),
)

/** Drops only the Home collector's already-selected bottom-tab event. */
@Suppress("unused")
val disableHomeBottomTabRetapPatch = patch(
    name = "Keep your place on Home",
    description = "Tapping the selected Home tab no longer scrolls to the top. The top X logo still works.",
    default = false,
) {
    unsupportedOnMount(default = false)
    compatibleWith(
        Compatibility(
            name = "NewX",
            packageName = "com.twitter.android",
            apkFileType = ApkFileType.APKM,
            appIconColor = 0x000000,
            targets = listOf(AppTarget(version = "12.53.0-prod.01", minSdk = 32)),
        ),
    )
    category("NewX patches")

    val disableBottomHomeRetap = newXToggle(
        id = "newx.navigation.disable_bottom_home_retap",
        category = Categories.NAVIGATION,
        strings = settingStrings("piko_newx_disable_bottom_home_retap"),
        order = 10,
        defaultValue = true,
    )

    execute {
        val event = requireExactlyOne(
            "NewX bottom tab reselection event",
            BottomTabReselectionEventFingerprint.scopedMatchAll(),
        ).originalMethod.definingClass
        val unitSingleton = requireExactlyOne("Kotlin Unit singleton field", classDefBy(UNIT).fields.filter { field ->
            field.type == UNIT && AccessFlags.STATIC.isSet(field.accessFlags) && AccessFlags.FINAL.isSet(field.accessFlags)
        })
        val sites = HomeBottomTabCollectorFingerprint.scopedMatchAll().flatMap { candidate ->
            val m = candidate.method
            val instructions = m.instructions
            instructions.indices.mapNotNull { start ->
                val cast = instructions[start] as? OneRegisterInstruction ?: return@mapNotNull null
                if (cast.opcode != Opcode.CHECK_CAST ||
                    instructions[start].getReference<TypeReference>()?.type != event
                ) return@mapNotNull null
                val getter = instructions.getOrNull(start + 1) as? Instruction35c ?: return@mapNotNull null
                val reference = getter.getReference<MethodReference>() ?: return@mapNotNull null
                if (getter.opcode != Opcode.INVOKE_VIRTUAL || getter.registerCount != 1 ||
                    getter.registerC != cast.registerA || reference.definingClass != event ||
                    reference.parameterTypes.isNotEmpty()
                ) return@mapNotNull null
                val selected = instructions.getOrNull(start + 2) as? OneRegisterInstruction ?: return@mapNotNull null
                val home = instructions.getOrNull(start + 3) as? OneRegisterInstruction ?: return@mapNotNull null
                val homeField = instructions[start + 3].getReference<FieldReference>() ?: return@mapNotNull null
                if (selected.opcode != Opcode.MOVE_RESULT_OBJECT || home.opcode != Opcode.SGET_OBJECT ||
                    homeField.name != "HOME" || homeField.type != reference.returnType ||
                    homeField.definingClass != reference.returnType
                ) return@mapNotNull null
                val branchIndex = start + 4
                val branch = instructions.getOrNull(branchIndex) as? BuilderInstruction22t ?: return@mapNotNull null
                if (branch.opcode != Opcode.IF_NE ||
                    setOf(branch.registerA, branch.registerB) != setOf(selected.registerA, home.registerA)
                ) return@mapNotNull null
                val skipIndex = branch.target.location.index
                val skip = instructions.getOrNull(skipIndex) as? OneRegisterInstruction ?: return@mapNotNull null
                if (skip.opcode != Opcode.RETURN_OBJECT || skipIndex <= branchIndex + 1) return@mapNotNull null
                val unitLoads = (0 until start).filter { index ->
                    val instruction = instructions[index]
                    val ref = instruction.getReference<FieldReference>()
                    instruction.opcode == Opcode.SGET_OBJECT &&
                        (instruction as? OneRegisterInstruction)?.registerA == skip.registerA &&
                        ref?.definingClass == UNIT && ref.type == UNIT && ref.name == unitSingleton.name
                }
                val forwardsEvent = instructions.subList(branchIndex + 1, skipIndex).any { instruction ->
                    val forwarding = instruction.getReference<MethodReference>()
                    forwarding?.definingClass?.startsWith("Lkotlinx/coroutines/flow/") == true &&
                        forwarding.name == "emit" && forwarding.parameterTypes.map(CharSequence::toString) == listOf(OBJECT, CONTINUATION)
                }
                val hookIndex = branchIndex + 1
                val unitAtReturn = unitLoads.any { index ->
                    m.provesValueFromInstruction(index, skip.registerA, hookIndex, skip.registerA)
                }
                if (!unitAtReturn || !forwardsEvent || !m.hasOnlyFallThroughInto(hookIndex)) return@mapNotNull null
                HomeRetapSite(candidate.classDef, m, hookIndex, skip.registerA)
            }
        }
        val (owner, method, homePathIndex, unitRegister) =
            requireExactlyOne("NewX bottom Home reselection forwarding", sites)
        // Resolve the whole selected-Home route first, then commit one edit for read and decision.
        owner.editDetachedMethod(method) { draft ->
            draft.insertHook(
                index = homePathIndex,
                excludedRegisters = listOf(unitRegister),
                relocateBranchTargets = false,
            ) {
                val selected = scratchRegister(RegisterLimit.BYTE)
                constString(selected, disableBottomHomeRetap.id)
                invokeStatic(methodReference("$SETTINGS_REGISTRY_DESCRIPTOR->getBooleanOrDefault(Ljava/lang/String;)Z"), selected)
                moveResult(selected, "Z")
                // The original comparison ruled out non-Home events and the original continuation stays intact.
                ifEqz(selected, Target.Original)
                returnObject(unitRegister)
            }
        }
    }
}

private data class HomeRetapSite(
    val owner: MutableClass,
    val method: MutableMethod,
    val hookIndex: Int,
    val unitRegister: Int,
)
