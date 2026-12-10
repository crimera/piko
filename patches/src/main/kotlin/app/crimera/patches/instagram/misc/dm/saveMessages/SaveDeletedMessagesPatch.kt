/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.dm.saveMessages

import app.crimera.patches.instagram.entity.directItem.DirectItemJsonParserFingerprint
import app.crimera.patches.instagram.entity.directItem.directItemEntity
import app.crimera.patches.instagram.entity.mediadata.mediaUrlPatch
import app.crimera.patches.instagram.entity.userdata.userDataEntity
import app.crimera.patches.instagram.misc.download.downloadCachePatch
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.crimera.utils.changeString
import app.crimera.utils.classNameToExtension
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.removeInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.registersUsed
import app.morphe.util.indexOfFirstInstructionOrThrow
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction20t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val HOOK_CLASS = "$PATCHES_DESCRIPTOR/dm/SavedMessagesHook;"

@Suppress("unused")
val saveDeletedMessagesPatch =
    patch(
        name = "Save deleted messages",
        description = "Captures incoming DMs locally as they arrive from the server and marks them when the sender deletes them.",
        default = true,
    ) {
        dependsOn(settingsPatch, downloadCachePatch, directItemEntity, userDataEntity, mediaUrlPatch)
        compatibleWith(COMPATIBILITY_INSTAGRAM)

        execute {
            val cacheInstance = UserCacheInstanceFingerprint.originalMethod
            val idMap = UserCacheIdMapFingerprint.instructionMatches.last().fieldReference
            val cacheLookup = userCacheLookupFingerprint(idMap).originalMethod
            CachedUserLookupExtensionFingerprint.method.apply {
                removeInstructions(0, instructions.size)
                addInstructions(
                    0,
                    """
                    invoke-static/range {p0 .. p0}, $cacheInstance
                    move-result-object p0
                    invoke-virtual/range {p0 .. p1}, $cacheLookup
                    move-result-object p0
                    return-object p0
                    """.trimIndent(),
                )
            }

            // Hook 1: REST/JSON path, inject at the return of the parser.
            DirectItemJsonParserFingerprint.let {
                val returnObject = it.instructionMatches.last()
                val itemRegister = returnObject.instruction.registersUsed.single()

                it.method.addInstructionsAtControlFlowLabel(
                    returnObject.index,
                    """
                    invoke-static {v$itemRegister}, $HOOK_CLASS->onMessageReceived(Ljava/lang/Object;)V
                    """.trimIndent(),
                )
            }

            // Hook 2: MQTT/MSys real-time path, which REST never touches. Hook at entry because
            // normal branches jump directly to return instructions and skip code inserted before them.
            val postprocess = DirectItemPostprocessFingerprint.method
            val deltaType = postprocess.parameterTypes[1].toString()
            val deltaStringFields =
                classDefBy(deltaType)
                    .fields.filter { field ->
                        field.type == "Ljava/lang/String;" &&
                            !AccessFlags.STATIC.isSet(field.accessFlags)
                    }
            if (deltaStringFields.size != 1) {
                throw PatchException(
                    "Expected one delta thread-id field in $deltaType, " +
                        "found ${deltaStringFields.size}",
                )
            }
            DeltaThreadIdFieldExtensionFingerprint.changeString(
                "deltaThreadIdField",
                deltaStringFields.single().name,
            )
            postprocess.addInstructions(
                0,
                """
                invoke-static/range {p0 .. p2}, $HOOK_CLASS->onMessageReceived(Ljava/lang/Object;${USER_SESSION_CLASS}Ljava/lang/Object;)V
                """.trimIndent(),
            )
            postprocess.instructions.withIndex()
                .filter { (_, insn) -> insn.opcode == Opcode.RETURN_OBJECT }
                .asReversed()
                .forEach { (retIdx, insn) ->
                    val retReg = insn.registersUsed.single()
                    postprocess.addInstructionsAtControlFlowLabel(
                        retIdx,
                        "invoke-static/range {v$retReg .. v$retReg}, $HOOK_CLASS->onMessagePostprocessed(Ljava/lang/Object;)V",
                    )
                }

            DirectThreadStoreUnsendFingerprint.let { match ->
                val method = match.method
                val sessionField = match.originalClassDef.fields.firstOrNull { f ->
                    f.type == USER_SESSION_CLASS && !AccessFlags.STATIC.isSet(f.accessFlags)
                }?.name
                if (sessionField != null) {
                    ThreadStoreSessionFieldExtensionFingerprint.changeString("threadStoreSessionField", sessionField)
                }

                // Capture UserSession as soon as DirectThreadStoreImpl initializes (even on cold launch
                // before any new DM arrives) so avatar backfill/refresh works immediately.
                match.classDef.methods.firstOrNull { m ->
                    m.name == "<init>" && m.parameterTypes.any { it.toString() == USER_SESSION_CLASS }
                }?.let { initMethod ->
                    val sessionIdx = initMethod.parameterTypes.indexOfFirst { it.toString() == USER_SESSION_CLASS }
                    var pReg = 1 // p0 is `this`
                    for (i in 0 until sessionIdx) {
                        val c = initMethod.parameterTypes[i].firstOrNull()
                        pReg += if (c == 'J' || c == 'D') 2 else 1
                    }
                    val superIdx = initMethod.instructions.indexOfFirst { insn ->
                        insn.opcode == Opcode.INVOKE_DIRECT &&
                            insn.getReference<MethodReference>()?.name == "<init>"
                    }
                    if (superIdx >= 0) {
                        initMethod.addInstructions(
                            superIdx + 1,
                            "invoke-static/range {p$pReg .. p$pReg}, $HOOK_CLASS->noteSession($USER_SESSION_CLASS)V",
                        )
                    }
                }

                val lookupCall = method.instructions.firstOrNull { insn ->
                    insn.opcode == Opcode.INVOKE_VIRTUAL && insn.getReference<MethodReference>()?.let { mr ->
                        mr.parameterTypes.size == 1 &&
                            mr.parameterTypes[0].toString() == "Ljava/lang/String;" &&
                            !mr.returnType.startsWith("Ljava/") &&
                            mr.returnType != "V" &&
                            mr.returnType != "Z"
                    } == true
                }?.getReference<MethodReference>()
                if (lookupCall != null) {
                    ThreadLookupItemMethodExtensionFingerprint.changeString("threadLookupItemMethod", lookupCall.name)
                }

                // Extract MESSAGE_UPDATED event class, event ctor class, and notification bus fields/methods.
                val ctorIdx = method.instructions.indexOfFirst { insn ->
                    (insn.opcode == Opcode.INVOKE_DIRECT_RANGE || insn.opcode == Opcode.INVOKE_DIRECT) &&
                        insn.getReference<MethodReference>()?.let { mr ->
                            mr.name == "<init>" &&
                                mr.parameterTypes.size == 6 &&
                                mr.parameterTypes[1].toString() == "Lcom/instagram/model/direct/DirectThreadKey;"
                        } == true
                }
                if (ctorIdx >= 0) {
                    val ctorRef = method.getInstruction(ctorIdx).getReference<MethodReference>()!!
                    val enumType = (ctorIdx downTo 0).asSequence()
                        .map { method.getInstruction(it) }
                        .firstOrNull { it.opcode == Opcode.SGET_OBJECT }
                        ?.getReference<FieldReference>()?.type
                    val storeType = match.originalClassDef.type
                    val busCalls = ((ctorIdx + 1) until minOf(method.instructions.size, ctorIdx + 10))
                        .asSequence()
                        .mapNotNull { idx ->
                            val iget = method.getInstruction(idx)
                            if (iget.opcode == Opcode.IGET_OBJECT &&
                                iget.getReference<FieldReference>()?.definingClass == storeType
                            ) {
                                val nextCall = ((idx + 1) until minOf(method.instructions.size, idx + 4))
                                    .asSequence()
                                    .map { method.getInstruction(it) }
                                    .firstOrNull { it.opcode == Opcode.INVOKE_VIRTUAL || it.opcode == Opcode.INVOKE_VIRTUAL_RANGE }
                                    ?.getReference<MethodReference>()
                                if (nextCall != null && nextCall.parameterTypes.size == 1) {
                                    iget.getReference<FieldReference>()!!.name to nextCall.name
                                } else {
                                    null
                                }
                            } else {
                                null
                            }
                        }
                        .toList()
                    if (enumType != null && busCalls.size >= 2) {
                        val spec = listOf(
                            classNameToExtension(enumType),
                            classNameToExtension(ctorRef.definingClass),
                            busCalls[0].first,
                            busCalls[0].second,
                            busCalls[1].first,
                            busCalls[1].second,
                        ).joinToString("|")
                        ThreadEventSpecExtensionFingerprint.changeString("threadEventSpec", spec)
                    }
                }

                val moveResultMatch = match.instructionMatches[1]
                val threadReg = moveResultMatch.instruction.registersUsed.single()
                val ifEqzMatch = match.instructionMatches[2]
                // Must branch to the thread-null exit (monitor-exit + return-void), NOT the
                // earlier clientContext==null check that throws IllegalStateException.
                val threadNullCheck = method.instructions
                    .drop(moveResultMatch.index + 1)
                    .firstOrNull { insn ->
                        insn.opcode == Opcode.IF_EQZ &&
                            (insn as? OneRegisterInstruction)?.registerA == threadReg
                    } as? BuilderOffsetInstruction
                    ?: method.getInstruction<BuilderOffsetInstruction>(ifEqzMatch.index)
                val exitLabel = threadNullCheck.target
                val insertIdx = moveResultMatch.index + 1

                val dead = findDeadContiguousRange(method, insertIdx, 5, setOf(threadReg))
                    ?: throw PatchException("No 5 dead contiguous registers found in ${method.name}")
                val (r0, r1, r2, r3, r4) = listOf(dead, dead + 1, dead + 2, dead + 3, dead + 4)

                val impl = method.implementation as MutableMethodImplementation
                val continueLabel = impl.newLabelForIndex(insertIdx)
                impl.addInstruction(insertIdx, BuilderInstruction20t(Opcode.GOTO_16, exitLabel))
                impl.addInstruction(insertIdx, BuilderInstruction21t(Opcode.IF_EQZ, r0, continueLabel))
                method.addInstructions(
                    insertIdx,
                    """
                    move-object/from16 v$r0, p0
                    move-object/from16 v$r1, v$threadReg
                    move-object/from16 v$r2, p1
                    move-object/from16 v$r3, p3
                    move-object/from16 v$r4, p4
                    invoke-static/range {v$r0 .. v$r4}, $HOOK_CLASS->onThreadMessageUnsent(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;)Z
                    move-result v$r0
                    """.trimIndent(),
                )
            }

            DirectItemDbHideFingerprint.let {
                val serverId = it.instructionMatches[1].instruction.registersUsed.first()
                val clientContext = it.instructionMatches[2]
                val clientId = clientContext.instruction.registersUsed.first()
                val insertIdx = clientContext.index + 1
                val runnableClass = it.originalClassDef
                val diskIoField = runnableClass.fields.firstOrNull { f ->
                    !AccessFlags.STATIC.isSet(f.accessFlags) && f.type.contains("DirectSQLiteDiskIO")
                }
                val diskIoSessionField = diskIoField?.let { f ->
                    runCatching { classDefBy(f.type) }.getOrNull()?.fields?.firstOrNull { sf ->
                        !AccessFlags.STATIC.isSet(sf.accessFlags) && sf.type == USER_SESSION_CLASS
                    }
                }
                val tempReg = findDeadContiguousRange(it.method, insertIdx, 1, setOf(serverId, clientId))
                    ?: serverId
                if (diskIoField != null && diskIoSessionField != null && tempReg < 15 && serverId < 16 && clientId < 16) {
                    val diskIoRef = "${diskIoField.definingClass}->${diskIoField.name}:${diskIoField.type}"
                    val diskIoSessRef = "${diskIoSessionField.definingClass}->${diskIoSessionField.name}:${diskIoSessionField.type}"
                    it.method.addInstructions(
                        insertIdx,
                        """
                        iget-object v$tempReg, p0, $diskIoRef
                        if-eqz v$tempReg, :piko_null_db_session
                        iget-object v$tempReg, v$tempReg, $diskIoSessRef
                        :piko_null_db_session
                        invoke-static {v$serverId, v$clientId, v$tempReg}, $HOOK_CLASS->onMessageHiddenFromDb(Ljava/lang/String;Ljava/lang/String;${USER_SESSION_CLASS})Z
                        move-result v$tempReg
                        if-eqz v$tempReg, :piko_continue_hide
                        return-void
                        :piko_continue_hide
                        """.trimIndent(),
                    )
                } else {
                    it.method.addInstructions(
                        insertIdx,
                        """
                        invoke-static {v$serverId, v$clientId}, $HOOK_CLASS->onMessageHiddenFromDb(Ljava/lang/String;Ljava/lang/String;)Z
                        move-result v$tempReg
                        if-eqz v$tempReg, :piko_continue_hide
                        return-void
                        :piko_continue_hide
                        """.trimIndent(),
                    )
                }
            }

            // The recipients array stores wrappers. Capture the User before it is wrapped,
            // and capture thread_id, thread_title, and is_group once the thread object is parsed.
            ThreadRecipientFingerprint.let {
                val parserClass = it.originalClassDef.type

                fun resolveField(key: String, writeOpcode: Opcode): String? {
                    val direct = threadJsonKeyFieldFingerprint(key, parserClass)
                        .matchOrNull(it.originalClassDef)
                        ?.instructionMatches?.last()?.fieldReference?.name
                    if (direct != null) return direct
                    val shared = threadJsonSharedKeyFingerprint(key, parserClass)
                        .matchOrNull(it.originalClassDef) ?: return null
                    val target = shared.method.getInstruction<BuilderOffsetInstruction>(
                        shared.instructionMatches.last().index,
                    ).target.location.index
                    return shared.method.getInstruction(
                        shared.method.indexOfFirstInstructionOrThrow(target, writeOpcode),
                    ).getReference<FieldReference>()?.name
                }

                resolveField("thread_id", Opcode.IPUT_OBJECT)?.let { name ->
                    ThreadIdFieldExtensionFingerprint.changeString("threadIdField", name)
                } ?: resolveField("thread_v2_id", Opcode.IPUT_OBJECT)?.let { name ->
                    ThreadIdFieldExtensionFingerprint.changeString("threadIdField", name)
                }
                resolveField("thread_title", Opcode.IPUT_OBJECT)?.let { name ->
                    ThreadTitleFieldExtensionFingerprint.changeString("threadTitleField", name)
                }
                resolveField("is_group", Opcode.IPUT_BOOLEAN)?.let { name ->
                    ThreadIsGroupFieldExtensionFingerprint.changeString("threadIsGroupField", name)
                }
                resolveField("thread_image", Opcode.IPUT_OBJECT)?.let { name ->
                    ThreadImageFieldExtensionFingerprint.changeString("threadImageField", name)
                }

                val result = it.instructionMatches[2]
                val user = result.instruction.registersUsed.single()
                it.method.addInstructions(
                    result.index + 1,
                    "invoke-static/range {v$user .. v$user}, $HOOK_CLASS->noteThreadUser(Ljava/lang/Object;)V",
                )

                it.method.instructions.withIndex()
                    .filter { (_, insn) -> insn.opcode == Opcode.RETURN_OBJECT }
                    .asReversed()
                    .forEach { (retIdx, insn) ->
                        val retReg = insn.registersUsed.single()
                        it.method.addInstructionsAtControlFlowLabel(
                            retIdx,
                            "invoke-static/range {v$retReg .. v$retReg}, $HOOK_CLASS->noteThreadInfo(Ljava/lang/Object;)V",
                        )
                    }
            }

            var resolvedModelIdField: String? = null

            ComposeMessageRowUnbindFingerprint.matchOrNull()?.let { unbindMatch ->
                val holderClass = unbindMatch.classDef
                val metaViewField = holderClass.fields.firstOrNull {
                    !AccessFlags.STATIC.isSet(it.accessFlags) &&
                        it.type == "Lcom/facebook/compose/view/MetaComposeView;"
                }?.name
                val stateField = holderClass.fields.firstOrNull {
                    !AccessFlags.STATIC.isSet(it.accessFlags) &&
                        it.type == "Landroidx/compose/runtime/MutableState;"
                }?.name
                val ckxMethod = holderClass.methods.firstOrNull {
                    !AccessFlags.STATIC.isSet(it.accessFlags) &&
                        it.parameterTypes.isEmpty() &&
                        it.returnType == "Landroid/graphics/RectF;"
                }?.name.orEmpty()

                val bindMethod = holderClass.methods.firstOrNull { m ->
                    !AccessFlags.STATIC.isSet(m.accessFlags) &&
                        m.parameterTypes.size == 1 &&
                        m.returnType == "V" &&
                        m.implementation?.instructions?.any { insn ->
                            insn.opcode == Opcode.INVOKE_VIRTUAL &&
                                insn.getReference<MethodReference>()?.let { mr ->
                                    mr.definingClass == "Landroid/view/View;" && mr.name == "setTag"
                                } == true
                        } == true
                }

                if (metaViewField != null && stateField != null && bindMethod != null) {
                    val brbRef = bindMethod.instructions.firstNotNullOfOrNull { insn ->
                        if (insn.opcode == Opcode.INVOKE_INTERFACE) {
                            val mr = insn.getReference<MethodReference>()
                            if (mr != null && mr.parameterTypes.isEmpty() && mr.returnType.startsWith("LX/")) {
                                val retClass = runCatching { classDefBy(mr.returnType) }.getOrNull()
                                val hasSession = retClass?.fields?.any { f -> f.type == USER_SESSION_CLASS } == true
                                val stringFields = retClass?.fields?.filter { f ->
                                    !AccessFlags.STATIC.isSet(f.accessFlags) && f.type == "Ljava/lang/String;"
                                }.orEmpty()
                                if (hasSession && stringFields.size == 1) {
                                    mr to stringFields.single().name
                                } else {
                                    null
                                }
                            } else {
                                null
                            }
                        } else {
                            null
                        }
                    }

                    if (brbRef != null) {
                        val (brbMethodRef, idFieldName) = brbRef
                        resolvedModelIdField = idFieldName
                        ComposeRowSpecExtensionFingerprint.changeString(
                            "composeRowSpec",
                            listOf(metaViewField, stateField, ckxMethod, brbMethodRef.name, idFieldName)
                                .joinToString("|"),
                        )
                        LegacyModelIdFieldExtensionFingerprint.changeString(
                            "legacyModelIdField",
                            idFieldName,
                        )

                        unbindMatch.method.addInstructions(
                            0,
                            "invoke-static {p0}, $HOOK_CLASS->onUnbindComposeMessageRow(Ljava/lang/Object;)V",
                        )

                        bindMethod.instructions.withIndex()
                            .filter { (_, insn) -> insn.opcode == Opcode.RETURN_VOID }
                            .asReversed()
                            .forEach { (retIdx, _) ->
                                bindMethod.addInstructionsAtControlFlowLabel(
                                    retIdx,
                                    "invoke-static {p0}, $HOOK_CLASS->onBindComposeMessageRow(Ljava/lang/Object;)V",
                                )
                            }
                    }
                }
            }

            LegacyMessageRowBindFingerprint.matchOrNull()?.let { legacyMatch ->
                val bindMethod = legacyMatch.method
                if (resolvedModelIdField == null) {
                    val modelType = bindMethod.parameterTypes.getOrNull(1)?.toString()
                    val modelClass = modelType?.let { runCatching { classDefBy(it) }.getOrNull() }
                    val idFieldName = modelClass?.fields?.filter { f ->
                        !AccessFlags.STATIC.isSet(f.accessFlags) && f.type == "Ljava/lang/String;"
                    }?.singleOrNull()?.name
                    if (idFieldName != null) {
                        LegacyModelIdFieldExtensionFingerprint.changeString("legacyModelIdField", idFieldName)
                    }
                }
                bindMethod.instructions.withIndex()
                    .filter { (_, insn) -> insn.opcode == Opcode.RETURN_VOID }
                    .asReversed()
                    .forEach { (retIdx, _) ->
                        bindMethod.addInstructionsAtControlFlowLabel(
                            retIdx,
                            "invoke-static/range {p1 .. p2}, $HOOK_CLASS->onBindLegacyMessageRow(Ljava/lang/Object;Ljava/lang/Object;)V",
                        )
                    }
            }

            enableSettings("saveDeletedMessages")
        }
    }

private fun findDeadContiguousRange(
    method: Method,
    afterIndex: Int,
    count: Int,
    excluded: Set<Int>,
): Int? {
    val impl = method.implementation ?: return null
    val paramRegs = method.parameterTypes.sumOf {
        val c = it.firstOrNull()
        if (c == 'J' || c == 'D') 2 else 1
    } + if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1
    val localCount = minOf(15, impl.registerCount - paramRegs)
    if (localCount < count) return null

    // Track earliest read/write seen scanning forward from afterIndex.
    val firstState = IntArray(localCount) // 0=untouched, 1=written-first (dead), 2=read-first (live)
    for (r in excluded) {
        if (r in 0 until localCount) firstState[r] = 2
    }

    val insns = impl.instructions.toList()
    for (i in afterIndex until insns.size) {
        val insn = insns[i]
        val (reads, writes) = classifyRegisters(insn)
        for (r in reads) {
            if (r in 0 until localCount && firstState[r] == 0) firstState[r] = 2
        }
        for (w in writes) {
            if (w in 0 until localCount && firstState[w] == 0) firstState[w] = 1
        }
    }

    for (start in 0..(localCount - count)) {
        if ((0 until count).all { firstState[start + it] != 2 }) {
            return start
        }
    }
    return null
}

private fun classifyRegisters(insn: Instruction): Pair<List<Int>, List<Int>> {
    val reads = mutableListOf<Int>()
    val writes = mutableListOf<Int>()
    when (insn.opcode) {
        Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16,
        Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16,
        Opcode.IGET, Opcode.IGET_BOOLEAN, Opcode.IGET_BYTE, Opcode.IGET_CHAR,
        Opcode.IGET_SHORT, Opcode.IGET_OBJECT,
        Opcode.INT_TO_LONG, Opcode.INT_TO_FLOAT, Opcode.FLOAT_TO_INT -> {
            if (insn is TwoRegisterInstruction) {
                writes.add(insn.registerA)
                reads.add(insn.registerB)
            }
        }
        Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.CONST_HIGH16,
        Opcode.CONST_WIDE_16, Opcode.CONST_WIDE_32, Opcode.CONST_WIDE, Opcode.CONST_WIDE_HIGH16,
        Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO, Opcode.CONST_CLASS,
        Opcode.SGET, Opcode.SGET_BOOLEAN, Opcode.SGET_BYTE, Opcode.SGET_CHAR,
        Opcode.SGET_SHORT, Opcode.SGET_OBJECT,
        Opcode.NEW_INSTANCE, Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_WIDE,
        Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_EXCEPTION -> {
            if (insn is OneRegisterInstruction) {
                writes.add(insn.registerA)
            }
        }
        Opcode.IPUT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_BYTE, Opcode.IPUT_CHAR,
        Opcode.IPUT_SHORT, Opcode.IPUT_OBJECT -> {
            if (insn is TwoRegisterInstruction) {
                reads.add(insn.registerA)
                reads.add(insn.registerB)
            }
        }
        Opcode.SPUT, Opcode.SPUT_BOOLEAN, Opcode.SPUT_BYTE, Opcode.SPUT_CHAR,
        Opcode.SPUT_SHORT, Opcode.SPUT_OBJECT,
        Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ,
        Opcode.IF_GTZ, Opcode.IF_LEZ,
        Opcode.MONITOR_ENTER, Opcode.MONITOR_EXIT, Opcode.THROW,
        Opcode.RETURN, Opcode.RETURN_OBJECT -> {
            if (insn is OneRegisterInstruction) {
                reads.add(insn.registerA)
            }
        }
        Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE,
        Opcode.IF_GT, Opcode.IF_LE -> {
            if (insn is TwoRegisterInstruction) {
                reads.add(insn.registerA)
                reads.add(insn.registerB)
            }
        }
        Opcode.CHECK_CAST, Opcode.INSTANCE_OF -> {
            if (insn is TwoRegisterInstruction) {
                reads.add(insn.registerB)
                writes.add(insn.registerA)
            } else if (insn is OneRegisterInstruction) {
                reads.add(insn.registerA)
            }
        }
        else -> {
            when (insn) {
                is FiveRegisterInstruction -> {
                    val regs = listOf(insn.registerC, insn.registerD, insn.registerE, insn.registerF, insn.registerG)
                    for (i in 0 until insn.registerCount) reads.add(regs[i])
                }
                is RegisterRangeInstruction -> {
                    for (i in 0 until insn.registerCount) reads.add(insn.startRegister + i)
                }
                is ThreeRegisterInstruction -> {
                    writes.add(insn.registerA)
                    reads.add(insn.registerB)
                    reads.add(insn.registerC)
                }
                is TwoRegisterInstruction -> {
                    reads.add(insn.registerA)
                    reads.add(insn.registerB)
                }
                is OneRegisterInstruction -> reads.add(insn.registerA)
            }
        }
    }
    return reads to writes
}
