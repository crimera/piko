package app.crimera.patches.newx.misc.inlineactions

import app.crimera.patches.common.OBJECT_MOVE_OPCODES
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.callArgumentRegister
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.newx.models.ResolvedNewXInlineActionModels
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.ExceptionHandler
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.TryBlock
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod

private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val SIZING_TO_STRING_PREFIX = "InlineActionSizing(counterFontSize="
private const val SIZING_ICON_SIZE_LABEL = ", iconSize="
private const val UNKNOWN_VALUE = -1
private const val PARAMETER_VALUE = -2

internal data class ResolvedCapturedInlineActionRenderer(
    val method: MutableMethod,
    val entryRegister: Int,
    val iconSizeReadIndex: Int?,
    val iconSizeRegister: Int?,
    val tintReadIndex: Int,
    val tintRegister: Int,
    val contentTintReadIndex: Int?,
    val contentTintRegister: Int?,
    val tintRenderer: MethodReference,
)

/** Recognizes the captured FunctionN implementation by its entry-field reads and renderer call. */
private fun Method.isCapturedInlineActionEntryRenderer(
    owner: ClassDef,
    models: ResolvedNewXInlineActionModels,
): Boolean {
    val parameters = parameterDescriptors()
    if (AccessFlags.STATIC.isSet(accessFlags) || returnType != OBJECT_DESCRIPTOR ||
        parameters.isEmpty() || parameters.any { it != OBJECT_DESCRIPTOR }
    ) return false
    val functionArity = owner.interfaces.mapNotNull { type ->
        Regex("Lkotlin/jvm/functions/Function(\\d+);").matchEntire(type.toString())
            ?.groupValues?.get(1)?.toIntOrNull()
    }
    if (functionArity != listOf(parameters.size)) return false
    return matchCapturedRendererCore(owner, models) != null
}

private data class CapturedRendererCore(
    val captureIndex: Int,
    val entryRegister: Int,
    val tintCall: Pair<Int, MethodReference>,
)

private fun Method.matchCapturedRendererCore(
    owner: ClassDef,
    models: ResolvedNewXInlineActionModels,
    failClosed: Boolean = false,
): CapturedRendererCore? {
    val code = implementation?.instructions?.toList() ?: return null
    val captureReads = code.mapIndexedNotNull { index, instruction ->
        val field = instruction.getReference<FieldReference>() ?: return@mapIndexedNotNull null
        if (instruction.opcode != Opcode.IGET_OBJECT ||
            field.definingClass != owner.type || field.type != models.inlineActionEntryDescriptor
        ) return@mapIndexedNotNull null
        val registers = instruction as? TwoRegisterInstruction ?: return@mapIndexedNotNull null
        (index to registers).takeIf { (_, read) -> provesParameterValue(index, read.registerB, p0Register) }
    }
    val captureRead = if (failClosed) {
        requireExactlyOne("NewX captured inline-action entry field read in $this", captureReads)
    } else {
        captureReads.singleOrNull() ?: return null
    }
    val entryRegister = captureRead.second.registerA
    val actionTypeReads = code.mapIndexedNotNull { index, instruction ->
        if (instruction.opcode != Opcode.IGET_OBJECT ||
            instruction.getReference<FieldReference>()?.toString() != models.inlineActionTypeField.toString()
        ) return@mapIndexedNotNull null
        val read = instruction as? TwoRegisterInstruction ?: return@mapIndexedNotNull null
        (index to read).takeIf { (readIndex, registers) ->
            provesValueFromInstruction(captureRead.first, entryRegister, readIndex, registers.registerB)
        }
    }
    val enabledReads = code.mapIndexedNotNull { index, instruction ->
        if (instruction.opcode != Opcode.IGET_BOOLEAN ||
            instruction.getReference<FieldReference>()?.toString() != models.inlineActionEnabledField.toString()
        ) return@mapIndexedNotNull null
        val read = instruction as? TwoRegisterInstruction ?: return@mapIndexedNotNull null
        index.takeIf { provesValueFromInstruction(captureRead.first, entryRegister, index, read.registerB) }
    }
    if (failClosed) {
        requireExactlyOne("NewX captured inline-action enabled read in $this", enabledReads)
    } else if (enabledReads.size != 1) {
        return null
    }
    val actionTypeTintTuples = actionTypeReads.flatMap { actionTypeRead ->
        code.mapIndexedNotNull { index, instruction ->
            if (instruction.opcode != Opcode.INVOKE_STATIC && instruction.opcode != Opcode.INVOKE_STATIC_RANGE) {
                return@mapIndexedNotNull null
            }
            val reference = instruction.getReference<MethodReference>() ?: return@mapIndexedNotNull null
            if (reference.returnType != "V") return@mapIndexedNotNull null
            val actionTypeParameter = reference.parameterTypes.indices.singleOrNull { parameter ->
                reference.parameterTypes[parameter].toString() == models.postActionTypeDescriptor
            } ?: return@mapIndexedNotNull null
            val actionTypeRegister = instruction.argumentRegister(reference, actionTypeParameter)
                ?: if (failClosed) {
                    throw PatchException("NewX captured inline-action renderer has no action-type argument: $instruction")
                } else {
                    return@mapIndexedNotNull null
                }
            (actionTypeRead to (index to reference)).takeIf {
                provesValueFromInstruction(
                    actionTypeRead.first,
                    actionTypeRead.second.registerA,
                    index,
                    actionTypeRegister,
                )
            }
        }
    }
    val (_, tintCall) = if (failClosed) {
        requireExactlyOne("NewX captured inline-action type-to-tint renderer tuple in $this", actionTypeTintTuples)
    } else {
        actionTypeTintTuples.singleOrNull() ?: return null
    }
    return CapturedRendererCore(captureRead.first, entryRegister, tintCall)
}

internal fun resolveCapturedInlineActionEntryRenderer(
    method: MutableMethod,
    owner: ClassDef,
    models: ResolvedNewXInlineActionModels,
    resolveIconSize: Boolean = true,
): ResolvedCapturedInlineActionRenderer {
    val code = method.instructions.toList()
    val core = method.matchCapturedRendererCore(owner, models, failClosed = true)!!
    val entryRegister = core.entryRegister
    val tintCall = core.tintCall
    val tintParams = tintCall.second.parameterTypes.map(CharSequence::toString)

    val sizingClass = requireExactlyOne(
        "NewX captured inline-action sizing model in ${owner.type}",
        owner.fields.filter { field -> !AccessFlags.STATIC.isSet(field.accessFlags) }
            .mapNotNull { field -> classDefByOrNull(field.type) }
            .distinctBy { definition -> definition.type }
            .filter { definition -> definition.isInlineActionSizingModel() },
    )
    val sizingCaptureField = requireExactlyOne(
        "NewX captured inline-action sizing field in ${owner.type}",
        owner.fields.filter { field ->
            !AccessFlags.STATIC.isSet(field.accessFlags) && field.type == sizingClass.type
        },
    )
    val iconSizeRead = if (!resolveIconSize) null else {
        val sizingCaptureRead = requireExactlyOne(
            "NewX captured inline-action sizing read in $method",
            code.mapIndexedNotNull { index, instruction ->
                if (instruction.opcode != Opcode.IGET_OBJECT ||
                    instruction.getReference<FieldReference>()?.toString() != sizingCaptureField.toString()
                ) return@mapIndexedNotNull null
                val read = instruction as? TwoRegisterInstruction ?: return@mapIndexedNotNull null
                index.takeIf { method.provesParameterValue(index, read.registerB, method.p0Register) }
                    ?.let { it to read.registerA }
            },
        )
        val iconSizeFlow = requireExactlyOne(
            "NewX captured inline-action icon-size flow from sizing state to the renderer in $method",
            sizingClass.fields.filter { field ->
                !AccessFlags.STATIC.isSet(field.accessFlags) && field.type == "F"
            }.flatMap { sizeField ->
                code.mapIndexedNotNull { index, instruction ->
                    if (instruction.opcode != Opcode.IGET ||
                        instruction.getReference<FieldReference>()?.toString() != sizeField.toString()
                    ) return@mapIndexedNotNull null
                    val read = instruction as? TwoRegisterInstruction ?: return@mapIndexedNotNull null
                    if (!method.provesValueFromInstruction(
                            sizingCaptureRead.first,
                            sizingCaptureRead.second,
                            index,
                            read.registerB,
                        )
                    ) return@mapIndexedNotNull null
                    tintParams.indices
                        .filter { parameterIndex -> tintParams[parameterIndex] == "F" }
                        .mapNotNull { parameterIndex ->
                            val argument = code[tintCall.first].argumentRegister(tintCall.second, parameterIndex)
                                ?: return@mapNotNull null
                            Triple(index, read.registerA, parameterIndex).takeIf {
                                method.provesValueFromInstruction(index, read.registerA, tintCall.first, argument)
                            }
                        }
                }.flatten()
            },
        )
        (iconSizeFlow.first to iconSizeFlow.second).also { resolvedSizeRead ->
            if (!method.provesValueFromInstruction(core.captureIndex, entryRegister, resolvedSizeRead.first, entryRegister)) {
                throw PatchException("NewX captured inline-action entry does not reach the size hook in $method")
            }
        }
    }

    val constructorCapture = resolveCapturedConstructor(owner, sizingCaptureField, models.inlineActionEntryDescriptor)
    val tintRead = resolveCapturedWideFieldRead(method, owner, constructorCapture.tintField)
    requireExactlyOne(
        "NewX captured inline-action tint argument in $method",
        tintParams.indices
            .filter { index -> tintParams[index] == "J" }
            .mapNotNull { parameterIndex ->
                val register = code[tintCall.first].argumentRegister(tintCall.second, parameterIndex)
                    ?: return@mapNotNull null
                (parameterIndex to register).takeIf {
                    method.provesValueFromInstruction(tintRead.first, tintRead.second, tintCall.first, register)
                }
            },
    )
    val contentTint = constructorCapture.contentTintField?.let { contentField ->
        val wideArguments = tintParams.indices.filter { index -> tintParams[index] == "J" }
        if (wideArguments.size < 3) return@let null
        val contentRead = resolveCapturedWideFieldRead(method, owner, contentField)
        val thirdWideRegister = code[tintCall.first].argumentRegister(tintCall.second, wideArguments[2])
            ?: throw PatchException("NewX captured inline-action count-tint argument is missing: $method")
        if (!method.provesValueFromInstruction(contentRead.first, contentRead.second, tintCall.first, thirdWideRegister)) {
            throw PatchException("NewX captured inline-action count tint does not reach the renderer: $method")
        }
        contentRead
    }

    return ResolvedCapturedInlineActionRenderer(
        method = method,
        entryRegister = entryRegister,
        iconSizeReadIndex = iconSizeRead?.first,
        iconSizeRegister = iconSizeRead?.second,
        tintReadIndex = tintRead.first,
        tintRegister = tintRead.second,
        contentTintReadIndex = contentTint?.first,
        contentTintRegister = contentTint?.second,
        tintRenderer = tintCall.second,
    )
}

internal data class CapturedRendererCandidate(
    val method: Method,
    val owner: ClassDef,
)

internal fun capturedInlineActionRendererCandidates(
    models: ResolvedNewXInlineActionModels,
): List<CapturedRendererCandidate> =
    // Each renderer reads the enabled flag of the entry once, so only those methods are checked.
    Fingerprint(
        filters = listOf(fieldAccess(models.inlineActionEnabledField, Opcode.IGET_BOOLEAN)),
    ).matchAllOrNull().orEmpty().filter { match ->
        match.originalMethod.isCapturedInlineActionEntryRenderer(match.originalClassDef, models)
    }.map { match -> CapturedRendererCandidate(match.originalMethod, match.originalClassDef) }

private data class CapturedConstructorFields(
    val tintField: FieldReference,
    val contentTintField: FieldReference?,
)

private fun resolveCapturedConstructor(
    owner: ClassDef,
    sizingCaptureField: FieldReference,
    entryDescriptor: String,
): CapturedConstructorFields {
    val entryFields = owner.fields.filter { field ->
        !AccessFlags.STATIC.isSet(field.accessFlags) && field.type == entryDescriptor
    }
    val entryField = requireExactlyOne("NewX captured inline-action entry field in ${owner.type}", entryFields)
    val sizingClass = classDefByOrNull(sizingCaptureField.type)
        ?: throw PatchException("NewX captured inline-action sizing class was not found: ${sizingCaptureField.type}")
    val constructors = owner.methods.filter { constructor ->
        if (constructor.name != "<init>" || constructor.returnType != "V") return@filter false
        val parameters = constructor.parameterTypes.map(CharSequence::toString)
        val entryParameter = parameters.indexOf(entryDescriptor)
        val sizingParameter = parameters.indexOf(sizingClass.type)
        val wideParameters = parameters.indices.filter { index -> parameters[index] == "J" }
        entryParameter >= 0 && sizingParameter >= 0 && wideParameters.isNotEmpty() &&
            constructorParameterField(constructor, entryParameter, entryField) != null &&
            constructorParameterField(constructor, sizingParameter, sizingCaptureField) != null
    }
    val constructor = requireExactlyOne("NewX captured inline-action constructor in ${owner.type}", constructors)
    val wideParameters = constructor.parameterTypes.map(CharSequence::toString).indices
        .filter { index -> constructor.parameterTypes[index].toString() == "J" }
    val wideFieldsByCaptureOrder = wideParameters.mapIndexed { captureOrder, parameterIndex ->
        val fields = owner.fields.filter { field ->
            !AccessFlags.STATIC.isSet(field.accessFlags) && field.type == "J" &&
                constructorParameterField(constructor, parameterIndex, field) != null
        }
        captureOrder to requireExactlyOne(
            "NewX captured inline-action wide field for parameter $parameterIndex in ${owner.type}",
            fields,
        )
    }
    return CapturedConstructorFields(
        tintField = requireExactlyOne(
            "NewX captured inline-action tint field in ${owner.type}",
            wideFieldsByCaptureOrder.filter { (captureOrder, _) -> captureOrder == 0 }
                .map { (_, field) -> field },
        ),
        contentTintField = requireAtMostOne(
            "NewX captured inline-action count-tint field in ${owner.type}",
            wideFieldsByCaptureOrder.filter { (captureOrder, _) -> captureOrder == 1 }
                .map { (_, field) -> field },
        ),
    )
}

private fun constructorParameterField(
    constructor: Method,
    parameterIndex: Int,
    field: FieldReference,
): FieldReference? {
    val parameterRegister = constructor.parameterRegister(parameterIndex)
    val opcode = if (field.type == "J" || field.type == "D") Opcode.IPUT_WIDE else Opcode.IPUT_OBJECT
    val matchingWrites = constructor.implementation?.instructions?.withIndex()?.filter { indexed ->
        val instruction = indexed.value
        if (instruction.opcode != opcode ||
            instruction.getReference<FieldReference>()?.toString() != field.toString()
        ) return@filter false
        val registers = instruction as? TwoRegisterInstruction ?: return@filter false
        constructor.provesParameterValue(indexed.index, registers.registerA, parameterRegister) &&
            constructor.provesParameterValue(indexed.index, registers.registerB, constructor.p0Register)
    }.orEmpty()
    return field.takeIf { matchingWrites.size == 1 }
}

private fun resolveCapturedWideFieldRead(
    method: MutableMethod,
    owner: ClassDef,
    field: FieldReference,
): Pair<Int, Int> {
    val reads = method.instructions.withIndex().mapNotNull { indexed ->
        if (indexed.value.opcode != Opcode.IGET_WIDE ||
            indexed.value.getReference<FieldReference>()?.toString() != field.toString()
        ) return@mapNotNull null
        val read = indexed.value as? TwoRegisterInstruction ?: return@mapNotNull null
        indexed.index.takeIf { method.provesParameterValue(indexed.index, read.registerB, method.p0Register) }
            ?.let { it to read.registerA }
    }
    if (field.definingClass != owner.type) throw PatchException("NewX captured inline-action field owner changed: $field")
    return requireExactlyOne("NewX captured inline-action wide read $field in $method", reads)
}

private fun ClassDef.isInlineActionSizingModel(): Boolean =
    methods.any { method ->
        method.name == "toString" && method.parameterTypes.isEmpty() &&
            method.implementation?.instructions?.any { instruction ->
                instruction.getReference<com.android.tools.smali.dexlib2.iface.reference.StringReference>()?.string ==
                    SIZING_TO_STRING_PREFIX
            } == true && method.implementation?.instructions?.any { instruction ->
                instruction.getReference<com.android.tools.smali.dexlib2.iface.reference.StringReference>()?.string ==
                    SIZING_ICON_SIZE_LABEL
            } == true
    }

internal fun Method.parameterRegister(parameterIndex: Int): Int {
    if (parameterIndex !in parameterTypes.indices) {
        throw PatchException("NewX parameter index is out of range: $parameterIndex in $this")
    }
    val firstParameterRegister = p0Register + if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    return firstParameterRegister + parameterTypes.take(parameterIndex).sumOf { parameter ->
        if (parameter.toString() == "J" || parameter.toString() == "D") 2 else 1
    }
}

internal fun Method.provesParameterValue(
    targetIndex: Int,
    targetRegister: Int,
    parameterRegister: Int,
): Boolean = valueProvenanceAt(targetIndex, targetRegister, parameterRegister, null)

internal fun Method.provesValueFromInstruction(
    sourceIndex: Int,
    sourceRegister: Int,
    targetIndex: Int,
    targetRegister: Int,
): Boolean = valueProvenanceAt(targetIndex, targetRegister, sourceRegister, sourceIndex)

/** A branch-local load need not dominate a shared renderer's other color-selection branches. */
internal fun Method.provesValueFromInstructionOnSourcePaths(
    sourceIndex: Int,
    sourceRegister: Int,
    targetIndex: Int,
    targetRegister: Int,
): Boolean = valueProvenanceAt(targetIndex, targetRegister, sourceRegister, sourceIndex, sourcePathsOnly = true)

/**
 * Every write of [sourceRegister] at [sourceIndices] carries one value, such as a mapper result and
 * its null fallback. Each pass of a loop rewrites both, so the join after them stays proven.
 */
internal fun Method.provesValueFromInstructions(
    sourceIndices: List<Int>,
    sourceRegister: Int,
    targetIndex: Int,
    targetRegister: Int,
): Boolean {
    val canonicalOrigin = sourceIndices.minOrNull() ?: return false
    return valueProvenanceAt(
        targetIndex,
        targetRegister,
        sourceRegister,
        canonicalOrigin,
        aliasInstructions = sourceIndices.filterTo(mutableSetOf()) { it != canonicalOrigin },
    )
}

private fun Method.valueProvenanceAt(
    targetIndex: Int,
    targetRegister: Int,
    originRegister: Int,
    originInstruction: Int?,
    sourcePathsOnly: Boolean = false,
    aliasInstructions: Set<Int> = emptySet(),
): Boolean {
    val implementation = implementation ?: return false
    val code = implementation.instructions.toList()
    if (targetIndex !in code.indices || originRegister !in 0 until implementation.registerCount ||
        originInstruction != null && originInstruction !in code.indices
    ) return false
    // The expected token is the origin plus the requested word: a wide origin tokens its low and high words.
    val originWord = originInstruction?.let { index -> code[index].sourceWordOffset(originRegister) ?: return false } ?: 0
    val edges = code.controlFlowEdges(implementation.tryBlocks) ?: return false
    val input = arrayOfNulls<IntArray>(code.size)
    val initial = IntArray(implementation.registerCount) { UNKNOWN_VALUE }
    if (originInstruction == null) initial[originRegister] = PARAMETER_VALUE
    val startIndex = if (sourcePathsOnly) originInstruction ?: return false else 0
    input[startIndex] = initial
    val work = ArrayDeque<Int>()
    work.add(startIndex)
    while (work.isNotEmpty()) {
        val index = work.removeFirst()
        val inState = input[index] ?: continue
        val outState = inState.copyOf()
        val instruction = code[index]
        val destination = instruction.destinationRegisterOrNull()
        if (destination != null) {
            if (instruction.opcode == Opcode.CHECK_CAST) {
                // CHECK_CAST refines the verifier type without changing the object identity.
            } else {
                val movedFrom = instruction.moveSourceRegister()
                val movedValue = movedFrom?.let { inState.getOrElse(it) { UNKNOWN_VALUE } } ?: UNKNOWN_VALUE
                outState[destination] = movedValue
                if (instruction.opcode.setsWideRegister() && destination + 1 < outState.size) {
                    // A wide move carries its high word; every other wide write leaves it unknown.
                    val movedHigh = movedFrom?.takeIf { instruction.opcode in WIDE_MOVE_OPCODES }
                        ?.let { inState.getOrElse(it + 1) { UNKNOWN_VALUE } } ?: UNKNOWN_VALUE
                    outState[destination + 1] = movedHigh
                }
            }
        }
        if (originInstruction == index && destination != null) {
            outState[destination] = index
            if (instruction.opcode.setsWideRegister() && destination + 1 < outState.size) {
                outState[destination + 1] = index + 1
            }
        } else if (index in aliasInstructions && destination == originRegister &&
            originInstruction != null && !instruction.opcode.setsWideRegister()
        ) {
            outState[destination] = originInstruction
        }
        edges[index].forEach { edge ->
            val next = if (edge.exceptional) inState else outState
            val prior = input[edge.target]
            if (prior == null) {
                input[edge.target] = next.copyOf()
                work.add(edge.target)
                return@forEach
            }
            var changed = false
            for (register in prior.indices) {
                if (prior[register] == next[register]) continue
                if (prior[register] != UNKNOWN_VALUE) {
                    prior[register] = UNKNOWN_VALUE
                    changed = true
                }
            }
            if (changed) work.add(edge.target)
        }
    }
    val state = input[targetIndex] ?: return false
    val expected = originInstruction?.let { index -> index + originWord } ?: PARAMETER_VALUE
    return state.getOrElse(targetRegister) { UNKNOWN_VALUE } == expected
}

/** Word offset of [register] within this instruction's destination pair, or null when it is not a write source. */
private fun Instruction.sourceWordOffset(register: Int): Int? {
    val destination = destinationRegisterOrNull() ?: return null
    return when {
        register == destination -> 0
        register == destination + 1 && opcode.setsWideRegister() -> 1
        else -> null
    }
}

private val WIDE_MOVE_OPCODES = setOf(Opcode.MOVE_WIDE, Opcode.MOVE_WIDE_FROM16, Opcode.MOVE_WIDE_16)

internal fun Instruction.destinationRegisterOrNull(): Int? {
    if (!opcode.setsRegister()) return null
    return when (this) {
        is ThreeRegisterInstruction -> registerA
        is TwoRegisterInstruction -> registerA
        is OneRegisterInstruction -> registerA
        else -> null
    }
}

private fun Instruction.moveSourceRegister(): Int? {
    if (opcode !in MOVE_OPCODES) return null
    return (this as? TwoRegisterInstruction)?.registerB
}

private val MOVE_OPCODES = setOf(
    Opcode.MOVE,
    Opcode.MOVE_FROM16,
    Opcode.MOVE_16,
    Opcode.MOVE_OBJECT,
    Opcode.MOVE_OBJECT_FROM16,
    Opcode.MOVE_OBJECT_16,
    Opcode.MOVE_WIDE,
    Opcode.MOVE_WIDE_FROM16,
    Opcode.MOVE_WIDE_16,
)

internal data class FlowEdge(val target: Int, val exceptional: Boolean)

/**
 * Decodes normal and exception edges. Each try range adds an exception edge from every
 * throwing instruction it covers to each of its handlers; those edges carry the pre-instruction
 * state. A malformed range or handler address fails closed.
 */
internal fun List<Instruction>.controlFlowEdges(
    tryBlocks: List<TryBlock<out ExceptionHandler>>,
): List<List<FlowEdge>>? {
    val offsets = runningFold(0) { address, instruction -> address + instruction.codeUnits }
    val indexByOffset = offsets.dropLast(1).withIndex().associate { (index, offset) -> offset to index }
    val normalEdges = mapIndexed { index, instruction ->
        val opcode = instruction.opcode
        val offset = offsets[index]
        fun target(offset: Int): Int? = indexByOffset[offset]
        val branch = instruction as? OffsetInstruction
        val branchTarget = branch?.let { target(offset + it.codeOffset) }
        when {
            opcode in setOf(Opcode.RETURN, Opcode.RETURN_OBJECT, Opcode.RETURN_VOID, Opcode.RETURN_WIDE, Opcode.THROW) ->
                emptyList()
            opcode in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32) ->
                listOfNotNull(branchTarget?.let { FlowEdge(it, false) }).takeIf { it.size == 1 } ?: return null
            opcode == Opcode.PACKED_SWITCH || opcode == Opcode.SPARSE_SWITCH -> {
                val payloadIndex = branchTarget ?: return null
                val payload = getOrNull(payloadIndex) as? SwitchPayload ?: return null
                val cases = payload.switchElements.map { element ->
                    target(offset + element.offset)?.let { FlowEdge(it, false) } ?: return null
                }
                (cases + listOfNotNull((index + 1).takeIf { it < size }?.let { FlowEdge(it, false) })).distinct()
            }
            opcode.format in setOf(com.android.tools.smali.dexlib2.Format.Format21t,
                com.android.tools.smali.dexlib2.Format.Format22t) -> {
                val destination = branchTarget ?: return null
                if (index + 1 >= size) return null
                listOf(FlowEdge(destination, false), FlowEdge(index + 1, false)).distinct()
            }
            instruction is SwitchPayload -> emptyList()
            else -> (index + 1).takeIf { it < size }?.let { listOf(FlowEdge(it, false)) }.orEmpty()
        }
    }
    val edges = normalEdges.map { it.toMutableList() }
    for (block in tryBlocks) {
        if (block.codeUnitCount <= 0) return null
        val start = indexByOffset[block.startCodeAddress] ?: return null
        val endAddress = block.startCodeAddress + block.codeUnitCount
        val end = if (endAddress == offsets.last()) size else (indexByOffset[endAddress] ?: return null)
        if (start >= end) return null
        if (block.exceptionHandlers.isEmpty()) return null
        val handlers = block.exceptionHandlers.map { handler ->
            indexByOffset[handler.handlerCodeAddress] ?: return null
        }
        for (index in start until end) {
            if (!this[index].opcode.canThrow()) continue
            handlers.forEach { handler -> edges[index] += FlowEdge(handler, true) }
        }
    }
    return edges.map { it.distinct() }
}

internal fun MutableMethod.hasOnlyFallThroughInto(index: Int): Boolean {
    val implementation = implementation ?: return false
    if (implementation.tryBlocks.isNotEmpty() || index <= 0 || index >= instructions.size) return false
    val edges = instructions.toList().controlFlowEdges(implementation.tryBlocks) ?: return false
    val predecessors = edges.flatMapIndexed { source, successors ->
        successors.filter { edge -> !edge.exceptional && edge.target == index }.map { source }
    }
    return predecessors == listOf(index - 1)
}

/**
 * Successor indices over every edge, normal and exception. Null when the method cannot be decoded
 * or a try block is malformed.
 */
internal fun Method.controlFlowSuccessors(): List<List<Int>>? {
    val implementation = implementation ?: return null
    val edges = implementation.instructions.toList().controlFlowEdges(implementation.tryBlocks) ?: return null
    return edges.map { successors -> successors.map { it.target } }
}

/**
 * Successor indices over normal (non-exceptional) edges. Exception edges from try ranges are
 * excluded, so reachability over this table is an under-approximation. Null when the method cannot
 * be decoded or a try block is malformed.
 */
internal fun Method.normalControlFlowSuccessors(): List<List<Int>>? {
    val implementation = implementation ?: return null
    val edges = implementation.instructions.toList().controlFlowEdges(implementation.tryBlocks) ?: return null
    return edges.map { successors -> successors.filter { !it.exceptional }.map { it.target } }
}

/**
 * Indices reachable from [entry] over this successor table, including the entry itself. Null when
 * the entry or any successor is outside the table, so callers fail closed.
 */
internal fun List<List<Int>>.reachableIndicesFrom(entry: Int): Set<Int>? {
    if (entry !in indices) return null
    val reached = linkedSetOf<Int>()
    val pending = ArrayDeque(listOf(entry))
    while (pending.isNotEmpty()) {
        val index = pending.removeFirst()
        if (!reached.add(index)) continue
        val successors = getOrNull(index) ?: return null
        for (successor in successors) {
            if (successor !in indices) return null
            pending += successor
        }
    }
    return reached
}

/** Entry index per case key of a packed or sparse switch, and the fallthrough index taken when no key matches. */
internal data class SwitchEntries(val byKey: Map<Int, Int>, val fallthrough: Int)

internal fun Method.switchEntries(switchIndex: Int): SwitchEntries? {
    val implementation = implementation ?: return null
    val code = implementation.instructions.toList()
    val switch = code.getOrNull(switchIndex) ?: return null
    if (switch.opcode != Opcode.PACKED_SWITCH && switch.opcode != Opcode.SPARSE_SWITCH) return null
    val offsets = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
    val indexByOffset = offsets.dropLast(1).withIndex().associate { (index, offset) -> offset to index }
    val payloadIndex = indexByOffset[offsets[switchIndex] + (switch as OffsetInstruction).codeOffset] ?: return null
    val payload = code.getOrNull(payloadIndex) as? SwitchPayload ?: return null
    val byKey = payload.switchElements.associate { element ->
        element.key to (indexByOffset[offsets[switchIndex] + element.offset] ?: return null)
    }
    val fallthrough = (switchIndex + 1).takeIf { it < code.size } ?: return null
    return SwitchEntries(byKey, fallthrough)
}

internal fun Instruction.argumentRegister(reference: MethodReference, parameterIndex: Int): Int? =
    callArgumentRegister(reference, parameterIndex)

internal sealed interface ValueOrigin {
    data class Definition(val index: Int, val register: Int) : ValueOrigin
    data class Parameter(val register: Int) : ValueOrigin
}

/**
 * Resolves the single proven origin of [register] at [index], tracing through hoisted parameter
 * copies (`move-object vX, pN`) back to the originating parameter register when possible.
 */
internal fun Method.resolveValueOriginAt(index: Int, register: Int): ValueOrigin? {
    val impl = implementation ?: return null
    val parameterOrigins = (p0Register until impl.registerCount).filter { paramReg ->
        provesParameterValue(index, register, paramReg)
    }.map { ValueOrigin.Parameter(it) }
    if (parameterOrigins.isNotEmpty()) {
        return parameterOrigins.singleOrNull()
    }
    val code = impl.instructions.toList()
    return code.indices.filter { definition ->
        definition < index &&
            code[definition].opcode != Opcode.CHECK_CAST &&
            code[definition].destinationRegisterOrNull() == register &&
            provesValueFromInstructionOnSourcePaths(definition, register, index, register)
    }.map { ValueOrigin.Definition(it, register) }.singleOrNull()
}

internal fun Method.originProvesRegister(
    origin: ValueOrigin,
    targetIndex: Int,
    targetRegister: Int,
): Boolean = when (origin) {
    is ValueOrigin.Definition ->
        provesValueFromInstructionOnSourcePaths(origin.index, origin.register, targetIndex, targetRegister)
    is ValueOrigin.Parameter -> provesParameterValue(targetIndex, targetRegister, origin.register)
}

/**
 * Returns a register proven to still hold [origin] at [targetIndex], preferring [preferredRegister]
 * and falling back to any other copy of the parameter if R8 clobbered that one before a call.
 */
internal fun Method.resolveLiveRegisterForOrigin(
    origin: ValueOrigin,
    preferredRegister: Int,
    targetIndex: Int,
): Int? {
    if (originProvesRegister(origin, targetIndex, preferredRegister)) return preferredRegister
    return (origin as? ValueOrigin.Parameter)?.let { findLiveParameterRegister(targetIndex, it.register) }
}

/**
 * Returns a register proven to hold [paramRegister]'s entry value at [atIndex], preferring
 * [paramRegister] itself and falling back to a hoisted local copy if R8 overwrote the parameter
 * register earlier in the method. Returns `null` if no register can be proven live.
 */
internal fun Method.findLiveParameterRegister(
    atIndex: Int,
    paramRegister: Int,
): Int? {
    val impl = implementation ?: return null
    if (provesParameterValue(atIndex, paramRegister, paramRegister)) return paramRegister
    return (0 until impl.registerCount).firstOrNull { reg ->
        reg != paramRegister && provesParameterValue(atIndex, reg, paramRegister)
    }
}

/**
 * Forward BFS over normal control-flow edges proving whether the object value written into
 * [sourceRegister] at [sourceIndex] can reach [targetRegister] at [targetIndex] through moves.
 */
internal fun Method.valueReachesOnSomePath(
    sourceIndex: Int,
    sourceRegister: Int,
    targetIndex: Int,
    targetRegister: Int,
    allowCheckCast: Boolean = false,
): Boolean {
    val instructions = implementation?.instructions?.toList() ?: return false
    if (sourceIndex !in instructions.indices || targetIndex !in instructions.indices) return false
    val successors = normalControlFlowSuccessors() ?: return false
    val initial = sourceIndex + 1
    val visited = mutableSetOf<Pair<Int, Int>>()
    val work = ArrayDeque<Pair<Int, Int>>()
    successors[sourceIndex].forEach { next -> work += next to sourceRegister }
    if (initial == targetIndex && sourceRegister == targetRegister && targetIndex in successors[sourceIndex]) {
        return true
    }
    while (work.isNotEmpty()) {
        val state = work.removeFirst()
        if (!visited.add(state)) continue
        val (index, register) = state
        if (index == targetIndex && register == targetRegister) return true
        val instruction = instructions[index]
        val nextRegister = when {
            instruction.opcode in OBJECT_MOVE_OPCODES -> {
                val move = instruction as? TwoRegisterInstruction ?: continue
                when {
                    move.registerB == register -> move.registerA
                    move.registerA == register -> continue
                    else -> register
                }
            }
            allowCheckCast && instruction.opcode == Opcode.CHECK_CAST &&
                (instruction as? OneRegisterInstruction)?.registerA == register -> register
            else -> {
                val destination = instruction.destinationRegisterOrNull()
                if (destination == register ||
                    (destination != null && instruction.opcode.setsWideRegister() && destination + 1 == register)
                ) continue
                register
            }
        }
        successors[index].forEach { next ->
            if (instruction.opcode in OBJECT_MOVE_OPCODES) {
                val move = instruction as TwoRegisterInstruction
                if (move.registerB == register) {
                    if (move.registerA != register) work += next to register
                    work += next to move.registerA
                    return@forEach
                }
            }
            work += next to nextRegister
        }
    }
    return false
}

/**
 * The next instruction that reads or writes [register] after [index], following unconditional gotos.
 * Instructions that leave the register alone may sit in between, so callers do not depend on
 * distance. Null when control splits or ends first.
 */
internal fun Method.nextUseOf(register: Int, index: Int): Int? {
    val code = implementation?.instructions?.toList() ?: return null
    val successors = normalControlFlowSuccessors() ?: return null
    val visited = mutableSetOf(index)
    var current = successors.getOrNull(index)?.singleOrNull() ?: return null
    while (visited.add(current)) {
        val instruction = code[current]
        val destination = instruction.destinationRegisterOrNull()
        val overwritesHigh = destination != null && instruction.opcode.setsWideRegister() && destination + 1 == register
        if (register in instruction.registersUsed || overwritesHigh) return current
        current = successors[current].singleOrNull() ?: return null
    }
    return null
}

/** True when some instruction reads the entry value of parameter [parameterIndex], not counting copies of it. */
internal fun Method.readsParameter(parameterIndex: Int): Boolean {
    val parameter = parameterRegister(parameterIndex)
    return implementation?.instructions?.withIndex()?.any { (index, instruction) ->
        // An instruction that only writes the register, such as a constant load, does not read the parameter.
        val writtenOnly =
            instruction.destinationRegisterOrNull()
                ?.takeUnless { instruction.opcode == Opcode.CHECK_CAST || instruction.opcode.name.endsWith("_2ADDR") }
        instruction.opcode !in MOVE_OPCODES &&
            instruction.registersUsed.any { register ->
                register != writtenOnly && provesParameterValue(index, register, parameter)
            }
    } == true
}
