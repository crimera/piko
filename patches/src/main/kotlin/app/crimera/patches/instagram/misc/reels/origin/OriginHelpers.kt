/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * Ported from HushGram (https://github.com/SysAdminDoc/HushGram).
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.crimera.patches.instagram.misc.reels.origin

import app.crimera.patches.instagram.utils.Constants.INTEGRATIONS_PACKAGE
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.util.logging.Logger

internal val patchLog: Logger = Logger.getLogger("app.crimera.patches.instagram.reels.origin")

internal const val REEL_ORIGIN = "$PATCHES_DESCRIPTOR/reels/ReelOrigin;"
internal const val REEL_ORIGIN_MEDIA = "$PATCHES_DESCRIPTOR/reels/ReelOriginMedia;"
internal const val MEDIA = "Lcom/instagram/feed/media/Media;"
private const val STRING = "Ljava/lang/String;"
private const val LIVE_TREE_CREATE =
    "Lcom/instagram/pando/livetree/LiveTreeJNI;->create(Ljava/lang/String;Ljava/lang/String;Lcom/instagram/pando/livetree/SupportedFieldsJNI;)Lcom/instagram/pando/livetree/LiveTreeJNI;"

internal const val OPEN_PROFILE_PAGE = "open_profile_page"
internal const val SHORT_DRAMA_PROFILE = "profile_short_drama"

internal fun Instruction.namedRegisters(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction ->
        listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is ThreeRegisterInstruction -> listOf(registerA, registerB, registerC)
    is TwoRegisterInstruction -> listOf(registerA, registerB)
    is OneRegisterInstruction -> listOf(registerA)
    else -> emptyList()
}

internal fun Method.localRegisterCount(): Int {
    val impl = implementation ?: throw PatchException("$definingClass->$name has no body")
    val self = if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    return impl.registerCount - self - parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
}

internal fun Method.jumpTargets(): Set<Int> {
    val impl = implementation ?: return emptySet()
    val code = impl.instructions.toList()
    val address = IntArray(code.size + 1)
    code.forEachIndexed { i, ins -> address[i + 1] = address[i] + ins.codeUnits }
    val addrToIdx = HashMap<Int, Int>(code.size)
    code.indices.forEach { addrToIdx[address[it]] = it }

    val targets = sortedSetOf<Int>()
    code.forEachIndexed { i, ins ->
        when (ins.opcode) {
            Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH -> {
                val payloadIdx = addrToIdx[address[i] + (ins as OffsetInstruction).codeOffset]
                val payload = payloadIdx?.let { code[it] as? SwitchPayload }
                payload?.switchElements?.forEach { elem ->
                    addrToIdx[address[i] + elem.offset]?.let { targets += it }
                }
            }
            Opcode.FILL_ARRAY_DATA -> {}
            else -> if (ins is OffsetInstruction) {
                addrToIdx[address[i] + ins.codeOffset]?.let { targets += it }
            }
        }
    }
    impl.tryBlocks.forEach { block ->
        block.exceptionHandlers.forEach { handler ->
            addrToIdx[handler.handlerCodeAddress]?.let { targets += it }
        }
    }
    return targets
}

internal fun Method.loadsDirectString(value: String): Boolean =
    implementation?.instructions?.any {
        (it.opcode == Opcode.CONST_STRING || it.opcode == Opcode.CONST_STRING_JUMBO) &&
            ((it as ReferenceInstruction).reference as StringReference).string == value
    } == true

internal fun BytecodePatchContext.classesLoadingString(value: String): List<ClassDef> {
    val holders = classDefByStrings(value).filter { !it.type.startsWith(INTEGRATIONS_PACKAGE) }
    val askers = holders.flatMap { holder ->
        holder.methods.mapNotNull { pool ->
            pool.numbersFor(value).takeIf { it.isNotEmpty() }?.let { pool to it }
        }
    }.flatMap { (pool, numbers) ->
        val number = numbers.singleOrNull()
        val candidates = if (number != null) {
            fun call() = methodCall(definingClass = pool.definingClass, name = pool.name)
            val before = classesMatching(Fingerprint(filters = listOf(literal(number.toLong()), call())))
            val after = classesMatching(Fingerprint(filters = listOf(call(), literal(number.toLong()))))
            (before + after).distinctBy { it.type }
        } else {
            classesMatching(Fingerprint(filters = listOf(methodCall(definingClass = pool.definingClass, name = pool.name))))
        }
        candidates.filter { !it.type.startsWith(INTEGRATIONS_PACKAGE) && it.methods.any { m -> m.asksPool(pool, numbers) } }
    }
    return (holders + askers).distinctBy { it.type }
}

internal fun BytecodePatchContext.loadsString(method: Method, value: String): Boolean {
    if (method.loadsDirectString(value)) return true
    val code = method.implementation?.instructions?.toList() ?: return false
    val holders = classDefByStrings(value)
    if (holders.isEmpty()) return false
    val poolMap = holders.flatMap { it.methods }.mapNotNull { pool ->
        pool.numbersFor(value).takeIf { it.isNotEmpty() }?.let { "${pool.definingClass}->${pool.name}" to it }
    }.toMap()
    if (poolMap.isEmpty()) return false
    return code.indices.any { i ->
        val ins = code[i]
        if (ins.opcode != Opcode.INVOKE_STATIC && ins.opcode != Opcode.INVOKE_STATIC_RANGE) return@any false
        val ref = (ins as ReferenceInstruction).reference as MethodReference
        val numbers = poolMap["${ref.definingClass}->${ref.name}"] ?: return@any false
        val argReg = ins.namedRegisters().singleOrNull() ?: return@any false
        val literal = (i - 1 downTo 0).firstNotNullOfOrNull { j ->
            val prev = code[j]
            if (prev.opcode.setsRegister() && prev.namedRegisters().firstOrNull() == argReg) {
                (prev as? NarrowLiteralInstruction)?.narrowLiteral
            } else null
        }
        literal != null && literal in numbers
    }
}

private fun Method.isStringPool(): Boolean =
    AccessFlags.STATIC.isSet(accessFlags) && returnType == STRING && parameterTypes.map(Any::toString) == listOf("I")

private fun Method.numbersFor(value: String): Set<Int> {
    if (!isStringPool()) return emptySet()
    val code = implementation?.instructions?.toList() ?: return emptySet()
    val address = IntArray(code.size + 1)
    code.forEachIndexed { i, ins -> address[i + 1] = address[i] + ins.codeUnits }
    val addrToIdx = HashMap<Int, Int>(code.size)
    code.indices.forEach { addrToIdx[address[it]] = it }
    val answered = HashSet<Int>()
    val numbers = HashSet<Int>()
    for (sw in code.indices) {
        if (code[sw].opcode != Opcode.PACKED_SWITCH && code[sw].opcode != Opcode.SPARSE_SWITCH) continue
        val payload = addrToIdx[address[sw] + (code[sw] as OffsetInstruction).codeOffset]?.let { code[it] as? SwitchPayload }
            ?: continue
        for (case in payload.switchElements) {
            val load = addrToIdx[address[sw] + case.offset]?.let { code[it] } ?: continue
            if ((load.opcode != Opcode.CONST_STRING && load.opcode != Opcode.CONST_STRING_JUMBO) || !answered.add(case.key)) continue
            if (((load as ReferenceInstruction).reference as StringReference).string == value) numbers += case.key
        }
    }
    return numbers
}

private fun Method.asksPool(pool: Method, numbers: Set<Int>): Boolean {
    val code = implementation?.instructions?.toList() ?: return false
    return code.indices.any { i ->
        val ins = code[i]
        if (ins.opcode != Opcode.INVOKE_STATIC && ins.opcode != Opcode.INVOKE_STATIC_RANGE) return@any false
        val ref = (ins as ReferenceInstruction).reference as MethodReference
        if (ref.definingClass != pool.definingClass || ref.name != pool.name) return@any false
        val argReg = ins.namedRegisters().singleOrNull() ?: return@any false
        val literal = (i - 1 downTo 0).firstNotNullOfOrNull { j ->
            val prev = code[j]
            if (prev.opcode.setsRegister() && prev.namedRegisters().firstOrNull() == argReg) {
                (prev as? NarrowLiteralInstruction)?.narrowLiteral
            } else null
        }
        literal != null && literal in numbers
    }
}

internal fun BytecodePatchContext.authorProfileOpeners(): List<Method> =
    classesLoadingString(SHORT_DRAMA_PROFILE).flatMap { it.methods }
        .filter { !it.isStringPool() && loadsString(it, SHORT_DRAMA_PROFILE) && loadsString(it, OPEN_PROFILE_PAGE) }

private fun Instruction.loadsLiteral(value: Int): Boolean =
    (opcode == Opcode.CONST || opcode == Opcode.CONST_16 || opcode == Opcode.CONST_HIGH16 || opcode == Opcode.CONST_4) &&
        (this as NarrowLiteralInstruction).narrowLiteral == value

internal fun BytecodePatchContext.pandoGetter(patch: String, type: String, field: String, returns: String): Method {
    val key = field.hashCode()
    val getters = classDefBy(type).methods.filter { method ->
        method.parameterTypes.isEmpty() && method.returnType == returns && !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.implementation?.instructions?.any { it.loadsLiteral(key) } == true
    }
    return getters.singleOrNull() ?: throw PatchException(
        "$patch: expected one getter on $type answering $returns for $field, found " +
            if (getters.isEmpty()) "none" else getters.joinToString { it.name },
    )
}

internal fun BytecodePatchContext.mediaIdGetter(): Method? {
    val media = classDefByOrNull(MEDIA) ?: return null
    fun gettable(method: Method) = method.parameterTypes.isEmpty() && method.returnType == STRING &&
        AccessFlags.PUBLIC.isSet(method.accessFlags) && !AccessFlags.STATIC.isSet(method.accessFlags)
    media.methods.filter { it.name == "getId" && gettable(it) }.let { if (it.isNotEmpty()) return it.singleOrNull() }
    val idFields = media.methods.filter { it.name == "<init>" }.mapNotNull { init ->
        val code = init.implementation?.instructions?.toList() ?: return@mapNotNull null
        val create = code.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == LIVE_TREE_CREATE }
        if (create < 0) return@mapNotNull null
        val id = (code[create] as? FiveRegisterInstruction)?.registerD ?: return@mapNotNull null
        code.drop(create + 1).firstOrNull { step ->
            step.opcode == Opcode.IPUT_OBJECT && (step as TwoRegisterInstruction).registerA == id &&
                ((step as ReferenceInstruction).reference as FieldReference).let { it.definingClass == MEDIA && it.type == STRING }
        }?.let { ((it as ReferenceInstruction).reference as FieldReference).name }
    }.toSet()
    val field = idFields.singleOrNull() ?: return null
    return media.methods.filter { method ->
        val code = method.implementation?.instructions?.filter { it.opcode != Opcode.NOP } ?: return@filter false
        gettable(method) && code.size == 2 && code[0].opcode == Opcode.IGET_OBJECT && code[1].opcode == Opcode.RETURN_OBJECT &&
            ((code[0] as ReferenceInstruction).reference as FieldReference).let { it.definingClass == MEDIA && it.name == field }
    }.singleOrNull()
}

private fun BytecodePatchContext.writeBridge(patch: String, name: String, call: String): () -> Unit {
    val stub = mutableClassDefBy(REEL_ORIGIN_MEDIA).methods.singleOrNull {
        it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;")
    } ?: throw PatchException("$patch: $REEL_ORIGIN_MEDIA has no static $name(Object)")
    return {
        if (stub.implementation!!.instructions.first().opcode != Opcode.CHECK_CAST) {
            stub.addInstructions(
                0,
                """
                    check-cast p0, $MEDIA
                    $call
                    move-result-object p0
                    return-object p0
                """,
            )
        }
    }
}

private fun virtual(getter: Method) = "invoke-virtual {p0}, ${getter.definingClass}->${getter.name}()${getter.returnType}"

internal fun BytecodePatchContext.mediaIdBridge(patch: String): () -> Unit {
    val mediaId = mediaIdGetter() ?: throw PatchException("$patch: $MEDIA has no id getter")
    return writeBridge(patch, "mediaId", virtual(mediaId))
}

internal fun BytecodePatchContext.mediaTypeBridge(patch: String): () -> Unit {
    val type = pandoGetter(patch, MEDIA, "media_type", "Ljava/lang/Integer;")
    return writeBridge(patch, "mediaType", virtual(type))
}

internal fun BytecodePatchContext.activeTrialBridge(patch: String): () -> Unit {
    val trial = pandoGetter(patch, MEDIA, "is_active_trial", "Ljava/lang/Boolean;")
    return writeBridge(patch, "activeTrial", virtual(trial))
}

private fun BytecodePatchContext.classesMatching(fingerprint: Fingerprint): List<ClassDef> =
    fingerprint.matchAllOrNull()?.map { it.classDef }?.filter { !it.type.startsWith(INTEGRATIONS_PACKAGE) }.orEmpty()
