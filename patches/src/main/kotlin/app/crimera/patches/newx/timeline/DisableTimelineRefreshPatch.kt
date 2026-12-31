package app.crimera.patches.newx.timeline

import app.crimera.patches.newx.misc.inlineactions.nextUseOf
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.injectRead
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.common.isAssignableTo
import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.fieldReference
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.newx.misc.inlineactions.findLiveParameterRegister
import app.crimera.patches.newx.models.resolveMutableMethodOwner
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import app.crimera.patches.newx.misc.inlineactions.controlFlowSuccessors
import app.crimera.patches.newx.misc.inlineactions.parameterRegister
import app.crimera.patches.newx.misc.inlineactions.provesParameterValue
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.newx.misc.inlineactions.reachableIndicesFrom

private const val ENUM_DESCRIPTOR = "Ljava/lang/Enum;"
private const val TIMELINE_POSITION_STORE_DESCRIPTOR =
    "Lapp/morphe/extension/newx/timeline/TimelineScrollPositionStore;"
private const val TIMELINE_REFRESH_GATE_DESCRIPTOR =
    "Lapp/morphe/extension/newx/timeline/TimelineRefreshGate;"
private const val INTENT_DESCRIPTOR = "Landroid/content/Intent;"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
// Home tabs keyed by their enum alone.
private val HOME_TIMELINE_NAMES = listOf("FOR_YOU", "FOLLOWING", "RANKED_FOLLOWING")
// Pinnable tabs keyed by a per-id identity, matching TimelineScrollPositionStore.isPerIdTimeline.
// LIST_POSTS is the contract for pinned lists; the others are suppressed where the target has them.
private const val LIST_TIMELINE_NAME = "LIST_POSTS"
private val OPTIONAL_PER_ID_TIMELINE_NAMES = listOf("TOPIC", "COMMUNITY_DETAIL_POSTS")
private const val GET_INTENT_DESCRIPTOR = "Landroid/app/Activity;->getIntent()$INTENT_DESCRIPTOR"
private const val MARK_POST_DEEP_LINK_DESCRIPTOR =
    "$TIMELINE_REFRESH_GATE_DESCRIPTOR->markPostDeepLink($INTENT_DESCRIPTOR)V"
private const val CONSUME_POST_DEEP_LINK_DESCRIPTOR =
    "$TIMELINE_REFRESH_GATE_DESCRIPTOR->consumePostDeepLink()Z"
private const val CONSUME_FOR_YOU_FILTER_REFRESH_DESCRIPTOR =
    "$TIMELINE_REFRESH_GATE_DESCRIPTOR->consumeForYouFilterRefresh()Z"
private const val IS_POST_DEEP_LINK_PENDING_DESCRIPTOR =
    "$TIMELINE_REFRESH_GATE_DESCRIPTOR->isPostDeepLinkPending()Z"
private const val IS_FOR_YOU_FILTER_REFRESH_PENDING_DESCRIPTOR =
    "$TIMELINE_REFRESH_GATE_DESCRIPTOR->isForYouFilterRefreshPending()Z"
private const val IS_TIMELINE_DATA_EMPTY_DESCRIPTOR =
    "$TIMELINE_REFRESH_GATE_DESCRIPTOR->isTimelineDataEmpty($LIST_DESCRIPTOR)Z"
private const val SHOULD_IGNORE_CLEAR_CACHE_DESCRIPTOR =
    "$TIMELINE_REFRESH_GATE_DESCRIPTOR->shouldIgnoreClearCache($ENUM_DESCRIPTOR)Z"
private const val SHOULD_SUPPRESS_RESUME_REFRESH_DESCRIPTOR =
    "$TIMELINE_REFRESH_GATE_DESCRIPTOR->shouldSuppressResumeRefresh(" +
        "$ENUM_DESCRIPTOR$OBJECT_DESCRIPTOR$ENUM_DESCRIPTOR$LIST_DESCRIPTOR)Z"
private const val CLEAR_CACHE_INSTRUCTION_TYPE_NAME = "TimelineClearCache"
private const val RESTORE_TIMELINE_POSITION_DESCRIPTOR =
    "$TIMELINE_POSITION_STORE_DESCRIPTOR->restore($ENUM_DESCRIPTOR$STRING_DESCRIPTOR)[I"
private const val URT_SUPPRESS_LABEL = "piko_newx_refresh_urt_suppress"
private const val URT_CHECK_POSITION_LABEL = "piko_newx_refresh_urt_check_position"

private object NewXMainActivityOnCreateFingerprint : Fingerprint(
    definingClass = "Lcom/x/android/main/MainActivity;",
    name = "onCreate",
    parameters = listOf("Landroid/os/Bundle;"),
    returnType = "V",
)

private object NewXMainActivityOnNewIntentFingerprint : Fingerprint(
    definingClass = "Lcom/x/android/main/MainActivity;",
    name = "onNewIntent",
    parameters = listOf("Landroid/content/Intent;"),
    returnType = "V",
)

private fun newXUrtRepositoryRequestFingerprint(requestCall: MethodReference) =
    Fingerprint(
        name = requestCall.name,
        parameters = requestCall.parameterTypes.map(CharSequence::toString),
        returnType = requestCall.returnType,
        // Feature repositories forward the request to the URT repository, which launches a coroutine
        // that carries itself and both arguments.
        custom = { method, _ -> method.launchesRequest(requestCall) },
    )

private fun Method.launchesRequest(requestCall: MethodReference): Boolean =
    implementation?.instructions?.withIndex()?.any { (index, instruction) ->
        if (instruction.opcode != Opcode.INVOKE_DIRECT && instruction.opcode != Opcode.INVOKE_DIRECT_RANGE) {
            return@any false
        }
        val constructor = instruction.getReference<MethodReference>()?.takeIf { it.name == "<init>" } ?: return@any false
        // R8 may merge the coroutine into a class whose captures are plain objects, so follow the values.
        val captures = listOf(p0Register) + requestCall.parameterTypes.indices.map(::parameterRegister)
        constructor.parameterTypes.any { it.toString() == "Lkotlin/coroutines/Continuation;" } &&
            captures.all { capture ->
                instruction.registersUsed.drop(1).any { register -> provesParameterValue(index, register, capture) }
            }
    } == true

private object NewXUrtAutoRefreshEventFingerprint : Fingerprint(
    parameters = listOf("L"),
    returnType = "V",
    filters =
        listOf(
            fieldAccess(
                opcode = Opcode.SGET_OBJECT,
                name = "AUTO_REFRESH",
                type = "L",
            ),
            methodCall(
                opcode = Opcode.INVOKE_INTERFACE,
                parameters = listOf("L", "L"),
                returnType = "V",
            ),
        ),
    custom = { method, _ ->
        val instructions = method.implementation?.instructions?.toList().orEmpty()
        val autoRefreshFields = instructions.mapNotNull { instruction ->
            if (instruction.opcode != Opcode.SGET_OBJECT) return@mapNotNull null
            instruction.getReference<FieldReference>()?.takeIf { reference ->
                reference.name == "AUTO_REFRESH" && reference.type.startsWith("L")
            }
        }
        val autoRefreshFieldReads = autoRefreshFields.size
        val refreshRequestCalls = instructions.count { instruction ->
            instruction.opcode == Opcode.INVOKE_INTERFACE &&
                instruction.getReference<MethodReference>()?.let { reference ->
                    reference.parameterTypes.size == 2 &&
                        autoRefreshFields.any { it.type == reference.parameterTypes[0].toString() } &&
                        reference.parameterTypes[1].toString().startsWith("L") &&
                        reference.returnType == "V"
                } == true
        }
        // 12.40.1 added a second dispatch for the ReloadTimelineInPlace event; the patch selects
        // the RefreshTimeline one by control flow after matching.
        autoRefreshFieldReads > 0 && refreshRequestCalls == autoRefreshFieldReads
    },
)

// Only the coroutine that refreshes a resumed timeline picks the viewport-aware type and sends the request itself.
private fun newXUrtResumeRefreshFingerprint(requestCall: MethodReference) =
    Fingerprint(
        filters =
            listOf(
                fieldAccess(
                    opcode = Opcode.SGET_OBJECT,
                    name = "VIEWPORT_AWARE_AUTO_REFRESH",
                    type = requestCall.parameterTypes.first().toString(),
                ),
                methodCall(
                    opcode = Opcode.INVOKE_INTERFACE,
                    definingClass = requestCall.definingClass,
                    name = requestCall.name,
                    parameters = requestCall.parameterTypes.map(CharSequence::toString),
                    returnType = requestCall.returnType,
                ),
            ),
    )

// The Apollo type object for the URT TimelineClearCache instruction; its <clinit> names it. Query
// selections also mention the name, but only store lists.
private object NewXTimelineClearCacheTypeFingerprint : Fingerprint(
    name = "<clinit>",
    strings = listOf(CLEAR_CACHE_INSTRUCTION_TYPE_NAME),
    custom = { method, classDef ->
        method.implementation?.instructions?.any { instruction ->
            val constructor = instruction.getReference<MethodReference>()
            constructor?.name == "<init>" &&
                constructor.parameterTypes.any { it.toString() == STRING_DESCRIPTOR } &&
                classDef.staticFields.any { field -> field.type == constructor.definingClass }
        } == true
    },
)

internal data class TimelineIdentity(
    val getter: MethodReference,
    val field: FieldReference,
)

internal fun resolveTimelineIdentity(
    repositoryClass: ClassDef,
    timelineEnumDescriptor: String,
    labelPrefix: String,
): TimelineIdentity {
    val getter = requireExactlyOne(
        "$labelPrefix timeline identity getter",
        repositoryClass.methods.filter { method ->
            val returnType = method.returnType
            method.parameterTypes.isEmpty() &&
                returnType.startsWith("L") &&
                returnType != timelineEnumDescriptor &&
                classDefByOrNull(returnType)?.fields?.count { field ->
                    field.type == STRING_DESCRIPTOR
                } == 1
        },
    )
    val field = requireExactlyOne(
        "$labelPrefix timeline identity field",
        classDefByOrNull(getter.returnType)?.fields?.filter { it.type == STRING_DESCRIPTOR }.orEmpty(),
    )
    if (!AccessFlags.PUBLIC.isSet(field.accessFlags)) {
        throw PatchException("$labelPrefix timeline identity field is not public: $field")
    }
    return TimelineIdentity(getter = getter, field = field)
}

private fun FieldReference.isSameField(other: FieldReference): Boolean =
    definingClass == other.definingClass && name == other.name && type == other.type

@Suppress("unused")
val disableTimelineRefreshPatch =
    patch(
        name = "NewX: Disable automatic timeline refresh",
        description = "Prevents automatic timeline jumps on startup and foregrounding.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)

        val disableTimelineRefresh =
            newXToggle(
                id = "newx.timeline.disable_refresh",
                category = Categories.TIMELINE,
                strings = settingStrings("piko_newx_disable_timeline_refresh_title", summary = "piko_newx_disable_timeline_refresh_summary"),
                order = 100,
                defaultValue = true,
            )

        execute {
            val mainActivityOnCreate =
                requireExactlyOne(
                    "NewX MainActivity onCreate method",
                    NewXMainActivityOnCreateFingerprint.scopedMatchAll(),
                ).method
            // The mark arms the gate for the intent this activity was created with. It is entry
            // state, so a path that re-enters the first instruction has to keep skipping it.
            mainActivityOnCreate.insertHook(
                index = 0,
                relocateBranchTargets = false,
            ) {
                val intentRegister = scratchRegister()
                invokeVirtual(methodReference(GET_INTENT_DESCRIPTOR), mainActivityOnCreate.p0Register)
                moveResult(intentRegister, INTENT_DESCRIPTOR)
                invokeStatic(methodReference(MARK_POST_DEEP_LINK_DESCRIPTOR), intentRegister)
            }

            val mainActivityOnNewIntent =
                requireExactlyOne(
                    "NewX MainActivity onNewIntent method",
                    NewXMainActivityOnNewIntentFingerprint.scopedMatchAll(),
                ).method
            // Same entry mark as onCreate: the delivered intent (p1) is what gets armed.
            mainActivityOnNewIntent.insertHook(
                index = 0,
                relocateBranchTargets = false,
            ) {
                invokeStatic(methodReference(MARK_POST_DEEP_LINK_DESCRIPTOR), mainActivityOnNewIntent.p0Register + 1)
            }

            val autoRefreshEventMethod =
                requireExactlyOne(
                    "NewX URT automatic-refresh event handler",
                    NewXUrtAutoRefreshEventFingerprint.scopedMatchAll(),
                ).method
            val autoRefreshFieldCandidate =
                resolveRefreshTimelineAutoRefreshRead(autoRefreshEventMethod)
            val autoRefreshFieldInstruction =
                autoRefreshFieldCandidate.value as? OneRegisterInstruction
                    ?: throw PatchException("NewX URT automatic-refresh request-type read has no register layout")
            val autoRefreshFieldReference =
                autoRefreshFieldCandidate.value.getReference<FieldReference>()
                    ?: throw PatchException("NewX URT automatic-refresh request-type read has no field reference")
            val autoRefreshTypeDescriptor = autoRefreshFieldReference.type
            val autoRefreshRegister = autoRefreshFieldInstruction.registerA
            // The request must consume the selected read directly.
            val requestCallInstruction =
                autoRefreshEventMethod.nextUseOf(autoRefreshRegister, autoRefreshFieldCandidate.index)
                    ?.let(autoRefreshEventMethod.instructions::get)
                    ?.takeIf { next ->
                        next.opcode == Opcode.INVOKE_INTERFACE &&
                            (next as? FiveRegisterInstruction)?.registerD == autoRefreshRegister &&
                            next.getReference<MethodReference>()?.let { reference ->
                                reference.parameterTypes.size == 2 &&
                                    reference.parameterTypes[0].toString() == autoRefreshTypeDescriptor &&
                                    reference.parameterTypes[1].toString().startsWith("L") &&
                                    reference.returnType == "V"
                            } == true
                    } ?: throw PatchException("NewX URT automatic-refresh request call was not found")
            val requestCallReference =
                requestCallInstruction.getReference<MethodReference>()
                    ?: throw PatchException("NewX URT automatic-refresh request call has no method reference")
            val requestCall =
                requestCallInstruction as? FiveRegisterInstruction
                    ?: throw PatchException("NewX URT automatic-refresh request call has an unsupported register layout")
            if (requestCall.registerCount != 3) {
                throw PatchException(
                    "Unexpected NewX URT automatic-refresh request register count: " +
                        requestCall.registerCount,
                )
            }
            val repositoryReceiverRegister = requestCall.registerC
            if (repositoryReceiverRegister !in 0..15) {
                throw PatchException(
                    "NewX URT automatic-refresh repository register is not encodable: " +
                        "v$repositoryReceiverRegister",
                )
            }

            val urtRepoMatch =
                requireExactlyOne(
                    "NewX URT repository request handler",
                    newXUrtRepositoryRequestFingerprint(requestCallReference).scopedMatchAll(),
                )
            val repoDescriptor = urtRepoMatch.originalMethod.definingClass
            val requestTypeDescriptor =
                requestCallReference.parameterTypes.firstOrNull()?.toString()?.takeIf { it.startsWith("L") }
                    ?: throw PatchException("NewX URT repository request has no object request-type parameter")
            val repositoryClass = mutableClassDefBy(repoDescriptor)
            val timelineGetter =
                requireExactlyOne(
                    "NewX URT timeline getter on $repoDescriptor",
                    repositoryClass.methods.filter { method ->
                        val returnType = method.returnType
                        method.parameterTypes.isEmpty() &&
                            returnType.startsWith("L") &&
                            classDefByOrNull(returnType)?.superclass == ENUM_DESCRIPTOR
                    },
                )
            val timelineEnumDescriptor = timelineGetter.returnType
            val timelineEnumFieldNames =
                mutableClassDefBy(timelineEnumDescriptor).fields.map { it.name }.toSet()
            val missingTimelineNames =
                (HOME_TIMELINE_NAMES + LIST_TIMELINE_NAME).filter { it !in timelineEnumFieldNames }
            if (missingTimelineNames.isNotEmpty()) {
                throw PatchException(
                    "NewX timeline enum $timelineEnumDescriptor is missing required constants: " +
                        missingTimelineNames.joinToString(),
                )
            }
            val suppressedTimelineNames =
                HOME_TIMELINE_NAMES + LIST_TIMELINE_NAME +
                    OPTIONAL_PER_ID_TIMELINE_NAMES.filter { it in timelineEnumFieldNames }
            // The repository carries the list/topic/community id next to the timeline type. A
            // position saved for a pinned tab is keyed by that id, so the restore probe needs it.
            val timelineIdentity =
                resolveTimelineIdentity(repositoryClass, timelineEnumDescriptor, "NewX URT repository")
            val repositoryTimelineGetterReference =
                "$repoDescriptor->${timelineGetter.name}()$timelineEnumDescriptor"
            val flowGetterCandidates =
                repositoryClass.methods.mapNotNull { method ->
                    val flowDescriptor = method.returnType
                    if (method.parameterTypes.isNotEmpty() ||
                        !flowDescriptor.startsWith("Lkotlinx/coroutines/flow/")
                    ) {
                        return@mapNotNull null
                    }
                    val fieldReads =
                        method.instructions.mapNotNull { instruction ->
                            if (instruction.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
                            instruction.getReference<FieldReference>()
                                ?.takeIf { it.definingClass == repoDescriptor }
                        }.distinctBy { "${it.definingClass}->${it.name}:${it.type}" }
                    val dataField =
                        requireAtMostOne(
                            label = "NewX URT repository data field read",
                            candidates = fieldReads,
                        ) ?: return@mapNotNull null
                    val dataFieldClass = classDefByOrNull(dataField.type)
                        ?: return@mapNotNull null
                    if (flowDescriptor !in dataFieldClass.interfaces.map(CharSequence::toString)) {
                        return@mapNotNull null
                    }
                    val flowClass = classDefByOrNull(flowDescriptor)
                        ?: return@mapNotNull null
                    val listGetters =
                        flowClass.methods.filter { candidate ->
                            candidate.parameterTypes.isEmpty() &&
                                isAssignableTo(candidate.returnType, LIST_DESCRIPTOR)
                        }
                    val listGetter =
                        requireAtMostOne(
                            label = "NewX URT timeline data flow list getter",
                            candidates = listGetters,
                        ) ?: return@mapNotNull null
                    Triple(method, dataField, listGetter)
                }
            val (timelineDataGetter, _, timelineDataFlowListGetter) =
                requireExactlyOne(
                    "NewX URT timeline data flow getter on $repoDescriptor",
                    flowGetterCandidates,
                ) { (method, field, _) -> "${method.name}()${method.returnType} via $field" }
            val timelineDataFlowDescriptor = timelineDataGetter.returnType
            val repositoryTimelineDataGetterReference =
                "$repoDescriptor->${timelineDataGetter.name}()$timelineDataFlowDescriptor"
            val timelineDataFlowListGetterReference =
                "$timelineDataFlowDescriptor->${timelineDataFlowListGetter.name}()Ljava/util/List;"
            val eventRepositoryClass = mutableClassDefBy(requestCallReference.definingClass)
            val eventTimelineGetter =
                requireExactlyOne(
                    "NewX URT event timeline getter on ${requestCallReference.definingClass}",
                    eventRepositoryClass.methods.filter { method ->
                        method.name == timelineGetter.name &&
                            method.parameterTypes.isEmpty() &&
                            method.returnType == timelineEnumDescriptor
                    },
                )
            val eventTimelineGetterReference =
                "${requestCallReference.definingClass}->${eventTimelineGetter.name}()$timelineEnumDescriptor"
            val eventTimelineDataGetter =
                requireExactlyOne(
                    "NewX URT event timeline data flow getter on ${requestCallReference.definingClass}",
                    eventRepositoryClass.methods.filter { method ->
                        method.name == timelineDataGetter.name &&
                            method.parameterTypes.isEmpty() &&
                            method.returnType == timelineDataFlowDescriptor
                    },
                )
            val eventTimelineDataGetterReference =
                "${requestCallReference.definingClass}->${eventTimelineDataGetter.name}()$timelineDataFlowDescriptor"
            val repositoryAutoRefreshFieldReference =
                "$requestTypeDescriptor->AUTO_REFRESH:$requestTypeDescriptor"
            val repositoryViewportAwareAutoRefreshFieldReference =
                "$requestTypeDescriptor->VIEWPORT_AWARE_AUTO_REFRESH:$requestTypeDescriptor"
            urtRepoMatch.method.apply {
                val method = this
                val read =
                    disableTimelineRefresh.injectRead(
                        method = this,
                        index = 0,
                        registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
                    )
                val settingRegister = read.register
                val requestRegister = method.p0Register + 1
                val cursorRegister = method.p0Register + 2
                // A null cursor is also used by the first request on a fresh install. Suppress
                // populated-timeline refreshes, but keep an empty initial load alive. A saved
                // position changes that load to viewport-aware refresh so it cannot jump to top.
                method.insertHook(
                    index = read.nextIndex,
                    // The setting read sits in front of the hook, so the pool must not hand its
                    // register out again for the timeline value.
                    excludedRegisters = listOf(settingRegister),
                    // The guard gates the request handler itself, so a branch onto the original
                    // first instruction has to run it instead of bypassing the toggle.
                    relocateBranchTargets = true,
                ) {
                    // The timeline value stays live across the enum comparisons.
                    val timelineRegister = scratchRegister()
                    ifEqz(settingRegister, Target.Original)
                    ifNez(cursorRegister, Target.Original)
                    sget(settingRegister, fieldReference(repositoryAutoRefreshFieldReference))
                    ifNe(requestRegister, settingRegister, Target.Original)
                    invokeVirtual(methodReference(repositoryTimelineGetterReference), method.p0Register)
                    moveResult(timelineRegister, timelineEnumDescriptor)
                    for (timelineName in suppressedTimelineNames) {
                        sget(
                            settingRegister,
                            fieldReference("$timelineEnumDescriptor->$timelineName:$timelineEnumDescriptor"),
                        )
                        ifEq(timelineRegister, settingRegister, Target.Local(URT_SUPPRESS_LABEL))
                    }
                    goto(Target.Original)
                    label(URT_SUPPRESS_LABEL)
                    invokeStatic(methodReference(CONSUME_POST_DEEP_LINK_DESCRIPTOR))
                    moveResult(settingRegister, "Z")
                    ifNez(settingRegister, Target.Original)
                    invokeStatic(methodReference(CONSUME_FOR_YOU_FILTER_REFRESH_DESCRIPTOR))
                    moveResult(settingRegister, "Z")
                    ifNez(settingRegister, Target.Original)
                    invokeVirtual(methodReference(repositoryTimelineDataGetterReference), method.p0Register)
                    moveResult(settingRegister, timelineDataFlowDescriptor)
                    invokeInterface(methodReference(timelineDataFlowListGetterReference), settingRegister)
                    moveResult(settingRegister, LIST_DESCRIPTOR)
                    invokeStatic(methodReference(IS_TIMELINE_DATA_EMPTY_DESCRIPTOR), settingRegister)
                    moveResult(settingRegister, "Z")
                    ifNez(settingRegister, Target.Local(URT_CHECK_POSITION_LABEL))
                    returnVoid()
                    label(URT_CHECK_POSITION_LABEL)
                    invokeVirtual(timelineIdentity.getter, method.p0Register)
                    moveResult(settingRegister, timelineIdentity.getter.returnType)
                    iget(settingRegister, settingRegister, timelineIdentity.field)
                    invokeStatic(
                        methodReference(RESTORE_TIMELINE_POSITION_DESCRIPTOR),
                        timelineRegister,
                        settingRegister,
                    )
                    moveResult(settingRegister, "[I")
                    ifEqz(settingRegister, Target.Original)
                    sget(requestRegister, fieldReference(repositoryViewportAwareAutoRefreshFieldReference))
                    goto(Target.Original)
                }
            }

            val settingRead =
                disableTimelineRefresh.injectRead(
                    method = autoRefreshEventMethod,
                    index = autoRefreshFieldCandidate.index,
                    excludedRegisters =
                        listOf(
                            0,
                            1,
                            autoRefreshRegister,
                            repositoryReceiverRegister,
                        ),
                    registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
                )
            // The handler may hold several AUTO_REFRESH reads; the selected one is where the read was inserted.
            val shiftedAutoRefreshFieldIndex = settingRead.nextIndex
            val shiftedAutoRefreshFieldInstruction =
                autoRefreshEventMethod.instructions.getOrNull(shiftedAutoRefreshFieldIndex)
            if (shiftedAutoRefreshFieldInstruction?.opcode != Opcode.SGET_OBJECT ||
                shiftedAutoRefreshFieldInstruction.getReference<FieldReference>()
                    ?.isSameField(autoRefreshFieldReference) != true
            ) {
                throw PatchException("NewX URT automatic-refresh request-type read moved unexpectedly")
            }
            // The setting read sits directly in front of the request call, and the guard has to run
            // for every path into it, so a branch onto the call runs the guard instead of bypassing it.
            autoRefreshEventMethod.insertHook(
                index = shiftedAutoRefreshFieldIndex + 1,
                relocateBranchTargets = true,
            ) {
                ifEqz(settingRead.register, Target.Original)
                invokeStatic(methodReference(IS_POST_DEEP_LINK_PENDING_DESCRIPTOR))
                moveResult(settingRead.register, "Z")
                ifNez(settingRead.register, Target.Original)
                invokeStatic(methodReference(IS_FOR_YOU_FILTER_REFRESH_PENDING_DESCRIPTOR))
                moveResult(settingRead.register, "Z")
                ifNez(settingRead.register, Target.Original)
                invokeInterface(methodReference(eventTimelineDataGetterReference), repositoryReceiverRegister)
                moveResult(settingRead.register, timelineDataFlowDescriptor)
                invokeInterface(methodReference(timelineDataFlowListGetterReference), settingRead.register)
                moveResult(settingRead.register, LIST_DESCRIPTOR)
                invokeStatic(methodReference(IS_TIMELINE_DATA_EMPTY_DESCRIPTOR), settingRead.register)
                moveResult(settingRead.register, "Z")
                ifNez(settingRead.register, Target.Original)
                returnVoid()
            }

            // Resuming a timeline requests a refresh once its last fetch is stale, so coming back from a
            // post moves the list. Those requests carry the top cursor, and For You asks for a
            // viewport-aware refresh after its first one; the repository guard above lets both through.
            // Other AUTO_REFRESH requests with a cursor come from X's background poll and stay untouched.
            val resumeRefreshMethod =
                requireExactlyOne(
                    "NewX URT resume refresh coroutine",
                    newXUrtResumeRefreshFingerprint(requestCallReference).matchAllOrNull().orEmpty(),
                ).method
            // Hook from the end so the remaining indices stay valid.
            resolveResumeRefreshCalls(resumeRefreshMethod, requestCallReference).asReversed().forEach { callIndex ->
                val call = resumeRefreshMethod.instructions[callIndex] as FiveRegisterInstruction
                resumeRefreshMethod.insertHook(
                    index = callIndex,
                    excludedRegisters = listOf(call.registerC, call.registerD, call.registerE),
                    // The request types are merged by a jump onto the call, which has to run the guard.
                    relocateBranchTargets = true,
                ) {
                    val timelineRegister = scratchRegister(RegisterLimit.FOUR_BIT)
                    val dataRegister = scratchRegister(RegisterLimit.FOUR_BIT)
                    invokeInterface(methodReference(eventTimelineGetterReference), call.registerC)
                    moveResult(timelineRegister, timelineEnumDescriptor)
                    invokeInterface(methodReference(eventTimelineDataGetterReference), call.registerC)
                    moveResult(dataRegister, timelineDataFlowDescriptor)
                    invokeInterface(methodReference(timelineDataFlowListGetterReference), dataRegister)
                    moveResult(dataRegister, LIST_DESCRIPTOR)
                    invokeStatic(
                        methodReference(SHOULD_SUPPRESS_RESUME_REFRESH_DESCRIPTOR),
                        call.registerD,
                        call.registerE,
                        timelineRegister,
                        dataRegister,
                    )
                    moveResult(dataRegister, "Z")
                    ifNez(dataRegister, Target.AfterOriginal(1))
                }
            }

            // The one URT method that reads the ClearCache type sets a flag that makes X drop cached entries.
            val clearCacheTypeMatch =
                requireExactlyOne(
                    "NewX URT TimelineClearCache type",
                    NewXTimelineClearCacheTypeFingerprint.scopedMatchAll(),
                )
            val clearCacheTypeClass = clearCacheTypeMatch.originalClassDef.type
            val clearCacheTypeFieldCandidates =
                clearCacheTypeMatch.originalMethod.implementation?.instructions?.toList().orEmpty()
                    .mapNotNull { instruction ->
                        if (instruction.opcode != Opcode.SPUT_OBJECT) return@mapNotNull null
                        instruction.getReference<FieldReference>()?.takeIf { reference ->
                            reference.definingClass == clearCacheTypeClass
                        }
                    }
            val clearCacheTypeField =
                requireExactlyOne("NewX URT TimelineClearCache type field", clearCacheTypeFieldCandidates)
            // The response parsers also read the type; only the URT reader keeps the request type it serves.
            val clearCacheReaderCandidates =
                Fingerprint(
                    filters = listOf(fieldAccess(opcode = Opcode.SGET_OBJECT, reference = clearCacheTypeField)),
                    custom = { _, classDef ->
                        classDef.instanceFields.any { field -> field.type == requestTypeDescriptor }
                    },
                ).scopedMatchAllOrNull().orEmpty().map { match -> match.originalMethod }
            val clearCacheReader =
                requireExactlyOne("NewX URT ClearCache instruction reader", clearCacheReaderCandidates)
            val (_, clearCacheReaderMethod) =
                clearCacheReader.resolveMutableMethodOwner("NewX URT ClearCache instruction reader method")
            val clearCacheReaderInstructions = clearCacheReaderMethod.instructions.toList()
            val clearCacheTypeReadIndex =
                requireExactlyOne(
                    "NewX URT ClearCache type read",
                    clearCacheReaderInstructions.withIndex().filter { (_, instruction) ->
                        instruction.opcode == Opcode.SGET_OBJECT &&
                            instruction.getReference<FieldReference>()?.isSameField(clearCacheTypeField) == true
                    }.map { it.index },
                )
            val clearCacheIfEqzIndex =
                (clearCacheTypeReadIndex + 1..minOf(clearCacheTypeReadIndex + 6, clearCacheReaderInstructions.lastIndex))
                    .firstOrNull { index -> clearCacheReaderInstructions[index].opcode == Opcode.IF_EQZ }
                    ?: throw PatchException(
                        "NewX URT ClearCache type read at index $clearCacheTypeReadIndex has no if-eqz within six instructions",
                    )
            // The flag is the literal 1 written in the fall-through, before the goto that leaves the response.
            val clearCacheFlagWriteIndex =
                requireExactlyOne(
                    "NewX URT ClearCache flag write",
                    clearCacheReaderInstructions.withIndex()
                        .drop(clearCacheIfEqzIndex + 1)
                        .takeWhile { (_, instruction) ->
                            instruction.opcode !in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)
                        }
                        .filter { (_, instruction) ->
                            instruction.opcode in setOf(Opcode.CONST_4, Opcode.CONST_16) &&
                                (instruction as? NarrowLiteralInstruction)?.narrowLiteral == 1
                        }
                        .map { it.index },
                )
            val clearCacheFlagRegister =
                (clearCacheReaderInstructions[clearCacheFlagWriteIndex] as OneRegisterInstruction).registerA
            val clearCacheRequestTypeField =
                requireExactlyOne(
                    "NewX URT ClearCache request-type field",
                    mutableClassDefBy(clearCacheReaderMethod.definingClass).fields.filter { field ->
                        !AccessFlags.STATIC.isSet(field.accessFlags) && field.type == requestTypeDescriptor
                    },
                )
            val hookIndex = clearCacheFlagWriteIndex + 1
            val receiverRegister =
                clearCacheReaderMethod.findLiveParameterRegister(hookIndex, clearCacheReaderMethod.p0Register)
                    ?: throw PatchException(
                        "NewX URT ClearCache receiver is not live at flag write: $clearCacheReaderMethod",
                    )
            clearCacheReaderMethod.insertHook(
                index = hookIndex,
                // While the setting is on, viewport-aware responses keep their cached rows. The flag register carries that answer past the call.
                excludedRegisters = listOf(clearCacheFlagRegister),
                // Only the ClearCache path falls into this write. The goto after it is shared, so
                // branches onto it must keep skipping the hook.
                relocateBranchTargets = false,
            ) {
                val typeRegister = scratchRegister(RegisterLimit.FOUR_BIT)
                move(typeRegister, receiverRegister, clearCacheReaderMethod.definingClass)
                iget(typeRegister, typeRegister, clearCacheRequestTypeField)
                invokeStatic(methodReference(SHOULD_IGNORE_CLEAR_CACHE_DESCRIPTOR), typeRegister)
                moveResult(typeRegister, "Z")
                ifEqz(typeRegister, Target.Original)
                constInt(clearCacheFlagRegister, 0)
            }
        }
    }

private const val RESUME_REFRESH_CALL_WINDOW = 6
private const val REFRESH_TIMELINE_EVENT_NAME = "RefreshTimeline"
private const val INTRINSICS_ARE_EQUAL_DESCRIPTOR =
    "Lkotlin/jvm/internal/Intrinsics;->areEqual(Ljava/lang/Object;Ljava/lang/Object;)Z"

/**
 * The URT event handler routes every timeline event, and since 12.40.1 both RefreshTimeline and
 * ReloadTimelineInPlace (used by Explore) request AUTO_REFRESH. Only RefreshTimeline is the automatic
 * refresh: select the read reached when `areEqual(event, RefreshTimeline)` holds and unreachable when it does not.
 */
private fun resolveRefreshTimelineAutoRefreshRead(
    method: Method,
): IndexedValue<Instruction> {
    val instructions = method.implementation?.instructions?.toList()
        ?: throw PatchException("NewX URT event handler has no implementation: $method")
    val eventInterface = method.parameterTypes.singleOrNull()?.toString()
        ?: throw PatchException("NewX URT event handler does not take one event: $method")
    val eventRegister = method.p0Register + 1
    val refreshEventField =
        requireExactlyOne(
            "NewX URT RefreshTimeline event singleton read",
            instructions.mapNotNull { instruction ->
                if (instruction.opcode != Opcode.SGET_OBJECT) return@mapNotNull null
                instruction.getReference<FieldReference>()?.takeIf { reference ->
                    reference.definingClass == reference.type &&
                        classDefByOrNull(reference.type)?.isNamedEvent(eventInterface) == true
                }
            }.distinctBy { "${it.definingClass}->${it.name}:${it.type}" },
        )
    val refreshEventBranch =
        requireExactlyOne(
            "NewX URT RefreshTimeline event comparison",
            instructions.indices.mapNotNull { index ->
                val call = instructions[index]
                if (call.opcode != Opcode.INVOKE_STATIC ||
                    call.getReference<MethodReference>()?.toString() != INTRINSICS_ARE_EQUAL_DESCRIPTOR
                ) {
                    return@mapNotNull null
                }
                val arguments = (call as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) }
                val comparesEvent = arguments.any { register ->
                    method.provesParameterValue(index, register, eventRegister)
                }
                val comparesRefresh = arguments.any { register ->
                    (0 until index).any { source ->
                        val read = instructions[source]
                        read.opcode == Opcode.SGET_OBJECT &&
                            (read as OneRegisterInstruction).registerA == register &&
                            read.getReference<FieldReference>()?.isSameField(refreshEventField) == true &&
                            method.provesValueFromInstruction(source, register, index, register)
                    }
                }
                if (!comparesEvent || !comparesRefresh) return@mapNotNull null
                val result = instructions.getOrNull(index + 1)
                    ?.takeIf { it.opcode == Opcode.MOVE_RESULT } as? OneRegisterInstruction
                    ?: return@mapNotNull null
                val branchIndex = method.nextUseOf(result.registerA, index + 1) ?: return@mapNotNull null
                branchIndex.takeIf {
                    instructions[it].opcode == Opcode.IF_EQZ &&
                        (instructions[it] as OneRegisterInstruction).registerA == result.registerA &&
                        method.provesValueFromInstruction(index + 1, result.registerA, it, result.registerA)
                }
            },
        )
    val successors = method.controlFlowSuccessors()
        ?: throw PatchException("NewX URT event handler control flow could not be decoded: $method")
    val branchTargets = successors[refreshEventBranch]
    val matchedEntry = refreshEventBranch + 1
    val otherEntry = requireExactlyOne(
        "NewX URT RefreshTimeline mismatch branch target",
        branchTargets.filter { it != matchedEntry },
    )
    val reachedOnMatch = successors.reachableIndicesFrom(matchedEntry)
        ?: throw PatchException("NewX URT RefreshTimeline branch reachability is malformed: $method")
    val reachedOtherwise = successors.reachableIndicesFrom(otherEntry)
        ?: throw PatchException("NewX URT non-RefreshTimeline branch reachability is malformed: $method")
    return requireExactlyOne(
        "NewX URT RefreshTimeline AUTO_REFRESH read",
        instructions.withIndex().filter { (index, instruction) ->
            instruction.opcode == Opcode.SGET_OBJECT &&
                instruction.getReference<FieldReference>()?.let { reference ->
                    reference.name == "AUTO_REFRESH" && reference.type.startsWith("L")
                } == true &&
                index in reachedOnMatch &&
                index !in reachedOtherwise
        },
    ) { (index, _) -> "AUTO_REFRESH read at $index" }
}

/**
 * The requests sent by the resume refresh: the one right after the viewport-aware type read (For You) and,
 * where R8 kept it apart, the plain AUTO_REFRESH one right behind it (every other timeline). R8 merges
 * unrelated coroutines into the same method, so calls further away are not touched.
 */
private fun resolveResumeRefreshCalls(
    method: Method,
    requestCall: MethodReference,
): List<Int> {
    val instructions = method.implementation?.instructions?.toList()
        ?: throw PatchException("NewX URT resume refresh coroutine has no implementation: $method")
    val requestTypeDescriptor = requestCall.parameterTypes.first().toString()
    // 12.48 has a second viewport-aware branch that joins the same request, so the last read is the one next to it.
    val typeReadIndex =
        instructions.indices.lastOrNull { index ->
            instructions[index].opcode == Opcode.SGET_OBJECT &&
                instructions[index].getReference<FieldReference>()?.let { reference ->
                    reference.name == "VIEWPORT_AWARE_AUTO_REFRESH" && reference.type == requestTypeDescriptor
                } == true
        } ?: throw PatchException("NewX URT resume refresh has no viewport-aware type read: $method")
    val calls =
        (typeReadIndex + 1..minOf(typeReadIndex + RESUME_REFRESH_CALL_WINDOW, instructions.lastIndex)).filter { index ->
            instructions[index].opcode == Opcode.INVOKE_INTERFACE &&
                instructions[index].getReference<MethodReference>()?.toString() == requestCall.toString()
        }
    if (calls.isEmpty()) {
        throw PatchException("NewX URT resume refresh sends no request after its viewport-aware type read: $method")
    }
    return calls
}

/** A singleton event of [eventInterface] whose toString is the RefreshTimeline name. */
private fun ClassDef.isNamedEvent(eventInterface: String): Boolean =
    eventInterface in interfaces &&
        methods.any { method ->
            method.name == "toString" && method.parameterTypes.isEmpty() &&
                method.implementation?.instructions?.any { instruction ->
                    instruction.getReference<StringReference>()?.string == REFRESH_TIMELINE_EVENT_NAME
                } == true
        }
