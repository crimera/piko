package app.crimera.patches.newx.misc.navbar

import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.Match
import app.morphe.patcher.anyInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.util.cloneMutable
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.numberOfParameterRegisters
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import app.crimera.patches.common.destinationRegisterOrNull
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.resolveIntegerLiteralOnCurrentPath
import app.crimera.patches.newx.misc.inlineactions.normalControlFlowSuccessors
import app.crimera.patches.newx.misc.inlineactions.provesParameterValue
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstructionOnSourcePaths
import app.crimera.patches.newx.misc.inlineactions.reachableIndicesFrom
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderSwitchElement
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val FUNCTION0_DESCRIPTOR = "Lkotlin/jvm/functions/Function0;"
internal const val FUNCTION1_DESCRIPTOR = "Lkotlin/jvm/functions/Function1;"
internal const val FUNCTION2_DESCRIPTOR = "Lkotlin/jvm/functions/Function2;"
internal const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
internal const val STRING_DESCRIPTOR = "Ljava/lang/String;"
internal const val ICONS_DESCRIPTOR_PREFIX = "Lcom/x/icons/"

/** Native navigation slots and their localized names. */
internal val NAV_BAR_NATIVE_TAB_OPTIONS =
    listOf(
        "HOME" to "piko_newx_nav_bar_home",
        "EXPLORE" to "piko_newx_nav_bar_explore",
        "GROK" to "piko_newx_nav_bar_grok",
        "NOTIFICATIONS" to "piko_newx_nav_bar_notifications",
        "DM" to "piko_newx_nav_bar_dm",
    )

internal data class NavBarItemContentTarget(
    val method: MutableMethod,
    val navigationField: FieldReference?,
    val iconType: String,
    val tabDataValueType: String,
    val rendererCallIndex: Int,
    val iconRegister: Int,
    val labelRegister: Int,
    val tabDataValueRegister: Int,
    val navigationRegister: Int,
    val tabIconFields: Map<String, FieldReference>,
)

/** Resolved NewX navigation tab data shared by all navigation bar patches. */
internal data class NewXNavBarTabData(
    val navigationType: String,
    val tabDataValueType: String,
)

/** Filters NewX navigation state before the landing component consumes it. */
internal object NewXTabDataFingerprint : Fingerprint(
    definingClass = "Lcom/x/main/",
    name = "<init>",
    returnType = "V",
    filters =
        listOf(
            methodCall(
                opcode = Opcode.INVOKE_STATIC,
                name = "getEntries",
                parameters = emptyList(),
                returnType = "Lkotlin/enums/EnumEntries;",
            ),
            fieldAccess(
                opcode = Opcode.SGET_OBJECT,
                name = "COMMUNITIES",
            ),
            fieldAccess(
                opcode = Opcode.SGET_OBJECT,
                name = "SPACES",
            ),
            methodCall(
                opcode = Opcode.INVOKE_INTERFACE,
                definingClass = "Ljava/util/Map;",
                name = "put",
                parameters = listOf("Ljava/lang/Object;", "Ljava/lang/Object;"),
                returnType = "Ljava/lang/Object;",
            ),
        ),
)

internal const val FINGERPRINT_ANCHOR_COUNT = 4

internal fun validateNewXNavBarTabData(match: Match): NewXNavBarTabData {
    if (match.instructionMatches.size != FINGERPRINT_ANCHOR_COUNT) {
        throw PatchException(
            "NewX tabData fingerprint returned ${match.instructionMatches.size} anchors; " +
                "expected $FINGERPRINT_ANCHOR_COUNT",
        )
    }

    val entriesReference =
        match.instructionMatches[0].instruction.getReference<MethodReference>()
            ?: throw PatchException("NewX tabData getEntries anchor has no method reference")
    val communityReference =
        match.instructionMatches[1].instruction.getReference<FieldReference>()
            ?: throw PatchException("NewX tabData COMMUNITIES anchor has no field reference")
    val spacesReference =
        match.instructionMatches[2].instruction.getReference<FieldReference>()
            ?: throw PatchException("NewX tabData SPACES anchor has no field reference")
    val tabTypeDescriptor = entriesReference.definingClass
    if (entriesReference.name != "getEntries" ||
        entriesReference.parameterTypes.isNotEmpty() ||
        entriesReference.returnType != "Lkotlin/enums/EnumEntries;" ||
        communityReference.definingClass != tabTypeDescriptor ||
        communityReference.type != tabTypeDescriptor ||
        spacesReference.definingClass != tabTypeDescriptor ||
        spacesReference.type != tabTypeDescriptor ||
        communityReference.name != "COMMUNITIES" ||
        spacesReference.name != "SPACES"
    ) {
        throw PatchException("NewX tabData navigation enum anchors are inconsistent")
    }

    val putIndex = match.instructionMatches.last().index
    val putInstruction = match.method.instructions.getOrNull(putIndex)
    val put = putInstruction as? Instruction35c
        ?: throw PatchException("NewX tabData Map.put anchor is not an invoke-interface instruction")
    if (put.opcode != Opcode.INVOKE_INTERFACE) {
        throw PatchException("NewX tabData Map.put anchor is not an invoke-interface instruction")
    }
    val tabDataValueType = match.method.resolveTabDataValueType(putIndex, put.registerE)
        ?: throw PatchException("NewX tabData Map.put value type could not be resolved")

    return NewXNavBarTabData(
        navigationType = tabTypeDescriptor,
        tabDataValueType = tabDataValueType,
    )
}

/** Follows the put value register back to the constructor of the map value model. */
private fun MutableMethod.resolveTabDataValueType(
    putIndex: Int,
    valueRegister: Int,
): String? {
    for (index in putIndex - 1 downTo 0) {
        val instruction: Instruction = instructions[index]
        if (instruction.opcode == Opcode.NEW_INSTANCE &&
            (instruction as? OneRegisterInstruction)?.registerA == valueRegister
        ) {
            return instruction.getReference<TypeReference>()?.toString()
        }
        if (instruction.destinationRegisterOrNull() == valueRegister) return null
    }
    return null
}

internal data class TabDataFilterTarget(
    val method: MutableMethod,
    val insertionIndex: Int,
    val tabDataRegister: Int,
    val resultType: String,
)

private const val MAP_DESCRIPTOR = "Ljava/util/Map;"
private const val LINKED_HASH_MAP_DESCRIPTOR = "Ljava/util/LinkedHashMap;"

/** Resolves the landing wrapper constructor argument that receives the tab map. */
internal fun resolveNewXNavBarFilterTarget(match: Match): TabDataFilterTarget {
    val mapPutIndex = match.instructionMatches.last().index
    val mapPutInstruction = match.method.instructions.getOrNull(mapPutIndex)
    val mapPutReference = mapPutInstruction?.getReference<MethodReference>()
    if (mapPutInstruction?.opcode != Opcode.INVOKE_INTERFACE ||
        mapPutReference?.definingClass != MAP_DESCRIPTOR ||
        mapPutReference.name != "put" ||
        mapPutReference.parameterTypes.map(CharSequence::toString) !=
            listOf("Ljava/lang/Object;", "Ljava/lang/Object;") ||
        mapPutReference.returnType != "Ljava/lang/Object;"
    ) {
        throw PatchException("NewX tabData Map.put fingerprint anchor is invalid")
    }

    val mapPut =
        mapPutInstruction as? Instruction35c
            ?: throw PatchException("NewX tabData Map.put is not a 35c instruction")
    val mapRegister =
        mapPut.registersUsed.firstOrNull()
            ?: throw PatchException("NewX tabData Map.put has no map register")

    val wrapperInitIndex = match.method.findTabDataWrapperInitIndex(mapPutIndex, mapRegister)
    val wrapperInitInstruction =
        match.method.instructions.getOrNull(wrapperInitIndex) as? Instruction35c
            ?: throw PatchException("NewX tabData wrapper constructor is not a 35c instruction")
    val wrapperReference =
        wrapperInitInstruction.getReference<MethodReference>()
            ?: throw PatchException("NewX tabData wrapper constructor has no method reference")
    val mapArgumentIndex =
        wrapperReference.parameterTypes.indexOfFirst { type ->
            type.toString() == LINKED_HASH_MAP_DESCRIPTOR
        }
    if (mapArgumentIndex < 0) {
        throw PatchException("NewX tabData wrapper constructor has no LinkedHashMap argument")
    }
    return TabDataFilterTarget(
        method = match.method,
        insertionIndex = wrapperInitIndex,
        tabDataRegister = wrapperInitInstruction.registersUsed[mapArgumentIndex + 1],
        resultType = LINKED_HASH_MAP_DESCRIPTOR,
    )
}

internal fun MutableMethod.findTabDataWrapperInitIndex(
    anchorIndex: Int,
    mapRegister: Int,
): Int {
    val candidates =
        instructions
            .drop(anchorIndex + 1)
            .mapNotNull { instruction ->
                if (instruction.opcode != Opcode.INVOKE_DIRECT) return@mapNotNull null

                val invoke = instruction as? Instruction35c ?: return@mapNotNull null
                val reference = instruction.getReference<MethodReference>() ?: return@mapNotNull null
                val parameters = reference.parameterTypes.map(CharSequence::toString)
                if (reference.name != "<init>" ||
                    reference.returnType != "V" ||
                    LINKED_HASH_MAP_DESCRIPTOR !in parameters
                ) {
                    return@mapNotNull null
                }
                // Tie the wrapper to the exact map the fingerprint built, so no obfuscated owner
                // is needed and a stray LinkedHashMap constructor cannot match. The auxiliary
                // parameters (12.33 prod.01 inserted an int between the Map and the flag) are
                // not part of the contract, so they are not matched by position.
                val linkedHashMapIndex = parameters.indexOf(LINKED_HASH_MAP_DESCRIPTOR)
                if (invoke.registersUsed.getOrNull(linkedHashMapIndex + 1) != mapRegister) {
                    return@mapNotNull null
                }

                instruction.location.index
            }

    return requireExactlyOne("NewX tabData wrapper constructor", candidates)
}

/**
 * The tab change methods consume the navigation tab (optionally with a reselect Function0) and
 * perform the stack navigation. The plain parameter shape excludes the MainActivity deep-link
 * handlers, which share the stack-navigation call but also take a route and arguments.
 */
internal fun resolveTabChangeMethods(tabData: NewXNavBarTabData): List<MutableMethod> {
    // Every tab change method makes the stack navigation call, so only its callers are checked.
    val matches =
        listOf(
            listOf(tabData.navigationType),
            listOf(tabData.navigationType, FUNCTION0_DESCRIPTOR),
        ).flatMap { parameters ->
            Fingerprint(
                returnType = "V",
                parameters = parameters,
                filters = listOf(
                    anyInstruction(
                        methodCall(parameters = listOf(FUNCTION1_DESCRIPTOR, FUNCTION2_DESCRIPTOR), returnType = "V"),
                        methodCall(parameters = listOf(FUNCTION2_DESCRIPTOR, FUNCTION1_DESCRIPTOR), returnType = "V"),
                    ),
                ),
            ).matchAllOrNull().orEmpty()
        }.mapNotNull { match ->
            val classDef = match.originalClassDef
            val method = match.originalMethod
            if (method.implementation == null) return@mapNotNull null
            if (method.returnType != "V") return@mapNotNull null
            if (method.parameterTypes.size !in 1..2) return@mapNotNull null
            val parameters = method.parameterTypes.map(CharSequence::toString)
            if (parameters.firstOrNull() != tabData.navigationType) return@mapNotNull null
            if (!parameters.isTabChangeSignature()) return@mapNotNull null
            if (!method.hasStackNavigationCall()) return@mapNotNull null
            TabChangeMethodKey(classDef.type, method.name, parameters)
        }
    if (matches.isEmpty()) {
        throw PatchException(
            "Expected at least one NewX tab change method for ${tabData.navigationType}, found 0",
        )
    }
    return matches.map { key -> mutableTabChangeMethod(key) }
}

private fun List<String>.isTabChangeSignature(): Boolean =
    size == 1 || (size == 2 && this[1] == FUNCTION0_DESCRIPTOR)

internal data class TabChangeMethodKey(
    val definingClass: String,
    val name: String,
    val parameterTypes: List<String>,
)

private fun mutableTabChangeMethod(key: TabChangeMethodKey): MutableMethod {
    val candidates =
        mutableClassDefBy(key.definingClass).methods.filter { method ->
            method.name == key.name &&
                method.returnType == "V" &&
                method.parameterTypes.map(CharSequence::toString) == key.parameterTypes
        }
    return requireExactlyOne("NewX tab change method ${key.name}", candidates) { it.toString() }
}

internal fun resolveTabDataValueConstructor(tabDataValueType: String): MethodReference {
    val classDef = mutableClassDefBy(tabDataValueType)
    val instanceFields = classDef.fields.filter { !com.android.tools.smali.dexlib2.AccessFlags.STATIC.isSet(it.accessFlags) }
    val fieldTypes = instanceFields.map { it.type }.sorted()
    
    val primaryConstructors = classDef.methods.filter { method ->
        method.name == "<init>" && method.parameterTypes.map(CharSequence::toString).sorted() == fieldTypes
    }
    
    val constructor = requireExactlyOne("NewX TabDataValueType primary constructor", primaryConstructors)
    return ImmutableMethodReference(
        tabDataValueType,
        "<init>",
        constructor.parameterTypes,
        "V"
    )
}

internal fun Method.hasStackNavigationCall(): Boolean {
    val methodInstructions = implementation?.instructions?.toList() ?: return false
    return methodInstructions.withIndex().any { (index, instruction) ->
        if (instruction.opcode != Opcode.IGET_OBJECT) return@any false
        val fieldLoad = instruction as? TwoRegisterInstruction ?: return@any false
        val field = instruction.getReference<FieldReference>() ?: return@any false
        val call = methodInstructions.getOrNull(index + 1) ?: return@any false
        if (call.opcode != Opcode.INVOKE_VIRTUAL && call.opcode != Opcode.INVOKE_VIRTUAL_RANGE) {
            return@any false
        }
        val reference = call.getReference<MethodReference>() ?: return@any false
        call.registersUsed.firstOrNull() == fieldLoad.registerA &&
            field.type == reference.definingClass &&
            reference.returnType == "V" &&
            // The navigator's (Function2, Function1) parameters swapped order in 12.33 alpha.02.
            reference.parameterTypes.map(CharSequence::toString).sorted() ==
                listOf(FUNCTION1_DESCRIPTOR, FUNCTION2_DESCRIPTOR)
    }
}

/**
 * The item content lambda captures (selected, navigation, tab data). R8 erases the captured types
 * to Object and appends a merge discriminator when it folds several same-shaped lambdas into one
 * shared synthetic class, so accept both the dedicated and the merged constructor shapes.
 * Constructor parameter positions, not named types, are what the content field resolves from;
 * the resolved renderer call is what proves the class identity.
 */
private fun Method.isNavBarItemContentConstructor(tabData: NewXNavBarTabData): Boolean =
    returnType == "V" &&
        parameterTypes.map(CharSequence::toString).isNavBarItemContentConstructor(tabData)

private fun List<String>.isNavBarItemContentConstructor(tabData: NewXNavBarTabData): Boolean =
    this == listOf("Z", tabData.navigationType, tabData.tabDataValueType) ||
        (size == 4 && take(3) == MERGED_LAMBDA_CONSTRUCTOR_PARAMETERS.take(3) &&
            last() in setOf("I", "B")) ||
        this == listOf("B", "Ljava/lang/Object;", "Ljava/lang/Object;", "Z", "Z")

private val MERGED_LAMBDA_CONSTRUCTOR_PARAMETERS =
    listOf("Z", "Ljava/lang/Object;", "Ljava/lang/Object;", "I")

internal data class NavBarRendererCallRegisters(
    val iconType: String,
    val iconRegister: Int,
    val labelRegister: Int,
    val tabDataValueRegister: Int,
)

internal fun MethodReference.isNavBarItemRenderer(tabDataValueType: String): Boolean {
    if (returnType != "V") return false
    val params = parameterTypes.map(CharSequence::toString)
    return params.count { it.startsWith(ICONS_DESCRIPTOR_PREFIX) } == 1 &&
        params.count { it == STRING_DESCRIPTOR } == 1 &&
        params.count { it == tabDataValueType } == 1 &&
        params.count { it == COMPOSER_DESCRIPTOR } == 1 &&
        params.any { it == "I" }
}

internal fun resolveNavBarRendererCallRegisters(
    renderer: MethodReference,
    call: Instruction,
    tabDataValueType: String,
): NavBarRendererCallRegisters {
    if (call !is Instruction35c && call !is Instruction3rc) {
        throw PatchException("NewX navigation bar item renderer call is not a static invoke: $call")
    }
    val params = renderer.parameterTypes.map(CharSequence::toString)
    val registerOffsets = params.runningFold(0) { acc, type -> acc + if (type == "J" || type == "D") 2 else 1 }
    val regs = call.registersUsed
    if (regs.size != registerOffsets.last()) {
        throw PatchException(
            "NewX navigation bar item renderer call register count ${regs.size} != ${registerOffsets.last()} for $renderer",
        )
    }
    val iconIndex =
        requireExactlyOne(
            "NewX navigation bar renderer icon parameter",
            params.indices.filter { params[it].startsWith(ICONS_DESCRIPTOR_PREFIX) },
        )
    val labelIndex =
        requireExactlyOne(
            "NewX navigation bar renderer label parameter",
            params.indices.filter { params[it] == STRING_DESCRIPTOR },
        )
    val tabDataIndex =
        requireExactlyOne(
            "NewX navigation bar renderer tabData parameter",
            params.indices.filter { params[it] == tabDataValueType },
        )
    return NavBarRendererCallRegisters(
        iconType = params[iconIndex],
        iconRegister = regs[registerOffsets[iconIndex]],
        labelRegister = regs[registerOffsets[labelIndex]],
        tabDataValueRegister = regs[registerOffsets[tabDataIndex]],
    )
}

internal fun resolveNavBarItemContent(tabData: NewXNavBarTabData): NavBarItemContentTarget {
    // Discover the item renderer by semantic parameter contract, then locate its callers.
    val rendererCandidates = mutableListOf<MethodReference>()
    classDefForEach { classDef ->
        classDef.methods.forEach { method ->
            if (method.implementation != null && method.isNavBarItemRenderer(tabData.tabDataValueType)) {
                rendererCandidates +=
                    ImmutableMethodReference(
                        classDef.type,
                        method.name,
                        method.parameterTypes.map(CharSequence::toString),
                        method.returnType,
                    )
            }
        }
    }
    val renderer =
        requireExactlyOne("NewX navigation bar item renderer", rendererCandidates.distinct()) { it.toString() }
    val rendererDescriptor = renderer.toSmaliDescriptor()
    val rendererCalls =
        Fingerprint(
            filters =
                listOf(
                    methodCall(
                        definingClass = renderer.definingClass,
                        name = renderer.name,
                        parameters = renderer.parameterTypes.map(CharSequence::toString),
                        returnType = renderer.returnType,
                    ),
                ),
        ).matchAll()
    val contentClasses =
        rendererCalls.map { it.originalClassDef }.distinctBy { it.type }.filter { classDef ->
            classDef.methods.any { method ->
                method.returnType == "V" &&
                    method.parameterTypes.map(CharSequence::toString).isNavBarItemContentConstructor(tabData)
            }
        }.map { it.type }

    val directCallers = rendererCalls.filter { match ->
        val method = match.originalMethod
        val parameters = method.parameterTypes.map(CharSequence::toString)
        AccessFlags.STATIC.isSet(method.accessFlags) &&
            parameters.count { it == tabData.navigationType } == 1 &&
            tabData.tabDataValueType in parameters &&
            COMPOSER_DESCRIPTOR in parameters &&
            method.instructions.any { it.referencesMethod(rendererDescriptor) }
    }.distinctBy { it.originalMethod.toString() }
    val direct = requireAtMostOne("NewX direct navigation bar content", directCallers)
    if (direct != null) {
        if (contentClasses.isNotEmpty()) {
            throw PatchException("NewX navigation bar has both captured and direct item content")
        }
        return direct.method.resolveDirectNavBarContent(tabData, renderer)
    }

    // The merged constructor shape is shared by unrelated lambdas, so the constructor alone is
    // no longer unique. Keep only shape candidates that actually invoke the resolved renderer;
    // the caller scan is scoped to those candidates rather than the whole dex.
    val consumerClasses =
        contentClasses.filter { classType ->
            classDefByOrNull(classType)?.methods?.any { method ->
                method.implementation != null &&
                    method.instructions.any { instruction ->
                        instruction.referencesMethod(rendererDescriptor)
                    }
            } == true
        }
    // This is a read-only discovery pass. Converting every class to a mutable proxy here keeps
    // the whole APK alive and can exceed the manager's 512 MB minimum heap on large NewX builds.
    val consumerClass =
        requireExactlyOne(
            "NewX navigation bar item content class for $renderer; constructor candidates=$contentClasses",
            consumerClasses,
        )
    val consumerClassDef = mutableClassDefBy(consumerClass)
    val contentConstructor =
        requireExactlyOne(
            "NewX navigation bar item content constructor in $consumerClass",
            consumerClassDef.methods.filter { method -> method.isNavBarItemContentConstructor(tabData) },
        ) { it.toString() }

    val tabParameterRegister = contentConstructor.p0Register + 2
    val navigationFieldInstructions =
        contentConstructor.instructions.filter { instruction ->
            instruction.opcode == Opcode.IPUT_OBJECT &&
                (instruction as? TwoRegisterInstruction)?.registerA == tabParameterRegister
        }
    val navigationField =
        requireExactlyOne("NewX navigation bar item tab field", navigationFieldInstructions) {
            it.getReference<FieldReference>()?.toString() ?: "null"
        }.getReference<FieldReference>()
            ?: throw PatchException("NewX navigation bar item tab field has no field reference")

    val rendererCallerMethods = mutableListOf<MutableMethod>()
    consumerClassDef.methods.forEach { method ->
        if (method.implementation == null) return@forEach
        if (method.instructions.any { instruction -> instruction.referencesMethod(rendererDescriptor) }) {
            rendererCallerMethods += method
        }
    }
    val originalMethod =
        requireExactlyOne("NewX navigation bar item content renderer call", rendererCallerMethods) { it.toString() }

    // The compiler reuses parameter registers for the icon and the resolved label, so the receiver
    // cannot be read at the convergence point. One extra local preserves the receiver for the whole
    // method; cloneMutable copies the original parameters before shifting them.
    val originalRegisterCount =
        originalMethod.implementation?.registerCount
            ?: throw PatchException("NewX navigation bar item content has no implementation: $originalMethod")
    val consumerMethod =
        originalMethod.cloneMutable(
            additionalRegisters = originalMethod.numberOfParameterRegisters + 1,
        )
    consumerClassDef.methods.remove(originalMethod)
    consumerClassDef.methods.add(consumerMethod)

    val rendererCallIndices =
        consumerMethod.instructions.mapIndexedNotNull { index, instruction ->
            index.takeIf { instruction.referencesMethod(rendererDescriptor) }
        }
    val rendererCallIndex =
        requireExactlyOne("NewX navigation bar item renderer call", rendererCallIndices) { it.toString() }
    val rendererCall =
        consumerMethod.instructions.getOrNull(rendererCallIndex)
            ?: throw PatchException("NewX navigation bar item renderer call is missing at $rendererCallIndex")
    val slots = resolveNavBarRendererCallRegisters(renderer, rendererCall, tabData.tabDataValueType)

    return NavBarItemContentTarget(
        method = consumerMethod,
        navigationField = navigationField,
        iconType = slots.iconType,
        tabDataValueType = tabData.tabDataValueType,
        rendererCallIndex = rendererCallIndex,
        iconRegister = slots.iconRegister,
        labelRegister = slots.labelRegister,
        tabDataValueRegister = slots.tabDataValueRegister,
        navigationRegister = originalRegisterCount,
        tabIconFields = consumerMethod.resolveNavigationTabIcons(tabData.navigationType, slots.iconRegister),
    )
}

/** Direct Compose content takes the tab enum and calls separate icon mappers for each selection. */
private fun MutableMethod.resolveDirectNavBarContent(
    tabData: NewXNavBarTabData,
    renderer: MethodReference,
): NavBarItemContentTarget {
    val code = instructions.toList()
    val rendererIndex = requireExactlyOne(
        "NewX direct navigation bar renderer call in $this",
        code.indices.filter { code[it].referencesMethod(renderer.toSmaliDescriptor()) },
    )
    val call = code[rendererIndex]
    val slots = resolveNavBarRendererCallRegisters(renderer, call, tabData.tabDataValueType)
    val parameterDescriptors = parameterTypes.map(CharSequence::toString)
    val parameterRegisters = parameterDescriptors
        .runningFold(p0Register) { register, type -> register + if (type == "J" || type == "D") 2 else 1 }
    val navigationRegister = parameterRegisters[parameterDescriptors.indexOf(tabData.navigationType)]
    if (!provesParameterValue(rendererIndex, navigationRegister, navigationRegister)) {
        throw PatchException("NewX direct navigation tab is no longer live at its renderer in $this")
    }

    val iconType = slots.iconType
    val iconCalls = code.withIndex().mapNotNull { (index, instruction) ->
        if (index + 1 >= rendererIndex ||
            instruction.opcode !in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)
        ) return@mapNotNull null
        val reference = instruction.getReference<MethodReference>() ?: return@mapNotNull null
        if (reference.returnType != iconType ||
            reference.parameterTypes.map(CharSequence::toString) != listOf(tabData.navigationType)
        ) return@mapNotNull null
        val tabArgument = instruction.registersUsed.singleOrNull() ?: return@mapNotNull null
        val result = code[index + 1] as? OneRegisterInstruction ?: return@mapNotNull null
        (index to reference).takeIf {
            result.opcode == Opcode.MOVE_RESULT_OBJECT &&
                provesParameterValue(index, tabArgument, navigationRegister) &&
                provesValueFromInstructionOnSourcePaths(index + 1, result.registerA, rendererIndex, slots.iconRegister)
        }
    }.toMap()
    if (iconCalls.size != 2) {
        throw PatchException("Expected two NewX icon mappers reaching the renderer in $this: $iconCalls")
    }
    val successors = normalControlFlowSuccessors()
        ?: throw PatchException("Unsupported NewX direct navigation bar control flow in $this")
    val booleanParameters = parameterDescriptors.indices.filter { parameterDescriptors[it] == "Z" }.map(parameterRegisters::get)
    val unselected = requireExactlyOne(
        "NewX unselected navigation icon mapper in $this",
        code.withIndex().mapNotNull { (index, instruction) ->
            if (instruction.opcode !in setOf(Opcode.IF_EQZ, Opcode.IF_NEZ)) return@mapNotNull null
            val condition = (instruction as OneRegisterInstruction).registerA
            if (booleanParameters.none { provesParameterValue(index, condition, it) }) return@mapNotNull null
            val target = (instruction as? BuilderOffsetInstruction)?.target?.location?.index ?: return@mapNotNull null
            val (whenFalse, whenTrue) = if (instruction.opcode == Opcode.IF_EQZ) target to index + 1 else index + 1 to target
            val falseIcons = iconCalls.keys.intersect(successors.reachableIndicesFrom(whenFalse).orEmpty())
            val trueIcons = iconCalls.keys.intersect(successors.reachableIndicesFrom(whenTrue).orEmpty())
            if (falseIcons.size != 1 || trueIcons.size != 1 || falseIcons == trueIcons) return@mapNotNull null
            iconCalls.getValue(falseIcons.single())
        }.distinct(),
    )
    val iconMapper = requireExactlyOne(
        "NewX direct navigation icon mapper $unselected",
        mutableClassDefBy(unselected.definingClass).methods.filter { it.toSmaliDescriptor() == unselected.toSmaliDescriptor() },
    )
    return NavBarItemContentTarget(
        method = this,
        navigationField = null,
        iconType = iconType,
        tabDataValueType = tabData.tabDataValueType,
        rendererCallIndex = rendererIndex,
        iconRegister = slots.iconRegister,
        labelRegister = slots.labelRegister,
        tabDataValueRegister = slots.tabDataValueRegister,
        navigationRegister = navigationRegister,
        tabIconFields = iconMapper.resolveReturnedTabIcons(tabData.navigationType, iconType),
    )
}

private fun MutableMethod.resolveReturnedTabIcons(navigationType: String, iconType: String): Map<String, FieldReference> {
    val code = instructions.toList()
    val mappingField = requireExactlyOne(
        "NewX direct navigation icon enum mapping in $this",
        code.mapNotNull { instruction ->
            instruction.getReference<FieldReference>()?.takeIf {
                instruction.opcode == Opcode.SGET_OBJECT && it.type == "[I"
            }
        }.distinct(),
    )
    val enumCases = resolveEnumSwitchCases(navigationType, mappingField)
    val switch = requireExactlyOne("NewX direct navigation icon switch", code.indices.filter { code[it].opcode == Opcode.PACKED_SWITCH })
    val cases = packedSwitchCases(switch)
    return NAV_BAR_NATIVE_TAB_OPTIONS.associate { (name, _) ->
        val key = enumCases[name] ?: throw PatchException("NewX navigation icon mapping has no case for $name")
        val case = requireExactlyOne("NewX direct navigation icon case for $name", cases.filter { it.key == key })
        val load = code.getOrNull(case.startIndex) as? OneRegisterInstruction
        val icon = load?.getReference<FieldReference>()
        val result = code.returnObjectReachedFrom(case.startIndex + 1)
        if (load?.opcode != Opcode.SGET_OBJECT || icon?.type != iconType ||
            result == null || result.registerA != load.registerA
        ) throw PatchException("NewX direct navigation icon case for $name does not return an icon field")
        name to icon
    }
}

/**
 * The `return-object` a case reaches from [index]: the instruction itself when it returns, or the
 * target of a `goto` when the R8 output shares one return across cases. Null otherwise.
 */
private fun List<Instruction>.returnObjectReachedFrom(index: Int): OneRegisterInstruction? {
    val instruction = getOrNull(index) ?: return null
    if (instruction.opcode == Opcode.RETURN_OBJECT) return instruction as? OneRegisterInstruction
    if (instruction.opcode !in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)) return null
    val target = (instruction as? BuilderOffsetInstruction)?.target?.location?.index ?: return null
    val shared = getOrNull(target) ?: return null
    return if (shared.opcode == Opcode.RETURN_OBJECT) shared as? OneRegisterInstruction else null
}

internal data class PackedSwitchCase(
    val key: Int,
    val startIndex: Int,
    val endIndex: Int,
)

/**
 * Resolves the icon field of every navigation tab from the item content icon switches. The
 * selected switch is first, the unselected switch second; the unselected icon is used for both
 * states because the replacement is a single picker icon. The shared default icon covers the
 * Communities case that reuses the pre-switch value.
 */
internal fun MutableMethod.resolveNavigationTabIcons(
    navigationType: String,
    iconRegister: Int,
): Map<String, FieldReference> {
    val mappingFields =
        instructions
            .filter { instruction ->
                instruction.opcode == Opcode.SGET_OBJECT &&
                    instruction.getReference<FieldReference>()?.type == "[I"
            }.mapNotNull { instruction -> instruction.getReference<FieldReference>() }
            .distinctBy(FieldReference::toString)
    val mappingField =
        requireExactlyOne("NewX navigation when mapping array", mappingFields) { it.toString() }

    val enumCases = resolveEnumSwitchCases(navigationType, mappingField)
    val switchIndices =
        instructions.withIndex().filter { indexed -> indexed.value.opcode == Opcode.PACKED_SWITCH }
            .map { indexed -> indexed.index }
    val iconSwitches =
        switchIndices.filter { index ->
            packedSwitchCases(index).any { switchCase ->
                instructions.resolveCaseIconField(switchCase, iconRegister) != null
            }
        }
    if (iconSwitches.size != 2) {
        throw PatchException("Expected two NewX navigation icon switches, found ${iconSwitches.size}: $this")
    }

    val defaultIconField =
        instructions.resolveDefaultIconField(iconSwitches.first(), iconRegister)
            ?: throw PatchException("NewX navigation default icon was not resolved: $this")
    val unselectedCases = packedSwitchCases(iconSwitches.last())
    return NAV_BAR_NATIVE_TAB_OPTIONS.associate { (name, _) ->
        val case =
            enumCases[name]
                ?: throw PatchException("NewX navigation when mapping has no case for $name: $this")
        val switchCase =
            requireExactlyOne(
                "NewX navigation icon case for $name",
                unselectedCases.filter { candidate -> candidate.key == case },
            ) { it.toString() }
        name to (instructions.resolveCaseIconField(switchCase, iconRegister) ?: defaultIconField)
    }
}

internal fun resolveEnumSwitchCases(
    navigationType: String,
    mappingField: FieldReference,
): Map<String, Int> {
    val mappingClass = mutableClassDefBy(mappingField.definingClass)
    val initializers =
        mappingClass.methods.filter { method ->
            method.name == "<clinit>" && method.parameterTypes.isEmpty() && method.returnType == "V"
        }
    val initializer =
        requireExactlyOne("NewX navigation when mapping initializer", initializers) { it.toString() }
    val cases = linkedMapOf<String, Int>()
    var lastEnumFieldName: String? = null
    initializer.instructions.forEachIndexed { index, instruction ->
        if (instruction.opcode == Opcode.SGET_OBJECT) {
            val reference = instruction.getReference<FieldReference>()
            if (reference?.type == navigationType) lastEnumFieldName = reference.name
        }
        if (instruction.opcode != Opcode.APUT) return@forEachIndexed
        val registers = instruction as? ThreeRegisterInstruction ?: return@forEachIndexed
        val literal =
            initializer.instructions.resolveIntegerLiteralOnCurrentPath(index, registers.registerA)
        val name = lastEnumFieldName
        if (literal != null && name != null) cases[name] = literal
    }
    return cases
}

internal fun MutableMethod.packedSwitchCases(switchIndex: Int): List<PackedSwitchCase> {
    val instruction = instructions[switchIndex] as? BuilderInstruction31t
        ?: throw PatchException("NewX packed switch is not a mutable packed switch: $this")
    val payload = instruction.target.location.instruction as? SwitchPayload
        ?: throw PatchException("NewX packed switch payload is missing: $this")
    val elements =
        payload.switchElements.map { element ->
            element as? BuilderSwitchElement
                ?: throw PatchException("NewX packed switch case is not mutable: $this")
        }
    return elements.map { element ->
        val start = element.target.location.index
        val end =
            elements
                .filter { other -> other.target.location.index > start }
                .minOfOrNull { other -> other.target.location.index }
                ?: instructions.size
        PackedSwitchCase(element.key, start, end)
    }
}

internal fun List<Instruction>.resolveCaseIconField(
    switchCase: PackedSwitchCase,
    iconRegister: Int,
): FieldReference? {
    for (index in switchCase.startIndex until switchCase.endIndex) {
        val instruction = this[index]
        if (instruction.opcode == Opcode.SGET_OBJECT &&
            (instruction as? OneRegisterInstruction)?.registerA == iconRegister
        ) {
            val reference = instruction.getReference<FieldReference>()
            if (reference?.type?.startsWith(ICONS_DESCRIPTOR_PREFIX) == true) {
                return reference
            }
        }
        if (instruction.destinationRegisterOrNull() == iconRegister &&
            instruction.opcode != Opcode.SGET_OBJECT
        ) {
            return null
        }
    }
    return null
}

internal fun List<Instruction>.resolveDefaultIconField(
    switchIndex: Int,
    iconRegister: Int,
): FieldReference? {
    for (index in switchIndex - 1 downTo 0) {
        val instruction = this[index]
        if (instruction.destinationRegisterOrNull() != iconRegister) continue
        if (instruction.opcode == Opcode.AGET) continue
        if (instruction.opcode != Opcode.SGET_OBJECT) return null
        val reference = instruction.getReference<FieldReference>() ?: return null
        if (reference.type == "[I") continue
        return reference.takeIf { it.type.startsWith(ICONS_DESCRIPTOR_PREFIX) }
    }
    return null
}

internal fun Instruction.referencesMethod(descriptor: String): Boolean =
    getReference<MethodReference>()?.toSmaliDescriptor() == descriptor

internal fun MethodReference.toSmaliDescriptor(): String =
    "${definingClass}->${name}(${parameterTypes.joinToString("")})${returnType}"
