package app.crimera.patches.newx.models

import app.crimera.bytecode.Block
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.OBJECT_MOVE_OPCODES
import app.crimera.patches.newx.misc.inlineactions.destinationRegisterOrNull
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.semantic.ModelFieldAccessor as SharedModelFieldAccessor
import app.crimera.patches.common.semantic.fieldForBooleanToStringLabel as sharedFieldForBooleanToStringLabel
import app.crimera.patches.common.semantic.fieldForToStringLabel as sharedFieldForToStringLabel
import app.crimera.patches.common.semantic.patchBooleanAccessorGetter as sharedPatchBooleanAccessorGetter
import app.crimera.patches.common.semantic.patchBridge as sharedPatchBridge
import app.crimera.patches.common.semantic.patchObjectAccessorGetter as sharedPatchObjectAccessorGetter
import app.crimera.patches.common.semantic.patchWideAccessorGetter as sharedPatchWideAccessorGetter
import app.crimera.patches.common.semantic.readModelAccessor as sharedReadModelAccessor
import app.crimera.patches.common.semantic.requireBridge as sharedRequireBridge
import app.crimera.patches.common.semantic.requirePublicFields as sharedRequirePublicFields
import app.crimera.patches.common.semantic.requireSingle as sharedRequireSingle
import app.crimera.patches.common.semantic.requireSingleInstanceField as sharedRequireSingleInstanceField
import app.crimera.patches.common.semantic.resolveCurrentMethod as sharedResolveCurrentMethod
import app.crimera.patches.common.semantic.resolveFieldAccessor as sharedResolveFieldAccessor
import app.crimera.patches.common.semantic.resolveMutableMethodOwner as sharedResolveMutableMethodOwner
import app.crimera.patches.newx.utils.Constants.SETTINGS_REGISTRY_DESCRIPTOR
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.Match
import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.util.cloneMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val NEWX_ICON_TO_STRING_PREFIX = "Icon(drawableRes="

private object NewXIconModelFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(string(NEWX_ICON_TO_STRING_PREFIX)),
)

/**
 * Resolves the obfuscated NewX `Icon(drawableRes=..., autoMirror=...)` data class descriptor
 * semantically from its `toString()` contract instead of hardcoding `Lcom/x/icons/b;` or
 * filtering by the `Lcom/x/icons/` package prefix.
 */
internal fun resolveNewXIconDescriptor(): String =
    NewXIconModelFingerprint.requireSingle("Icon model toString").originalClassDef.type

internal typealias ModelFieldAccessor = SharedModelFieldAccessor

internal fun Fingerprint.requireSingle(target: String): Match =
    this.sharedRequireSingle("NewX $target")

private inline fun <T> withNewXDiagnostic(block: () -> T): T {
    try {
        return block()
    } catch (exception: PatchException) {
        val detail = exception.message?.takeIf { it.isNotBlank() } ?: "semantic resolution failed"
        if (detail.startsWith("NewX ")) throw exception
        throw PatchException("NewX $detail", exception)
    }
}

internal fun Match.fieldForToStringLabel(label: String): FieldReference =
    withNewXDiagnostic { this.sharedFieldForToStringLabel(label) }

internal fun Method.fieldForToStringLabel(label: String): FieldReference =
    withNewXDiagnostic { this.sharedFieldForToStringLabel(label) }

internal fun Match.fieldForBooleanToStringLabel(label: String): FieldReference =
    withNewXDiagnostic { this.sharedFieldForBooleanToStringLabel(label) }

internal fun ClassDef.requireSingleInstanceField(
    type: String,
    semanticName: String,
): FieldReference =
    withNewXDiagnostic { this.sharedRequireSingleInstanceField(type, semanticName) }

internal fun MutableClass.requirePublicFields(fields: List<FieldReference>) =
    withNewXDiagnostic { this.sharedRequirePublicFields(fields) }

internal fun MutableClass.resolveFieldAccessor(
    field: FieldReference,
    semanticName: String,
): ModelFieldAccessor =
    withNewXDiagnostic { this.sharedResolveFieldAccessor(field, semanticName) }

internal fun Block.readModelAccessor(
    accessor: ModelFieldAccessor,
    receiver: Int,
    destination: Int = receiver,
) = withNewXDiagnostic {
    this.sharedReadModelAccessor(accessor, receiver, destination)
}

internal fun MutableClass.patchObjectAccessorGetter(
    name: String,
    ownerDescriptor: String,
    accessor: ModelFieldAccessor,
    returnType: String = OBJECT_DESCRIPTOR,
) = withNewXDiagnostic {
    this.sharedPatchObjectAccessorGetter(name, ownerDescriptor, accessor, returnType)
}

internal fun MutableClass.patchBooleanAccessorGetter(
    name: String,
    ownerDescriptor: String,
    accessor: ModelFieldAccessor,
) = withNewXDiagnostic {
    this.sharedPatchBooleanAccessorGetter(name, ownerDescriptor, accessor)
}

internal fun MutableClass.patchWideAccessorGetter(
    name: String,
    ownerDescriptor: String,
    accessor: ModelFieldAccessor,
) = withNewXDiagnostic {
    this.sharedPatchWideAccessorGetter(name, ownerDescriptor, accessor)
}

internal fun MutableClass.requireBridge(
    name: String,
    parameters: String,
    returnType: String,
): MutableMethod =
    withNewXDiagnostic { this.sharedRequireBridge(name, parameters, returnType) }

internal fun MutableMethod.patchBridge(block: Block.() -> Unit) =
    withNewXDiagnostic { this.sharedPatchBridge(block) }

internal fun MethodReference.resolveCurrentMethod(label: String): Method =
    withNewXDiagnostic { this.sharedResolveCurrentMethod(label) }

internal fun MethodReference.resolveMutableMethodOwner(label: String): Pair<MutableClass, MutableMethod> =
    withNewXDiagnostic { this.sharedResolveMutableMethodOwner(label) }

internal fun MethodReference.toSmaliDescriptor(): String =
    "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

internal fun MutableClass.patchInstanceOfBridge(
    name: String,
    targetDescriptor: String,
) {
    val bridge = requireBridge(name, OBJECT_DESCRIPTOR, "Z")
    bridge.patchBridge {
        val receiver = bridge.p0Register
        instanceOf(receiver, receiver, targetDescriptor)
        returnValue(receiver)
    }
}

internal fun MutableClass.replaceBridge(
    name: String,
    parameters: String,
    returnType: String,
    minLocals: Int = 0,
    additionalRegisters: Int = 0,
    clearBody: Boolean = true,
    block: Block.(MutableMethod) -> Unit,
): MutableMethod {
    val original = requireBridge(name, parameters, returnType)
    val impl = original.implementation
        ?: throw PatchException("NewX bridge $type->$name($parameters)$returnType has no implementation")
    val paramWords = parseDescriptorParameters(parameters).sumOf { if (it == "J" || it == "D") 2 else 1 }
    val currentLocals = impl.registerCount - paramWords
    val growBy = maxOf(additionalRegisters, minLocals - currentLocals, 0)
    val target: MutableMethod = if (growBy > 0) {
        original.cloneMutable(additionalRegisters = growBy).also { grown ->
            methods.remove(original)
            methods.add(grown)
        }
    } else {
        original
    }
    if (clearBody) {
        val mutableImpl = target.implementation
            ?: throw PatchException("NewX bridge $type->$name($parameters)$returnType has no implementation")
        for (i in mutableImpl.instructions.lastIndex downTo 0) {
            mutableImpl.removeInstruction(i)
        }
    }
    target.insertHook(index = 0, relocateBranchTargets = false) { block(target) }
    return target
}

private fun parseDescriptorParameters(parameters: String): List<String> {
    val result = mutableListOf<String>()
    var i = 0
    while (i < parameters.length) {
        val start = i
        while (parameters[i] == '[') i++
        if (parameters[i] == 'L') {
            i = parameters.indexOf(';', i) + 1
        } else {
            i++
        }
        result += parameters.substring(start, i)
    }
    return result
}

internal fun MutableClass.clearFieldsInConstructorWhenEnabled(
    settingId: String,
    fields: List<FieldReference>,
    label: String,
) {
    fields.forEach { field ->
        if (!field.type.startsWith("L") && field.type != "Z") {
            throw PatchException("Expected object or boolean field for $label, got $field")
        }
    }
    val constructor = requireExactlyOne(
        "$label constructor",
        methods.filter { method ->
            if (method.name != "<init>") return@filter false
            val insns = method.implementation?.instructions.orEmpty()
            fields.all { field ->
                val expectedOpcode = if (field.type == "Z") Opcode.IPUT_BOOLEAN else Opcode.IPUT_OBJECT
                insns.any {
                    it.opcode == expectedOpcode &&
                        it.getReference<FieldReference>()?.toString() == field.toString()
                }
            }
        },
    ) { it.toString() }
    val impl = constructor.implementation
        ?: throw PatchException("$label constructor has no implementation: $constructor")
    if (impl.registerCount < 2) {
        throw PatchException("$label constructor needs at least 2 registers: ${impl.registerCount}")
    }
    val thisRegister = constructor.p0Register
    val constructorInstructions = constructor.instructions.toList()
    if (constructorInstructions.any { insn ->
            val dst = insn.destinationRegisterOrNull() ?: return@any false
            dst == thisRegister || (insn.opcode.setsWideRegister() && dst + 1 == thisRegister)
        }
    ) {
        throw PatchException("$label constructor overwrites receiver register v$thisRegister: $constructor")
    }
    val returnIndices = constructorInstructions.indices
        .filter { constructorInstructions[it].opcode == Opcode.RETURN_VOID }
        .sortedDescending()
    if (returnIndices.isEmpty()) {
        throw PatchException("$label constructor has no return-void instruction: $constructor")
    }
    val receiverReg = if (thisRegister <= 15) thisRegister else 0
    val scratchReg = if (thisRegister <= 15) (if (thisRegister == 0) 1 else 0) else 1
    returnIndices.forEach { returnIndex ->
        constructor.insertHook(index = returnIndex, relocateBranchTargets = true) {
            constString(scratchReg, settingId)
            invokeStatic(
                methodReference("$SETTINGS_REGISTRY_DESCRIPTOR->getBooleanOrDefault(Ljava/lang/String;)Z"),
                scratchReg,
            )
            moveResult(scratchReg, "Z")
            ifEqz(scratchReg, Target.Original)
            if (thisRegister > 15) move(receiverReg, thisRegister, type)
            constInt(scratchReg, 0)
            fields.forEach { field -> iput(scratchReg, receiverReg, field) }
        }
    }
}

private const val STRING_BUILDER_DESCRIPTOR = "Ljava/lang/StringBuilder;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private val BOXING_OWNERS = setOf(
    "Ljava/lang/String;",
    "Ljava/lang/Boolean;",
    "Ljava/lang/Byte;",
    "Ljava/lang/Short;",
    "Ljava/lang/Character;",
    "Ljava/lang/Integer;",
    "Ljava/lang/Long;",
    "Ljava/lang/Float;",
    "Ljava/lang/Double;",
    "Ljava/lang/Object;",
    "Ljava/util/Arrays;",
    "Ljava/util/Objects;",
)
private val TO_STRING_IGET_OPCODES = setOf(
    Opcode.IGET, Opcode.IGET_WIDE, Opcode.IGET_OBJECT,
    Opcode.IGET_BOOLEAN, Opcode.IGET_BYTE, Opcode.IGET_CHAR, Opcode.IGET_SHORT,
)
private val TO_STRING_MOVE_OPCODES = OBJECT_MOVE_OPCODES + setOf(
    Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16,
    Opcode.MOVE_WIDE, Opcode.MOVE_WIDE_FROM16, Opcode.MOVE_WIDE_16,
)
private val TO_STRING_STATIC_INVOKES = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)
private val TO_STRING_VIRTUAL_INVOKES = setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE)
private val TO_STRING_DIRECT_INVOKES = setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE)

private sealed interface ToStringEvent {
    data class Str(val value: String) : ToStringEvent
    data class Field(val ref: FieldReference) : ToStringEvent
    data object Opaque : ToStringEvent
}

private sealed interface ToStringVal {
    data object This : ToStringVal
    data object Unknown : ToStringVal
    data class Str(val value: String) : ToStringVal
    data class Field(val ref: FieldReference) : ToStringVal
    data class Builder(val events: MutableList<ToStringEvent>) : ToStringVal
    data class Returned(val events: List<ToStringEvent>) : ToStringVal
}

/**
 * Builds a package-agnostic, field-order-agnostic `toString()` fingerprint for a Kotlin data class.
 *
 * Anchors on `"$className("` (never `"$className(firstField="`, which breaks whenever upstream
 * prepends a field) and verifies that every [requiredFieldNames] entry resolves in `toString()`
 * whether it is first (`"($field="`) or subsequent (`", $field="`), including R8-outlined helpers.
 */
internal fun toStringModelFingerprint(
    className: String,
    vararg requiredFieldNames: String,
): Fingerprint =
    Fingerprint(
        name = "toString",
        returnType = STRING_DESCRIPTOR,
        parameters = emptyList(),
        filters = listOf(string("$className(", comparison = StringComparisonType.STARTS_WITH)),
        custom = { method, _ ->
            requiredFieldNames.all { fieldName ->
                method.fieldForOutlinedToStringFieldOrNull(fieldName) != null
            }
        },
    )

/**
 * Resolves the model field named [fieldName] in a straight-line `toString()`, accepting either
 * first-field (`"ClassName($fieldName="`) or subsequent-field (`", $fieldName="`) labels and
 * unrolling R8-outlined static `StringBuilder` helpers in call order.
 */
internal fun Method.fieldForOutlinedToStringField(fieldName: String): FieldReference =
    fieldForOutlinedToStringFieldOrNull(fieldName)
        ?: throw PatchException("NewX toString field '$fieldName' was not found in $this")

internal fun Method.fieldForOutlinedToStringFieldOrNull(fieldName: String): FieldReference? =
    resolveOutlinedToStringField(
        targetDescription = "field '$fieldName'",
        targetSubstring = "$fieldName=",
    ) { value ->
        value == ", $fieldName=" || value.endsWith("($fieldName=")
    }

/**
 * Resolves the model field immediately following [label] in a straight-line `toString()`,
 * unrolling R8-outlined static `StringBuilder` helpers in call order.
 */
internal fun Method.fieldForOutlinedToStringLabel(label: String): FieldReference =
    fieldForOutlinedToStringLabelOrNull(label)
        ?: throw PatchException("NewX toString label '$label' was not found in $this")

internal fun Method.fieldForOutlinedToStringLabelOrNull(label: String): FieldReference? =
    resolveOutlinedToStringField(
        targetDescription = "label '$label'",
        targetSubstring = label,
    ) { value -> value == label }

private fun Method.resolveOutlinedToStringField(
    targetDescription: String,
    targetSubstring: String,
    matchesLabel: (String) -> Boolean,
): FieldReference? {
    val impl = implementation ?: throw PatchException("NewX toString has no implementation: $this")
    val startRegs = arrayOfNulls<ToStringVal>(impl.registerCount)
    startRegs[p0Register] = ToStringVal.This
    val builders = mutableListOf<ToStringVal.Builder>()
    val result = unrollToStringMethod(this, definingClass, startRegs, builders, targetLabel = targetSubstring, depth = 0)
    val stream = when {
        result is ToStringVal.Returned && result.events.isNotEmpty() -> result.events
        result is ToStringVal.Builder -> result.events
        builders.size == 1 -> builders.single().events
        else -> builders.flatMap(ToStringVal.Builder::events)
    }
    val matches = stream.indices.filter { i ->
        val event = stream[i]
        event is ToStringEvent.Str && matchesLabel(event.value)
    }
    if (matches.isEmpty()) return null
    val labelPos = requireExactlyOne("NewX toString $targetDescription in $this", matches)
    val next = stream.getOrNull(labelPos + 1)
    return (next as? ToStringEvent.Field)?.ref
        ?: throw PatchException(
            "NewX toString $targetDescription in $this is not followed by a model field (next=$next)",
        )
}

private fun unrollToStringMethod(
    method: Method,
    rootOwner: String,
    initialRegs: Array<ToStringVal?>,
    builders: MutableList<ToStringVal.Builder>,
    targetLabel: String,
    depth: Int,
): ToStringVal {
    if (depth > 4) return ToStringVal.Unknown
    val impl = method.implementation
        ?: throw PatchException("NewX toString method has no implementation: $method")
    val code = impl.instructions.toList()
    if (code.any { it is OffsetInstruction } || impl.tryBlocks.isNotEmpty()) {
        throw PatchException("NewX toString label proof requires a straight-line body: $method")
    }
    val regs = Array<ToStringVal>(impl.registerCount) { initialRegs.getOrNull(it) ?: ToStringVal.Unknown }
    var pendingResult: ToStringVal = ToStringVal.Unknown
    var returnValue: ToStringVal = ToStringVal.Unknown

    fun eventsOf(value: ToStringVal): List<ToStringEvent> = when (value) {
        is ToStringVal.Str -> listOf(ToStringEvent.Str(value.value))
        is ToStringVal.Field -> listOf(ToStringEvent.Field(value.ref))
        is ToStringVal.Returned -> value.events
        is ToStringVal.Builder -> value.events.toList()
        else -> listOf(ToStringEvent.Opaque)
    }

    fun appendVal(builder: ToStringVal.Builder, value: ToStringVal) {
        builder.events += eventsOf(value)
    }

    for (insn in code) {
        val op = insn.opcode
        when {
            op == Opcode.CONST_STRING || op == Opcode.CONST_STRING_JUMBO -> {
                val dst = (insn as OneRegisterInstruction).registerA
                val str = insn.getReference<StringReference>()?.string
                regs[dst] = if (str != null) ToStringVal.Str(str) else ToStringVal.Unknown
                pendingResult = ToStringVal.Unknown
            }
            op in TO_STRING_IGET_OPCODES -> {
                val two = insn as TwoRegisterInstruction
                val field = insn.getReference<FieldReference>()
                val obj = regs[two.registerB]
                regs[two.registerA] = if (obj === ToStringVal.This && field != null && field.definingClass == rootOwner) {
                    ToStringVal.Field(field)
                } else {
                    ToStringVal.Unknown
                }
                if (op.setsWideRegister() && two.registerA + 1 < regs.size) regs[two.registerA + 1] = ToStringVal.Unknown
                pendingResult = ToStringVal.Unknown
            }
            op in TO_STRING_MOVE_OPCODES -> {
                val two = insn as TwoRegisterInstruction
                regs[two.registerA] = regs[two.registerB]
                if (op.setsWideRegister() && two.registerA + 1 < regs.size) {
                    regs[two.registerA + 1] = ToStringVal.Unknown
                }
                pendingResult = ToStringVal.Unknown
            }
            op == Opcode.CHECK_CAST -> pendingResult = ToStringVal.Unknown
            op == Opcode.NEW_INSTANCE -> {
                val dst = (insn as OneRegisterInstruction).registerA
                val type = insn.getReference<TypeReference>()?.type
                regs[dst] = if (type == STRING_BUILDER_DESCRIPTOR) {
                    ToStringVal.Builder(mutableListOf()).also(builders::add)
                } else {
                    ToStringVal.Unknown
                }
                pendingResult = ToStringVal.Unknown
            }
            op == Opcode.MOVE_RESULT || op == Opcode.MOVE_RESULT_OBJECT || op == Opcode.MOVE_RESULT_WIDE -> {
                val dst = (insn as OneRegisterInstruction).registerA
                regs[dst] = pendingResult
                if (op == Opcode.MOVE_RESULT_WIDE && dst + 1 < regs.size) regs[dst + 1] = ToStringVal.Unknown
                pendingResult = ToStringVal.Unknown
            }
            op in TO_STRING_DIRECT_INVOKES -> {
                val ref = insn.getReference<MethodReference>()
                val used = insn.registersUsed
                if (ref != null && ref.definingClass == STRING_BUILDER_DESCRIPTOR && ref.name == "<init>" && used.size >= 2) {
                    val recv = regs.getOrNull(used[0])
                    if (recv is ToStringVal.Builder && ref.parameterTypes.singleOrNull()?.toString() == STRING_DESCRIPTOR) {
                        appendVal(recv, regs.getOrNull(used[1]) ?: ToStringVal.Unknown)
                    }
                }
                pendingResult = ToStringVal.Unknown
            }
            op in TO_STRING_VIRTUAL_INVOKES -> {
                val ref = insn.getReference<MethodReference>()
                val used = insn.registersUsed
                pendingResult = ToStringVal.Unknown
                if (ref != null && used.isNotEmpty()) {
                    val recv = regs.getOrNull(used[0])
                    if (ref.definingClass == STRING_BUILDER_DESCRIPTOR && ref.name == "append" && recv is ToStringVal.Builder) {
                        if (used.size >= 2) appendVal(recv, regs.getOrNull(used[1]) ?: ToStringVal.Unknown)
                        pendingResult = recv
                    } else if (ref.definingClass == STRING_BUILDER_DESCRIPTOR && ref.name == "toString" && recv is ToStringVal.Builder) {
                        pendingResult = ToStringVal.Returned(recv.events.toList())
                    } else if (ref.definingClass == STRING_DESCRIPTOR && ref.name == "concat" &&
                        ref.returnType == STRING_DESCRIPTOR &&
                        ref.parameterTypes.singleOrNull()?.toString() == STRING_DESCRIPTOR &&
                        used.size >= 2
                    ) {
                        pendingResult = ToStringVal.Returned(
                            eventsOf(recv ?: ToStringVal.Unknown) +
                                eventsOf(regs.getOrNull(used[1]) ?: ToStringVal.Unknown),
                        )
                    } else if (ref.name == "toString" && ref.parameterTypes.isEmpty() && recv is ToStringVal.Field) {
                        pendingResult = recv
                    }
                }
            }
            op in TO_STRING_STATIC_INVOKES -> {
                val ref = insn.getReference<MethodReference>()
                val used = insn.registersUsed
                pendingResult = ToStringVal.Unknown
                if (ref != null) {
                    val argValues = mutableListOf<ToStringVal>()
                    var word = 0
                    for (param in ref.parameterTypes) {
                        argValues += used.getOrNull(word)?.let { regs.getOrNull(it) } ?: ToStringVal.Unknown
                        word += if (param.toString() == "J" || param.toString() == "D") 2 else 1
                    }
                    when {
                        ref.definingClass in BOXING_OWNERS &&
                            (ref.name == "valueOf" || ref.name == "toString") &&
                            argValues.size == 1 -> pendingResult = argValues[0]
                        ref.definingClass !in BOXING_OWNERS &&
                            (ref.returnType == STRING_DESCRIPTOR ||
                                ref.returnType == STRING_BUILDER_DESCRIPTOR ||
                                ref.parameterTypes.any { it.toString() == STRING_BUILDER_DESCRIPTOR }) -> {
                            val callee = classDefByOrNull(ref.definingClass)?.methods?.firstOrNull { m ->
                                m.name == ref.name && m.returnType == ref.returnType &&
                                    m.parameterTypes.map(CharSequence::toString) ==
                                    ref.parameterTypes.map(CharSequence::toString)
                            }
                            if (callee != null && AccessFlags.STATIC.isSet(callee.accessFlags) && callee.implementation != null) {
                                val calleeImpl = callee.implementation!!
                                val calleeCode = calleeImpl.instructions.toList()
                                val calleeHasTargetLabel = calleeCode.any {
                                    (it.opcode == Opcode.CONST_STRING || it.opcode == Opcode.CONST_STRING_JUMBO) &&
                                        it.getReference<StringReference>()?.string?.contains(targetLabel) == true
                                }
                                val isStraightLine =
                                    calleeCode.none { it is OffsetInstruction } && calleeImpl.tryBlocks.isEmpty()
                                when {
                                    argValues.size == 1 &&
                                        argValues[0] is ToStringVal.Field &&
                                        ref.returnType == STRING_DESCRIPTOR &&
                                        !calleeHasTargetLabel -> {
                                        pendingResult = argValues[0]
                                    }
                                    !isStraightLine && !calleeHasTargetLabel -> {
                                        pendingResult = (argValues.singleOrNull() as? ToStringVal.Field)
                                            ?: ToStringVal.Unknown
                                    }
                                    else -> {
                                        val calleeRegs = arrayOfNulls<ToStringVal>(calleeImpl.registerCount)
                                        val paramStart = calleeImpl.registerCount - ref.parameterTypes.sumOf {
                                            if (it.toString() == "J" || it.toString() == "D") 2 else 1
                                        }
                                        var slot = paramStart
                                        ref.parameterTypes.forEachIndexed { idx, param ->
                                            if (slot in calleeRegs.indices) calleeRegs[slot] = argValues[idx]
                                            slot += if (param.toString() == "J" || param.toString() == "D") 2 else 1
                                        }
                                        pendingResult = unrollToStringMethod(
                                            callee,
                                            rootOwner,
                                            calleeRegs,
                                            builders,
                                            targetLabel = targetLabel,
                                            depth = depth + 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            op == Opcode.RETURN_OBJECT -> {
                val src = (insn as OneRegisterInstruction).registerA
                returnValue = regs.getOrNull(src) ?: ToStringVal.Unknown
            }
            else -> {
                val dst = insn.destinationRegisterOrNull()
                if (dst != null && dst in regs.indices) {
                    regs[dst] = ToStringVal.Unknown
                    if (op.setsWideRegister() && dst + 1 in regs.indices) regs[dst + 1] = ToStringVal.Unknown
                }
                pendingResult = ToStringVal.Unknown
            }
        }
    }
    return returnValue
}
