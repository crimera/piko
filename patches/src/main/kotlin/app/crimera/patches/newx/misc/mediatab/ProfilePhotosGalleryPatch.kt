package app.crimera.patches.newx.misc.mediatab

import app.crimera.patches.newx.misc.inlineactions.provesParameterValue
import app.crimera.patches.newx.models.resolvedNewXPostModels
import app.crimera.patches.newx.models.resolvedNewXTimelineModels
import app.crimera.patches.newx.premium.NewXDownloadEventHandlerFingerprint
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.misc.inlineactions.argumentRegister as sharedArgumentRegister
import app.crimera.patches.newx.misc.inlineactions.newXThumbnailCachePatch
import app.crimera.patches.newx.misc.inlineactions.parameterRegister as sharedParameterRegister
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.common.OBJECT_MOVE_OPCODES
import app.crimera.patches.common.destinationRegisterOrNull
import app.crimera.patches.common.flatMapParallel
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.semantic.hasToStringString
import app.crimera.patches.newx.models.fieldForOutlinedToStringLabel
import app.crimera.patches.newx.models.replaceBridge
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.Groups
import app.crimera.patches.settings.customScreen
import app.crimera.patches.settings.group
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.common.scopedMatchAll
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.checkCast
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.string
import app.crimera.bytecode.Block
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.util.cloneMutable
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction11n
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction21s
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
private const val IMMUTABLE_LIST_SCOPE = "Lkotlinx/collections/immutable/"
private const val COMPOSE_LAYOUT_SCOPE = "Landroidx/compose/foundation/layout/"
private const val VIEW_INTEROP_SCOPE = "Landroidx/compose/ui/viewinterop/"
private const val PAGING_EVENT_HELPER = "createPagingEvent"
private const val PAGING_STATE_HELPER = "readPagingState"
private const val PAGINATOR_TYPE_HELPER = "createBottomPaginatorClassName"
private const val MODULE_ITEMS_HELPER = "timelineModuleItems"
private const val MODULE_ITEM_CONTENT_HELPER = "timelineModuleItemContent"
private const val POST_MEDIA_HELPER = "postMediaList"
private const val MODULE_LABEL = "UrtTimelineModule(innerContent="
private const val MODULE_ITEM_LABEL = "UrtTimelineModuleItem(item="
private const val ENUM_DESCRIPTOR = "Ljava/lang/Enum;"
private const val VOID_DESCRIPTOR = "V"
private const val FLOAT_DESCRIPTOR = "F"
private const val INT_DESCRIPTOR = "I"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val COMPOSE_UNIT_SCOPE = "Landroidx/compose/ui/unit/"
private const val LAYOUT_DIRECTION_LTR = "Ltr"
private const val LAYOUT_DIRECTION_RTL = "Rtl"
private const val OBJECT_LIST_METHOD = "subList"
private const val PHOTOS_ENUM_NAME = "USER_PROFILE_PHOTOS"
private const val PADDING_SIDE_COUNT = 4
private const val MODIFIER = "Landroidx/compose/ui/Modifier;"
private const val COMPOSER = "Landroidx/compose/runtime/Composer;"
private const val FUNCTION1 = "Lkotlin/jvm/functions/Function1;"
private const val FUNCTION3 = "Lkotlin/jvm/functions/Function3;"
private const val FUNCTION2 = "Lkotlin/jvm/functions/Function2;"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private val INT_LIKE_PRIMITIVES = setOf("Z", "B", "S", "C", "I")
private const val OBJECT_ARRAY = "[Ljava/lang/Object;"
private const val BOOLEAN = "Ljava/lang/Boolean;"
private const val INTEGER = "Ljava/lang/Integer;"
private const val COMPOSE_LAZY_SCOPE = "Landroidx/compose/foundation/lazy/"
// Navigation controller/destination are never hardcoded: R8 reassigns the short
// navigation names every release (jj/kj on alpha.01 became unrelated classes on
// alpha.04 while the real pair moved to sj/rj). Both are derived from the
// navigate (destination, Z) call below.
private const val GALLERY_EXTENSION = "Lapp/morphe/extension/newx/misc/ProfilePhotosGallery;"

private data class ResolvedTimelineType(
    val descriptor: String,
    val photosField: FieldReference,
)

private data class ResolvedComposeContracts(
    val paddingValuesDescriptor: String,
    val paddingTop: MethodReference,
    val paddingBottom: MethodReference,
    val androidView: MethodReference,
)
private data class ResolvedPagingEvent(
    val eventType: String,
    val constructorReference: MethodReference,
    val eventKindField: FieldReference,
    val paginatorType: String,
    val paginatorClassName: String,
    val state: ResolvedPagingState,
)

private data class ResolvedPagingState(
    val stateType: String,
    val stateFlowGetter: NativeMethodCall,
    val stateValueGetter: NativeMethodCall,
    val needsMore: NativeMethodCall,
    val terminated: NativeMethodCall,
    val threshold: NativeMethodCall,
)

private fun isDirectDescriptorInScope(type: String, scope: String): Boolean =
    type.startsWith(scope) &&
        !type.removePrefix(scope).removeSuffix(";").contains("/")

private fun Method.findTimelineStateConstructorCalls(timelineListDescriptor: String): List<Pair<Instruction, MethodReference>> {
    val instructions = implementation?.instructions?.toList() ?: return emptyList()
    return instructions.withIndex().mapNotNull { (index, instruction) ->
        if (instruction.opcode != Opcode.NEW_INSTANCE) return@mapNotNull null
        val lambdaType = instruction.getReference<TypeReference>()?.type ?: return@mapNotNull null
        instructions.drop(index + 1).firstNotNullOfOrNull { constructorInstruction ->
            if (constructorInstruction.opcode != Opcode.INVOKE_DIRECT &&
                constructorInstruction.opcode != Opcode.INVOKE_DIRECT_RANGE
            ) return@firstNotNullOfOrNull null
            val constructor = constructorInstruction.getReference<MethodReference>()
                ?: return@firstNotNullOfOrNull null
            val constructorParameters = constructor.parameterTypes.map(CharSequence::toString)
            (constructorInstruction to constructor).takeIf {
                constructor.definingClass == lambdaType &&
                    constructor.name == "<init>" &&
                    constructorParameters.any { it == FUNCTION3 } &&
                    constructorParameters.count { it == timelineListDescriptor } == 1 &&
                    constructorParameters.none { it == MODIFIER } &&
                    constructorParameters.any { it == FUNCTION1 }
            }
        }
    }
}

private fun isNewXTimelineBody(
    method: Method,
): Boolean {
    if (!AccessFlags.STATIC.isSet(method.accessFlags)) return false

    val parameters = method.parameterDescriptors()
    val timelineListDescriptor =
        parameters.singleOrNull { isDirectDescriptorInScope(it, IMMUTABLE_LIST_SCOPE) }
            ?: return false
    if (parameters.count { it == timelineListDescriptor } != 1) return false
    if (parameters.count { classDefByOrNull(it)?.isTimelineTypeEnum() == true } != 1) return false
    if (parameters.count { it == MODIFIER } != 1) return false
    if (parameters.count { it == COMPOSER } != 1) return false
    val composerIndex = parameters.indexOf(COMPOSER)
    val trailing = parameters.drop(composerIndex + 1)
    if (trailing.isEmpty() || trailing.any { it != INT_DESCRIPTOR }) return false
    return method.findTimelineStateConstructorCalls(timelineListDescriptor).isNotEmpty()
}

/** The URT timeline body. Owner and method names are release-specific. */
private object NewXTimelineBodyFingerprint : Fingerprint(
    returnType = VOID_DESCRIPTOR,
    custom = { method, _ -> isNewXTimelineBody(method) },
)

/** The timeline type enum is the only one with a profile Photos constant. */
private fun ClassDef.isTimelineTypeEnum(): Boolean =
    superclass == ENUM_DESCRIPTOR &&
        fields.any { field ->
            field.name == PHOTOS_ENUM_NAME && AccessFlags.STATIC.isSet(field.accessFlags) && field.type == type
        }

private fun allClassDefs(): List<ClassDef> =
    buildList {
        classDefForEach { add(it) }
    }

private fun resolveTimelineType(classDefs: List<ClassDef>): ResolvedTimelineType {
    val candidates = buildList {
        classDefs
            .filter { classDef -> classDef.isTimelineTypeEnum() }
            .forEach { classDef ->
                classDef.fields
                    .filter { field ->
                        field.name == PHOTOS_ENUM_NAME &&
                            AccessFlags.STATIC.isSet(field.accessFlags) &&
                            field.type == classDef.type
                    }
                    .forEach { field -> add(classDef.type to field) }
            }
    }
    val (classType, photosField) =
        requireExactlyOne("NewX USER_PROFILE_PHOTOS enum", candidates)
    return ResolvedTimelineType(classType, photosField)
}

private fun resolveTimelineListDescriptor(classDefs: List<ClassDef>): String {
    val candidates = classDefs.filter { classDef ->
        isDirectDescriptorInScope(classDef.type, IMMUTABLE_LIST_SCOPE) &&
            AccessFlags.INTERFACE.isSet(classDef.accessFlags) &&
            classDef.interfaces.any { it.toString() == LIST_DESCRIPTOR } &&
            classDef.methods.count { method ->
                method.name == OBJECT_LIST_METHOD &&
                    method.returnType == classDef.type &&
                    method.parameterDescriptors() == listOf(INT_DESCRIPTOR, INT_DESCRIPTOR)
            } == 1
    }
    return requireExactlyOne("NewX immutable timeline list interface", candidates).type
}

private fun resolveComposeContracts(classDefs: List<ClassDef>): ResolvedComposeContracts {
    // Callers share one class snapshot per execute phase; the four sub-resolvers below
    // already reuse it, so no additional traversal happens here.
    // LayoutDirection is the Compose ui.unit enum exposing Ltr/Rtl. Its obfuscated
    // descriptor is not stable, so resolve it from its (preserved) enum members.
    val layoutDirection = requireExactlyOne(
        "NewX Compose LayoutDirection enum",
        classDefs.filter { classDef ->
            isDirectDescriptorInScope(classDef.type, COMPOSE_UNIT_SCOPE) &&
                classDef.superclass == ENUM_DESCRIPTOR &&
                classDef.fields
                    .filter { it.type == classDef.type }
                    .map { it.name }
                    .toSet() == setOf(LAYOUT_DIRECTION_LTR, LAYOUT_DIRECTION_RTL)
        },
    ).type
    val paddingCandidates = classDefs.filter { classDef ->
        isDirectDescriptorInScope(classDef.type, COMPOSE_LAYOUT_SCOPE) &&
            AccessFlags.INTERFACE.isSet(classDef.accessFlags) &&
            classDef.methods.count { method ->
                method.returnType == FLOAT_DESCRIPTOR &&
                    method.parameterTypes.isEmpty()
            } == 2 &&
            classDef.methods.count { method ->
                method.returnType == FLOAT_DESCRIPTOR &&
                    method.parameterDescriptors() == listOf(layoutDirection)
            } == 2
    }
    val paddingInterface =
        requireExactlyOne("NewX PaddingValues interface", paddingCandidates)
    val paddingDescriptor = paddingInterface.type

    val paddingImplementations = classDefs.filter { classDef ->
        classDef.interfaces.any { it.toString() == paddingDescriptor } &&
            classDef.fields.count { field ->
                !AccessFlags.STATIC.isSet(field.accessFlags) &&
                    field.type == FLOAT_DESCRIPTOR
            } == PADDING_SIDE_COUNT &&
            classDef.methods.any { method ->
                method.name == "<init>" &&
                    method.returnType == VOID_DESCRIPTOR &&
                    method.parameterDescriptors() ==
                        List(PADDING_SIDE_COUNT) { FLOAT_DESCRIPTOR }
            } &&
            classDef.hasToStringString("PaddingValues(start=")
    }
    val paddingImplementation =
        requireExactlyOne("NewX PaddingValues four-side implementation", paddingImplementations)
    val constructor =
        requireExactlyOne(
            "NewX PaddingValues four-side constructor",
            paddingImplementation.methods.filter { method ->
                method.name == "<init>" &&
                    method.returnType == VOID_DESCRIPTOR &&
                    method.parameterDescriptors() ==
                        List(PADDING_SIDE_COUNT) { FLOAT_DESCRIPTOR }
            },
        )
    val implementation =
        constructor.implementation
            ?: throw PatchException("NewX PaddingValues implementation has no constructor body")
    val receiverRegister = implementation.registerCount - constructor.parameterTypes.size - 1
    val fieldsByParameter = (0 until PADDING_SIDE_COUNT).associateWith { parameterIndex ->
        val parameterRegister = receiverRegister + parameterIndex + 1
        val writes = implementation.instructions.withIndex().mapNotNull { (index, instruction) ->
            if (instruction.opcode != Opcode.IPUT) return@mapNotNull null
            val registers = instruction as? TwoRegisterInstruction ?: return@mapNotNull null
            if (!constructor.provesParameterValue(index, registers.registerA, parameterRegister) ||
                !constructor.provesParameterValue(index, registers.registerB, receiverRegister)
            ) {
                return@mapNotNull null
            }
            val field = instruction.getReference<FieldReference>()
                ?: return@mapNotNull null
            field.takeIf { it.type == FLOAT_DESCRIPTOR }
        }.distinctBy(FieldReference::toString)
        requireExactlyOne(
            "NewX PaddingValues constructor side $parameterIndex field",
            writes,
        )
    }

    fun resolveAccessor(field: FieldReference, label: String): Method {
        val implementationAccessor =
            requireExactlyOne(
                "NewX PaddingValues $label implementation accessor",
                paddingImplementation.methods.filter { method ->
                    !AccessFlags.STATIC.isSet(method.accessFlags) &&
                        method.parameterTypes.isEmpty() &&
                        method.returnType == FLOAT_DESCRIPTOR &&
                        method.implementation?.instructions?.count { instruction ->
                            if (instruction.opcode != Opcode.IGET) return@count false
                            val reference = instruction.getReference<FieldReference>()
                            reference?.toString() == field.toString()
                        } == 1
                },
            )
        return requireExactlyOne(
            "NewX PaddingValues $label interface accessor",
            paddingInterface.methods.filter { method ->
                method.name == implementationAccessor.name &&
                    method.returnType == FLOAT_DESCRIPTOR &&
                    method.parameterTypes.isEmpty()
            },
        )
    }

    // Compose's four-side constructor is ordered left, top, right, bottom.
    val paddingTop = resolveAccessor(fieldsByParameter.getValue(1), "top")
    val paddingBottom = resolveAccessor(fieldsByParameter.getValue(3), "bottom")

    val androidViewCandidates = classDefs.filter { it.type.startsWith(VIEW_INTEROP_SCOPE) }.flatMap { classDef ->
        classDef.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) &&
                method.returnType == VOID_DESCRIPTOR &&
                method.parameterDescriptors().let { parameters ->
                    val functionCount = parameters.count { it == FUNCTION1 }
                    val firstFunctionIndex =
                        parameters.withIndex().firstOrNull { it.value == FUNCTION1 }?.index ?: -1
                    val secondFunctionIndex =
                        parameters.withIndex().lastOrNull { it.value == FUNCTION1 }?.index ?: -1
                    val modifierIndex = parameters.indexOf(MODIFIER)
                    val composerIndex = parameters.indexOf(COMPOSER)
                    functionCount == 2 &&
                        firstFunctionIndex < modifierIndex &&
                        modifierIndex < secondFunctionIndex &&
                        secondFunctionIndex < composerIndex &&
                        parameters.drop(composerIndex + 1).size >= 2 &&
                        parameters.drop(composerIndex + 1).all { it == INT_DESCRIPTOR }
                }
        }
    }
    val androidView =
        requireExactlyOne("NewX Compose AndroidView composable", androidViewCandidates)
    return ResolvedComposeContracts(
        paddingValuesDescriptor = paddingDescriptor,
        paddingTop = paddingTop,
        paddingBottom = paddingBottom,
        androidView = androidView,
    )
}


private const val SCROLL_EVENT_KIND_NAME = "LAZY_LIST_SCROLL"

private fun Method.isPagingRequestConstructor(): Boolean {
    if (name != "<init>" || returnType != VOID_DESCRIPTOR || parameterTypes.size != 3) return false
    val parameters = parameterDescriptors()
    return parameters[0].startsWith("L") && parameters.drop(1).all { it == INT_DESCRIPTOR }
}

private fun resolvePagingEvent(classDefs: List<ClassDef>): ResolvedPagingEvent {
    // Walk from the scroll constant of the event kind to the event that carries it, then to the
    // paginator that dispatches on that event.
    val eventKindTypes = classDefs.filter { classDef ->
        classDef.fields.any { it.name == SCROLL_EVENT_KIND_NAME && it.type == classDef.type }
    }.map { it.type }
    val requestEvents = classDefs.filter { classDef ->
        classDef.methods.any { it.isPagingRequestConstructor() && it.parameterDescriptors().first() in eventKindTypes }
    }
    val requestEventTypes = requestEvents.map { it.type }.toSet()
    val requestEventInterfaces = requestEvents.flatMap { it.interfaces }.toSet()
    val dispatchCandidates = classDefs.flatMap { classDef ->
        classDef.methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) &&
                method.returnType == VOID_DESCRIPTOR &&
                method.implementation != null &&
                method.parameterTypes.size == 1 &&
                method.parameterDescriptors().single() in requestEventInterfaces &&
                method.instructions.any { instruction ->
                    instruction.opcode == Opcode.INSTANCE_OF &&
                        instruction.getReference<TypeReference>()?.type in requestEventTypes
                } &&
                // The top paginator handles the same event and reports itself as TOP.
                method.instructions.any { instruction ->
                    instruction.opcode == Opcode.SGET_OBJECT &&
                        instruction.getReference<FieldReference>()?.let { it.name == "BOTTOM" && it.type == it.definingClass } == true
                }
        }
    }
    val dispatch =
        requireExactlyOne("NewX bottom paginator event dispatch method", dispatchCandidates)
    val eventInterface = dispatch.parameterDescriptors().single()
    val eventInterfaceClass =
        classDefByOrNull(eventInterface)
            ?: throw PatchException("NewX bottom paginator event interface is missing: $eventInterface")
    if (!AccessFlags.INTERFACE.isSet(eventInterfaceClass.accessFlags)) {
        throw PatchException("NewX bottom paginator event target is not an interface: $eventInterface")
    }
    val dispatchInstructions =
        dispatch.implementation?.instructions?.toList()
            ?: throw PatchException("NewX bottom paginator dispatch has no implementation: $dispatch")

    val requestEventType =
        requireExactlyOne(
            "NewX bottom pagination request event class",
            dispatchInstructions.mapNotNull { instruction ->
                if (instruction.opcode != Opcode.INSTANCE_OF) return@mapNotNull null
                val type =
                    instruction.getReference<TypeReference>()?.type
                        ?: return@mapNotNull null
                val classDef = classDefByOrNull(type) ?: return@mapNotNull null
                type.takeIf {
                    classDef.interfaces.any { it.toString() == eventInterface } &&
                        classDef.methods.any { it.isPagingRequestConstructor() }
                }
            }.distinct(),
        )
    val requestEventClass =
        classDefByOrNull(requestEventType)
            ?: throw PatchException("NewX bottom pagination request event class is missing: $requestEventType")
    val requestConstructor =
        requireExactlyOne(
            "NewX bottom pagination request event constructor",
            requestEventClass.methods.filter { it.isPagingRequestConstructor() },
        )

    val eventKindType = requestConstructor.parameterDescriptors().first()
    val eventKindClass =
        classDefByOrNull(eventKindType)
            ?: throw PatchException("NewX bottom pagination event kind is missing: $eventKindType")
    val eventKindFields = eventKindClass.fields.filter { field ->
        field.name == SCROLL_EVENT_KIND_NAME &&
            AccessFlags.STATIC.isSet(field.accessFlags) &&
            field.type == eventKindType
    }
    val eventKindField =
        requireExactlyOne("NewX bottom pagination lazy-scroll event kind", eventKindFields)

    // The state contract is identified by shape, not by the obfuscated method
    // names: the abstract surface is exactly one no-arg int and two no-arg
    // booleans, with the preserved isTerminated() default alongside it.
    // threshold/needsMore are re-derived by return type from the trigger below.
    fun isStateInterface(classDef: ClassDef): Boolean {
        if (!AccessFlags.INTERFACE.isSet(classDef.accessFlags)) return false
        val noArgMethods = classDef.methods.filter { it.parameterTypes.isEmpty() }
        if (noArgMethods.none { it.name == "isTerminated" && it.returnType == "Z" }) {
            return false
        }
        val abstractNoArg = noArgMethods.filter { AccessFlags.ABSTRACT.isSet(it.accessFlags) }
        return abstractNoArg.count { it.returnType == INT_DESCRIPTOR } == 1 &&
            abstractNoArg.count { it.returnType == "Z" } == 2
    }

    val stateClassCandidates = dispatchInstructions.mapNotNull { instruction ->
        if (instruction.opcode != Opcode.CHECK_CAST) return@mapNotNull null
        val type = instruction.getReference<TypeReference>()?.type
            ?: return@mapNotNull null
        val stateClass = classDefByOrNull(type) ?: return@mapNotNull null
        val stateInterfaces = stateClass.interfaces.mapNotNull { interfaceType ->
            classDefByOrNull(interfaceType.toString())
        }.filter(::isStateInterface)
        type.takeIf { stateInterfaces.size == 1 }
    }.distinct()
    val stateType =
        requireExactlyOne("NewX bottom paginator state class", stateClassCandidates)
    val stateClass =
        classDefByOrNull(stateType)
            ?: throw PatchException("NewX bottom paginator state class is missing: $stateType")
    val stateInterface = requireExactlyOne(
        "NewX bottom paginator state interface",
        stateClass.interfaces.mapNotNull { interfaceType ->
            classDefByOrNull(interfaceType.toString())
        }.filter(::isStateInterface),
    )

    val paginatorClass =
        classDefByOrNull(dispatch.definingClass)
            ?: throw PatchException(
                "NewX bottom paginator class is missing: ${dispatch.definingClass}",
            )
    val stateFlowGetter =
        requireExactlyOne(
            "NewX bottom paginator state-flow getter",
            paginatorClass.methods.filter { method ->
                !AccessFlags.STATIC.isSet(method.accessFlags) &&
                    method.parameterTypes.isEmpty() &&
                    isStateFlowInterface(method.returnType)
            },
        )
    val stateValueGetter =
        resolveStateValueGetter(stateFlowGetter.returnType)
    val stateFlowGetterCall = stateFlowGetter.toNativeCall()

    // The trigger reads the paginator state, so only methods calling the state interface are checked.
    val nativeTriggerCandidates =
        Fingerprint(filters = listOf(methodCall(definingClass = stateInterface.type)))
            .matchAllOrNull().orEmpty().map { it.originalMethod }.filter { method ->
                if (!AccessFlags.STATIC.isSet(method.accessFlags)) return@filter false
                if (method.parameterTypes.size != 5) return@filter false
                if (method.returnType != VOID_DESCRIPTOR) return@filter false
                // The scroll state (LazyListState) is obfuscated too; match it by the
                // stable lazy scope instead of its release-specific short name. The
                // lazy/grid state lives deeper and is excluded by the direct-scope check.
                // 12.53 R8 reorders the parameters, so only their roles are compared.
                val parameters = method.parameterDescriptors()
                val lazyStates = parameters.filter { isDirectDescriptorInScope(it, COMPOSE_LAZY_SCOPE) }
                parameters.size == 5 &&
                    lazyStates.size == 1 &&
                    parameters.toSet() ==
                    setOf(stateInterface.type, lazyStates.single(), FUNCTION2, COMPOSER, INT_DESCRIPTOR)
            }
    val nativeTrigger =
        requireExactlyOne("NewX native bottom paginator scroll trigger", nativeTriggerCandidates)
    val triggerStateMethods =
        nativeTrigger.implementation?.instructions
            ?.mapNotNull { instruction -> instruction.getReference<MethodReference>() }
            ?.filter { reference ->
                reference.definingClass == stateInterface.type &&
                    reference.parameterTypes.isEmpty()
            }
            ?.distinctBy { reference -> reference.toString() }
            .orEmpty()
    val thresholdMethod = requireExactlyOne(
        "NewX native bottom paginator threshold state method",
        triggerStateMethods.filter { reference ->
            reference.returnType == INT_DESCRIPTOR
        },
    ).toNativeCall()
    val needsMoreMethod = requireExactlyOne(
        "NewX native bottom paginator needs-more state method",
        triggerStateMethods.filter { reference ->
            reference.returnType == "Z" &&
                reference.name != "isTerminated"
        },
    ).toNativeCall()
    val terminatedMethod = requireExactlyOne(
        "NewX native bottom paginator terminated state method",
        stateInterface.methods.filter { method ->
            method.name == "isTerminated" &&
                method.parameterTypes.isEmpty() &&
                method.returnType == "Z"
        },
    ).toNativeCall()

    return ResolvedPagingEvent(
        eventType = requestEventType,
        constructorReference = requestConstructor,
        eventKindField = eventKindField,
        paginatorType = dispatch.definingClass,
        paginatorClassName = dispatch.definingClass

            .removePrefix("L")
            .removeSuffix(";")
            .replace('/', '.'),
        state = ResolvedPagingState(
            stateType = stateType,
            stateFlowGetter = stateFlowGetterCall,
            stateValueGetter = stateValueGetter,
            needsMore = needsMoreMethod,
            terminated = terminatedMethod,
            threshold = thresholdMethod,
        ),
    )
}

private fun patchPagingEventBridge(event: ResolvedPagingEvent) {
    val extensionClass = mutableClassDefBy(GALLERY_EXTENSION)
    extensionClass.replaceBridge(
        name = PAGING_EVENT_HELPER,
        parameters = "",
        returnType = OBJECT,
        minLocals = 4,
    ) {
        sget(0, event.eventKindField)
        newInstance(1, event.eventType)
        constInt(2, 0)
        constInt(3, 0)
        invokeDirect(event.constructorReference, 1, 0, 2, 3)
        returnObject(1)
    }
    val state = event.state
    extensionClass.replaceBridge(
        name = PAGING_STATE_HELPER,
        parameters = OBJECT,
        returnType = OBJECT_ARRAY,
        minLocals = 7,
    ) { helper ->
        move(0, helper.p0Register, OBJECT)
        checkCast(0, event.paginatorType)
        invoke(state.stateFlowGetter.opcode, state.stateFlowGetter.reference, listOf(0))
        moveResult(1, OBJECT)
        invoke(state.stateValueGetter.opcode, state.stateValueGetter.reference, listOf(1))
        moveResult(0, OBJECT)
        checkCast(0, state.stateType)
        invoke(state.needsMore.opcode, state.needsMore.reference, listOf(0))
        moveResult(1, "Z")
        invoke(state.terminated.opcode, state.terminated.reference, listOf(0))
        moveResult(2, "Z")
        invoke(state.threshold.opcode, state.threshold.reference, listOf(0))
        moveResult(3, INT_DESCRIPTOR)
        // Three boxed values in the fixed (needs-more, terminated, threshold) order.
        constInt(5, 3)
        newArray(4, 5, OBJECT_ARRAY)
        invokeStatic(methodReference("$BOOLEAN->valueOf(Z)$BOOLEAN"), 1)
        moveResult(6, OBJECT)
        constInt(5, 0)
        aputObject(6, 4, 5)
        invokeStatic(methodReference("$BOOLEAN->valueOf(Z)$BOOLEAN"), 2)
        moveResult(6, OBJECT)
        constInt(5, 1)
        aputObject(6, 4, 5)
        invokeStatic(methodReference("$INTEGER->valueOf(I)$INTEGER"), 3)
        moveResult(6, OBJECT)
        constInt(5, 2)
        aputObject(6, 4, 5)
        returnObject(4)
    }
    extensionClass.replaceBridge(
        name = PAGINATOR_TYPE_HELPER,
        parameters = "",
        returnType = STRING,
        minLocals = 1,
    ) {
        constString(0, event.paginatorClassName)
        returnObject(0)
    }
}

private fun writesRegister(instruction: Instruction, register: Int): Boolean {
    val destination = instruction.destinationRegisterOrNull() ?: return false
    return destination == register || (instruction.opcode.setsWideRegister() && destination + 1 == register)
}

// Reads the destination of a const/4 or const/16 instruction.
// Uses the format interface directly: the shared OneRegisterInstruction cast does
// not resolve against dexlib2 instruction objects in this runtime.
private fun constDestination(instruction: Instruction): Int? =
    when (instruction.opcode) {
        Opcode.CONST_4 -> (instruction as? Instruction11n)?.registerA
        Opcode.CONST_16 -> (instruction as? Instruction21s)?.registerA
        else -> null
    }

private fun traceParameterIndex(
    method: Method,
    beforeIndex: Int,
    initialRegister: Int,
): Int? {
    var register = initialRegister
    var cursor = beforeIndex
    val parameterRegisters =
        method.parameterTypes.indices.associateBy { method.sharedParameterRegister(it) }
    val instructions = method.implementation?.instructions?.toList() ?: return null
    while (cursor > 0) {
        parameterRegisters[register]?.let { return it }
        var followed = false
        for (index in cursor - 1 downTo 0) {
            val instruction = instructions[index]
            val registers = instruction as? TwoRegisterInstruction
            if (instruction.opcode in OBJECT_MOVE_OPCODES && registers?.registerA == register) {
                register = registers.registerB
                cursor = index
                followed = true
                break
            }
            if (writesRegister(instruction, register)) return null
        }
        if (!followed) return null
    }
    return parameterRegisters[register]
}

private fun resolveTimelineItemCallbackIndex(method: Method, timelineListDescriptor: String): Int {
    val instructions = method.implementation?.instructions?.toList()
        ?: throw PatchException("Photos timeline renderer has no implementation: $method")
    val stateConstructorCall = requireExactlyOne(
        label = "NewX timeline state constructor call",
        candidates = method.findTimelineStateConstructorCalls(timelineListDescriptor),
    )
    val functionParameterIndexes =
        stateConstructorCall.second.parameterTypes.indices.filter {
            stateConstructorCall.second.parameterTypes[it].toString() == FUNCTION1
        }
    if (functionParameterIndexes.size != 2) {
        throw PatchException(
            "NewX timeline state constructor must expose exactly two Function1 callbacks: " +
                "${stateConstructorCall.second.parameterTypes}",
        )
    }
    // The state lambda's final Function1 is the item-click callback; the first renders each item.
    val constructorParameterIndex = functionParameterIndexes.last()
    val callbackRegister = stateConstructorCall.first.sharedArgumentRegister(
        stateConstructorCall.second,
        constructorParameterIndex,
    ) ?: throw PatchException("NewX timeline state constructor has no callback argument register")
    return traceParameterIndex(method, instructions.indexOf(stateConstructorCall.first), callbackRegister)
        ?: throw PatchException("NewX timeline item click callback is not a renderer parameter")
}

private data class NativeMethodCall(
    val reference: MethodReference,
    val opcode: Opcode,
)

private data class NativePhotoViewerTarget(
    val mediaGetter: NativeMethodCall,
    val postType: String,
    val ebClass: String,
    val ebConstructor: NativeMethodCall,
    val w0Type: String,
    val routeConstructor: NativeMethodCall,
    val routeClass: String,
    val routeParameterCount: Int,
    val viewerFlags: Int,
    val navigationCall: NativeMethodCall,
)

private data class ItemClickViewerTarget(
    val ownerType: String,
    val methodName: String,
    val parameterTypes: List<String>,
    val itemEventType: String,
    val itemEventField: FieldReference,
    val navigationField: FieldReference,
)

private data class ItemMediaDelegate(
    val itemType: String,
    val holderField: FieldReference?,
    val w0Field: FieldReference,
    val postFields: List<FieldReference>,
)

private fun invocationOpcode(owner: String): Opcode {
    val classDef = classDefByOrNull(owner)
    return if (classDef != null && AccessFlags.INTERFACE.isSet(classDef.accessFlags)) {
        Opcode.INVOKE_INTERFACE
    } else {
        Opcode.INVOKE_VIRTUAL
    }
}

private fun MethodReference.toNativeCall(): NativeMethodCall =
    NativeMethodCall(reference = this, opcode = invocationOpcode(definingClass))

private fun isStateFlowInterface(
    type: String,
): Boolean {
    val classDef = classDefByOrNull(type) ?: return false
    return AccessFlags.INTERFACE.isSet(classDef.accessFlags) &&
        classDef.methods.any { method ->
            method.name == "getValue" &&
                method.parameterTypes.isEmpty() &&
                method.returnType == OBJECT
        }
}

private fun resolveStateValueGetter(
    flowType: String,
): NativeMethodCall {
    val visited = mutableSetOf<String>()
    val pending = mutableListOf(flowType)
    while (pending.isNotEmpty()) {
        val currentType = pending.removeAt(0)
        if (!visited.add(currentType)) continue
        val classDef = classDefByOrNull(currentType) ?: continue
        val getters =
            classDef.methods.filter { method ->
                method.name == "getValue" &&
                    method.parameterTypes.isEmpty() &&
                    method.returnType == OBJECT
            }
        if (getters.isNotEmpty()) {
            return requireExactlyOne(
                "NewX bottom paginator state-flow getValue on $currentType",
                getters,
            ).toNativeCall()
        }
        pending += classDef.interfaces.map(CharSequence::toString)
    }
    throw PatchException(
        "NewX bottom paginator state-flow getValue is missing for $flowType",
    )
}

private fun classImplements(classType: String, target: String, seen: Set<String> = emptySet()): Boolean {
    if (classType == target) return true
    if (classType in seen) return false
    val classDef = classDefByOrNull(classType) ?: return false
    return classDef.interfaces.any { classImplements(it, target, seen + classType) }
}

private fun resolveNativePhotoViewerTarget(
    classDefs: List<ClassDef>,
    timelineListDescriptor: String,
): NativePhotoViewerTarget {
    // The timeline's media-action handler hands card taps and media taps to its host together with
    // the post and a coroutine scope.
    val contextualPostType = resolvedNewXPostModels().contextualPostDescriptor
    val dispatchCandidates =
        NewXDownloadEventHandlerFingerprint.scopedMatchAll().map { it.originalMethod }.flatMap { method ->
            method.instructions.mapNotNull { instruction ->
                val reference = instruction.getReference<MethodReference>() ?: return@mapNotNull null
                val params = reference.parameterTypes.map(CharSequence::toString)
                (method to reference).takeIf {
                    instruction.opcode in setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE) &&
                        reference.returnType == "V" &&
                        params.count { it == contextualPostType } == 1 &&
                        params.any { it.startsWith("Lkotlinx/coroutines/") }
                }
            }
        }
    val dispatch = requireExactlyOne(
        label = "NewX post action dispatcher",
        candidates = dispatchCandidates.distinctBy { (method, reference) ->
            "${method.definingClass}->${method.name}:$reference"
        },
    )
    val hostClass = classDefBy(dispatch.second.definingClass)
    val hostMethod = requireExactlyOne(
        "NewX post media event handler",
        hostClass.methods.filter {
            it.name == dispatch.second.name &&
                it.parameterTypes.map(CharSequence::toString) ==
                    dispatch.second.parameterTypes.map(CharSequence::toString) &&
                it.returnType == dispatch.second.returnType
        },
    )
    val postType = contextualPostType

    val newInstanceTypes = hostMethod.implementation?.instructions?.toList().orEmpty()
        .mapNotNull { instruction ->
            if (instruction.opcode != Opcode.NEW_INSTANCE) return@mapNotNull null
            instruction.getReference<TypeReference>()?.type
        }.distinct()

    val ebRoute = requireExactlyOne(
        label = "NewX viewer post-context route",
        candidates = newInstanceTypes.flatMap { ebClass ->
            classDefByOrNull(ebClass)?.methods?.toList().orEmpty().filter { method ->
                method.name == "<init>" &&
                    !AccessFlags.SYNTHETIC.isSet(method.accessFlags) &&
                    method.parameterTypes.size == 5 &&
                    method.parameterTypes.first().toString() == postType
            }.map { ebClass to it }
        },
    )
    val ebClass = ebRoute.first
    val ebConstructor = ebRoute.second.toNativeCall()
    val w0Type = ebRoute.second.parameterTypes[3].toString()

    val viewerRoute = requireExactlyOne(
        label = "NewX full viewer destination",
        candidates = newInstanceTypes.flatMap { routeClass ->
            classDefByOrNull(routeClass)?.methods?.toList().orEmpty().filter { method ->
                if (method.name != "<init>") return@filter false
                val parameters = method.parameterTypes.map(CharSequence::toString)
                parameters.size >= 7 &&
                    parameters[0] == LIST_DESCRIPTOR &&
                    parameters[1] == INT_DESCRIPTOR &&
                    parameters[2] == ebClass &&
                    parameters[3] == STRING &&
                    parameters[4] == STRING &&
                    parameters[5] == STRING &&
                    parameters.last() == INT_DESCRIPTOR &&
                    parameters.subList(6, parameters.size - 1).all {
                        it in INT_LIKE_PRIMITIVES || it.startsWith("L")
                    }
            }.map { routeClass to it }
        },
    )
    val routeClass = viewerRoute.first
    val routeConstructor = viewerRoute.second.toNativeCall()
    val routeParameterCount = viewerRoute.second.parameterTypes.size
    val viewerFlags = resolveViewerFlags(hostMethod, routeConstructor.reference, routeParameterCount)

    val postClass = classDefBy(postType)
    val postAccessors =
        (postClass.methods + postClass.interfaces.flatMap { interfaceType ->
            classDefByOrNull(interfaceType)?.methods?.toList().orEmpty()
        }).distinctBy { it.toString() }
    val hostAccessorDescriptors = hostMethod.implementation?.instructions
        ?.mapNotNull { it.getReference<MethodReference>()?.toString() }
        ?.toSet()
        .orEmpty()
    val mediaGetters = postAccessors.filter {
        it.toString() in hostAccessorDescriptors &&
            it.parameterTypes.isEmpty() && it.returnType == timelineListDescriptor
    }
    val mediaGetter = requireExactlyOne(
        label = "NewX post media list accessor for $postType list=$timelineListDescriptor " +
            "media=${mediaGetters.joinToString { it.toString() }}",
        candidates = mediaGetters.distinctBy { it.toString() },
    ).toNativeCall()

    val hostCode = hostMethod.implementation?.instructions?.toList().orEmpty().withIndex().toList()
    val routeAllocations = hostCode.filter { (_, instruction) ->
        instruction.opcode == Opcode.NEW_INSTANCE &&
            instruction.getReference<TypeReference>()?.type == routeClass
    }
    val viewerNavigationCalls = hostCode.mapNotNull { (callIndex, instruction) ->
        val reference = instruction.getReference<MethodReference>() ?: return@mapNotNull null
        if (instruction.opcode !in listOf(
                Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE,
                Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE,
            ) ||
            reference.returnType != "V" ||
            reference.parameterTypes.size != 2 || reference.parameterTypes[1] != "Z"
        ) return@mapNotNull null
        val routeRegister = instruction.registersUsed.getOrNull(1) ?: return@mapNotNull null
        reference.takeIf {
            routeAllocations.any { (sourceIndex, allocation) ->
                sourceIndex < callIndex && hostMethod.provesValueFromInstruction(
                    sourceIndex, (allocation as OneRegisterInstruction).registerA, callIndex, routeRegister,
                )
            }
        }?.toString()
    }.toSet()
    val navigationCandidates =
        hostClass.fields.flatMap { field ->
            val navigationClass = classDefByOrNull(field.type) ?: return@flatMap emptyList()
            navigationClass.methods.mapNotNull { method ->
                val parameters = method.parameterTypes.map(CharSequence::toString)
                if (parameters.size != 2 || parameters[1] != "Z") return@mapNotNull null
                if (method.returnType != "V") return@mapNotNull null
                if (!parameters[0].startsWith("L")) return@mapNotNull null
                if (!classImplements(routeClass, parameters[0])) return@mapNotNull null
                if (method.toString() !in viewerNavigationCalls) return@mapNotNull null
                Triple(field, method, parameters[0])
            }
        }
    val navigation =
        requireExactlyOne(
            label = "NewX native photo navigation (controller field, call, destination)",
            candidates = navigationCandidates,
            describe = { (field, method, destination) ->
                "${field.type}->${field.name} ${method.name}($destination,Z)V"
            },
        )
    val navigationCall = navigation.second.toNativeCall()

    return NativePhotoViewerTarget(
        mediaGetter = mediaGetter,
        postType = postType,
        ebClass = ebClass,
        ebConstructor = ebConstructor,
        w0Type = w0Type,
        routeConstructor = routeConstructor,
        routeClass = routeClass,
        routeParameterCount = routeParameterCount,
        viewerFlags = viewerFlags,
        navigationCall = navigationCall,
    )
}

private fun resolveViewerFlags(
    hostMethod: Method,
    constructorRef: MethodReference,
    parameterCount: Int,
): Int {
    val instructions = hostMethod.implementation?.instructions?.toList()
        ?: throw PatchException("NewX post media event handler has no implementation: $hostMethod")
    val flags = instructions.mapIndexedNotNull { index, instruction ->
        if (instruction.opcode != Opcode.INVOKE_DIRECT_RANGE) return@mapIndexedNotNull null
        val range = instruction as? Instruction3rc ?: return@mapIndexedNotNull null
        if (range.registerCount != parameterCount + 1) return@mapIndexedNotNull null
        val reference = instruction.getReference<MethodReference>() ?: return@mapIndexedNotNull null
        if (reference.toString() != constructorRef.toString()) return@mapIndexedNotNull null
        val auxiliaryAreZero = (6 until parameterCount - 1).all { parameter ->
            nearbyFlagsConstant(instructions, index, range.startRegister + 1 + parameter) == 0
        }
        if (!auxiliaryAreZero) return@mapIndexedNotNull null
        nearbyFlagsConstant(instructions, index, range.startRegister + parameterCount)
    }.distinct()
    return requireExactlyOne("NewX viewer destination flags", flags)
}

// Reads a flags int constant without crossing a write to either tracked register slot.
// Uses the const format interfaces directly
// because the shared OneRegisterInstruction cast does not resolve against
// dexlib2 instruction objects in this runtime.
private fun nearbyFlagsConstant(
    instructions: List<Instruction>,
    callIndex: Int,
    flagsRegister: Int,
): Int? {
    val start = maxOf(0, callIndex - 8)
    for (cursor in callIndex - 1 downTo start) {
        val prior = instructions.elementAt(cursor)
        if (constDestination(prior) == flagsRegister) {
            return (prior as? NarrowLiteralInstruction)?.narrowLiteral
        }
        // Result-producing invokes do not write a DEX register until move-result.
        if (prior.opcode.format.isPayloadFormat || writesRegister(prior, flagsRegister)) return null
    }
    return null
}

private fun Block.itemClickViewerInstructions(
    event: NativePhotoViewerTarget,
    target: ItemClickViewerTarget,
    delegates: List<ItemMediaDelegate>,
    eventRegister: Int,
    receiverRegister: Int,
) {
    val mediaOwner = event.mediaGetter.reference.definingClass
    val havePostContext = "piko_newx_gallery_have_q1"
    val clearPending = "piko_newx_gallery_clear"

    move(0, eventRegister, OBJECT)
    instanceOf(1, 0, target.itemEventType)
    ifEqz(1, Target.Original)
    checkCast(0, target.itemEventType)
    iget(0, 0, target.itemEventField)
    move(2, 0, OBJECT)

    delegates.forEachIndexed { index, delegate ->
        val nextType = "piko_newx_gallery_next_$index"
        val postContextOnHolder = "piko_newx_gallery_qh_${index}_holder"

        instanceOf(1, 0, delegate.itemType)
        ifEqz(1, Target.Local(nextType))
        checkCast(0, delegate.itemType)
        checkCast(2, delegate.itemType)
        delegate.holderField?.let { holderField -> iget(0, 0, holderField) }
        checkCast(0, mediaOwner)
        move(4, 0, OBJECT)
        instanceOf(1, 0, event.postType)
        ifEqz(1, Target.Local(postContextOnHolder))
        iget(5, 2, delegate.w0Field)
        goto(Target.Local(havePostContext))
        label(postContextOnHolder)

        delegate.postFields.forEachIndexed { fieldIndex, postField ->
            val postContextOnField = "piko_newx_gallery_qh_${index}_$fieldIndex"
            iget(0, 2, postField)
            instanceOf(1, 0, event.postType)
            ifEqz(1, Target.Local(postContextOnField))
            iget(5, 2, delegate.w0Field)
            goto(Target.Local(havePostContext))
            label(postContextOnField)
        }

        goto(Target.Original)
        label(nextType)
    }
    goto(Target.Original)

    label(havePostContext)
    invokeStatic(
        methodReference("$GALLERY_EXTENSION->takePendingPhotoIndex(Ljava/lang/Object;)I"),
        2,
    )
    moveResult(1, INT_DESCRIPTOR)
    ifLtz(1, Target.Original)
    invoke(event.mediaGetter.opcode, event.mediaGetter.reference, listOf(4))
    moveResult(2, OBJECT)
    invokeInterface(methodReference("$LIST_DESCRIPTOR->size()I"), 2)
    moveResult(3, INT_DESCRIPTOR)
    invokeStatic(methodReference("$GALLERY_EXTENSION->reportGalleryTap(II)V"), 3, 1)
    ifLtz(1, Target.Local(clearPending))
    ifGe(1, 3, Target.Local(clearPending))
    move(6, 1, INT_DESCRIPTOR)
    move(7, 2, OBJECT)
    move(1, 0, OBJECT)
    checkCast(1, event.postType)
    move(4, 5, OBJECT)
    newInstance(0, event.ebClass)
    constInt(2, 0)
    constInt(3, 0)
    constInt(5, 0)
    invokeDirect(event.ebConstructor.reference, 0, 1, 2, 3, 4, 5)
    move(3, 0, OBJECT)
    newInstance(0, event.routeClass)
    move(1, 7, OBJECT)
    move(2, 6, INT_DESCRIPTOR)
    constInt(4, 0)
    constInt(5, 0)
    constInt(6, 0)
    // Auxiliary constructor parameters (between the strings and the mask) default to 0 / null.
    for (extra in 7 until event.routeParameterCount) constInt(extra, 0)
    constInt(event.routeParameterCount, event.viewerFlags)
    invokeDirect(
        event.routeConstructor.reference,
        *(0..event.routeParameterCount).toList().toIntArray(),
    )
    move(5, 0, OBJECT)
    move(7, receiverRegister, OBJECT)
    iget(6, 7, target.navigationField)
    constInt(7, 0)
    invoke(
        event.navigationCall.opcode,
        event.navigationCall.reference,
        listOf(6, 5, 7),
    )
    returnVoid()
    label(clearPending)
    invokeStatic(methodReference("$GALLERY_EXTENSION->clearPendingPhoto()V"))
}

private fun resolveItemClickViewerTargets(
    event: NativePhotoViewerTarget,
    classDefs: List<ClassDef>,
): Pair<List<ItemClickViewerTarget>, List<ItemMediaDelegate>> {
    val mediaOwner = event.mediaGetter.reference.definingClass
    val navigationOwner = event.navigationCall.reference.definingClass
    val closures = mutableMapOf<String, Set<String>>()
    fun closure(type: String): Set<String> {
        closures[type]?.let { return it }
        closures[type] = emptySet()
        val classDef = classDefByOrNull(type) ?: return emptySet()
        val result = mutableSetOf(type)
        classDef.interfaces.mapTo(result) { it.toString() }
        classDef.interfaces.forEach { result.addAll(closure(it.toString())) }
        classDef.superclass?.let { result.addAll(closure(it)) }
        closures[type] = result
        return result
    }
    fun implements(classType: String, target: String): Boolean = target in closure(classType)

    // Reverse supertype edges answer which types have a target in their closure without building
    // the closure of every class. Like closure(), a type that is not a class is not followed.
    val subtypesByInterface = HashMap<String, MutableList<String>>()
    val subtypesBySuperclass = HashMap<String, MutableList<String>>()
    classDefs.forEach { classDef ->
        classDef.interfaces.forEach { subtypesByInterface.getOrPut(it.toString(), ::ArrayList).add(classDef.type) }
        classDef.superclass?.let { subtypesBySuperclass.getOrPut(it, ::ArrayList).add(classDef.type) }
    }
    val implementorsCache = mutableMapOf<String, Set<String>>()
    fun implementors(target: String): Set<String> = implementorsCache.getOrPut(target) {
        val result = mutableSetOf<String>()
        val pending = ArrayDeque<String>()
        fun add(type: String) {
            if (result.add(type)) pending.addLast(type)
        }
        if (classDefByOrNull(target) != null) add(target)
        subtypesByInterface[target]?.forEach(::add)
        while (pending.isNotEmpty()) {
            val type = pending.removeFirst()
            subtypesByInterface[type]?.forEach(::add)
            subtypesBySuperclass[type]?.forEach(::add)
        }
        result
    }

    // Precomputed once: concrete types carrying the media contract.
    val mediaHolders = implementors(mediaOwner).filter { candidateType ->
        val candidate = classDefBy(candidateType)
        !AccessFlags.INTERFACE.isSet(candidate.accessFlags) &&
            !AccessFlags.ABSTRACT.isSet(candidate.accessFlags)
    }.toSet()

    // Item-click event fields: the single instance field of a final event class whose type
    // is an interface that a media holder also implements. On this target that is x0.a:o0
    // with the j1 timeline item delegating its u5 media contract to its o6 holder field.
    data class ItemEvent(val field: FieldReference, val eventType: String, val itemType: String)
    // The structural prefilter is pure and runs in parallel; the closure checks below use the
    // memoized (single-threaded) closure map, so they stay serial over the few survivors.
    val timelineItemInterfaces = classDefBy(resolvedNewXTimelineModels().postDescriptor).interfaces.toSet()
    val itemEventShapes = classDefs.flatMapParallel { classDef ->
        if (!AccessFlags.FINAL.isSet(classDef.accessFlags)) return@flatMapParallel emptyList()
        if (AccessFlags.INTERFACE.isSet(classDef.accessFlags)) return@flatMapParallel emptyList()
        if (AccessFlags.ABSTRACT.isSet(classDef.accessFlags)) return@flatMapParallel emptyList()
        val instanceFields = classDef.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }
        if (instanceFields.size != 1) return@flatMapParallel emptyList()
        val field = instanceFields[0]
        val itemType = field.type
        if (!itemType.startsWith("L")) return@flatMapParallel emptyList()
        // The gallery tap wraps the timeline item interface, not a bare media holder (which is
        // also wrapped elsewhere, e.g. NFL events).
        if (itemType !in timelineItemInterfaces) return@flatMapParallel emptyList()
        listOf(Triple(classDef.type, field, itemType))
    }
    val itemEvents = itemEventShapes.mapNotNull { (type, field, itemType) ->
        val itemClass = classDefByOrNull(itemType) ?: return@mapNotNull null
        if (!AccessFlags.INTERFACE.isSet(itemClass.accessFlags)) return@mapNotNull null
        val heldByMediaHolder = implementors(itemType).any { holder -> holder in mediaHolders }
        if (!heldByMediaHolder) return@mapNotNull null
        // Disambiguate real timeline events from Compose preview states (e.g. R8 constant-folding
        // `PreviewUrtTimelineItemState` down to 1 field in 12.54.2): an event must actually be
        // cast in at least one non-static void dispatcher method.
        val hasDispatcherCast = Fingerprint(
            isStatic = false,
            returnType = VOID_DESCRIPTOR,
            filters = listOf(checkCast(type)),
        ).matchAllOrNull()?.isNotEmpty() == true
        if (!hasDispatcherCast) return@mapNotNull null
        ItemEvent(field, type, itemType)
    }
    val itemEvent = requireExactlyOne(
        "NewX gallery item-click event",
        itemEvents,
    )

    // Media delegates: concrete item models carrying the u5 media contract, either
    // directly (the post model itself) or through a single holder field (j1.a:o6).
    // Each delegate also records how to reach the viewer post context from the item:
    // the w0 field for eb construction, and the fields that can hold the post model
    // (any field whose type the post model implements, e.g. j1.a:o6 for a q1 post).
    // Item types without media fall through to the original handler per tap.
    val delegates = classDefs.mapNotNull { classDef ->
        val type = classDef.type
        if (AccessFlags.INTERFACE.isSet(classDef.accessFlags)) return@mapNotNull null
        if (AccessFlags.ABSTRACT.isSet(classDef.accessFlags)) return@mapNotNull null
        if (type !in implementors(itemEvent.itemType)) return@mapNotNull null
        val holderField = if (type in implementors(mediaOwner)) {
            null
        } else {
            val holderFields = classDef.fields.filter { field ->
                !AccessFlags.STATIC.isSet(field.accessFlags) &&
                    field.type.startsWith("L") &&
                    field.type in implementors(mediaOwner)
            }
            if (holderFields.size != 1) return@mapNotNull null
            holderFields[0]
        }
        val w0Fields = classDef.fields.filter { field ->
            !AccessFlags.STATIC.isSet(field.accessFlags) &&
                field.type == event.w0Type
        }
        if (w0Fields.size != 1) return@mapNotNull null
        val postFields = classDef.fields
            .filter { field ->
                !AccessFlags.STATIC.isSet(field.accessFlags) &&
                    field.type.startsWith("L") &&
                    implements(event.postType, field.type)
            }
        ItemMediaDelegate(
            itemType = type,
            holderField = holderField,
            w0Field = w0Fields[0],
            postFields = postFields,
        )
    }
    if (delegates.isEmpty()) {
        throw PatchException(
            "NewX gallery item-click media delegates: no ${itemEvent.itemType} model carries $mediaOwner",
        )
    }

    // Hook methods: instance void methods reading the item field that take either the
    // sealed event interface or the concrete item-event class itself (R8/Kotlin may
    // outline the event branch into a helper taking the concrete class, as in 12.48's
    // com.x.urt.s0.f0(p2)). Without a pending entry the preamble falls through, so
    // hooking every consumer is behavior-preserving.
    val eventClosure = closure(itemEvent.eventType)
    val eventInterfaces = eventClosure.filter { type ->
        type != itemEvent.eventType &&
            classDefByOrNull(type)?.let { AccessFlags.INTERFACE.isSet(it.accessFlags) } == true
    }.toSet()
    // A dispatcher can delegate the field read to a separate method, so find casts independently.
    val dispatcherClasses = Fingerprint(
        isStatic = false,
        returnType = VOID_DESCRIPTOR,
        filters = listOf(checkCast(itemEvent.eventType)),
    ).matchAllOrNull().orEmpty().map { it.originalClassDef }.distinctBy { it.type }
    val requiredDispatcherOwners = resolveRequiredItemEventDispatcherOwners(
        classDefs = dispatcherClasses,
        itemEventType = itemEvent.eventType,
        eventInterfaces = eventInterfaces,
        navigationOwner = navigationOwner,
    )
    // Every target reads the item field, so only those methods are checked.
    val consumerCandidates = Fingerprint(
        filters = listOf(fieldAccess(itemEvent.field, Opcode.IGET_OBJECT)),
    ).matchAllOrNull().orEmpty().map { match ->
        match.originalClassDef to match.originalMethod
    }
    val targets = resolveItemClickConsumerTargets(
        candidates = consumerCandidates,
        itemEventType = itemEvent.eventType,
        itemEventField = itemEvent.field,
        eventInterfaces = eventInterfaces,
        navigationOwner = navigationOwner,
        requiredDispatcherOwners = requiredDispatcherOwners,
    )
    return targets to delegates
}

private fun resolveRequiredItemEventDispatcherOwners(
    classDefs: List<ClassDef>,
    itemEventType: String,
    eventInterfaces: Set<String>,
    navigationOwner: String,
): Set<String> =
    classDefs.flatMapParallel { classDef ->
        val hasNavigationField = classDef.fields.any { field ->
            !AccessFlags.STATIC.isSet(field.accessFlags) &&
                field.type == navigationOwner
        }
        if (!hasNavigationField) return@flatMapParallel emptyList()
        val dispatchesEvent = classDef.methods.any { method ->
            if (AccessFlags.STATIC.isSet(method.accessFlags)) return@any false
            if (method.returnType != VOID_DESCRIPTOR) return@any false
            if (method.parameterTypes.size != 1) return@any false
            val parameterType = method.parameterTypes.single().toString()
            if (parameterType !in eventInterfaces) return@any false
            method.implementation?.instructions?.any { instruction ->
                instruction.opcode == Opcode.CHECK_CAST &&
                    instruction.getReference<TypeReference>()?.type == itemEventType
            } == true
        }
        if (dispatchesEvent) listOf(classDef.type) else emptyList()
    }.toSet()

private fun resolveItemClickConsumerTargets(
    candidates: Collection<Pair<ClassDef, Method>>,
    itemEventType: String,
    itemEventField: FieldReference,
    eventInterfaces: Set<String>,
    navigationOwner: String,
    requiredDispatcherOwners: Set<String>,
): List<ItemClickViewerTarget> {
    val targets = candidates.mapNotNull { (classDef, method) ->
        val ownerType = classDef.type
        if (AccessFlags.STATIC.isSet(method.accessFlags)) return@mapNotNull null
        if (method.returnType != VOID_DESCRIPTOR) return@mapNotNull null
        if (method.parameterTypes.size != 1) return@mapNotNull null
        val parameterType = method.parameterTypes.single().toString()
        if (parameterType != itemEventType && parameterType !in eventInterfaces) return@mapNotNull null
        val navigationFields = classDef.fields.filter { field ->
            !AccessFlags.STATIC.isSet(field.accessFlags) &&
                field.type == navigationOwner
        }
        val navigationField = requireExactlyOne(
            "NewX gallery item-click navigation field in $ownerType",
            navigationFields,
        )
        ItemClickViewerTarget(
            ownerType = ownerType,
            methodName = method.name,
            parameterTypes = method.parameterTypes.map(CharSequence::toString),
            itemEventType = itemEventType,
            itemEventField = itemEventField,
            navigationField = navigationField,
        )
    }.distinct()
    if (targets.isEmpty()) {
        throw PatchException(
            "NewX gallery item-click viewer targets: no item-event consumer with a navigation controller found",
        )
    }
    val missingDispatchers = requiredDispatcherOwners - targets.mapTo(mutableSetOf()) { it.ownerType }
    if (missingDispatchers.isNotEmpty()) {
        throw PatchException(
            "NewX gallery item-click viewer targets: unmatched item-event dispatcher(s) " +
                "${missingDispatchers.sorted()} (matched: ${targets.joinToString { "${it.ownerType}->${it.methodName}" }})",
        )
    }
    return targets
}

private fun patchItemClickPhotoViewer(timelineListDescriptor: String) {
    // Fresh snapshot: the timeline body and paging bridge above already mutated the dex,
    // so the pre-mutation snapshot from execute must not be reused here.
    val classDefs = allClassDefs()
    val event = resolveNativePhotoViewerTarget(classDefs, timelineListDescriptor)
    val (targets, delegates) = resolveItemClickViewerTargets(event, classDefs)
    targets.forEach { target ->
        val owner = mutableClassDefBy(target.ownerType)
        val method = requireExactlyOne(
            "NewX gallery item-click viewer method ${target.ownerType}->${target.methodName}",
            owner.methods.filter { method ->
                method.name == target.methodName &&
                    method.parameterTypes.map(CharSequence::toString) == target.parameterTypes
            },
        )
        val expanded = method.cloneMutable(additionalRegisters = maxOf(8, event.routeParameterCount + 1))
        owner.methods.remove(method)
        owner.methods.add(expanded)
        // The block is a one-time entry decision that returns to the caller only by falling into
        // the original body, so any label the method head carries stays on the original
        // instruction (what the plain insertion did): a branch to the head keeps running the
        // native handler instead of re-running the divert.
        expanded.insertHook(index = 0, relocateBranchTargets = false) {
            itemClickViewerInstructions(
                event = event,
                target = target,
                delegates = delegates,
                eventRegister = expanded.sharedParameterRegister(0),
                receiverRegister = expanded.p0Register,
            )
        }
    }
    val itemInterface = requireExactlyOne(
        "NewX gallery item-click item interface",
        targets.map { it.itemEventField.type }.distinct(),
    )
    patchGalleryPostBridges(event, itemInterface)
}

private fun resolveLabeledField(
    label: String,
    ownerInterface: String?,
    fieldType: String,
    semanticLabel: String,
): FieldReference {
    val match = requireExactlyOne(
        semanticLabel,
        Fingerprint(
            name = "toString",
            returnType = STRING,
            parameters = emptyList(),
            filters = listOf(string(label)),
            custom = { _, classDef ->
                ownerInterface == null || classDef.interfaces.any { it.toString() == ownerInterface }
            },
        ).scopedMatchAll(),
    )
    val field = match.originalMethod.fieldForOutlinedToStringLabel(label)
    if (field.definingClass != match.originalClassDef.type || field.type != fieldType) {
        throw PatchException("$semanticLabel resolved to unexpected field: $field")
    }
    return field
}

private fun patchGalleryPostBridges(
    event: NativePhotoViewerTarget,
    itemInterface: String,
) {
    val moduleItemsField = resolveLabeledField(
        MODULE_LABEL,
        ownerInterface = itemInterface,
        fieldType = LIST_DESCRIPTOR,
        semanticLabel = "NewX timeline module inner-content field",
    )
    val moduleItemContentField = resolveLabeledField(
        MODULE_ITEM_LABEL,
        ownerInterface = null,
        fieldType = itemInterface,
        semanticLabel = "NewX timeline module item content field",
    )
    val extensionClass = mutableClassDefBy(GALLERY_EXTENSION)
    fun patchFieldBridge(name: String, returnType: String, field: FieldReference) =
        extensionClass.replaceBridge(name, OBJECT, returnType, minLocals = 2) { helper ->
            bridgeInstanceGuard(helper.p0Register, field.definingClass)
            iget(0, 0, field)
            returnObject(0)
            bridgeNullReturn()
        }
    patchFieldBridge(MODULE_ITEMS_HELPER, LIST_DESCRIPTOR, moduleItemsField)
    patchFieldBridge(MODULE_ITEM_CONTENT_HELPER, OBJECT, moduleItemContentField)
    val mediaOwner = event.mediaGetter.reference.definingClass
    extensionClass.replaceBridge(POST_MEDIA_HELPER, OBJECT, LIST_DESCRIPTOR, minLocals = 2) { helper ->
        bridgeInstanceGuard(helper.p0Register, mediaOwner)
        invoke(event.mediaGetter.opcode, event.mediaGetter.reference, listOf(0))
        moveResult(0, OBJECT)
        checkCast(0, LIST_DESCRIPTOR)
        returnObject(0)
        bridgeNullReturn()
    }
}

private const val BRIDGE_NULL_LABEL = "piko_newx_gallery_bridge_null"

/** v0 = input narrowed to [type]; any other input branches to [bridgeNullReturn]. */
private fun Block.bridgeInstanceGuard(input: Int, type: String) {
    move(0, input, OBJECT)
    instanceOf(1, 0, type)
    ifEqz(1, Target.Local(BRIDGE_NULL_LABEL))
    checkCast(0, type)
}

private fun Block.bridgeNullReturn() {
    label(BRIDGE_NULL_LABEL)
    constInt(0, 0)
    returnObject(0)
}

/**
 * Emits one gallery factory call: the media list, both item callbacks and the two padding values
 * in the consecutive v0..v4 run the invoke reads, with the factory landing in [resultRegister].
 */
private fun Block.emitGalleryFactory(
    compose: ResolvedComposeContracts,
    factoryDescriptor: String,
    listRegister: Int,
    callbackRegister: Int,
    itemClickCallbackRegister: Int,
    paddingValuesRegister: Int,
    resultRegister: Int,
) {
    move(0, listRegister, OBJECT)
    move(1, callbackRegister, OBJECT)
    move(2, itemClickCallbackRegister, OBJECT)
    move(6, paddingValuesRegister, OBJECT)
    invokeInterface(compose.paddingTop, 6)
    moveResult(3, "F")
    invokeInterface(compose.paddingBottom, 6)
    moveResult(4, "F")
    invokeStatic(methodReference(factoryDescriptor), 0, 1, 2, 3, 4)
    moveResult(resultRegister, FUNCTION1)
}

/**
 * Replaces the native Photos timeline body with the gallery: the two extension factories are built
 * from the media list, both item callbacks and the caller's padding values, then handed to the
 * androidView composable.
 *
 * v0..v4 are the androidView operand run and v6 the padding holder; parameters above v15 are copied
 * down first, because the range invoke reads one contiguous run. [factoryRegister] is the register
 * the caller's frame growth reserved below the parameter block: it keeps the first factory alive
 * across the second call.
 */
private fun Block.galleryInstructions(
    timeline: ResolvedTimelineType,
    compose: ResolvedComposeContracts,
    listRegister: Int,
    timelineTypeRegister: Int,
    callbackRegister: Int,
    itemClickCallbackRegister: Int,
    paddingValuesRegister: Int,
    modifierRegister: Int,
    composerRegister: Int,
    factoryRegister: Int,
) {
    val androidViewParameters = compose.androidView.parameterTypes
    val androidViewLastRegister = androidViewParameters.lastIndex
    // The flag slots the androidView composable reads after the composer; they stay at zero so the
    // composable applies its own defaults.
    val androidViewFlagSlots = androidViewParameters.drop(4).indices
    val androidViewRegisters = IntArray(androidViewLastRegister + 1) { index -> index }

    sget(0, timeline.photosField)
    move(1, timelineTypeRegister, OBJECT)
    ifNe(1, 0, Target.Original)
    invokeStatic(methodReference("$GALLERY_EXTENSION->isEnabled()Z"))
    moveResult(0, "Z")
    ifEqz(0, Target.Original)

    emitGalleryFactory(
        compose = compose,
        factoryDescriptor =
            "$GALLERY_EXTENSION->createFactory(Ljava/util/List;Ljava/lang/Object;Ljava/lang/Object;FF)$FUNCTION1",
        listRegister = listRegister,
        callbackRegister = callbackRegister,
        itemClickCallbackRegister = itemClickCallbackRegister,
        paddingValuesRegister = paddingValuesRegister,
        resultRegister = 0,
    )
    move(factoryRegister, 0, OBJECT)
    emitGalleryFactory(
        compose = compose,
        factoryDescriptor =
            "$GALLERY_EXTENSION->createUpdater(Ljava/util/List;Ljava/lang/Object;Ljava/lang/Object;FF)$FUNCTION1",
        listRegister = listRegister,
        callbackRegister = callbackRegister,
        itemClickCallbackRegister = itemClickCallbackRegister,
        paddingValuesRegister = paddingValuesRegister,
        resultRegister = 2,
    )
    move(0, factoryRegister, OBJECT)
    move(1, modifierRegister, OBJECT)
    move(3, composerRegister, OBJECT)
    androidViewFlagSlots.forEach { index -> constInt(4 + index, 0) }
    invokeStatic(compose.androidView, *androidViewRegisters)
    returnVoid()
}

@Suppress("unused")
val newXProfilePhotosGalleryPatch =
    patch(
        name = "NewX: Gallery profile Photos tab",
        description = "Replaces the profile Photos timeline with a three-column media gallery.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXExtensionPatch, newXDefaultMediaTabPatch, newXThumbnailCachePatch)

        newXToggle(
            id = "newx.post_actions_media.gallery_profile_photos",
            category = Categories.POST_ACTIONS_MEDIA,
            strings = settingStrings("piko_newx_gallery_profile_photos_title", summary = "piko_newx_gallery_profile_photos_summary"),
            order = 105,
            defaultValue = true,
        )

        newXSettings {
            category(Categories.ADVANCED) {
                group(Groups.DEBUG_TOOLS) {
                    customScreen(
                        id = "newx.advanced.debug_tools.gallery_cache_stats",
                        strings = settingStrings("piko_newx_gallery_cache_stats_title", summary = "piko_newx_gallery_cache_stats_summary"),
                        order = 175,
                        fragmentClassDescriptor =
                            "Lapp/morphe/extension/newx/misc/GalleryCacheStatsFragment;",
                    )
                }
            }
        }

        execute {
            // One shared snapshot for the pre-mutation resolvers below; the item-click
            // phase takes its own fresh snapshot after these mutations.
            val classDefs = allClassDefs()
            val timelineType = resolveTimelineType(classDefs)
            val timelineListDescriptor = resolveTimelineListDescriptor(classDefs)
            val compose = resolveComposeContracts(classDefs)
            val pagingEvent = resolvePagingEvent(classDefs)

            val match = requireExactlyOne(
                label = "NewX profile Photos timeline body",
                candidates = NewXTimelineBodyFingerprint.scopedMatchAll(),
            )
            val originalMethod = match.method
            val parameters = originalMethod.parameterDescriptors()
            val listIndex = parameters.indexOf(timelineListDescriptor)
            val timelineTypeIndex = parameters.indexOf(timelineType.descriptor)
            val callbackIndex = parameters.indexOf(FUNCTION1)
            val itemClickCallbackIndex = resolveTimelineItemCallbackIndex(originalMethod, timelineListDescriptor)
            val paddingValuesIndex = parameters.indexOf(compose.paddingValuesDescriptor)
            val modifierIndex = parameters.indexOf(MODIFIER)
            val composerIndex = parameters.indexOf(COMPOSER)
            if (
                listIndex < 0 ||
                timelineTypeIndex < 0 ||
                callbackIndex < 0 ||
                itemClickCallbackIndex < 0 ||
                paddingValuesIndex < 0 ||
                modifierIndex < 0 ||
                composerIndex < 0
            ) {
                throw PatchException(
                    "Photos timeline body lost a required parameter: $parameters",
                )
            }

            // The register the frame growth below the parameter block reserves for the first
            // factory: the block keeps it alive across the second factory call.
            val factoryRegister =
                maxOf(8, compose.androidView.parameterTypes.size + 1)
            val method = originalMethod.cloneMutable(
                additionalRegisters = factoryRegister + 1,
            ).also { expanded ->
                match.classDef.methods.remove(originalMethod)
                match.classDef.methods.add(expanded)
            }
            val listRegister = method.sharedParameterRegister(listIndex)
            val timelineTypeRegister = method.sharedParameterRegister(timelineTypeIndex)
            val callbackRegister = method.sharedParameterRegister(callbackIndex)
            val itemClickCallbackRegister = method.sharedParameterRegister(itemClickCallbackIndex)
            val paddingValuesRegister = method.sharedParameterRegister(paddingValuesIndex)
            val modifierRegister = method.sharedParameterRegister(modifierIndex)
            val composerRegister = method.sharedParameterRegister(composerIndex)
            // The block is the method's one-time replacement preamble: it either returns into the
            // gallery or falls into the native body, so a label on the method head stays on the
            // original instruction (what the plain insertion did) and a branch to the head keeps
            // rendering the native timeline instead of re-running the preamble.
            method.insertHook(index = 0, relocateBranchTargets = false) {
                galleryInstructions(
                    timeline = timelineType,
                    compose = compose,
                    listRegister = listRegister,
                    timelineTypeRegister = timelineTypeRegister,
                    callbackRegister = callbackRegister,
                    itemClickCallbackRegister = itemClickCallbackRegister,
                    paddingValuesRegister = paddingValuesRegister,
                    modifierRegister = modifierRegister,
                    composerRegister = composerRegister,
                    factoryRegister = factoryRegister,
                )
            }
            patchPagingEventBridge(pagingEvent)
            patchItemClickPhotoViewer(timelineListDescriptor)
        }
    }
