package app.crimera.patches.newx.timeline

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.injectRead
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.SETTINGS_REGISTRY_DESCRIPTOR
import app.crimera.bytecode.Block
import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.fieldReference
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.isAssignableTo
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.common.valueReachesRegister
import app.crimera.patches.newx.misc.inlineactions.controlFlowSuccessors
import app.crimera.patches.newx.misc.inlineactions.destinationRegisterOrNull
import app.crimera.patches.newx.misc.inlineactions.normalControlFlowSuccessors
import app.crimera.patches.newx.misc.inlineactions.reachableIndicesFrom
import app.crimera.patches.newx.misc.inlineactions.switchEntries
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.util.cloneMutable
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.numberOfParameterRegisters
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

private const val CONCURRENT_HASH_MAP_DESCRIPTOR = "Ljava/util/concurrent/ConcurrentHashMap;"
private const val ENUM_DESCRIPTOR = "Ljava/lang/Enum;"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val INSTANT_DESCRIPTOR = "Lkotlin/time/Instant;"
private const val TIMELINE_POSITION_STORE_DESCRIPTOR =
    "Lapp/morphe/extension/newx/timeline/TimelineScrollPositionStore;"
private const val MAP_GET_DESCRIPTOR = "$CONCURRENT_HASH_MAP_DESCRIPTOR->get($OBJECT_DESCRIPTOR)$OBJECT_DESCRIPTOR"
private const val MAP_REMOVE_DESCRIPTOR =
    "$CONCURRENT_HASH_MAP_DESCRIPTOR->remove($OBJECT_DESCRIPTOR)$OBJECT_DESCRIPTOR"
private const val MAP_PUT_DESCRIPTOR =
    "$CONCURRENT_HASH_MAP_DESCRIPTOR->put($OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR)$OBJECT_DESCRIPTOR"
private const val HAS_IN_MEMORY_POSITION_DESCRIPTOR =
    "$TIMELINE_POSITION_STORE_DESCRIPTOR->useInMemoryPosition($ENUM_DESCRIPTOR)Z"
private const val RESTORE_POSITION_DESCRIPTOR =
    "$TIMELINE_POSITION_STORE_DESCRIPTOR->restore(${ENUM_DESCRIPTOR}${STRING_DESCRIPTOR}J)[I"
private const val SAVE_POSITION_DESCRIPTOR =
    "$TIMELINE_POSITION_STORE_DESCRIPTOR->save(${ENUM_DESCRIPTOR}${STRING_DESCRIPTOR}JII)V"
private const val SAVE_ANCHOR_DESCRIPTOR =
    "$TIMELINE_POSITION_STORE_DESCRIPTOR->saveAnchor(${ENUM_DESCRIPTOR}${STRING_DESCRIPTOR}J${STRING_DESCRIPTOR}JI)V"
private const val SHOULD_SAVE_ANCHOR_DESCRIPTOR =
    "$TIMELINE_POSITION_STORE_DESCRIPTOR->shouldSaveAnchor(${ENUM_DESCRIPTOR}J)Z"
private const val HAS_PENDING_ANCHOR_DESCRIPTOR =
    "$TIMELINE_POSITION_STORE_DESCRIPTOR->hasPendingAnchor()Z"
private const val PENDING_ANCHOR_ENTRY_ID_DESCRIPTOR =
    "$TIMELINE_POSITION_STORE_DESCRIPTOR->pendingAnchorEntryId(${ENUM_DESCRIPTOR}${STRING_DESCRIPTOR}J)$STRING_DESCRIPTOR"
private const val PENDING_ANCHOR_SORT_INDEX_DESCRIPTOR =
    "$TIMELINE_POSITION_STORE_DESCRIPTOR->pendingAnchorSortIndex(${ENUM_DESCRIPTOR}${STRING_DESCRIPTOR}J)J"
private const val CONSUME_ANCHOR_DESCRIPTOR =
    "$TIMELINE_POSITION_STORE_DESCRIPTOR->consumeAnchor(${ENUM_DESCRIPTOR}${STRING_DESCRIPTOR}JI)[I"
private const val RECORD_ANCHOR_SEARCH_DESCRIPTOR =
    "$TIMELINE_POSITION_STORE_DESCRIPTOR->recordAnchorSearch(IJZ)V"
private const val STRING_EQUALS_DESCRIPTOR = "$STRING_DESCRIPTOR->equals($OBJECT_DESCRIPTOR)Z"
private const val LONG_COMPARE_DESCRIPTOR = "Ljava/lang/Long;->compare(JJ)I"
private const val RESTORE_ANCHOR_NEXT_LABEL = "piko_newx_restore_anchor_next"
private const val SETTING_READ_DESCRIPTOR =
    "$SETTINGS_REGISTRY_DESCRIPTOR->getBooleanOrDefault($STRING_DESCRIPTOR)Z"

/**
 * Branch destination that skips the in-memory restore attempt. The other two smali labels are gone:
 * both pointed at the instruction sitting at their insertion index, which `Target.Original`
 * addresses without an instruction object.
 */
private const val IGNORE_NATIVE_POSITION_LABEL = "piko_newx_restore_position_ignore_native"
private const val ACCOUNT_ID_BRIDGE_NAME = "piko\$newxAccountId"
private const val SAVE_ANCHOR_BRIDGE_NAME = "piko\$newxSaveAnchor"
private const val SAVE_NATIVE_ANCHOR_BRIDGE_NAME = "piko\$newxSaveNativeAnchor"
private const val RESTORE_ANCHOR_BRIDGE_NAME = "piko\$newxRestoreAnchor"
private const val APPLY_ANCHOR_KEY_BRIDGE_NAME = "piko\$newxApplyAnchorKey"
private const val ACCOUNT_ID_BRIDGE_NULL_LABEL = "piko_newx_account_id_null"
private const val APPLY_ANCHOR_KEY_NULL_LABEL = "piko_newx_apply_anchor_key_null"
private val MOVE_RESULT_OPCODES = setOf(Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_RESULT_WIDE)
private val INVOKE_OPCODES =
    setOf(
        Opcode.INVOKE_VIRTUAL,
        Opcode.INVOKE_VIRTUAL_RANGE,
        Opcode.INVOKE_SUPER,
        Opcode.INVOKE_SUPER_RANGE,
        Opcode.INVOKE_DIRECT,
        Opcode.INVOKE_DIRECT_RANGE,
        Opcode.INVOKE_STATIC,
        Opcode.INVOKE_STATIC_RANGE,
        Opcode.INVOKE_INTERFACE,
        Opcode.INVOKE_INTERFACE_RANGE,
        Opcode.INVOKE_POLYMORPHIC,
        Opcode.INVOKE_POLYMORPHIC_RANGE,
        Opcode.INVOKE_CUSTOM,
        Opcode.INVOKE_CUSTOM_RANGE,
    )
private const val RESTORE_TEMPORARY_REGISTER_COUNT = 4
private const val FALLBACK_RESTORE_TEMPORARY_REGISTER_COUNT = 5

/**
 * Fresh locals added to the save method clone, just below its parameter block. The map put's three
 * arguments are spilled into the first two, a loaded flag takes the third, the persistent store's six
 * argument words are staged consecutively in the next six, and the last two retain the pending anchor
 * event until X's native resume-position path completes or bypasses its factory.
 */
private const val SAVE_SCRATCH_LOCALS = 11
private const val SAVE_SKIPPED_LABEL = "piko_newx_restore_position_save_skipped"
private const val SAVE_ANCHOR_SUCCESS_LABEL = "piko_newx_save_anchor_success"
private const val SAVE_ANCHOR_NULL_LABEL = "piko_newx_save_anchor_null"
private const val SAVE_ANCHOR_RETURN_LABEL = "piko_newx_save_anchor_return"
private const val SAVE_NATIVE_ANCHOR_SUCCESS_LABEL = "piko_newx_save_native_anchor_success"
private const val SAVE_NATIVE_ANCHOR_NULL_LABEL = "piko_newx_save_native_anchor_null"
private const val SAVE_NATIVE_ANCHOR_RETURN_LABEL = "piko_newx_save_native_anchor_return"
private const val RESTORE_ANCHOR_NULL_LABEL = "piko_newx_restore_anchor_null"
private const val RESTORE_ANCHOR_LOOP_LABEL = "piko_newx_restore_anchor_loop"
private const val RESTORE_ANCHOR_ID_SEARCH_LABEL = "piko_newx_restore_anchor_id_search"
private const val RESTORE_ANCHOR_ID_LOOP_LABEL = "piko_newx_restore_anchor_id_loop"
private const val RESTORE_ANCHOR_ID_FOUND_LABEL = "piko_newx_restore_anchor_id_found"
private const val RESTORE_ANCHOR_EXACT_LABEL = "piko_newx_restore_anchor_exact"
private const val RESTORE_ANCHOR_NOT_FOUND_LABEL = "piko_newx_restore_anchor_not_found"
private const val RESTORE_ANCHOR_CONSUME_LABEL = "piko_newx_restore_anchor_consume"

private object NewXUserIdentifierSerializerFingerprint : Fingerprint(
    definingClass = "Lcom/x/models/",
    name = "<clinit>",
    strings = listOf("com.x.models.UserIdentifier"),
)

// X trims the persisted home timeline to its newest N entries on startup when this server switch is
// positive, which drops any saved position below N before the restore runs.
private const val HOME_START_TRIM_SWITCH = "android_xlite_home_timeline_start_trim_entries_to_keep"
private const val HOME_START_TRIM_MIN_ENTRIES_SWITCH = "android_xlite_home_timeline_start_trim_min_entries"

private val CONDITIONAL_BRANCH_OPCODES = setOf(
    Opcode.IF_EQ,
    Opcode.IF_NE,
    Opcode.IF_LT,
    Opcode.IF_GE,
    Opcode.IF_GT,
    Opcode.IF_LE,
    Opcode.IF_EQZ,
    Opcode.IF_NEZ,
    Opcode.IF_LTZ,
    Opcode.IF_GEZ,
    Opcode.IF_GTZ,
    Opcode.IF_LEZ,
)

/** Resolve the shared early return taken when X's native resume-position factory is bypassed. */
private fun resolveNativeResumePositionBypassReturn(
    method: MutableMethod,
    mapPutIndex: Int,
    factoryStartIndex: Int,
    nativeResultIndex: Int,
): Int {
    val code = method.instructions.toList()
    if (method.implementation == null) throw PatchException("NewX timeline save method has no implementation")
    if (mapPutIndex !in code.indices || factoryStartIndex !in code.indices || nativeResultIndex !in code.indices ||
        mapPutIndex >= factoryStartIndex || factoryStartIndex >= nativeResultIndex
    ) {
        throw PatchException(
            "NewX native resume-position region has an unexpected order: " +
                "mapPut=$mapPutIndex factoryStart=$factoryStartIndex result=$nativeResultIndex",
        )
    }

    val normalSuccessors = method.normalControlFlowSuccessors()
        ?: throw PatchException("Cannot decode NewX timeline save control flow")
    val allSuccessors = method.controlFlowSuccessors()
        ?: throw PatchException("Cannot decode exceptional NewX timeline save control flow")
    if (nativeResultIndex !in (normalSuccessors.reachableIndicesFrom(mapPutIndex + 1)
            ?: throw PatchException("Cannot decode NewX native resume-position path from the map write"))
    ) {
        throw PatchException("NewX native resume-position factory is not reachable after the timeline map write")
    }

    val offsets = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
    val indexByAddress = offsets.dropLast(1).withIndex().associate { (index, address) -> address to index }
    val candidateReturnIndices = (mapPutIndex + 1 until factoryStartIndex).mapNotNull { branchIndex ->
        val branch = code[branchIndex]
        if (branch.opcode !in CONDITIONAL_BRANCH_OPCODES) return@mapNotNull null
        val offset = branch as? OffsetInstruction
            ?: throw PatchException("NewX native resume-position gate has no branch offset at $branchIndex")
        val targetAddress = offsets[branchIndex] + offset.codeOffset
        val targetIndex = indexByAddress[targetAddress]
            ?: throw PatchException("NewX native resume-position gate has an unresolved branch target at $branchIndex")
        val fallthroughIndex = branchIndex + 1
        if (targetIndex <= mapPutIndex || code[targetIndex].opcode != Opcode.RETURN_VOID ||
            fallthroughIndex !in code.indices ||
            targetIndex !in normalSuccessors[branchIndex] ||
            fallthroughIndex !in normalSuccessors[branchIndex]
        ) {
            return@mapNotNull null
        }

        val factoryPath = normalSuccessors.reachableIndicesFrom(fallthroughIndex)
            ?: throw PatchException("Cannot decode NewX native resume-position gate fallthrough at $branchIndex")
        if (nativeResultIndex !in factoryPath) return@mapNotNull null
        val bypassPath = allSuccessors.reachableIndicesFrom(targetIndex)
            ?: throw PatchException("Cannot decode NewX native resume-position bypass at $targetIndex")
        if (nativeResultIndex in bypassPath) return@mapNotNull null
        targetIndex
    }.distinct()

    return requireExactlyOne(
        "NewX native resume-position bypass return",
        candidateReturnIndices,
    )
}

/** Ensure a relocated branch hook cannot capture a try boundary, handler, or switch case label. */
private fun requireSafeRelocatedSaveHook(method: MutableMethod, index: Int, label: String) {
    val code = method.instructions.toList()
    val implementation = method.implementation
        ?: throw PatchException("NewX timeline save method has no implementation")
    if (index !in code.indices) throw PatchException("NewX $label hook index is outside the method: $index")
    if (code[index].opcode == Opcode.MOVE_EXCEPTION || code[index].opcode == Opcode.ARRAY_PAYLOAD ||
        code[index].opcode == Opcode.PACKED_SWITCH_PAYLOAD ||
        code[index].opcode == Opcode.SPARSE_SWITCH_PAYLOAD
    ) {
        throw PatchException("NewX $label hook targets a handler or payload at instruction $index")
    }
    val offsets = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
    val address = offsets[index]
    val protectedAddress = implementation.tryBlocks.any { block ->
        val endAddress = block.startCodeAddress + block.codeUnitCount
        address >= block.startCodeAddress && address < endAddress ||
            address == block.startCodeAddress || address == endAddress ||
            block.exceptionHandlers.any { handler -> handler.handlerCodeAddress == address }
    }
    if (protectedAddress) {
        throw PatchException("NewX $label hook intersects a try boundary, protected range, or handler")
    }
    val switchTargets = code.indices.filter { switchIndex ->
        code[switchIndex].opcode == Opcode.PACKED_SWITCH || code[switchIndex].opcode == Opcode.SPARSE_SWITCH
    }.flatMap { switchIndex ->
        method.switchEntries(switchIndex)?.byKey?.values
            ?: throw PatchException("Cannot resolve a NewX timeline save switch at instruction $switchIndex")
    }
    if (index in switchTargets) {
        throw PatchException("NewX $label hook is a switch-case target at instruction $index")
    }
}

/** Entry initialization must run once at method entry, not again on a loop or exception edge. */
private fun requireSafeSaveEntryInitialization(method: MutableMethod) {
    val code = method.instructions.toList()
    val successors = method.controlFlowSuccessors()
        ?: throw PatchException("Cannot decode NewX timeline save entry control flow")
    if (code.isEmpty() || code.first().opcode == Opcode.MOVE_EXCEPTION ||
        successors.drop(1).any { successorsAtIndex -> 0 in successorsAtIndex } ||
        method.implementation?.tryBlocks.orEmpty().any { block ->
            block.exceptionHandlers.any { handler -> handler.handlerCodeAddress == 0 }
        }
    ) {
        throw PatchException("NewX timeline save entry is not a safe one-time scratch initialization point")
    }
}

private object NewXHomeStartTrimFingerprint : Fingerprint(
    definingClass = "Lcom/x/repositories/urt/",
    filters =
        listOf(
            string(HOME_START_TRIM_MIN_ENTRIES_SWITCH),
            methodCall(
                opcode = Opcode.INVOKE_INTERFACE,
                name = "getInt",
                parameters = listOf(STRING_DESCRIPTOR, "I"),
                returnType = "I",
            ),
            opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
        ),
)

private object NewXScrollPositionHolderFingerprint : Fingerprint(
    definingClass = "Lcom/x/urt/",
    name = "toString",
    parameters = emptyList(),
    returnType = STRING_DESCRIPTOR,
    strings =
        listOf(
            "ScrollPositionHolder(firstVisibleItemIndex=",
            ", firstVisibleItemScrollOffset=",
        ),
)

private fun scrollPositionGetterFingerprint(holderDescriptor: String) =
    Fingerprint(
        definingClass = "Lcom/x/urt/",
        parameters = emptyList(),
        returnType = holderDescriptor,
        filters =
            listOf(
                fieldAccess(
                    opcode = Opcode.IGET_OBJECT,
                    type = CONCURRENT_HASH_MAP_DESCRIPTOR,
                ),
                methodCall(
                    opcode = Opcode.INVOKE_VIRTUAL,
                    definingClass = CONCURRENT_HASH_MAP_DESCRIPTOR,
                    name = "get",
                    parameters = listOf("Ljava/lang/Object;"),
                    returnType = "Ljava/lang/Object;",
                ),
                opcode(Opcode.CHECK_CAST),
                string("Restoring scrolling position for "),
                opcode(Opcode.RETURN_OBJECT),
            ),
    )

private fun saveScrollPositionFingerprint(
    componentDescriptor: String,
    holderDescriptor: String,
) =
    Fingerprint(
        definingClass = componentDescriptor,
        parameters = listOf("L"),
        returnType = "V",
        filters =
            listOf(
                fieldAccess(
                    opcode = Opcode.IGET_OBJECT,
                    type = holderDescriptor,
                ),
                string("Saving scrolling positions for "),
                methodCall(
                    opcode = Opcode.INVOKE_VIRTUAL,
                    definingClass = CONCURRENT_HASH_MAP_DESCRIPTOR,
                    name = "put",
                    parameters = listOf("Ljava/lang/Object;", "Ljava/lang/Object;"),
                    returnType = "Ljava/lang/Object;",
                ),
            ),
        )

private fun requirePublicField(field: Field, label: String): Field {
    if (!AccessFlags.PUBLIC.isSet(field.accessFlags)) {
        throw PatchException("$label is not public: $field")
    }
    return field
}

private fun MutableClass.addSyntheticBridge(
    name: String,
    parameters: List<String>,
    returnType: String,
    registerCount: Int,
    isStatic: Boolean = false,
    isSynthetic: Boolean = true,
    block: Block.(MutableMethod) -> Unit,
): MutableMethod {
    if (methods.any {
            it.name == name &&
                it.parameterTypes.map(CharSequence::toString) == parameters &&
                it.returnType == returnType
        }
    ) {
        throw PatchException("NewX timeline component already has $name: $type")
    }
    val flags = AccessFlags.PUBLIC.value or
        (if (isStatic) AccessFlags.STATIC.value else AccessFlags.FINAL.value) or
        (if (isSynthetic) AccessFlags.SYNTHETIC.value else 0)
    val method = MutableMethod(
        ImmutableMethod(
            type,
            name,
            parameters.map { ImmutableMethodParameter(it, emptySet(), null) },
            returnType,
            flags,
            emptySet(),
            emptySet(),
            MutableMethodImplementation(registerCount),
        ),
    )
    methods.add(method)
    method.insertHook(0, relocateBranchTargets = false) { block(method) }
    return method
}

private fun Block.emitTimelineKey(
    receiverRegister: Int,
    repositoryRegister: Int,
    timelineRegister: Int,
    identityRegister: Int,
    accountIdRegister: Int,
    repositoryField: FieldReference,
    timelineGetterReference: MethodReference,
    timelineIdentity: TimelineIdentity,
    accountIdBridgeRef: MethodReference,
) {
    move(repositoryRegister, receiverRegister, OBJECT_DESCRIPTOR)
    iget(repositoryRegister, repositoryRegister, repositoryField)
    invokeInterface(timelineGetterReference, repositoryRegister)
    moveResult(timelineRegister, timelineGetterReference.returnType)
    invokeInterface(timelineIdentity.getter, repositoryRegister)
    moveResult(identityRegister, timelineIdentity.getter.returnType)
    iget(identityRegister, identityRegister, timelineIdentity.field)
    invokeVirtual(accountIdBridgeRef, receiverRegister)
    moveResult(accountIdRegister, "J")
}

private fun Block.emitReadTimelineState(
    targetRegister: Int,
    receiverRegister: Int,
    stateFlowField: FieldReference,
    stateGetValueReference: MethodReference,
    stateGetValueIsInterface: Boolean,
) {
    iget(targetRegister, receiverRegister, stateFlowField)
    checkCast(targetRegister, stateGetValueReference.definingClass)
    if (stateGetValueIsInterface) {
        invokeInterface(stateGetValueReference, targetRegister)
    } else {
        invokeVirtual(stateGetValueReference, targetRegister)
    }
    moveResult(targetRegister, OBJECT_DESCRIPTOR)
}

private fun Block.emitBuildHolder(
    positionsRegister: Int,
    indexRegister: Int,
    offsetRegister: Int,
    holderRegister: Int,
    holderDescriptor: String,
    holderConstructorRef: MethodReference,
) {
    constInt(indexRegister, 0)
    aget(indexRegister, positionsRegister, indexRegister)
    constInt(offsetRegister, 1)
    aget(offsetRegister, positionsRegister, offsetRegister)
    newInstance(holderRegister, holderDescriptor)
    invokeDirect(holderConstructorRef, holderRegister, indexRegister, offsetRegister)
}

private data class ResolvedComponentInterface(
    val descriptor: String,
    val postLoad: MutableMethod,
    val getter: com.android.tools.smali.dexlib2.iface.Method,
    val interfacePostLoad: com.android.tools.smali.dexlib2.iface.Method,
)

private data class DelegatingTimelineWrapper(
    val classDescriptor: String,
    val delegateGetter: MethodReference,
    val delegateGetterOpcode: Opcode,
)

private data class PostLoadScrollCallSite(
    val methodOwner: String,
    val methodName: String,
    val methodParameters: List<String>,
    val methodReturnType: String,
    val postLoadInvokeIndex: Int,
    val scrollInvokeIndex: Int,
    val moveResultRegister: Int,
    val scrollStateType: String,
    val scrollStateRegister: Int,
)

@Suppress("unused")
val restoreTimelinePositionPatch =
    patch(
        name = "NewX: Restore timeline position",
        description = "Persists supported timeline positions, then restores them after the app process restarts.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        val restoreTimelinePosition =
            newXToggle(
                id = "newx.timeline.restore_position",
                category = Categories.TIMELINE,
                strings = settingStrings("piko_newx_restore_timeline_position_title", summary = "piko_newx_restore_timeline_position_summary"),
                order = 150,
                defaultValue = true,
                rebootApp = true,
            )
        newXToggle(
            id = "newx.profile.restore_position",
            category = Categories.TIMELINE,
            strings = settingStrings("piko_newx_restore_profile_position_title", summary = "piko_newx_restore_profile_position_summary"),
            order = 151,
            defaultValue = false,
            rebootApp = true,
        )

        execute {
            // Disable startup trim either by zeroing entries-to-keep or bypassing the home-timeline gate.
            val homeStartTrimMatch =
                requireExactlyOne(
                    "NewX home timeline start-trim switch read",
                    NewXHomeStartTrimFingerprint.scopedMatchAll(),
                )
            val methodInstructions = homeStartTrimMatch.method.instructions.toList()
            val entriesToKeepIndices =
                methodInstructions.withIndex().mapNotNull { (index, instruction) ->
                    index.takeIf {
                        instruction.getReference<StringReference>()?.string == HOME_START_TRIM_SWITCH
                    }
                }
            val (trimInsertionIndex, trimTargetRegister) =
                if (entriesToKeepIndices.isNotEmpty()) {
                    val entriesIndex =
                        requireExactlyOne(
                            "NewX home timeline entries-to-keep switch load",
                            entriesToKeepIndices,
                        )
                    val moveResultIndex =
                        requireExactlyOne(
                            "NewX home timeline entries-to-keep getInt result",
                            ((entriesIndex + 1)..minOf(methodInstructions.lastIndex - 1, entriesIndex + 5)).mapNotNull { index ->
                                val call = methodInstructions[index]
                                val reference = call.getReference<MethodReference>() ?: return@mapNotNull null
                                val next = methodInstructions[index + 1]
                                (index + 1).takeIf {
                                    call.opcode == Opcode.INVOKE_INTERFACE &&
                                        reference.name == "getInt" &&
                                        reference.parameterTypes.map(CharSequence::toString) == listOf(STRING_DESCRIPTOR, "I") &&
                                        reference.returnType == "I" &&
                                        next.opcode == Opcode.MOVE_RESULT
                                }
                            },
                        )
                    val reg =
                        (methodInstructions[moveResultIndex] as? OneRegisterInstruction)?.registerA
                            ?: throw PatchException("NewX home timeline start-trim result has no register layout")
                    (moveResultIndex + 1) to reg
                } else {
                    val minEntriesIndex =
                        requireExactlyOne(
                            "NewX home timeline min-entries switch load",
                            methodInstructions.withIndex().mapNotNull { (index, instruction) ->
                                index.takeIf {
                                    instruction.getReference<StringReference>()?.string ==
                                        HOME_START_TRIM_MIN_ENTRIES_SWITCH
                                }
                            },
                        )
                    val windowStart = (minEntriesIndex - 15).coerceAtLeast(0)
                    val predicateIndex =
                        requireExactlyOne(
                            "NewX home timeline start-trim predicate call",
                            (windowStart until minEntriesIndex).filter { index ->
                                val insn = methodInstructions[index]
                                if (insn.opcode != Opcode.INVOKE_STATIC) return@filter false
                                val ref = insn.getReference<MethodReference>() ?: return@filter false
                                val params = ref.parameterTypes.map(CharSequence::toString)
                                params.size == 1 &&
                                    params[0].startsWith("Lcom/x/models/timelines/") &&
                                    ref.returnType == "Z"
                            },
                        )
                    val moveResult = methodInstructions.getOrNull(predicateIndex + 1) as? OneRegisterInstruction
                    val branch = methodInstructions.getOrNull(predicateIndex + 2) as? OneRegisterInstruction
                    if (moveResult?.opcode != Opcode.MOVE_RESULT ||
                        branch?.opcode !in setOf(Opcode.IF_NEZ, Opcode.IF_EQZ) ||
                        branch?.registerA != moveResult.registerA
                    ) {
                        throw PatchException(
                            "NewX home timeline start-trim predicate gate has unexpected instructions around $predicateIndex",
                        )
                    }
                    (predicateIndex + 2) to moveResult.registerA
                }
            homeStartTrimMatch.method.apply {
                val trimRead =
                    restoreTimelinePosition.injectRead(
                        method = this,
                        index = trimInsertionIndex,
                        excludedRegisters = listOf(trimTargetRegister),
                    )
                insertHook(
                    index = trimRead.nextIndex,
                    // Only the switch value changes; the branch that consumes it keeps its labels.
                    relocateBranchTargets = false,
                ) {
                    ifEqz(trimRead.register, Target.Original)
                    constInt(trimTargetRegister, 0)
                }
            }

            val userIdentifierSerializerMatch =
                requireExactlyOne(
                    "NewX UserIdentifier serializer class",
                    NewXUserIdentifierSerializerFingerprint.scopedMatchAll(),
                )
            val userIdentifierSerializerDescriptor = userIdentifierSerializerMatch.originalClassDef.type
            val userIdentifierDeserializer =
                requireExactlyOne(
                    "NewX UserIdentifier deserializer",
                    mutableClassDefBy(userIdentifierSerializerDescriptor).methods.filter { method ->
                        method.name == "deserialize" &&
                            method.parameterTypes.size == 1 &&
                            method.returnType == OBJECT_DESCRIPTOR
                    },
                )
            val userIdentifierDescriptor =
                requireExactlyOne(
                    "NewX UserIdentifier deserializer allocation type",
                    userIdentifierDeserializer.instructions.mapNotNull { instruction ->
                        if (instruction.opcode != Opcode.NEW_INSTANCE) return@mapNotNull null
                        instruction.getReference<TypeReference>()?.type
                    },
                )
            val userIdentifierIdField = requirePublicField(
                requireExactlyOne(
                    "NewX UserIdentifier account-id field",
                    mutableClassDefBy(userIdentifierDescriptor).fields.filter { field ->
                        !AccessFlags.STATIC.isSet(field.accessFlags) && field.type == "J"
                    },
                ),
                "NewX UserIdentifier account-id field",
            )

            val holderMatch =
                requireExactlyOne(
                    "NewX scroll-position holder",
                    NewXScrollPositionHolderFingerprint.scopedMatchAll(),
                )
            val holderDescriptor = holderMatch.originalClassDef.type
            requireExactlyOne(
                "NewX scroll-position holder constructor",
                mutableClassDefBy(holderDescriptor).methods.filter { method ->
                    method.name == "<init>" &&
                        method.parameterTypes.map(CharSequence::toString) == listOf("I", "I") &&
                        method.returnType == "V"
                },
            )
            val holderConstructorRef = methodReference("$holderDescriptor-><init>(II)V")
            val holderConstructorReference = "$holderDescriptor-><init>(II)V"
            val holderPositionFields =
                holderMatch.method.instructions.mapNotNull { instruction ->
                    if (instruction.opcode != Opcode.IGET) return@mapNotNull null
                    val field = instruction.getReference<FieldReference>() ?: return@mapNotNull null
                    field.takeIf {
                        it.definingClass == holderDescriptor &&
                            it.type == "I"
                    }
                }.distinctBy(FieldReference::toString)
            if (holderPositionFields.size != 2) {
                throw PatchException(
                    "Expected two ordered NewX scroll-position holder fields, found " +
                        "${holderPositionFields.size}: ${holderPositionFields.joinToString()}",
                )
            }
            val (positionIndexField, positionOffsetField) = holderPositionFields
            holderPositionFields.forEach { fieldReference ->
                requirePublicField(
                    requireExactlyOne(
                        "NewX scroll-position holder field definition $fieldReference",
                        mutableClassDefBy(holderDescriptor).fields.filter { field ->
                            field.toString() == fieldReference.toString()
                        },
                    ),
                    "NewX scroll-position holder field",
                )
            }

            val getterMatch =
                requireExactlyOne(
                    "NewX scroll-position getter",
                    scrollPositionGetterFingerprint(holderDescriptor).scopedMatchAll(),
                )
            var getterMethod = getterMatch.method
            val originalRegisterCount =
                getterMethod.implementation?.registerCount
                    ?: throw PatchException("NewX scroll-position getter has no implementation")
            val parameterRegisterCount = getterMethod.numberOfParameterRegisters
            if (AccessFlags.STATIC.isSet(getterMethod.accessFlags)) {
                throw PatchException("NewX scroll-position getter unexpectedly has no instance receiver")
            }
            val expandedMethod =
                getterMethod.cloneMutable(
                    additionalRegisters =
                        parameterRegisterCount +
                            RESTORE_TEMPORARY_REGISTER_COUNT +
                            FALLBACK_RESTORE_TEMPORARY_REGISTER_COUNT,
                )
            getterMatch.classDef.methods.remove(getterMethod)
            getterMatch.classDef.methods.add(expandedMethod)
            getterMethod = expandedMethod
            val expandedRegisterCount =
                getterMethod.implementation?.registerCount
                    ?: throw PatchException("NewX cloned scroll-position getter has no implementation")
            val scratchBase = originalRegisterCount
            val restoreRegisters = scratchBase..scratchBase + 1
            val fallbackRegisterStart = scratchBase + RESTORE_TEMPORARY_REGISTER_COUNT
            val fallbackRegisters =
                fallbackRegisterStart..
                    fallbackRegisterStart + FALLBACK_RESTORE_TEMPORARY_REGISTER_COUNT - 1
            val scratchLast = fallbackRegisters.last
            val shiftedParameterRegionStart = expandedRegisterCount - parameterRegisterCount
            if (scratchBase < 0 || scratchLast > 15 || scratchLast >= shiftedParameterRegionStart) {
                throw PatchException(
                    "NewX scroll-position getter scratch register range is invalid for " +
                        "${getterMatch.originalMethod}: originalRegisters=$originalRegisterCount, " +
                        "expandedRegisters=$expandedRegisterCount, " +
                        "parameterRegisters=$parameterRegisterCount, " +
                        "attemptedRange=v$scratchBase..v$scratchLast, " +
                        "shiftedParameterRegionStart=v$shiftedParameterRegionStart",
                )
            }

            val mapGetCandidates =
                getterMethod.instructions.withIndex().filter { indexedInstruction ->
                    if (indexedInstruction.value.opcode != Opcode.INVOKE_VIRTUAL) return@filter false
                    val reference = indexedInstruction.value.getReference<MethodReference>() ?: return@filter false
                    reference.definingClass == CONCURRENT_HASH_MAP_DESCRIPTOR &&
                        reference.name == "get" &&
                        reference.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;") &&
                        reference.returnType == "Ljava/lang/Object;"
                }
            val mapGetCandidate = requireExactlyOne("NewX timeline-position map read", mapGetCandidates)
            val mapGetIndex = mapGetCandidate.index
            val mapGetInstruction =
                mapGetCandidate.value as? FiveRegisterInstruction
                    ?: throw PatchException("NewX timeline-position map read has an unsupported register layout")
            if (mapGetInstruction.registerCount != 2) {
                throw PatchException(
                    "Unexpected NewX timeline-position map read register count: " +
                        mapGetInstruction.registerCount,
                )
            }
            val timelineRegister = mapGetInstruction.registerD
            if (timelineRegister !in 0..15) {
                throw PatchException("NewX timeline-type register is not encodable in invoke-virtual: v$timelineRegister")
            }
            val timelineResultCandidates =
                getterMethod.instructions.withIndex().mapNotNull { indexedInstruction ->
                    if (indexedInstruction.index >= mapGetIndex ||
                        indexedInstruction.value.opcode != Opcode.MOVE_RESULT_OBJECT
                    ) {
                        return@mapNotNull null
                    }
                    val resultRegister =
                        (indexedInstruction.value as? OneRegisterInstruction)?.registerA
                            ?: return@mapNotNull null
                    if (resultRegister != timelineRegister) return@mapNotNull null
                    val methodReference =
                        getterMethod.instructions
                            .getOrNull(indexedInstruction.index - 1)
                            ?.getReference<MethodReference>()
                            ?: return@mapNotNull null
                    val returnType = methodReference.returnType
                    if (!returnType.startsWith("L")) return@mapNotNull null
                    val isEnum =
                        runCatching { mutableClassDefBy(returnType).superclass == ENUM_DESCRIPTOR }
                            .getOrDefault(false)
                    if (!isEnum) return@mapNotNull null
                    indexedInstruction.index to methodReference
                }
            val timelineResultCandidate =
                requireExactlyOne(
                    "NewX timeline-type result feeding the map read",
                    timelineResultCandidates,
                )
            val timelineResultIndex = timelineResultCandidate.first

            val mapField =
                requireExactlyOne(
                    "NewX timeline-position map field",
                    getterMethod.instructions.mapNotNull { instruction ->
                        if (instruction.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
                        val field = instruction.getReference<FieldReference>() ?: return@mapNotNull null
                        field.takeIf { it.type == CONCURRENT_HASH_MAP_DESCRIPTOR }
                    },
                )
            val componentDescriptor = getterMatch.originalMethod.definingClass
            val componentAccountField = requirePublicField(
                requireExactlyOne(
                    "NewX timeline component UserIdentifier field",
                    mutableClassDefBy(componentDescriptor).fields.filter { field ->
                        !AccessFlags.STATIC.isSet(field.accessFlags) &&
                            field.type == userIdentifierDescriptor
                    },
                ),
                "NewX timeline component UserIdentifier field",
            )
            val componentClass = mutableClassDefBy(componentDescriptor)
            // Keep the wide field read in v0/v1; callers can have parameter registers above iget-wide's limit.
            componentClass.addSyntheticBridge(ACCOUNT_ID_BRIDGE_NAME, emptyList(), "J", 3) { bridge ->
                iget(0, bridge.p0Register, componentAccountField)
                ifEqz(0, Target.Local(ACCOUNT_ID_BRIDGE_NULL_LABEL))
                iget(0, 0, userIdentifierIdField)
                returnWide(0)
                label(ACCOUNT_ID_BRIDGE_NULL_LABEL)
                constLong(0, 0L)
                returnWide(0)
            }
            val accountIdBridgeRef = methodReference("$componentDescriptor->$ACCOUNT_ID_BRIDGE_NAME()J")
            val componentField =
                requireExactlyOne(
                    "NewX timeline-position map owner field",
                    getterMethod.instructions.mapNotNull { instruction ->
                        if (instruction.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
                        val field = instruction.getReference<FieldReference>() ?: return@mapNotNull null
                        field.takeIf {
                            it.definingClass == componentDescriptor &&
                                it.type == mapField.definingClass
                        }
                    },
                )
            if (mapField.definingClass == componentDescriptor) {
                throw PatchException("NewX timeline-position map unexpectedly belongs to the component")
            }
            requirePublicField(
                requireExactlyOne(
                    "NewX timeline-position map field definition",
                    mutableClassDefBy(mapField.definingClass).fields.filter { field ->
                        field.toString() == mapField.toString()
                    },
                ),
                "NewX timeline-position map field",
            )

            // `Target.Original` needs no anchor instruction, but the continuation still has to exist.
            if (timelineResultIndex + 1 >= getterMethod.instructions.size) {
                throw PatchException("NewX scroll-position getter continuation was not found")
            }
            val timelineGetterInstruction =
                getterMethod.instructions.getOrNull(timelineResultIndex - 1)
                    ?: throw PatchException("NewX timeline-type getter call was not found")
            val timelineGetterReference =
                timelineGetterInstruction.getReference<MethodReference>()
                    ?: throw PatchException("NewX timeline-type getter call has no method reference")
            val repositoryClass = mutableClassDefBy(timelineGetterReference.definingClass)
            val timelineIdentity =
                resolveTimelineIdentity(repositoryClass, timelineGetterReference.returnType, "NewX")
            val repositoryField =
                requireExactlyOne(
                    "NewX timeline repository field",
                    getterMethod.instructions.mapNotNull { instruction ->
                        if (instruction.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
                        val field = instruction.getReference<FieldReference>() ?: return@mapNotNull null
                        field.takeIf {
                            it.definingClass == componentDescriptor &&
                                it.type == timelineGetterReference.definingClass
                        }
                    },
                )
            val timelineGetterInvoke =
                timelineGetterInstruction as? FiveRegisterInstruction
                    ?: throw PatchException("NewX timeline-type getter call has an unsupported register layout")
            if (timelineGetterInvoke.registerCount != 1) {
                throw PatchException(
                    "Unexpected NewX timeline-type getter call register count: " +
                        timelineGetterInvoke.registerCount,
                )
            }
            val timelineGetterReceiverRegister = timelineGetterInvoke.registerC
            val mapOwnerRegister = restoreRegisters.first
            val positionsRegister = mapOwnerRegister
            val mapRegister = restoreRegisters.last
            val indexRegister = mapRegister
            val offsetRegister = timelineRegister
            val accountIdRegister = scratchBase + 2
            // The old `continue` label sat on the instruction after the enum result, so the block's
            // jumps have to land on that original instruction: `Target.Original` with the
            // insertion point's labels left in place, exactly like `addInstructions`.
            getterMethod.insertHook(
                index = timelineResultIndex + 1,
                relocateBranchTargets = false,
            ) {
                move(mapOwnerRegister, getterMethod.p0Register, OBJECT_DESCRIPTOR)
                iget(mapOwnerRegister, mapOwnerRegister, componentField)
                iget(mapRegister, mapOwnerRegister, mapField)
                invokeVirtual(methodReference(MAP_GET_DESCRIPTOR), mapRegister, timelineRegister)
                moveResult(positionsRegister, OBJECT_DESCRIPTOR)
                invokeStatic(methodReference(HAS_IN_MEMORY_POSITION_DESCRIPTOR), timelineRegister)
                moveResult(mapRegister, "Z")
                ifEqz(mapRegister, Target.Local(IGNORE_NATIVE_POSITION_LABEL))
                ifNez(positionsRegister, Target.Original)
                label(IGNORE_NATIVE_POSITION_LABEL)
                constInt(positionsRegister, 0)
                move(mapOwnerRegister, getterMethod.p0Register, OBJECT_DESCRIPTOR)
                iget(mapOwnerRegister, mapOwnerRegister, componentField)
                iget(mapRegister, mapOwnerRegister, mapField)
                invokeVirtual(methodReference(MAP_REMOVE_DESCRIPTOR), mapRegister, timelineRegister)
                moveResult(mapRegister, OBJECT_DESCRIPTOR)
                invokeInterface(timelineIdentity.getter, timelineGetterReceiverRegister)
                moveResult(mapRegister, timelineIdentity.getter.returnType)
                iget(mapRegister, mapRegister, timelineIdentity.field)
                invokeVirtual(accountIdBridgeRef, getterMethod.p0Register)
                moveResult(accountIdRegister, "J")
                invokeStatic(
                    methodReference(RESTORE_POSITION_DESCRIPTOR),
                    timelineRegister,
                    mapRegister,
                    accountIdRegister,
                    accountIdRegister + 1,
                )
                moveResult(positionsRegister, "[I")
                ifEqz(positionsRegister, Target.Original)
                emitBuildHolder(
                    positionsRegister = positionsRegister,
                    indexRegister = indexRegister,
                    offsetRegister = offsetRegister,
                    holderRegister = positionsRegister,
                    holderDescriptor = holderDescriptor,
                    holderConstructorRef = holderConstructorRef,
                )
                invokeInterface(timelineGetterReference, timelineGetterReceiverRegister)
                moveResult(timelineRegister, OBJECT_DESCRIPTOR)
                move(mapRegister, getterMethod.p0Register, OBJECT_DESCRIPTOR)
                iget(mapRegister, mapRegister, componentField)
                iget(mapRegister, mapRegister, mapField)
                invokeVirtual(methodReference(MAP_PUT_DESCRIPTOR), mapRegister, timelineRegister, positionsRegister)
                moveResult(mapRegister, OBJECT_DESCRIPTOR)
            }

            val fallbackHolderCandidates =
                getterMethod.instructions.withIndex().filter { indexedInstruction ->
                    if (indexedInstruction.value.opcode != Opcode.NEW_INSTANCE) return@filter false
                    if (indexedInstruction.value.getReference<TypeReference>()?.type != holderDescriptor) {
                        return@filter false
                    }
                    val holderRegister =
                        (indexedInstruction.value as? OneRegisterInstruction)?.registerA
                        ?: return@filter false
                    val constructor = getterMethod.instructions.getOrNull(indexedInstruction.index + 1)
                    val returnedHolder = getterMethod.instructions.getOrNull(indexedInstruction.index + 2)
                    constructor?.opcode == Opcode.INVOKE_DIRECT &&
                        constructor.getReference<MethodReference>()?.toString() == holderConstructorReference &&
                        returnedHolder?.opcode == Opcode.RETURN_OBJECT &&
                        (returnedHolder as? OneRegisterInstruction)?.registerA == holderRegister
                }
            val fallbackHolderCandidate =
                requireExactlyOne(
                    "NewX zero-position fallback holder allocation",
                    fallbackHolderCandidates,
                )
            val fallbackHolderRegister =
                (fallbackHolderCandidate.value as? OneRegisterInstruction)?.registerA
                    ?: throw PatchException("NewX zero-position fallback holder allocation has no register layout")
            val fallbackRepositoryRegister = fallbackRegisters.first
            val fallbackTimelineRegister = fallbackRegisters.first + 1
            val fallbackPositionsRegister = fallbackRegisters.first + 2
            val fallbackAccountIdRegister = fallbackRegisters.first + 3
            // Relocating branches keeps callers entering the fallback allocation running the setting
            // read and restore hook; `Target.Original` lands on the original holder allocation.
            getterMethod.insertHook(
                index = fallbackHolderCandidate.index,
                excludedRegisters =
                    restoreRegisters.toList() +
                        fallbackRegisters.toList() +
                        listOf(fallbackHolderRegister, getterMethod.p0Register),
                relocateBranchTargets = true,
            ) {
                val settingRegister = scratchRegister(RegisterLimit.FOUR_BIT)
                constString(settingRegister, restoreTimelinePosition.id)
                invokeStatic(methodReference(SETTING_READ_DESCRIPTOR), settingRegister)
                moveResult(settingRegister, "Z")
                ifEqz(settingRegister, Target.Original)
                emitTimelineKey(
                    receiverRegister = getterMethod.p0Register,
                    repositoryRegister = fallbackRepositoryRegister,
                    timelineRegister = fallbackTimelineRegister,
                    identityRegister = fallbackRepositoryRegister,
                    accountIdRegister = fallbackAccountIdRegister,
                    repositoryField = repositoryField,
                    timelineGetterReference = timelineGetterReference,
                    timelineIdentity = timelineIdentity,
                    accountIdBridgeRef = accountIdBridgeRef,
                )
                invokeStatic(
                    methodReference(RESTORE_POSITION_DESCRIPTOR),
                    fallbackTimelineRegister,
                    fallbackRepositoryRegister,
                    fallbackAccountIdRegister,
                    fallbackAccountIdRegister + 1,
                )
                moveResult(fallbackPositionsRegister, "[I")
                ifEqz(fallbackPositionsRegister, Target.Original)
                emitBuildHolder(
                    positionsRegister = fallbackPositionsRegister,
                    indexRegister = settingRegister,
                    offsetRegister = fallbackTimelineRegister,
                    holderRegister = fallbackRepositoryRegister,
                    holderDescriptor = holderDescriptor,
                    holderConstructorRef = holderConstructorRef,
                )
                returnObject(fallbackRepositoryRegister)
            }

            val saveMatch =
                requireExactlyOne(
                    "NewX save-scroll-position method",
                    saveScrollPositionFingerprint(componentDescriptor, holderDescriptor).scopedMatchAll(),
                )
            val originalSaveMethod = saveMatch.method
            if (originalSaveMethod.implementation == null) {
                throw PatchException("NewX save-scroll-position method has no implementation")
            }
            val saveMethod =
                originalSaveMethod.cloneMutable(
                    additionalRegisters = SAVE_SCRATCH_LOCALS,
                ).also { expandedMethod ->
                    saveMatch.classDef.methods.remove(originalSaveMethod)
                    saveMatch.classDef.methods.add(expandedMethod)
                }
            // The clone's fresh locals sit directly below the parameter block: registerCount minus the
            // parameter registers gives the first local that the clone added.
            val saveLocalBase =
                (saveMethod.implementation?.registerCount
                    ?: throw PatchException("NewX save-scroll-position clone has no implementation")) -
                    originalSaveMethod.numberOfParameterRegisters - SAVE_SCRATCH_LOCALS
            val saveInstructions = saveMethod.instructions.toList()
            val mapPutPairs =
                saveInstructions.withIndex().mapNotNull { (putIndex, instruction) ->
                    if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@mapNotNull null
                    val reference = instruction.getReference<MethodReference>() ?: return@mapNotNull null
                    if (reference.definingClass != CONCURRENT_HASH_MAP_DESCRIPTOR ||
                        reference.name != "put" ||
                        reference.parameterTypes.map(CharSequence::toString) !=
                            listOf("Ljava/lang/Object;", "Ljava/lang/Object;") ||
                        reference.returnType != "Ljava/lang/Object;"
                    ) {
                        return@mapNotNull null
                    }
                    val putInvoke = instruction as? FiveRegisterInstruction ?: return@mapNotNull null
                    if (putInvoke.registerCount != 3) return@mapNotNull null
                    val keyRegister = putInvoke.registerD
                    // 12.53 added an unrelated ConcurrentHashMap.put in the same dispatcher; only
                    // the timeline-position write is keyed by repository.timelineType().
                    val matchingReads =
                        saveInstructions.indices.filter { readIndex ->
                            if (readIndex + 2 >= putIndex) return@filter false
                            val read = saveInstructions[readIndex]
                            if (read.opcode != Opcode.IGET_OBJECT) return@filter false
                            if (read.getReference<FieldReference>()?.toString() != repositoryField.toString()) {
                                return@filter false
                            }
                            val fieldInstruction = read as? TwoRegisterInstruction ?: return@filter false
                            val getterInstruction = saveInstructions[readIndex + 1]
                            val getterReference =
                                getterInstruction.getReference<MethodReference>() ?: return@filter false
                            if (getterReference.toString() != timelineGetterReference.toString()) {
                                return@filter false
                            }
                            val getterInvoke = getterInstruction as? FiveRegisterInstruction ?: return@filter false
                            if (getterInvoke.registerCount != 1 ||
                                getterInvoke.registerC != fieldInstruction.registerA
                            ) {
                                return@filter false
                            }
                            val resultInstruction =
                                saveInstructions[readIndex + 2] as? OneRegisterInstruction ?: return@filter false
                            resultInstruction.opcode == Opcode.MOVE_RESULT_OBJECT &&
                                saveInstructions.valueReachesRegister(
                                    readIndex + 2,
                                    resultInstruction.registerA,
                                    putIndex,
                                    keyRegister,
                                )
                        }
                    if (matchingReads.isEmpty()) return@mapNotNull null
                    requireExactlyOne("NewX save-scroll-position repository read for put@$putIndex", matchingReads)
                    putIndex to putInvoke
                }
            val (mapPutIndex, mapPutInstruction) =
                requireExactlyOne("NewX timeline-position map write", mapPutPairs)
            val saveTimelineRegister = mapPutInstruction.registerD
            val saveHolderRegister = mapPutInstruction.registerE
            val saveMapRegister = mapPutInstruction.registerC
            if (saveTimelineRegister !in 0..15 ||
                saveHolderRegister !in 0..15 ||
                saveMapRegister !in 0..15
            ) {
                throw PatchException(
                    "NewX timeline-position save registers are not encodable: " +
                        "v$saveTimelineRegister, v$saveHolderRegister, v$saveMapRegister",
                )
            }
            // The save hook stages its six persistent-store argument words in the clone's fresh locals.

            // A timeline page that is created next to the visible one and removed before its posts
            // load still reports its list position, which Compose has reset to 0,0 on an empty list.
            // Saving that clobbers the real position in both the persistent store and X's in-memory
            // map, so the hook only saves while the timeline state is Success. The save method reads
            // that state itself: `iget stateFlow; check-cast; getValue; move-result; check-cast State`.
            val stateRead =
                requireExactlyOne(
                    "NewX save-scroll-position timeline state read",
                    saveMethod.instructions.indices.mapNotNull { index ->
                        val flowRead = saveMethod.instructions[index]
                        if (flowRead.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
                        val flowField = flowRead.getReference<FieldReference>() ?: return@mapNotNull null
                        if (flowField.definingClass != componentDescriptor) return@mapNotNull null
                        // Through 12.50 the flow field is cast to a concrete StateFlow before an
                        // invoke-virtual getValue; 12.52 types the field as the interface and calls
                        // invoke-interface. Pick the invoke opcode from the owner's access flags.
                        val flowCast = saveMethod.instructions.getOrNull(index + 1)
                            ?.takeIf { it.opcode == Opcode.CHECK_CAST }
                        val getValueIndex = if (flowCast != null) index + 2 else index + 1
                        val getValue = saveMethod.instructions.getOrNull(getValueIndex)
                        val result = saveMethod.instructions.getOrNull(getValueIndex + 1)
                        val stateCast = saveMethod.instructions.getOrNull(getValueIndex + 2)
                        if ((getValue?.opcode != Opcode.INVOKE_VIRTUAL &&
                                getValue?.opcode != Opcode.INVOKE_INTERFACE) ||
                            result?.opcode != Opcode.MOVE_RESULT_OBJECT ||
                            stateCast?.opcode != Opcode.CHECK_CAST
                        ) {
                            return@mapNotNull null
                        }
                        val getValueReference = getValue.getReference<MethodReference>() ?: return@mapNotNull null
                        if (flowCast != null &&
                            getValueReference.definingClass != flowCast.getReference<TypeReference>()?.type
                        ) {
                            return@mapNotNull null
                        }
                        if (getValueReference.name != "getValue" ||
                            getValueReference.parameterTypes.isNotEmpty() ||
                            getValueReference.returnType != OBJECT_DESCRIPTOR
                        ) {
                            return@mapNotNull null
                        }
                        val ownerIsInterface =
                            classDefByOrNull(getValueReference.definingClass)
                                ?.let { AccessFlags.INTERFACE.isSet(it.accessFlags) }
                                ?: (getValue.opcode == Opcode.INVOKE_INTERFACE)
                        val stateType = stateCast.getReference<TypeReference>()?.type ?: return@mapNotNull null
                        if (!stateType.startsWith("Lcom/x/urt/")) return@mapNotNull null
                        Triple(flowField, getValueReference, stateType) to ownerIsInterface
                    }.distinctBy { (read, _) -> "${read.first}|${read.second}|${read.third}" },
                )
            val (stateFlowField, stateGetValueReference, stateInterface) = stateRead.first
            val stateGetValueIsInterface = stateRead.second
            val timelineTypeDescriptor = timelineGetterReference.returnType
            // Success is the one state checked in this method that carries the timeline type.
            val successStateType =
                requireExactlyOne(
                    "NewX timeline Success state",
                    saveMethod.instructions.mapNotNull { instruction ->
                        if (instruction.opcode != Opcode.INSTANCE_OF) return@mapNotNull null
                        instruction.getReference<TypeReference>()?.type
                    }.distinct().filter { stateType ->
                        // Platform interfaces (for example Collection) are not APK-defined state classes.
                        val stateClass = classDefByOrNull(stateType) ?: return@filter false
                        stateClass.interfaces.contains(stateInterface) &&
                            stateClass.fields.any { field ->
                                !AccessFlags.STATIC.isSet(field.accessFlags) &&
                                    field.type == timelineTypeDescriptor
                            }
                    },
                )

            val successItemsField = requirePublicField(
                requireExactlyOne(
                    "NewX timeline Success items field",
                    mutableClassDefBy(successStateType).fields.filter { field ->
                        !AccessFlags.STATIC.isSet(field.accessFlags) &&
                            isAssignableTo(field.type, LIST_DESCRIPTOR)
                    },
                ),
                "NewX timeline Success items field",
            )

            // 12.48 and earlier ship a native TimelineResumePosition model + validator on the
            // component; 12.49 removed that native experiment while keeping the interface post-load
            // hook and Compose SideEffect scroll call site intact.
            val resumePositionMatch =
                requireAtMostOne(
                    "NewX TimelineResumePosition class",
                    Fingerprint(
                        definingClass = "Lcom/x/urt/",
                        name = "toString",
                        parameters = emptyList(),
                        returnType = STRING_DESCRIPTOR,
                        strings = listOf("TimelineResumePosition(entryId="),
                    ).scopedMatchAllOrNull().orEmpty(),
                )
            val resumePositionDescriptor = resumePositionMatch?.originalClassDef?.type
            val resumePositionClass = resumePositionDescriptor?.let(::mutableClassDefBy)
            val resumeEntryIdFieldReference =
                resumePositionClass?.let { cls ->
                    val field = requirePublicField(
                        requireExactlyOne(
                            "NewX TimelineResumePosition entry-id field",
                            cls.fields.filter { it.type == STRING_DESCRIPTOR },
                        ),
                        "NewX TimelineResumePosition field",
                    )
                    fieldReference("$resumePositionDescriptor->${field.name}:$STRING_DESCRIPTOR")
                }
            val resumeSortIndexFieldReference =
                resumePositionClass?.let { cls ->
                    val field = requirePublicField(
                        requireExactlyOne(
                            "NewX TimelineResumePosition sort-index field",
                            cls.fields.filter { it.type == "J" },
                        ),
                        "NewX TimelineResumePosition field",
                    )
                    fieldReference("$resumePositionDescriptor->${field.name}:J")
                }

            val extracted =
                resumePositionDescriptor?.let { descriptor ->
                    resolveInlineResumePositionFactory(
                        saveMethod,
                        listOf(successItemsField.type, LIST_DESCRIPTOR, holderDescriptor, INSTANT_DESCRIPTOR),
                        descriptor,
                        successItemsField,
                        saveHolderRegister,
                    ).also { result ->
                        if (componentClass.methods.any { it.name == result.method.name }) {
                            throw PatchException("NewX timeline component already has ${result.method.name}")
                        }
                        componentClass.methods.add(result.method)
                    }
                }
            val factoryReference = extracted?.method
            val clockNowReference = extracted?.clock
            val clockFieldDefinition =
                clockNowReference?.let { clockRef ->
                    requireExactlyOne(
                        "NewX timeline clock field definition",
                        componentClass.fields.filter { field ->
                            !AccessFlags.STATIC.isSet(field.accessFlags) &&
                                field.type == clockRef.definingClass
                        },
                    )
                }

            val cachedValidation: ResumePositionValidation?
            val resolvedInterface =
                if (resumePositionDescriptor != null) {
                    val (existingPostLoad, validation) = requireExactlyOne(
                        "NewX timeline post-load holder method",
                        componentClass.methods.mapNotNull { method ->
                            if (AccessFlags.STATIC.isSet(method.accessFlags) ||
                                method.parameterTypes.isNotEmpty() ||
                                method.returnType != holderDescriptor ||
                                method.implementation == null
                            ) {
                                return@mapNotNull null
                            }
                            resolveResumePositionValidation(method, resumePositionDescriptor)?.let { method to it }
                        },
                    ) { it.first.toString() }
                    cachedValidation = validation
                    val (ifaceDescriptor, ifaceGetter, ifacePostLoad) =
                        requireExactlyOne(
                            "NewX timeline component interface",
                            componentClass.interfaces.mapNotNull { interfaceDescriptor ->
                                val interfaceDefinition = mutableClassDefBy(interfaceDescriptor)
                                if (!AccessFlags.INTERFACE.isSet(interfaceDefinition.accessFlags)) {
                                    return@mapNotNull null
                                }
                                val ifaceGetter = interfaceDefinition.methods.singleOrNull { method ->
                                    !AccessFlags.STATIC.isSet(method.accessFlags) &&
                                        method.name == getterMethod.name &&
                                        method.parameterTypes.isEmpty() &&
                                        method.returnType == holderDescriptor
                                } ?: return@mapNotNull null
                                val ifacePostLoad = interfaceDefinition.methods.singleOrNull { method ->
                                    !AccessFlags.STATIC.isSet(method.accessFlags) &&
                                        method.name == existingPostLoad.name &&
                                        method.parameterTypes.isEmpty() &&
                                        method.returnType == holderDescriptor
                                } ?: return@mapNotNull null
                                Triple(interfaceDescriptor, ifaceGetter, ifacePostLoad)
                            },
                        )
                    ResolvedComponentInterface(ifaceDescriptor, existingPostLoad, ifaceGetter, ifacePostLoad)
                } else {
                    cachedValidation = null
                    val (ifaceDescriptor, ifaceGetter, ifacePostLoad) =
                        requireExactlyOne(
                            "NewX timeline component interface (no native resume)",
                            componentClass.interfaces.mapNotNull { interfaceDescriptor ->
                                val interfaceDefinition = mutableClassDefBy(interfaceDescriptor)
                                if (!AccessFlags.INTERFACE.isSet(interfaceDefinition.accessFlags)) {
                                    return@mapNotNull null
                                }
                                val ifaceGetter = interfaceDefinition.methods.singleOrNull { method ->
                                    !AccessFlags.STATIC.isSet(method.accessFlags) &&
                                        method.name == getterMethod.name &&
                                        method.parameterTypes.isEmpty() &&
                                        method.returnType == holderDescriptor
                                } ?: return@mapNotNull null
                                val defaultPostLoad =
                                    requireAtMostOne(
                                        "NewX timeline component interface default post-load method in $interfaceDescriptor",
                                        interfaceDefinition.methods.filter { method ->
                                            !AccessFlags.STATIC.isSet(method.accessFlags) &&
                                                !AccessFlags.ABSTRACT.isSet(method.accessFlags) &&
                                                method.name != getterMethod.name &&
                                                method.parameterTypes.isEmpty() &&
                                                method.returnType == holderDescriptor &&
                                                method.implementation != null
                                        },
                                    ) ?: return@mapNotNull null
                                Triple(interfaceDescriptor, ifaceGetter, defaultPostLoad)
                            },
                        )
                    val synthesizedPostLoad = componentClass.addSyntheticBridge(
                        name = ifacePostLoad.name,
                        parameters = emptyList(),
                        returnType = holderDescriptor,
                        registerCount = 2,
                        isSynthetic = false,
                    ) {
                        constInt(0, 0)
                        returnObject(0)
                    }
                    ResolvedComponentInterface(ifaceDescriptor, synthesizedPostLoad, ifaceGetter, ifacePostLoad)
                }
            val (componentInterfaceDescriptor, postLoadMethod, interfaceGetterMethod, interfacePostLoadMethod) =
                resolvedInterface
            val componentInterface = mutableClassDefBy(componentInterfaceDescriptor)

            val postLoadScrollCallSites =
                Fingerprint(
                    filters = listOf(
                        methodCall(
                            definingClass = componentInterfaceDescriptor,
                            name = interfacePostLoadMethod.name,
                            parameters = emptyList(),
                            returnType = holderDescriptor,
                        ),
                    ),
                ).matchAllOrNull().orEmpty().flatMap { match ->
                    val classDef = match.originalClassDef
                    val candidates = mutableListOf<PostLoadScrollCallSite>()
                    match.originalMethod.let methodLoop@{ method ->
                        val implementation = method.implementation ?: return@methodLoop
                        val instructions = implementation.instructions.toList()
                        instructions.forEachIndexed instructionLoop@{ postLoadInvokeIndex, instruction ->
                            if (instruction.opcode != Opcode.INVOKE_INTERFACE &&
                                instruction.opcode != Opcode.INVOKE_INTERFACE_RANGE
                            ) {
                                return@instructionLoop
                            }
                            val postLoadReference = instruction.getReference<MethodReference>()
                                ?: return@instructionLoop
                            if (postLoadReference.definingClass != componentInterfaceDescriptor ||
                                postLoadReference.name != interfacePostLoadMethod.name ||
                                postLoadReference.parameterTypes.isNotEmpty() ||
                                postLoadReference.returnType != holderDescriptor
                            ) {
                                return@instructionLoop
                            }

                            val moveResultIndex = postLoadInvokeIndex + 1
                            val moveResult = instructions.getOrNull(moveResultIndex) as? OneRegisterInstruction
                                ?: return@instructionLoop
                            if (instructions[moveResultIndex].opcode != Opcode.MOVE_RESULT_OBJECT) {
                                return@instructionLoop
                            }
                            // Instruction order is the contract: the first invoke after u() must be i(II)V.
                            val firstInvokeIndex =
                                (moveResultIndex + 1 until instructions.size).firstOrNull { index ->
                                    instructions[index].opcode in INVOKE_OPCODES
                                } ?: return@instructionLoop
                            val scrollInvoke = instructions[firstInvokeIndex]
                            if (scrollInvoke.opcode != Opcode.INVOKE_VIRTUAL &&
                                scrollInvoke.opcode != Opcode.INVOKE_VIRTUAL_RANGE
                            ) {
                                return@instructionLoop
                            }
                            val scrollReference = scrollInvoke.getReference<MethodReference>()
                                ?: return@instructionLoop
                            if (!scrollReference.definingClass.startsWith("Landroidx/compose/foundation/lazy/") ||
                                scrollReference.parameterTypes.map(CharSequence::toString) != listOf("I", "I") ||
                                scrollReference.returnType != "V"
                            ) {
                                return@instructionLoop
                            }
                            val scrollArguments = scrollInvoke.registersUsed
                            if (scrollArguments.size != 3) return@instructionLoop

                            val holderRegister = moveResult.registerA
                            val holderLoads =
                                (moveResultIndex + 1 until firstInvokeIndex).mapNotNull { index ->
                                    val holderLoad = instructions[index]
                                    if (holderLoad.opcode != Opcode.IGET) return@mapNotNull null
                                    val field = holderLoad.getReference<FieldReference>()
                                        ?: return@mapNotNull null
                                    val registers = holderLoad as? TwoRegisterInstruction
                                        ?: return@mapNotNull null
                                    if (field.definingClass != holderDescriptor ||
                                        field.type != "I" ||
                                        registers.registerB != holderRegister
                                    ) {
                                        return@mapNotNull null
                                    }
                                    registers.registerA
                                }
                            if (holderLoads.size != 2 ||
                                holderLoads.toSet() != scrollArguments.drop(1).toSet() ||
                                scrollArguments.drop(1).toSet().size != 2
                            ) {
                                return@instructionLoop
                            }

                            candidates.add(
                                PostLoadScrollCallSite(
                                    methodOwner = classDef.type,
                                    methodName = method.name,
                                    methodParameters = method.parameterTypes.map(CharSequence::toString),
                                    methodReturnType = method.returnType,
                                    postLoadInvokeIndex = postLoadInvokeIndex,
                                    scrollInvokeIndex = firstInvokeIndex,
                                    moveResultRegister = holderRegister,
                                    scrollStateType = scrollReference.definingClass,
                                    scrollStateRegister = scrollArguments.first(),
                                ),
                            )
                        }
                    }
                    candidates
                }
            val postLoadScrollCallSite =
                requireExactlyOne(
                    "NewX timeline post-load LazyListState scroll call site",
                    postLoadScrollCallSites,
                )
            if (postLoadScrollCallSite.scrollStateRegister == postLoadScrollCallSite.moveResultRegister) {
                throw PatchException(
                    "NewX post-load LazyListState receiver aliases the u() holder result register: " +
                        postLoadScrollCallSite,
                )
            }
            val postLoadCallSiteMethod =
                requireExactlyOne(
                    "NewX timeline post-load call-site method",
                    mutableClassDefBy(postLoadScrollCallSite.methodOwner).methods.filter { method ->
                        method.name == postLoadScrollCallSite.methodName &&
                            method.parameterTypes.map(CharSequence::toString) ==
                                postLoadScrollCallSite.methodParameters &&
                            method.returnType == postLoadScrollCallSite.methodReturnType
                    },
                )
            val postLoadCallSiteImplementation = postLoadCallSiteMethod.implementation
                ?: throw PatchException("NewX timeline post-load call site has no implementation")
            val postLoadCallSiteInstructions = postLoadCallSiteImplementation.instructions
            val overwrittenScrollStateRegisters =
                (postLoadScrollCallSite.postLoadInvokeIndex + 1 until postLoadScrollCallSite.scrollInvokeIndex)
                    .filter { index ->
                        postLoadCallSiteInstructions[index].destinationRegisterOrNull() ==
                            postLoadScrollCallSite.scrollStateRegister
                    }
            if (overwrittenScrollStateRegisters.isNotEmpty()) {
                throw PatchException(
                    "NewX post-load LazyListState receiver v${postLoadScrollCallSite.scrollStateRegister} " +
                        "is overwritten between u() and i(II)V at instructions " +
                        overwrittenScrollStateRegisters.joinToString(),
                )
            }

            val rowKeyMatch =
                requireExactlyOne(
                    "NewX RegularItem row-key class",
                    Fingerprint(
                        definingClass = "Lcom/x/urt/",
                        name = "toString",
                        parameters = emptyList(),
                        returnType = STRING_DESCRIPTOR,
                        strings = listOf("RegularItem(entryId="),
                    ).scopedMatchAll(),
                )
            val rowKeyDescriptor = rowKeyMatch.originalClassDef.type
            val rowKeyConstructor =
                requireExactlyOne(
                    "NewX RegularItem row-key constructor",
                    mutableClassDefBy(rowKeyDescriptor).methods.filter { method ->
                        method.name == "<init>" &&
                            method.parameterTypes.map(CharSequence::toString) == listOf(STRING_DESCRIPTOR, "J") &&
                            method.returnType == "V"
                    },
                )
            val rowKeyConstructorReference =
                methodReference("$rowKeyDescriptor->${rowKeyConstructor.name}(${STRING_DESCRIPTOR}J)V")

            val scrollStateClass = mutableClassDefBy(postLoadScrollCallSite.scrollStateType)
            val scrollPositionCandidates =
                scrollStateClass.fields.mapNotNull { scrollPositionField ->
                    if (AccessFlags.STATIC.isSet(scrollPositionField.accessFlags) ||
                        !scrollPositionField.type.startsWith("L")
                    ) {
                        return@mapNotNull null
                    }
                    val positionClass =
                        runCatching { mutableClassDefBy(scrollPositionField.type) }.getOrNull()
                            ?: return@mapNotNull null
                    val keyFields =
                        positionClass.fields.filter { field ->
                            !AccessFlags.STATIC.isSet(field.accessFlags) &&
                                field.type == OBJECT_DESCRIPTOR
                        }
                    if (keyFields.size != 1) return@mapNotNull null
                    scrollPositionField to
                        requireExactlyOne(
                            "NewX Compose remembered-key field in ${scrollPositionField.type}",
                            keyFields,
                        )
                }
            val (scrollPositionField, scrollPositionKeyField) =
                requireExactlyOne(
                    "NewX LazyListState scroll-position and remembered-key fields",
                    scrollPositionCandidates,
                )
            requirePublicField(scrollPositionField, "NewX LazyListState scroll-position field")
            requirePublicField(scrollPositionKeyField, "NewX Compose scroll-position key field")
            if (AccessFlags.FINAL.isSet(scrollPositionKeyField.accessFlags)) {
                throw PatchException("NewX Compose scroll-position key field is final: $scrollPositionKeyField")
            }
            val scrollPositionFieldReference =
                fieldReference(
                    "${postLoadScrollCallSite.scrollStateType}->" +
                        "${scrollPositionField.name}:${scrollPositionField.type}",
                )
            val scrollPositionKeyFieldReference =
                fieldReference(
                    "${scrollPositionField.type}->${scrollPositionKeyField.name}:${OBJECT_DESCRIPTOR}",
                )

            if (AccessFlags.ABSTRACT.isSet(interfacePostLoadMethod.accessFlags) ||
                interfacePostLoadMethod.implementation == null
            ) {
                throw PatchException(
                    "NewX timeline component interface post-load method is not a default method: " +
                        "$componentInterfaceDescriptor->$interfacePostLoadMethod",
                )
            }

            val delegatingTimelineWrappers =
                Fingerprint(
                    filters = listOf(
                        methodCall(
                            definingClass = componentInterfaceDescriptor,
                            name = interfaceGetterMethod.name,
                            parameters = emptyList(),
                            returnType = holderDescriptor,
                        ),
                    ),
                ).matchAllOrNull().orEmpty().map { it.originalClassDef }.distinctBy { it.type }.flatMap { classDef ->
                    val classDescriptor = classDef.type
                    if (classDescriptor == componentDescriptor ||
                        classDef.interfaces.none { it.toString() == componentInterfaceDescriptor }
                    ) {
                        return@flatMap emptyList()
                    }
                    if (classDef.methods.any { method ->
                            method.name == postLoadMethod.name &&
                                method.parameterTypes.isEmpty() &&
                                method.returnType == holderDescriptor
                        }
                    ) {
                        return@flatMap emptyList()
                    }

                    val wrapperGetterMethods =
                        classDef.methods.filter { method ->
                            !AccessFlags.STATIC.isSet(method.accessFlags) &&
                                method.name == getterMethod.name &&
                                method.parameterTypes.isEmpty() &&
                                method.returnType == holderDescriptor
                        }
                    if (wrapperGetterMethods.isEmpty()) return@flatMap emptyList()

                    val wrapperGetter =
                        requireExactlyOne(
                            "NewX timeline wrapper getter in $classDescriptor",
                            wrapperGetterMethods,
                        )
                    val implementation = wrapperGetter.implementation ?: return@flatMap emptyList()
                    if (AccessFlags.ABSTRACT.isSet(wrapperGetter.accessFlags)) return@flatMap emptyList()
                    val instructions = implementation.instructions.toList()
                    if (instructions.size != 5) return@flatMap emptyList()

                    val p0Register = implementation.registerCount - 1
                    val delegateInvoke = instructions[0]
                    if (delegateInvoke.opcode != Opcode.INVOKE_VIRTUAL &&
                        delegateInvoke.opcode != Opcode.INVOKE_DIRECT
                    ) {
                        return@flatMap emptyList()
                    }
                    val delegateInvokeRegisters = delegateInvoke as? FiveRegisterInstruction
                        ?: return@flatMap emptyList()
                    if (delegateInvokeRegisters.registerCount != 1 ||
                        delegateInvokeRegisters.registerC != p0Register
                    ) {
                        return@flatMap emptyList()
                    }
                    val delegateGetter = delegateInvoke.getReference<MethodReference>()
                        ?: return@flatMap emptyList()
                    if (delegateGetter.parameterTypes.isNotEmpty() ||
                        delegateGetter.returnType != componentInterfaceDescriptor
                    ) {
                        return@flatMap emptyList()
                    }

                    val delegateResult = instructions[1] as? OneRegisterInstruction
                        ?: return@flatMap emptyList()
                    if (instructions[1].opcode != Opcode.MOVE_RESULT_OBJECT) {
                        return@flatMap emptyList()
                    }
                    val interfaceInvoke = instructions[2]
                    if (interfaceInvoke.opcode != Opcode.INVOKE_INTERFACE) return@flatMap emptyList()
                    val interfaceInvokeRegisters = interfaceInvoke as? FiveRegisterInstruction
                        ?: return@flatMap emptyList()
                    if (interfaceInvokeRegisters.registerCount != 1 ||
                        interfaceInvokeRegisters.registerC != delegateResult.registerA
                    ) {
                        return@flatMap emptyList()
                    }
                    val interfaceGetter = interfaceInvoke.getReference<MethodReference>()
                        ?: return@flatMap emptyList()
                    if (interfaceGetter.definingClass != componentInterfaceDescriptor ||
                        interfaceGetter.name != interfaceGetterMethod.name ||
                        interfaceGetter.parameterTypes.isNotEmpty() ||
                        interfaceGetter.returnType != holderDescriptor
                    ) {
                        return@flatMap emptyList()
                    }

                    val getterResult = instructions[3] as? OneRegisterInstruction
                        ?: return@flatMap emptyList()
                    val returnInstruction = instructions[4] as? OneRegisterInstruction
                        ?: return@flatMap emptyList()
                    if (instructions[3].opcode != Opcode.MOVE_RESULT_OBJECT ||
                        instructions[4].opcode != Opcode.RETURN_OBJECT ||
                        returnInstruction.registerA != getterResult.registerA
                    ) {
                        return@flatMap emptyList()
                    }

                    listOf(DelegatingTimelineWrapper(classDescriptor, delegateGetter, delegateInvoke.opcode))
                }
            if (delegatingTimelineWrappers.isEmpty()) {
                throw PatchException(
                    "NewX delegating timeline wrappers missing the post-load override were not found; " +
                        "matching wrappers: none",
                )
            }
            val componentPostLoadReference =
                methodReference("$componentInterfaceDescriptor->${postLoadMethod.name}()$holderDescriptor")

            componentClass.addSyntheticBridge(
                name = APPLY_ANCHOR_KEY_BRIDGE_NAME,
                parameters = listOf(postLoadScrollCallSite.scrollStateType),
                returnType = "V",
                registerCount = 6,
                isStatic = true,
            ) { bridge ->
                invokeStatic(
                    methodReference(
                        "$TIMELINE_POSITION_STORE_DESCRIPTOR->takeStagedAnchorEntryId()$STRING_DESCRIPTOR",
                    ),
                )
                moveResult(0, STRING_DESCRIPTOR)
                ifEqz(0, Target.Local(APPLY_ANCHOR_KEY_NULL_LABEL))
                invokeStatic(
                    methodReference("$TIMELINE_POSITION_STORE_DESCRIPTOR->stagedAnchorSortIndex()J"),
                )
                moveResult(1, "J")
                newInstance(3, rowKeyDescriptor)
                invokeDirect(rowKeyConstructorReference, 3, 0, 1, 2)
                iget(4, bridge.p0Register, scrollPositionFieldReference)
                iput(3, 4, scrollPositionKeyFieldReference)
                label(APPLY_ANCHOR_KEY_NULL_LABEL)
                returnVoid()
            }

            // i(II) is requestScrollToItem: it forces a remeasure but forgets Compose's first-item key. Writing the
            // staged key right after it puts the key in place for that forced measure, which relocates to its row.
            // Writing it without a scroll request left the list at the raw index until something else remeasured.
            // The u() hook stages the key in this call stack; i(II) only runs when u() returned a position.
            postLoadCallSiteMethod.insertHook(
                index = postLoadScrollCallSite.scrollInvokeIndex + 1,
                relocateBranchTargets = false,
            ) {
                invokeStatic(
                    methodReference(
                        "$componentDescriptor->$APPLY_ANCHOR_KEY_BRIDGE_NAME(" +
                            "${postLoadScrollCallSite.scrollStateType})V",
                    ),
                    postLoadScrollCallSite.scrollStateRegister,
                )
            }

            // The interface default returns null, so wrappers without an override hide the component's post-load restore.
            delegatingTimelineWrappers.forEach { wrapper ->
                mutableClassDefBy(wrapper.classDescriptor).addSyntheticBridge(
                    name = postLoadMethod.name,
                    parameters = emptyList(),
                    returnType = holderDescriptor,
                    registerCount = 2,
                    isSynthetic = false,
                ) { bridge ->
                    when (wrapper.delegateGetterOpcode) {
                        Opcode.INVOKE_VIRTUAL -> invokeVirtual(wrapper.delegateGetter, bridge.p0Register)
                        Opcode.INVOKE_DIRECT -> invokeDirect(wrapper.delegateGetter, bridge.p0Register)
                        else -> throw PatchException(
                            "Unsupported NewX timeline wrapper delegate invocation: " +
                                "${wrapper.delegateGetterOpcode} in ${wrapper.classDescriptor}",
                        )
                    }
                    moveResult(0, componentInterfaceDescriptor)
                    invokeInterface(componentPostLoadReference, 0)
                    moveResult(0, holderDescriptor)
                    returnObject(0)
                }
            }

            val validatorItemIndexFieldReference: FieldReference?
            val matcherReference: MethodReference?
            val itemDescriptor: String
            val itemEntryIdGetter: MethodReference
            val itemSortIndexGetter: MethodReference
            if (cachedValidation != null && resumePositionClass != null) {
                validatorItemIndexFieldReference = cachedValidation.itemIndexField
                requirePublicField(
                    requireExactlyOne(
                        "NewX timeline resume-position item-index field definition",
                        resumePositionClass.fields.filter { field ->
                            field.toString() == validatorItemIndexFieldReference.toString()
                        },
                    ),
                    "NewX TimelineResumePosition item-index field",
                )
                val resolvedMatcher = cachedValidation.matcher
                matcherReference = resolvedMatcher
                itemDescriptor = resolvedMatcher.parameterTypes.first().toString()
                if (classDefByOrNull(itemDescriptor)?.accessFlags?.let(AccessFlags.INTERFACE::isSet) != true) {
                    throw PatchException("NewX TimelineItem matcher no longer takes an interface: $resolvedMatcher")
                }
                val matcherMethod = requireExactlyOne(
                    "NewX TimelineItem matcher method definition",
                    mutableClassDefBy(resolvedMatcher.definingClass).methods.filter { method ->
                        AccessFlags.STATIC.isSet(method.accessFlags) &&
                            method.name == resolvedMatcher.name &&
                            method.parameterTypes.map(CharSequence::toString) ==
                                resolvedMatcher.parameterTypes.map(CharSequence::toString) &&
                            method.returnType == "Z"
                    },
                )
                // The matcher compares the item's entry id and sort index. Its two getters are reused for
                // the entry-id-only fallback, which finds a row whose sort index changed across a reload.
                val matcherItemGetters =
                    matcherMethod.instructions.mapNotNull { instruction ->
                        if (instruction.opcode != Opcode.INVOKE_INTERFACE) return@mapNotNull null
                        instruction.getReference<MethodReference>()?.takeIf { reference ->
                            reference.definingClass == itemDescriptor && reference.parameterTypes.isEmpty()
                        }
                    }
                itemEntryIdGetter =
                    requireExactlyOne(
                        "NewX TimelineItem entry-id getter",
                        matcherItemGetters.filter { it.returnType == STRING_DESCRIPTOR },
                    )
                itemSortIndexGetter =
                    requireExactlyOne(
                        "NewX TimelineItem sort-index getter",
                        matcherItemGetters.filter { it.returnType == "J" },
                    )
            } else {
                validatorItemIndexFieldReference = null
                matcherReference = null
                // Resolve the UrtTimelineItem interface from the component interface's (I, Item) presenter method.
                val itemInterfaceCandidates =
                    componentInterface.methods.mapNotNull { method ->
                        val params = method.parameterTypes.map(CharSequence::toString)
                        if (params.size != 2 || params[0] != "I") return@mapNotNull null
                        val candidateType = params[1]
                        if (!candidateType.startsWith("Lcom/x/models/timelines/items/")) return@mapNotNull null
                        val candidateDef = classDefByOrNull(candidateType) ?: return@mapNotNull null
                        candidateType.takeIf { AccessFlags.INTERFACE.isSet(candidateDef.accessFlags) }
                    }.distinct()
                itemDescriptor = requireExactlyOne("NewX TimelineItem interface from $componentInterfaceDescriptor", itemInterfaceCandidates)
                val itemInterfaceDef = classDefByOrNull(itemDescriptor)
                    ?: throw PatchException("NewX TimelineItem interface is missing: $itemDescriptor")
                val entryIdMethod =
                    requireExactlyOne(
                        "NewX TimelineItem entry-id getter on $itemDescriptor",
                        itemInterfaceDef.methods.filter { method ->
                            !AccessFlags.STATIC.isSet(method.accessFlags) &&
                                method.parameterTypes.isEmpty() &&
                                method.returnType == STRING_DESCRIPTOR
                        },
                    )
                val sortIndexMethod =
                    requireExactlyOne(
                        "NewX TimelineItem sort-index getter on $itemDescriptor",
                        itemInterfaceDef.methods.filter { method ->
                            !AccessFlags.STATIC.isSet(method.accessFlags) &&
                                method.parameterTypes.isEmpty() &&
                                method.returnType == "J"
                        },
                    )
                itemEntryIdGetter = methodReference("$itemDescriptor->${entryIdMethod.name}()$STRING_DESCRIPTOR")
                itemSortIndexGetter = methodReference("$itemDescriptor->${sortIndexMethod.name}()J")
            }

            val eventHolderLoad =
                requireExactlyOne(
                    "NewX save event holder load",
                    saveMethod.instructions.withIndex().filter { indexedInstruction ->
                        if (indexedInstruction.index >= mapPutIndex ||
                            indexedInstruction.value.opcode != Opcode.IGET_OBJECT
                        ) {
                            return@filter false
                        }
                        val field = indexedInstruction.value.getReference<FieldReference>() ?: return@filter false
                        val registers = indexedInstruction.value as? TwoRegisterInstruction ?: return@filter false
                        field.type == holderDescriptor &&
                            registers.registerA == saveHolderRegister
                    },
                )
            val eventHolderField =
                eventHolderLoad.value.getReference<FieldReference>()
                    ?: throw PatchException("NewX save event holder load has no field reference")
            val eventType = eventHolderField.definingClass
            val eventRegister = (eventHolderLoad.value as TwoRegisterInstruction).registerB
            val eventHolderFieldDefinition = requirePublicField(
                requireExactlyOne(
                    "NewX save event holder field definition",
                    mutableClassDefBy(eventType).fields.filter { field ->
                        field.toString() == eventHolderField.toString()
                    },
                ),
                "NewX save event holder field",
            )
            val eventRowsField =
                if (factoryReference != null) {
                    val field = requirePublicField(
                        requireExactlyOne(
                            "NewX save event visible-rows field",
                            mutableClassDefBy(eventType).fields.filter { candidate ->
                                !AccessFlags.STATIC.isSet(candidate.accessFlags) &&
                                    isAssignableTo(candidate.type, LIST_DESCRIPTOR)
                            },
                        ),
                        "NewX save event visible-rows field",
                    )
                    val factoryRowsType = factoryReference.parameterTypes[1].toString()
                    if (field.type != factoryRowsType) {
                        throw PatchException(
                            "NewX save event visible-rows field type ${field.type} disagrees with " +
                                "extracted factory parameter type $factoryRowsType",
                        )
                    }
                    val eventRegisterWrite =
                        (eventHolderLoad.index + 1 until mapPutIndex).firstOrNull { index ->
                            saveMethod.instructions[index].destinationRegisterOrNull() == eventRegister
                        }
                    if (eventRegisterWrite != null) {
                        throw PatchException(
                            "NewX save event register v$eventRegister is overwritten before map put at instruction $eventRegisterWrite",
                        )
                    }
                    field
                } else {
                    null
                }

            // Skipping the write must not skip the rest of the save method: 12.34 keeps working on the
            // timeline state after the map put. The skip branch targets the instruction after the put,
            // which is only correct when nothing consumes the put's result.
            val resultOpcode = saveMethod.instructions.getOrNull(mapPutIndex + 1)?.opcode
            if (resultOpcode != null && resultOpcode in MOVE_RESULT_OPCODES) {
                throw PatchException("NewX timeline-position map write has result handling; the skip target would drop it")
            }

            // Ranked Following uses the same shared save method as Latest Following, but
            // its Compose scroll policy has `a == false`. The original method branches
            // around the map write in that case, so the persistent store hook below never
            // receives a position. The policy class is R8-renamed between releases; keep
            // the semantic layout-package/boolean/branch shape as the release anchor.
            val layoutPolicyGateCandidates =
                saveMethod.instructions.withIndex().filter { indexedInstruction ->
                    if (indexedInstruction.value.opcode != Opcode.IGET_BOOLEAN) return@filter false
                    val field = indexedInstruction.value.getReference<FieldReference>() ?: return@filter false
                    field.type == "Z" &&
                        field.definingClass.startsWith("Landroidx/compose/foundation/layout/") &&
                        saveMethod.instructions.getOrNull(indexedInstruction.index + 1)?.opcode == Opcode.IF_EQZ
                }
            val layoutPolicyGateIndex =
                requireExactlyOne(
                    "NewX Ranked Following save-policy gate",
                    layoutPolicyGateCandidates,
                ).index
            // Raw smali replacement: the typed API only emits through hooks, so the standalone `nop`
            // that neutralizes the gate branch has no typed primitive - `insertHook` here would
            // leave the branch in place and put the nop in front of it instead.
            saveMethod.replaceInstruction(
                layoutPolicyGateIndex + 1,
                "nop",
            )
            val nativeResumeBypassIndex =
                if (extracted != null) {
                    val bypassIndex = resolveNativeResumePositionBypassReturn(
                        saveMethod,
                        mapPutIndex,
                        extracted.nativeFactoryStartIndex,
                        extracted.nativeResultIndex,
                    )
                    requireSafeRelocatedSaveHook(
                        saveMethod,
                        extracted.nativeResultIndex,
                        "native resume-position result",
                    )
                    requireSafeRelocatedSaveHook(
                        saveMethod,
                        bypassIndex,
                        "native resume-position bypass",
                    )
                    requireSafeSaveEntryInitialization(saveMethod)
                    bypassIndex
                } else {
                    null
                }
            // The put's map and key are live until the put, so they are spilled into fresh locals and reused as
            // 4-bit scratch. The holder is only read, so it stays in place. Every path restores the map and key
            // before the put, and the not-loaded path then skips only the put.
            val spilledMap = saveLocalBase
            val spilledKey = saveLocalBase + 1
            val loadedFlag = saveLocalBase + 2
            val timelineArgument = saveLocalBase + 3
            val identityArgument = saveLocalBase + 4
            val accountIdArgument = saveLocalBase + 5
            val indexArgument = saveLocalBase + 7
            val offsetArgument = saveLocalBase + 8
            val anchorPending = saveLocalBase + 9
            val anchorEvent = saveLocalBase + 10
            val saveAnchorParamType = if (extracted != null) eventType else holderDescriptor
            componentClass.addSyntheticBridge(
                name = SAVE_ANCHOR_BRIDGE_NAME,
                parameters = listOf(saveAnchorParamType),
                returnType = "V",
                registerCount = 16,
            ) { bridge ->
                emitReadTimelineState(4, bridge.p0Register, stateFlowField, stateGetValueReference, stateGetValueIsInterface)
                instanceOf(5, 4, successStateType)
                ifEqz(5, Target.Local(SAVE_ANCHOR_RETURN_LABEL))
                checkCast(4, successStateType)
                iget(
                    4,
                    4,
                    fieldReference(
                        "$successStateType->${successItemsField.name}:${successItemsField.type}",
                    ),
                )
                emitTimelineKey(
                    receiverRegister = bridge.p0Register,
                    repositoryRegister = 12,
                    timelineRegister = 0,
                    identityRegister = 1,
                    accountIdRegister = 2,
                    repositoryField = repositoryField,
                    timelineGetterReference = timelineGetterReference,
                    timelineIdentity = timelineIdentity,
                    accountIdBridgeRef = accountIdBridgeRef,
                )
                // Keep the native map save and extension account tracking intact, but do not
                // build an anchor for a disabled/unsupported persistence scope.
                invokeStatic(methodReference(SHOULD_SAVE_ANCHOR_DESCRIPTOR), 0, 2, 3)
                moveResult(5, "Z")
                ifEqz(5, Target.Local(SAVE_ANCHOR_RETURN_LABEL))
                if (extracted != null &&
                    factoryReference != null &&
                    eventRowsField != null &&
                    clockFieldDefinition != null &&
                    resumeEntryIdFieldReference != null &&
                    resumeSortIndexFieldReference != null &&
                    validatorItemIndexFieldReference != null
                ) {
                    iget(
                        8,
                        bridge.p0Register + 1,
                        fieldReference("$eventType->${eventRowsField.name}:${eventRowsField.type}"),
                    )
                    iget(9, bridge.p0Register + 1, eventHolderField)
                    iget(10, bridge.p0Register, clockFieldDefinition)
                    invokeInterface(extracted.clock, 10)
                    moveResult(10, INSTANT_DESCRIPTOR)
                    invokeStatic(factoryReference, 4, 8, 9, 10)
                    moveResult(11, resumePositionDescriptor)
                    ifEqz(11, Target.Local(SAVE_ANCHOR_NULL_LABEL))
                    iget(4, 11, resumeEntryIdFieldReference)
                    iget(5, 11, resumeSortIndexFieldReference)
                    iget(7, 11, validatorItemIndexFieldReference)
                } else {
                    // 12.49+ has no native TimelineResumePosition factory: resolve the anchor item
                    // directly from Success.items[holder.firstVisibleItemIndex].
                    move(10, bridge.p0Register + 1, holderDescriptor)
                    iget(7, 10, positionIndexField)
                    ifLtz(7, Target.Local(SAVE_ANCHOR_NULL_LABEL))
                    invokeInterface(methodReference("$LIST_DESCRIPTOR->size()I"), 4)
                    moveResult(8, "I")
                    ifGe(7, 8, Target.Local(SAVE_ANCHOR_NULL_LABEL))
                    invokeInterface(methodReference("$LIST_DESCRIPTOR->get(I)$OBJECT_DESCRIPTOR"), 4, 7)
                    moveResult(11, OBJECT_DESCRIPTOR)
                    instanceOf(8, 11, itemDescriptor)
                    ifEqz(8, Target.Local(SAVE_ANCHOR_NULL_LABEL))
                    checkCast(11, itemDescriptor)
                    invokeInterface(itemEntryIdGetter, 11)
                    moveResult(4, STRING_DESCRIPTOR)
                    invokeInterface(itemSortIndexGetter, 11)
                    moveResult(5, "J")
                }
                goto(Target.Local(SAVE_ANCHOR_SUCCESS_LABEL))
                label(SAVE_ANCHOR_NULL_LABEL)
                constInt(4, 0)
                constLong(5, 0L)
                constInt(7, 0)
                label(SAVE_ANCHOR_SUCCESS_LABEL)
                invokeStatic(methodReference(SAVE_ANCHOR_DESCRIPTOR), 0, 1, 2, 3, 4, 5, 6, 7)
                label(SAVE_ANCHOR_RETURN_LABEL)
                returnVoid()
            }
            if (extracted != null &&
                nativeResumeBypassIndex != null &&
                resumeEntryIdFieldReference != null &&
                resumeSortIndexFieldReference != null &&
                validatorItemIndexFieldReference != null
            ) {
                componentClass.addSyntheticBridge(
                    name = SAVE_NATIVE_ANCHOR_BRIDGE_NAME,
                    parameters = listOf(OBJECT_DESCRIPTOR),
                    returnType = "V",
                    registerCount = 16,
                ) { bridge ->
                    move(11, bridge.p0Register + 1, OBJECT_DESCRIPTOR)
                    emitTimelineKey(
                        receiverRegister = bridge.p0Register,
                        repositoryRegister = 8,
                        timelineRegister = 0,
                        identityRegister = 1,
                        accountIdRegister = 2,
                        repositoryField = repositoryField,
                        timelineGetterReference = timelineGetterReference,
                        timelineIdentity = timelineIdentity,
                        accountIdBridgeRef = accountIdBridgeRef,
                    )
                    invokeStatic(methodReference(SHOULD_SAVE_ANCHOR_DESCRIPTOR), 0, 2, 3)
                    moveResult(12, "Z")
                    ifEqz(12, Target.Local(SAVE_NATIVE_ANCHOR_RETURN_LABEL))
                    ifEqz(11, Target.Local(SAVE_NATIVE_ANCHOR_NULL_LABEL))
                    checkCast(11, resumePositionDescriptor)
                    iget(4, 11, resumeEntryIdFieldReference)
                    iget(5, 11, resumeSortIndexFieldReference)
                    iget(7, 11, validatorItemIndexFieldReference)
                    goto(Target.Local(SAVE_NATIVE_ANCHOR_SUCCESS_LABEL))
                    label(SAVE_NATIVE_ANCHOR_NULL_LABEL)
                    constInt(4, 0)
                    constLong(5, 0L)
                    constInt(7, 0)
                    label(SAVE_NATIVE_ANCHOR_SUCCESS_LABEL)
                    invokeStatic(methodReference(SAVE_ANCHOR_DESCRIPTOR), 0, 1, 2, 3, 4, 5, 6, 7)
                    label(SAVE_NATIVE_ANCHOR_RETURN_LABEL)
                    returnVoid()
                }

                fun insertNativeResumePositionHook() {
                    saveMethod.insertHook(
                        index = extracted.nativeResultIndex,
                        excludedRegisters = listOf(anchorPending, anchorEvent),
                        // The native result/null join is a branch target; both outcomes must save through this bridge.
                        relocateBranchTargets = true,
                    ) {
                        constInt(anchorPending, 0)
                        invokeVirtual(
                            methodReference(
                                "$componentDescriptor->$SAVE_NATIVE_ANCHOR_BRIDGE_NAME($OBJECT_DESCRIPTOR)V",
                            ),
                            saveMethod.p0Register,
                            extracted.nativeResultRegister,
                        )
                    }
                }

                fun insertNativeResumePositionFallbackHook() {
                    saveMethod.insertHook(
                        index = nativeResumeBypassIndex,
                        excludedRegisters = listOf(anchorPending, anchorEvent),
                        // Native feature/precondition branches converge on this return and must run the fallback.
                        relocateBranchTargets = true,
                    ) {
                        ifEqz(anchorPending, Target.Original)
                        constInt(anchorPending, 0)
                        invokeVirtual(
                            methodReference("$componentDescriptor->$SAVE_ANCHOR_BRIDGE_NAME($eventType)V"),
                            saveMethod.p0Register,
                            anchorEvent,
                        )
                    }
                }

                // Insert higher source indexes first so the resolver's original indices remain valid.
                if (extracted.nativeResultIndex > nativeResumeBypassIndex) {
                    insertNativeResumePositionHook()
                    insertNativeResumePositionFallbackHook()
                } else {
                    insertNativeResumePositionFallbackHook()
                    insertNativeResumePositionHook()
                }
            }
            saveMethod.insertHook(
                index = mapPutIndex,
                // Plain insertion used to leave an incoming branch on the map write, which keeps skipping
                // the hook exactly as before.
                relocateBranchTargets = false,
            ) {
                move(spilledMap, saveMapRegister, OBJECT_DESCRIPTOR)
                move(spilledKey, saveTimelineRegister, OBJECT_DESCRIPTOR)
                move(saveMapRegister, saveMethod.p0Register, OBJECT_DESCRIPTOR)
                emitReadTimelineState(saveMapRegister, saveMapRegister, stateFlowField, stateGetValueReference, stateGetValueIsInterface)
                instanceOf(saveTimelineRegister, saveMapRegister, successStateType)
                move(loadedFlag, saveTimelineRegister, "Z")
                // Not loaded: jump past the persistent store, to the restore below.
                ifEqz(loadedFlag, Target.Local(SAVE_SKIPPED_LABEL))
                move(timelineArgument, spilledKey, OBJECT_DESCRIPTOR)
                move(saveMapRegister, saveMethod.p0Register, OBJECT_DESCRIPTOR)
                iget(saveMapRegister, saveMapRegister, repositoryField)
                invokeInterface(timelineIdentity.getter, saveMapRegister)
                moveResult(saveMapRegister, timelineIdentity.getter.returnType)
                iget(saveMapRegister, saveMapRegister, timelineIdentity.field)
                move(identityArgument, saveMapRegister, OBJECT_DESCRIPTOR)
                invokeVirtual(accountIdBridgeRef, saveMethod.p0Register)
                moveResult(accountIdArgument, "J")
                iget(saveTimelineRegister, saveHolderRegister, positionIndexField)
                move(indexArgument, saveTimelineRegister, "I")
                iget(saveTimelineRegister, saveHolderRegister, positionOffsetField)
                move(offsetArgument, saveTimelineRegister, "I")
                // The six staged argument words are consecutive, so the call is emitted in range form.
                invokeStatic(
                    methodReference(SAVE_POSITION_DESCRIPTOR),
                    timelineArgument,
                    identityArgument,
                    accountIdArgument,
                    accountIdArgument + 1,
                    indexArgument,
                    offsetArgument,
                )
                if (extracted != null) {
                    // Defer anchor persistence until X's native factory has either produced its result or been skipped.
                    move(anchorEvent, eventRegister, eventType)
                    constInt(anchorPending, 1)
                } else {
                    move(saveMapRegister, saveMethod.p0Register, OBJECT_DESCRIPTOR)
                    invokeVirtual(
                        methodReference("$componentDescriptor->$SAVE_ANCHOR_BRIDGE_NAME($holderDescriptor)V"),
                        saveMapRegister,
                        saveHolderRegister,
                    )
                }
                label(SAVE_SKIPPED_LABEL)
                move(saveMapRegister, spilledMap, OBJECT_DESCRIPTOR)
                move(saveTimelineRegister, spilledKey, OBJECT_DESCRIPTOR)
                // Not loaded: skip only the map put (the original instruction). Loaded: fall into the put.
                ifEqz(loadedFlag, Target.AfterOriginal(1))
            }
            if (extracted != null) {
                // These are method-entry scratch registers. No branch or handler may re-enter this initialization.
                saveMethod.insertHook(0, relocateBranchTargets = false) {
                    constInt(anchorPending, 0)
                    constInt(anchorEvent, 0)
                }
            }

            componentClass.addSyntheticBridge(
                name = RESTORE_ANCHOR_BRIDGE_NAME,
                parameters = emptyList(),
                returnType = holderDescriptor,
                registerCount = 16,
            ) { bridge ->
                // This hook can be retried by a Compose SideEffect. A consumed/absent custom
                // anchor must fall through to the original native restore without key work.
                invokeStatic(methodReference(HAS_PENDING_ANCHOR_DESCRIPTOR))
                moveResult(4, "Z")
                ifEqz(4, Target.Local(RESTORE_ANCHOR_NULL_LABEL))
                emitTimelineKey(
                    receiverRegister = bridge.p0Register,
                    repositoryRegister = 5,
                    timelineRegister = 0,
                    identityRegister = 1,
                    accountIdRegister = 2,
                    repositoryField = repositoryField,
                    timelineGetterReference = timelineGetterReference,
                    timelineIdentity = timelineIdentity,
                    accountIdBridgeRef = accountIdBridgeRef,
                )
                invokeStatic(
                    methodReference(PENDING_ANCHOR_ENTRY_ID_DESCRIPTOR),
                    0,
                    1,
                    2,
                    3,
                )
                moveResult(4, STRING_DESCRIPTOR)
                ifEqz(4, Target.Local(RESTORE_ANCHOR_NULL_LABEL))
                emitReadTimelineState(5, bridge.p0Register, stateFlowField, stateGetValueReference, stateGetValueIsInterface)
                instanceOf(12, 5, successStateType)
                ifEqz(12, Target.Local(RESTORE_ANCHOR_NULL_LABEL))
                checkCast(5, successStateType)
                iget(
                    6,
                    5,
                    fieldReference(
                        "$successStateType->${successItemsField.name}:${successItemsField.type}",
                    ),
                )
                invokeStatic(
                    methodReference(PENDING_ANCHOR_SORT_INDEX_DESCRIPTOR),
                    0,
                    1,
                    2,
                    3,
                )
                moveResult(7, "J")
                invokeInterface(methodReference("$LIST_DESCRIPTOR->size()I"), 6)
                moveResult(10, "I")
                constInt(9, 0)
                label(RESTORE_ANCHOR_LOOP_LABEL)
                ifGe(9, 10, Target.Local(RESTORE_ANCHOR_ID_SEARCH_LABEL))
                invokeInterface(methodReference("$LIST_DESCRIPTOR->get(I)$OBJECT_DESCRIPTOR"), 6, 9)
                moveResult(11, OBJECT_DESCRIPTOR)
                checkCast(11, itemDescriptor)
                if (matcherReference != null) {
                    invokeStatic(matcherReference, 11, 4, 7, 8)
                    moveResult(12, "Z")
                    ifNez(12, Target.Local(RESTORE_ANCHOR_EXACT_LABEL))
                } else {
                    invokeInterface(itemEntryIdGetter, 11)
                    moveResult(12, STRING_DESCRIPTOR)
                    invokeVirtual(methodReference(STRING_EQUALS_DESCRIPTOR), 4, 12)
                    moveResult(12, "Z")
                    ifEqz(12, Target.Local(RESTORE_ANCHOR_NEXT_LABEL))
                    invokeInterface(itemSortIndexGetter, 11)
                    moveResult(12, "J")
                    invokeStatic(methodReference(LONG_COMPARE_DESCRIPTOR), 12, 13, 7, 8)
                    moveResult(14, "I")
                    ifEqz(14, Target.Local(RESTORE_ANCHOR_EXACT_LABEL))
                    label(RESTORE_ANCHOR_NEXT_LABEL)
                }
                intAddLiteral8(9, 9, 1)
                goto(Target.Local(RESTORE_ANCHOR_LOOP_LABEL))
                // A reloaded timeline can carry the same entry under a new sort index. Match the entry id
                // alone and stage the row's current sort index, since the scroll key needs both.
                label(RESTORE_ANCHOR_ID_SEARCH_LABEL)
                constInt(9, 0)
                label(RESTORE_ANCHOR_ID_LOOP_LABEL)
                ifGe(9, 10, Target.Local(RESTORE_ANCHOR_NOT_FOUND_LABEL))
                invokeInterface(methodReference("$LIST_DESCRIPTOR->get(I)$OBJECT_DESCRIPTOR"), 6, 9)
                moveResult(11, OBJECT_DESCRIPTOR)
                checkCast(11, itemDescriptor)
                invokeInterface(itemEntryIdGetter, 11)
                moveResult(12, STRING_DESCRIPTOR)
                invokeVirtual(methodReference(STRING_EQUALS_DESCRIPTOR), 4, 12)
                moveResult(12, "Z")
                ifNez(12, Target.Local(RESTORE_ANCHOR_ID_FOUND_LABEL))
                intAddLiteral8(9, 9, 1)
                goto(Target.Local(RESTORE_ANCHOR_ID_LOOP_LABEL))
                label(RESTORE_ANCHOR_ID_FOUND_LABEL)
                invokeInterface(itemSortIndexGetter, 11)
                moveResult(7, "J")
                constInt(12, 0)
                goto(Target.Local(RESTORE_ANCHOR_CONSUME_LABEL))
                label(RESTORE_ANCHOR_NOT_FOUND_LABEL)
                constInt(9, -1)
                constInt(12, 0)
                goto(Target.Local(RESTORE_ANCHOR_CONSUME_LABEL))
                label(RESTORE_ANCHOR_EXACT_LABEL)
                constInt(12, 1)
                label(RESTORE_ANCHOR_CONSUME_LABEL)
                invokeStatic(methodReference(RECORD_ANCHOR_SEARCH_DESCRIPTOR), 10, 7, 8, 12)
                invokeStatic(
                    methodReference(CONSUME_ANCHOR_DESCRIPTOR),
                    0,
                    1,
                    2,
                    3,
                    9,
                )
                moveResult(13, "[I")
                ifEqz(13, Target.Local(RESTORE_ANCHOR_NULL_LABEL))
                emitBuildHolder(
                    positionsRegister = 13,
                    indexRegister = 9,
                    offsetRegister = 10,
                    holderRegister = 11,
                    holderDescriptor = holderDescriptor,
                    holderConstructorRef = holderConstructorRef,
                )
                returnObject(11)
                label(RESTORE_ANCHOR_NULL_LABEL)
                constInt(4, 0)
                returnObject(4)
            }

            var postLoadHookMethod = postLoadMethod
            var postLoadResultRegister = 0
            if (postLoadHookMethod.p0Register == 0) {
                val originalRegisterCount =
                    postLoadHookMethod.implementation?.registerCount
                        ?: throw PatchException("NewX timeline post-load method has no implementation")
                val expandedPostLoadMethod =
                    postLoadHookMethod.cloneMutable(
                        additionalRegisters = postLoadHookMethod.numberOfParameterRegisters + 1,
                    )
                componentClass.methods.remove(postLoadHookMethod)
                componentClass.methods.add(expandedPostLoadMethod)
                postLoadHookMethod = expandedPostLoadMethod
                postLoadResultRegister = originalRegisterCount
            }
            if (postLoadResultRegister >= postLoadHookMethod.p0Register || postLoadResultRegister > 15) {
                throw PatchException(
                    "NewX timeline post-load hook has no encodable low result register in " +
                        "$postLoadHookMethod: result=v$postLoadResultRegister, p0=v${postLoadHookMethod.p0Register}",
                )
            }
            // X invokes this from a Compose SideEffect while Success. A null result leaves its
            // remembered applied flag false, so the next composition retries without consuming the anchor.
            postLoadHookMethod.insertHook(index = 0, relocateBranchTargets = false) {
                invokeVirtual(
                    methodReference(
                        "$componentDescriptor->$RESTORE_ANCHOR_BRIDGE_NAME()${holderDescriptor}",
                    ),
                    postLoadHookMethod.p0Register,
                )
                moveResult(postLoadResultRegister, holderDescriptor)
                ifEqz(postLoadResultRegister, Target.Original)
                returnObject(postLoadResultRegister)
            }
        }
    }
