package app.crimera.patches.newx.misc.inlineactions

import app.crimera.patches.common.INTEGER_LITERAL_OPCODES
import app.crimera.patches.common.destinationRegisterOrNull
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.morphe.patcher.patch.PatchException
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
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val GALLERY_STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val GALLERY_OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val CONSTRUCTOR_NAME = "<init>"

private val SELECTOR_TYPES = setOf("B", "S", "I")
private val SELECTOR_PUT_OPCODES = setOf(Opcode.IPUT_BYTE, Opcode.IPUT_SHORT, Opcode.IPUT)
private val SELECTOR_GET_OPCODES = setOf(Opcode.IGET_BYTE, Opcode.IGET_SHORT, Opcode.IGET)
private val DIRECT_INVOKE_OPCODES = setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE)
private val INVOKES_WITH_RESULT =
    ACCESSOR_INVOKE_OPCODES + DIRECT_INVOKE_OPCODES + setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)

/**
 * The gallery viewer's Save handler, inside the coroutine it launches.
 *
 * [method] holds the download branch: either the coroutine's `invokeSuspend` arm or a private
 * helper R8 extracted that arm into; both return `Object`, so the hook can return `Unit` from it.
 * [hookIndex] is the first instruction of the branch taken once the resolved URL is non-null; it
 * dominates both the watermarked and the native dispatch. At that point [urlRegister] and
 * [mimeRegister] hold the values both dispatches consume, and [viewModelRegister] holds the
 * receiver whose [postContainerField] feeds [postAccessor], the contextual-post read the
 * watermarked dispatch uses.
 */
internal data class GalleryViewerSaveSite(
    val method: Method,
    val hookIndex: Int,
    val urlRegister: Int,
    val mimeRegister: Int,
    val viewModelRegister: Int,
    val postContainerField: FieldReference,
    val postAccessor: MethodReference,
    val postAccessorIsInterface: Boolean,
) {
    override fun toString(): String =
        "$method@$hookIndex url=v$urlRegister mime=v$mimeRegister viewModel=v$viewModelRegister " +
            "post=$postContainerField->$postAccessor"
}

private data class LaunchSelector(val field: FieldReference, val value: Int)

private data class DownloadBranch(val hookIndex: Int, val urlRegister: Int, val mimeRegister: Int)

/**
 * Resolves the gallery viewer's Save download branch from the viewer save handler [host].
 *
 * The host launches several coroutines (save, offline fallback). Each launched [SUSPEND_LAMBDA_DESCRIPTOR]
 * is followed from its constructor's case selector into its `invokeSuspend` switch arm, and into
 * any private helper that arm delegates to. Only the arm that contains [watermarkFlag], the
 * [watermarkedDispatch] and the [nativeDispatch] is the save arm; exactly one must exist.
 */
internal fun resolveGalleryViewerSaveSite(
    host: Method,
    watermarkedDispatch: MethodReference,
    nativeDispatch: MethodReference,
    watermarkFlag: String,
    contextualPostDescriptor: String,
    classFor: (String) -> ClassDef?,
): GalleryViewerSaveSite {
    val code = host.code()
    // SuspendLambda constructors whose receiver is proven to be the instance allocated for them.
    val launches = code.indices.filter { index ->
        if (code[index].opcode !in DIRECT_INVOKE_OPCODES) return@filter false
        val constructor = code[index].getReference<MethodReference>() ?: return@filter false
        constructor.name == CONSTRUCTOR_NAME &&
            classFor(constructor.definingClass)?.superclass == SUSPEND_LAMBDA_DESCRIPTOR &&
            code.indices.any { allocation ->
                code[allocation].opcode == Opcode.NEW_INSTANCE &&
                    code[allocation].getReference<TypeReference>()?.type == constructor.definingClass &&
                    host.provesValueFromInstruction(
                        allocation,
                        (code[allocation] as OneRegisterInstruction).registerA,
                        index,
                        code[index].registersUsed.first(),
                    )
            }
    }
    if (launches.isEmpty()) throw PatchException("NewX gallery viewer save handler launches no coroutine: $host")
    val rejections = mutableListOf<String>()
    val sites = launches.mapNotNull { launch ->
        val constructor = code[launch].getReference<MethodReference>()!!
        try {
            val arms = launchArms(host, launch, constructor, classFor(constructor.definingClass)!!)
            val armSites = arms.mapNotNull { (method, arm) ->
                saveSite(method, arm, watermarkedDispatch, nativeDispatch, watermarkFlag, contextualPostDescriptor, classFor)
            }
            if (armSites.isEmpty()) rejections += "$constructor at $launch: no save dispatch in ${arms.map { it.first }}"
            requireAtMostOne("NewX gallery viewer save arm of $constructor at $launch", armSites)
        } catch (exception: PatchException) {
            rejections += "$constructor at $launch: ${exception.message}"
            null
        }
    }
    if (sites.isEmpty()) {
        throw PatchException("NewX gallery viewer save arm was not found among coroutines launched by $host: $rejections")
    }
    return requireExactlyOne("NewX gallery viewer save site launched by $host", sites)
}

private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

/**
 * The instructions that run only for this launch: the selected `invokeSuspend` case (or the whole
 * body of a lambda without a case selector), plus every private helper of the lambda that only
 * that case calls on `this`.
 */
private fun launchArms(
    host: Method,
    launch: Int,
    constructor: MethodReference,
    lambdaClass: ClassDef,
): List<Pair<Method, Set<Int>>> {
    val invokeSuspend = requireExactlyOne(
        "NewX gallery coroutine invokeSuspend in ${lambdaClass.type}",
        lambdaClass.methods.filter { method ->
            method.name == "invokeSuspend" &&
                !AccessFlags.STATIC.isSet(method.accessFlags) &&
                method.parameterTypes.map(CharSequence::toString) == listOf(GALLERY_OBJECT_DESCRIPTOR) &&
                method.returnType == GALLERY_OBJECT_DESCRIPTOR
        },
    )
    val successors = invokeSuspend.controlFlowSuccessors()
        ?: throw PatchException("NewX gallery coroutine has unsupported control flow: $invokeSuspend")
    val code = invokeSuspend.code()
    val selector = launchSelector(host, launch, constructor, lambdaClass)
    val arm = if (selector == null) {
        if (code.any { instruction -> instruction.opcode in SWITCH_OPCODES }) {
            throw PatchException("NewX gallery coroutine without a case selector contains a switch: $invokeSuspend")
        }
        successors.reachableIndicesFrom(0)
            ?: throw PatchException("NewX gallery coroutine control flow is invalid: $invokeSuspend")
    } else {
        // The switch keyed by a read of the selector field on `this`.
        val switchIndex = requireExactlyOne(
            "NewX gallery coroutine case switch on ${selector.field} in $invokeSuspend",
            code.indices.filter { switch ->
                code[switch].opcode in SWITCH_OPCODES && code.indices.any { read ->
                    val get = code[read]
                    get is TwoRegisterInstruction && get.opcode in SELECTOR_GET_OPCODES &&
                        get.getReference<FieldReference>()?.toString() == selector.field.toString() &&
                        invokeSuspend.provesParameterValue(read, get.registerB, invokeSuspend.p0Register) &&
                        invokeSuspend.provesValueFromInstruction(
                            read,
                            get.registerA,
                            switch,
                            (code[switch] as OneRegisterInstruction).registerA,
                        )
                }
            },
        )
        val entries = invokeSuspend.switchEntries(switchIndex)
            ?: throw PatchException("NewX gallery coroutine case switch is unsupported: $invokeSuspend")
        // R8 folds the last case into the fall-through arm: an absent key selects that arm.
        val armEntry = entries.byKey[selector.value] ?: entries.fallthrough
        val otherEntries = (entries.byKey.values + entries.fallthrough).toSet() - armEntry
        fun reach(entry: Int) = successors.reachableIndicesFrom(entry)
            ?: throw PatchException("NewX gallery coroutine control flow is invalid from $entry: $invokeSuspend")
        val selectedReach = reach(armEntry)
        if (otherEntries.any { entry -> entry in selectedReach }) {
            throw PatchException("NewX gallery coroutine case ${selector.value} reaches another case: $invokeSuspend")
        }
        selectedReach - otherEntries.flatMapTo(mutableSetOf(), ::reach)
    }
    return listOf(invokeSuspend to arm) + invokeSuspend.privateHelpersCalledIn(arm, lambdaClass)
}

/**
 * The case selector this launch passes to the lambda: the integral final `this` field the
 * constructor writes on every path, from a literal at the host call site or inside the
 * constructor. A lambda with no integral field write and no integral parameter has no selector.
 */
private fun launchSelector(
    host: Method,
    launch: Int,
    constructor: MethodReference,
    lambdaClass: ClassDef,
): LaunchSelector? {
    val init = requireExactlyOne(
        "NewX gallery coroutine constructor $constructor",
        lambdaClass.methods.filter { method -> method.toString() == constructor.toString() },
    )
    val code = init.code()
    val storeIndex = requireAtMostOne(
        "NewX gallery coroutine case selector store in $init",
        code.indices.filter { index ->
            val store = code[index]
            store is TwoRegisterInstruction && store.opcode in SELECTOR_PUT_OPCODES &&
                store.getReference<FieldReference>()?.type in SELECTOR_TYPES &&
                init.provesParameterValue(index, store.registerB, init.p0Register)
        },
    )
    if (storeIndex == null) {
        if (init.parameterTypes.any { type -> type.toString() in SELECTOR_TYPES }) {
            throw PatchException("NewX gallery coroutine selector parameter is not stored: $init")
        }
        return null
    }
    val field = code[storeIndex].getReference<FieldReference>()!!
    val definition = requireExactlyOne(
        "NewX gallery coroutine selector field $field",
        lambdaClass.fields.filter { candidate -> candidate.name == field.name && candidate.type == field.type },
    )
    if (!AccessFlags.FINAL.isSet(definition.accessFlags) || AccessFlags.STATIC.isSet(definition.accessFlags)) {
        throw PatchException("NewX gallery coroutine selector is not an instance final field: $definition")
    }
    // Merged lambdas have one constructor per case. This one must write the field exactly once,
    // must not delegate to another constructor of the lambda (which writes it too), and must run
    // the write on every normal path before it returns.
    val writes = code.count { instruction ->
        instruction.opcode in SELECTOR_PUT_OPCODES && instruction.getReference<FieldReference>()?.toString() == field.toString()
    }
    val delegations = code.indices.filter { index ->
        val call = code[index].takeIf { it.opcode in DIRECT_INVOKE_OPCODES }?.getReference<MethodReference>()
        call != null && call.name == CONSTRUCTOR_NAME && call.definingClass == lambdaClass.type &&
            init.provesParameterValue(index, code[index].registersUsed.first(), init.p0Register)
    }
    if (writes != 1 || delegations.isNotEmpty()) {
        throw PatchException("NewX gallery coroutine constructor writes its selector $writes times or delegates at $delegations: $init")
    }
    if (init.implementation?.tryBlocks?.isEmpty() != true) {
        throw PatchException("NewX gallery coroutine constructor has try blocks or no body: $init")
    }
    val unwritten = init.normalControlFlowSuccessors()
        ?.mapIndexed { index, next -> if (index == storeIndex) emptyList() else next }
        ?.reachableIndicesFrom(0)
        ?: throw PatchException("NewX gallery coroutine constructor has unsupported control flow: $init")
    if (unwritten.any { index -> code[index].opcode == Opcode.RETURN_VOID }) {
        throw PatchException("NewX gallery coroutine constructor returns before its selector write: $init")
    }

    // The stored value is either a constructor parameter, whose literal is at the launch, or a
    // literal inside the constructor.
    val valueRegister = (code[storeIndex] as TwoRegisterInstruction).registerA
    val parameter = requireAtMostOne(
        "NewX gallery coroutine selector parameter in $init",
        init.parameterTypes.indices.filter { parameter ->
            init.parameterTypes[parameter].toString() in SELECTOR_TYPES &&
                init.provesParameterValue(storeIndex, valueRegister, init.parameterRegister(parameter))
        },
    )
    val (source, at, register) = if (parameter == null) {
        Triple(init, storeIndex, valueRegister)
    } else {
        val argument = host.code()[launch].argumentRegister(constructor, parameter)
            ?: throw PatchException("NewX gallery coroutine selector argument is missing at $constructor in $host")
        Triple(host, launch, argument)
    }
    val sourceCode = source.code()
    val literal = requireExactlyOne(
        "NewX gallery coroutine selector literal reaching v$register at $at in $source",
        sourceCode.indices.filter { index ->
            sourceCode[index].opcode in INTEGER_LITERAL_OPCODES &&
                source.provesValueFromInstruction(index, (sourceCode[index] as OneRegisterInstruction).registerA, at, register)
        },
    )
    val raw = (sourceCode[literal] as NarrowLiteralInstruction).narrowLiteral
    val value = when (field.type) {
        "B" -> raw.toByte().toInt()
        "S" -> raw.toShort().toInt()
        else -> raw
    }
    return LaunchSelector(field, value)
}

/**
 * Private helpers of the lambda the [arm] calls on `this`. A helper qualifies only when every
 * call to it in the lambda class sits inside this arm, so its whole body belongs to the selected case.
 */
private fun Method.privateHelpersCalledIn(arm: Set<Int>, lambdaClass: ClassDef): List<Pair<Method, Set<Int>>> {
    val code = code()
    val helpers = arm.sorted().mapNotNull { index ->
        if (code[index].opcode !in DIRECT_INVOKE_OPCODES) return@mapNotNull null
        val reference = code[index].getReference<MethodReference>() ?: return@mapNotNull null
        reference.takeIf {
            reference.definingClass == lambdaClass.type && reference.name != CONSTRUCTOR_NAME &&
                provesParameterValue(index, code[index].registersUsed.first(), p0Register)
        }
    }.distinctBy(MethodReference::toString)
    return helpers.map { reference ->
        val helper = requireExactlyOne(
            "NewX gallery coroutine helper $reference",
            lambdaClass.methods.filter { candidate -> candidate.toString() == reference.toString() },
        )
        val outsideCalls = lambdaClass.methods.flatMap { caller ->
            caller.code().withIndex().filter { (index, instruction) ->
                instruction.getReference<MethodReference>()?.toString() == reference.toString() &&
                    !(caller.toString() == this@privateHelpersCalledIn.toString() && index in arm)
            }.map { (index, _) -> "$caller@$index" }
        }
        if (outsideCalls.isNotEmpty()) {
            throw PatchException("NewX gallery coroutine helper $helper is shared outside its case: $outsideCalls")
        }
        val reach = helper.controlFlowSuccessors()?.reachableIndicesFrom(0)
            ?: throw PatchException("NewX gallery coroutine helper has unsupported control flow: $helper")
        helper to reach
    }
}

/** Null when [arm] has neither dispatch; otherwise the single proven save site or a failure. */
private fun saveSite(
    method: Method,
    arm: Set<Int>,
    watermarkedDispatch: MethodReference,
    nativeDispatch: MethodReference,
    watermarkFlag: String,
    contextualPostDescriptor: String,
    classFor: (String) -> ClassDef?,
): GalleryViewerSaveSite? {
    val code = method.code()
    fun callsTo(reference: MethodReference) =
        arm.sorted().filter { index -> code[index].getReference<MethodReference>()?.toString() == reference.toString() }
    val watermarkedCalls = callsTo(watermarkedDispatch)
    val nativeCalls = callsTo(nativeDispatch)
    if (watermarkedCalls.isEmpty() && nativeCalls.isEmpty()) return null
    if (arm.none { index -> code[index].getReference<StringReference>()?.string == watermarkFlag }) {
        throw PatchException("NewX gallery save arm dispatches without the $watermarkFlag gate: $method")
    }
    if (method.returnType != GALLERY_OBJECT_DESCRIPTOR) {
        throw PatchException("NewX gallery save arm cannot return Unit: $method")
    }
    val watermarked = requireExactlyOne("NewX gallery watermarked dispatch in $method", watermarkedCalls)
    val native = requireExactlyOne("NewX gallery native dispatch in $method", nativeCalls)
    val branch = downloadBranch(method, arm, watermarked, watermarkedDispatch, native, nativeDispatch)
    val (viewModelRegister, containerField, accessor) =
        postRead(method, arm, watermarked, branch.hookIndex, contextualPostDescriptor)
    val accessorOwner = classFor(accessor.definingClass)
        ?: throw PatchException("NewX gallery post accessor owner is missing: $accessor")
    return GalleryViewerSaveSite(
        method = method,
        hookIndex = branch.hookIndex,
        urlRegister = branch.urlRegister,
        mimeRegister = branch.mimeRegister,
        viewModelRegister = viewModelRegister,
        postContainerField = containerField,
        postAccessor = accessor,
        postAccessorIsInterface = AccessFlags.INTERFACE.isSet(accessorOwner.accessFlags),
    )
}

/** Argument registers of the first two String parameters: the resolved URL and its MIME type. */
private fun Instruction.urlAndMimeArguments(reference: MethodReference): Pair<Int, Int> {
    val stringParameters = reference.parameterTypes.indices.filter { index ->
        reference.parameterTypes[index].toString() == GALLERY_STRING_DESCRIPTOR
    }
    if (stringParameters.size < 2) throw PatchException("NewX gallery dispatch has no URL and MIME parameters: $reference")
    val url = argumentRegister(reference, stringParameters[0])
    val mime = argumentRegister(reference, stringParameters[1])
    if (url == null || mime == null) throw PatchException("NewX gallery dispatch arguments are missing: $this")
    return url to mime
}

/**
 * The non-null arm of the URL guard: the first instruction after the app has resolved a usable URL.
 * It must dominate both dispatches, and the URL and MIME values both dispatches consume must
 * already be live in registers there.
 */
private fun downloadBranch(
    method: Method,
    arm: Set<Int>,
    watermarked: Int,
    watermarkedDispatch: MethodReference,
    native: Int,
    nativeDispatch: MethodReference,
): DownloadBranch {
    val code = method.code()
    val sortedArm = arm.sorted()
    val (watermarkedUrl, watermarkedMime) = code[watermarked].urlAndMimeArguments(watermarkedDispatch)
    val (nativeUrl, nativeMime) = code[native].urlAndMimeArguments(nativeDispatch)

    // Definitions in the arm whose value reaches both dispatch arguments on every path.
    fun shared(watermarkedRegister: Int, nativeRegister: Int) = sortedArm.mapNotNull { index ->
        val destination = code[index].destinationRegisterOrNull() ?: return@mapNotNull null
        (index to destination).takeIf {
            method.provesValueFromInstruction(index, destination, watermarked, watermarkedRegister) &&
                method.provesValueFromInstruction(index, destination, native, nativeRegister)
        }
    }
    val urlDefinitions = shared(watermarkedUrl, nativeUrl)
    val mimeDefinitions = shared(watermarkedMime, nativeMime)
    if (urlDefinitions.isEmpty() || mimeDefinitions.isEmpty()) {
        throw PatchException("NewX gallery dispatches do not share one URL and MIME value in $method")
    }
    val successors = method.controlFlowSuccessors()
        ?: throw PatchException("NewX gallery save arm has unsupported control flow: $method")

    fun holds(definitions: List<Pair<Int, Int>>, at: Int, register: Int): Boolean =
        definitions.any { (index, destination) -> method.provesValueFromInstruction(index, destination, at, register) }

    // Blocking the candidate must cut every path from the method entry to both dispatches.
    fun dominatesDispatches(candidate: Int): Boolean {
        val reach = successors.mapIndexed { index, next -> if (index == candidate) emptyList() else next }
            .reachableIndicesFrom(0) ?: return false
        return watermarked !in reach && native !in reach
    }

    val branches = sortedArm.mapNotNull { guard ->
        val opcode = code[guard].opcode
        if (opcode != Opcode.IF_EQZ && opcode != Opcode.IF_NEZ) return@mapNotNull null
        val tested = (code[guard] as OneRegisterInstruction).registerA
        if (!holds(urlDefinitions, guard, tested)) return@mapNotNull null
        val target = successors[guard].singleOrNull { next -> next != guard + 1 } ?: return@mapNotNull null
        val nonNull = if (opcode == Opcode.IF_NEZ) target else guard + 1
        if (nonNull !in arm || !dominatesDispatches(nonNull)) return@mapNotNull null
        if (!holds(urlDefinitions, nonNull, tested)) return@mapNotNull null
        val mime = requireExactlyOne(
            "NewX gallery MIME register at download branch $nonNull in $method",
            listOf(watermarkedMime, nativeMime).distinct().filter { register -> holds(mimeDefinitions, nonNull, register) },
        )
        DownloadBranch(nonNull, tested, mime)
    }.distinct()
    return requireExactlyOne("NewX gallery download branch guarding the URL in $method", branches)
}

/**
 * The contextual-post read that feeds the watermarked dispatch: `viewModel.container` -> accessor
 * returning [contextualPostDescriptor] -> payload factory -> dispatch. The view-model register
 * must hold the same value at the download branch, so the hook can repeat the read there.
 * Returns (view-model register, container field, accessor).
 */
private fun postRead(
    method: Method,
    arm: Set<Int>,
    watermarked: Int,
    hookIndex: Int,
    contextualPostDescriptor: String,
): Triple<Int, FieldReference, MethodReference> {
    val code = method.code()
    val sortedArm = arm.sorted()
    val dispatchArguments = code[watermarked].registersUsed
    val results = arm.filter { index ->
        code[index].opcode in INVOKES_WITH_RESULT && code.getOrNull(index + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT
    }

    fun resultReaches(call: Int, target: Int, registers: List<Int>): Boolean {
        val result = (code[call + 1] as OneRegisterInstruction).registerA
        return registers.any { register -> method.provesValueFromInstruction(call + 1, result, target, register) }
    }

    val reads = sortedArm.flatMap { accessorCall ->
        val call = code[accessorCall]
        if (call.opcode !in ACCESSOR_INVOKE_OPCODES || accessorCall !in results) return@flatMap emptyList()
        val accessor = call.getReference<MethodReference>() ?: return@flatMap emptyList()
        if (accessor.parameterTypes.isNotEmpty() || accessor.returnType != contextualPostDescriptor) {
            return@flatMap emptyList()
        }
        val feedsDispatch = results.any { factory ->
            factory != accessorCall &&
                resultReaches(accessorCall, factory, code[factory].registersUsed) &&
                resultReaches(factory, watermarked, dispatchArguments)
        }
        if (!feedsDispatch) return@flatMap emptyList()
        val receiver = call.registersUsed.first()
        sortedArm.mapNotNull { containerRead ->
            val read = code[containerRead]
            if (read.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
            val pair = read as TwoRegisterInstruction
            if (!method.provesValueFromInstruction(containerRead, pair.registerA, accessorCall, receiver)) {
                return@mapNotNull null
            }
            val viewModel = pair.registerB
            val sameReceiverAtHook = sortedArm.any { definition ->
                val destination = code[definition].destinationRegisterOrNull() ?: return@any false
                method.provesValueFromInstruction(definition, destination, containerRead, viewModel) &&
                    method.provesValueFromInstruction(definition, destination, hookIndex, viewModel)
            }
            if (!sameReceiverAtHook) return@mapNotNull null
            Triple(viewModel, read.getReference<FieldReference>()!!, accessor)
        }
    }.distinctBy(Triple<Int, FieldReference, MethodReference>::toString)
    return requireExactlyOne("NewX gallery contextual-post read feeding the watermarked dispatch in $method", reads)
}
