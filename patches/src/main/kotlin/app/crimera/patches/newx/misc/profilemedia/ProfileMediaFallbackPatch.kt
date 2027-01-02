package app.crimera.patches.newx.misc.profilemedia

import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.misc.inlineactions.parameterRegister
import app.crimera.patches.newx.models.replaceBridge
import app.crimera.patches.newx.timeline.newXShowSensitiveMediaPatch
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXTENSION_PACKAGE
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val FALLBACK = "$EXTENSION_PACKAGE/misc/profilemedia/ProfileMediaFallback;"
private const val REF = "Ljava/lang/Object;"
private const val URT = "Lcom/x/repositories/urt/"

private fun profileModels(): Map<String, String> {
    val markers = listOf("Photos", "Videos", "Media").associateBy {
        "UserProfile${it}TimelineQuery(rest_id="
    } + ("TimelineTimelineFragment(id=" to "timeline")
    val hits = mutableMapOf<String, MutableSet<String>>()
    classDefForEach { owner ->
        if (owner.type.startsWith("Lcom/x/android/main/")) {
            for (method in owner.methods) {
                if (method.name != "toString") continue
                for (insn in method.implementation?.instructions ?: continue) {
                    val role = markers[insn.getReference<StringReference>()?.string] ?: continue
                    hits.getOrPut(role) { mutableSetOf() }.add(owner.type)
                }
            }
        }
    }
    return markers.values.associateWith { requireExactlyOne(it, hits[it].orEmpty().toList()) }
}

@Suppress("unused")
val profileMediaFallbackPatch = patch(
    name = "NewX: Profile media fallback",
    description = "Uses profile posts to fill empty media tabs when Show sensitive media is enabled.",
    default = false,
) {
    unsupportedOnMount(default = false)
    compatibleWith(COMPATIBILITY_NEW_X)
    category("NewX patches")
    dependsOn(newXShowSensitiveMediaPatch)

    execute {
        val models = profileModels()
        val fragment = models.getValue("timeline")
        val queries = models.values.toSet() - fragment
        val factories = mutableMapOf<String, MutableSet<String>>()
        val repositories = mutableSetOf<String>()
        fun isMapper(ref: MethodReference) = ref.returnType == fragment &&
            ref.parameterTypes.singleOrNull()?.toString()?.startsWith("Lcom/apollographql/apollo/api/") == true

        classDefForEach { owner ->
            if (owner.type.startsWith("Lcom/x/repositories/")) {
                for (method in owner.methods) {
                    if (method.name != "invoke" && !owner.type.startsWith(URT)) continue
                    for (insn in method.implementation?.instructions ?: continue) {
                        val ref = insn.getReference<MethodReference>() ?: continue
                        if (method.name == "invoke" && ref.name == "<init>" && ref.definingClass in queries) {
                            factories.getOrPut(ref.definingClass) { mutableSetOf() }.add(owner.type)
                        }
                        if (insn.opcode == Opcode.INVOKE_INTERFACE && isMapper(ref)) repositories.add(owner.type)
                    }
                }
            }
        }

        // R8 can merge the Photos and Videos lambdas into the same Function2.
        for (factory in queries.map { requireExactlyOne(it, factories[it].orEmpty().toList()) }.distinct()) {
            val invoke = requireExactlyOne("Media factory $factory", mutableClassDefBy(factory).methods.filter {
                it.name == "invoke" && it.parameterTypes.size == 2
            })
            val first = invoke.parameterRegister(0)
            invoke.insertHook(0, relocateBranchTargets = false) {
                val query = scratchRegister()
                invokeStatic(methodReference("$FALLBACK->olderQuery($REF$REF$REF)$REF"), first - 1, first, first + 1)
                moveResult(query, REF)
                ifEqz(query, Target.Original)
                returnObject(query)
            }
        }

        val owner = mutableClassDefBy(requireExactlyOne("Timeline repository", repositories.toList()))
        val (method, index) = requireExactlyOne("Timeline mapper", owner.methods.flatMap { method ->
            method.implementation?.instructions?.mapIndexedNotNull { index, insn ->
                if (insn.opcode == Opcode.INVOKE_INTERFACE &&
                    insn.getReference<MethodReference>()?.let(::isMapper) == true
                ) method to index else null
            }.orEmpty()
        })
        val database = requireExactlyOne("Account database", owner.fields.filter {
            it.type.startsWith("Lcom/x/database/core/api/")
        })
        val directionType = method.parameterTypes.single { it.startsWith("Lcom/x/models/timelines/") &&
            !it.startsWith("Lcom/x/models/timelines/items/") }
        val rowType = method.parameterTypes.single { it.startsWith("Lcom/x/models/timelines/items/") }
        val refresh = requireExactlyOne("Timeline refresh", owner.methods.filter {
            it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) ==
                listOf(directionType.toString(), rowType.toString())
        })
        val bridge = mutableClassDefBy(FALLBACK)
        for ((name, value) in mapOf("databaseField" to database.name, "refreshMethod" to refresh.name)) {
            bridge.replaceBridge(name, "", "Ljava/lang/String;", minLocals = 1) {
                constString(0, value)
                returnObject(0)
            }
        }

        val code = method.instructions.toList()
        val call = code[index] as FiveRegisterInstruction
        val mapperType = code[index].getReference<MethodReference>()!!.definingClass
        val load = code.take(index).takeLast(6).last {
            it.opcode == Opcode.IGET_OBJECT && it.getReference<FieldReference>()?.type == mapperType
        } as TwoRegisterInstruction
        val receiver = load.registerB
        val data = call.registerD
        val mapper = call.registerC
        check(load.registerA == mapper && code[index + 1].opcode == Opcode.MOVE_RESULT_OBJECT)
        val result = (code[index + 1] as OneRegisterInstruction).registerA
        check(result != data && result != receiver)

        // Older builds inline the mapping in a coroutine and spill the direction before suspension.
        val direction = if (method.parameterTypes.first().startsWith("Lcom/apollographql/")) {
            method.parameterRegister(method.parameterTypes.indexOf(directionType))
        } else {
            val spill = code.drop(index).first {
                it.opcode == Opcode.IPUT_OBJECT && it.getReference<FieldReference>()?.type == directionType.toString()
            } as TwoRegisterInstruction
            spill.registerA
        }
        method.insertHook(index + 2, relocateBranchTargets = false) {
            var mode = scratchRegister()
            while (mode == data || mode == receiver || mode == result) mode = scratchRegister()
            move(mode, direction, REF)
            invokeStatic(methodReference("$FALLBACK->apply($REF$REF$REF$REF)$REF"), receiver, data, result, mode)
            moveResult(result, REF)
            checkCast(result, fragment)
        }
        method.insertHook(index, relocateBranchTargets = false) {
            invokeStatic(methodReference("$FALLBACK->mapper($REF$REF)$REF"), data, mapper)
            moveResult(mapper, REF)
            checkCast(mapper, mapperType)
        }
    }
}
