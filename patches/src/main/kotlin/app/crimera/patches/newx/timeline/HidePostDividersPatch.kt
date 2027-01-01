package app.crimera.patches.newx.timeline

import app.crimera.patches.common.isObjectDescriptor
import app.crimera.patches.newx.misc.inlineactions.argumentRegister
import app.crimera.patches.newx.misc.inlineactions.provesParameterValue
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.misc.navbar.packedSwitchCases
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.ToggleSettingDefinition
import app.crimera.patches.settings.injectRead
import app.crimera.patches.settings.injectReadWithDefault
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.patches.common.destinationRegisterOrNull
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.resolveConstantOnCurrentPath
import app.crimera.patches.common.resolveIntegerLiteralOnCurrentPath
import app.crimera.patches.common.hasComposeShape
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.common.valueReachesRegister
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.newx.models.resolveMutableMethodOwner
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.util.cloneMutable
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.numberOfParameterRegisters
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val COMPOSE_RUNTIME_INTERNAL_SCOPE = "Landroidx/compose/runtime/internal/"
private const val MATERIAL3_SCOPE = "Landroidx/compose/material3/"
private const val LAZY_PACKAGE = "Landroidx/compose/foundation/lazy/"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val MODIFIER_DESCRIPTOR = "Landroidx/compose/ui/Modifier;"
private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"
private const val INSETS_DESCRIPTOR = "I"
private const val FUNCTION1_DESCRIPTOR = "Lkotlin/jvm/functions/Function1;"
private const val FUNCTION3_DESCRIPTOR = "Lkotlin/jvm/functions/Function3;"
private const val TIMELINE_HEADER_KEY_ANCHOR = "timeline_header_key"
private const val ARRAY_LIST_DESCRIPTOR = "Ljava/util/ArrayList;"
/** Resolve the content/divider implementation, not an R8-merged synthetic caller. */
private object NewXPostDividerHelperFingerprint : Fingerprint(
    returnType = "V",
    custom = { method, _ -> method.isPostDividerContentHelper() },
)

/**
 * Parameter index of the boolean that guards the Material divider after the captured content is
 * rendered, or null if [this] is not the post content divider helper.
 *
 * 12.52+ added a second boolean (`drawWithModifier`) that toggles between a draw-modifier divider
 * (`if (showDivider && drawWithModifier)`) and the Material3 `HorizontalDivider`
 * (`if (showDivider && !drawWithModifier)`). Both paths are gated by the single `showDivider`
 * parameter, which is the only boolean parameter tested with `if-eqz` between the content invoke
 * and the Material3 divider call jumping past the divider.
 */
private fun Method.resolvePostDividerVisibilityParameterIndex(): Int? {
    if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != "V") return null
    val parameters = parameterDescriptors()
    if (!parameters.hasComposeShape(required = listOf(MODIFIER_DESCRIPTOR, "Z", COMPOSER_DESCRIPTOR)) ||
        parameters.count { it == MODIFIER_DESCRIPTOR } != 1 ||
        parameters.count { it == COMPOSER_DESCRIPTOR } != 1 ||
        parameters.count { it.startsWith(COMPOSE_RUNTIME_INTERNAL_SCOPE) } != 1 ||
        parameters.none { it == INSETS_DESCRIPTOR } ||
        parameters.any {
            it !in setOf(MODIFIER_DESCRIPTOR, "Z", COMPOSER_DESCRIPTOR, INSETS_DESCRIPTOR) &&
                !it.startsWith(COMPOSE_RUNTIME_INTERNAL_SCOPE)
        }
    ) return null
    val implementation = implementation ?: return null
    val code = instructions.toList()
    val parameterStart = implementation.registerCount - parameters.size
    val contentRegister = parameterStart + parameters.indexOfFirst { it.startsWith(COMPOSE_RUNTIME_INTERNAL_SCOPE) }
    val contentIndex = code.indices.filter { index ->
        val call = code[index].getReference<MethodReference>() ?: return@filter false
        call.definingClass.startsWith(COMPOSE_RUNTIME_INTERNAL_SCOPE) &&
            call.name == "invoke" && call.parameterTypes.map(CharSequence::toString) ==
            listOf(OBJECT_DESCRIPTOR, OBJECT_DESCRIPTOR) && call.returnType == OBJECT_DESCRIPTOR &&
            code[index].opcode in setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE) &&
            code[index].registersUsed.firstOrNull()?.let { provesParameterValue(index, it, contentRegister) } == true
    }.singleOrNull() ?: return null
    val dividerIndex = code.indices.filter { code[it].isMaterial3DividerCall() }.singleOrNull() ?: return null
    val addresses = code.runningFold(0) { offset, instruction -> offset + instruction.codeUnits }
    return parameters.indices.filter { paramIndex ->
        if (parameters[paramIndex] != "Z") return@filter false
        val visibleRegister = parameterStart + paramIndex
        code.indices.count { index ->
            val branch = code[index]
            index > contentIndex && index < dividerIndex && branch.opcode == Opcode.IF_EQZ &&
                provesParameterValue(index, (branch as OneRegisterInstruction).registerA, visibleRegister) &&
                (branch as? OffsetInstruction)?.let {
                    val target = addresses[index] + it.codeOffset
                    target > addresses[dividerIndex] && target in addresses.dropLast(1)
                } == true
        } == 1
    }.singleOrNull()
}

/** The boolean must guard only the Material divider after the captured content was rendered. */
private fun Method.isPostDividerContentHelper(): Boolean =
    resolvePostDividerVisibilityParameterIndex() != null

/** The reply facepile draws another connector behind the stacked reply avatars. */
private object NewXReplyFacepileDividerFingerprint : Fingerprint(
    isStatic = true,
    returnType = "V",
    filters = listOf(
        // The reply avatar list of the post model.
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = ARRAY_LIST_DESCRIPTOR),
        methodCall(
            definingClass = ARRAY_LIST_DESCRIPTOR,
            name = "size",
            parameters = emptyList(),
            returnType = "I",
        ),
        // Maps the avatar list into a new ArrayList (R8 may iterate via Iterator or indexed get).
        methodCall(
            definingClass = "Lkotlin/collections/CollectionsKt;",
            name = "collectionSizeOrDefault",
            parameters = listOf("Ljava/lang/Iterable;", "I"),
            returnType = "I",
        ),
        methodCall(
            definingClass = ARRAY_LIST_DESCRIPTOR,
            name = "add",
            parameters = listOf(OBJECT_DESCRIPTOR),
            returnType = "Z",
        ),
        // Draws the connector behind the avatars.
        methodCall(
            definingClass = "Landroidx/compose/ui/draw/",
            returnType = MODIFIER_DESCRIPTOR,
        ),
    ),
    custom = { method, _ ->
        method.implementation?.instructions?.any { it.isDrawModifierCall() } == true && method.parameterDescriptors().hasComposeShape(
            required = listOf(MODIFIER_DESCRIPTOR, COMPOSER_DESCRIPTOR),
            last = INSETS_DESCRIPTOR,
        ) && method.readsOneArrayListFieldFromParameter()
    },
)

/** The URT timeline content builder that adds timeline items and inter-module divider separators. */
private object NewXTimelineModuleBuilderFingerprint : Fingerprint(
    name = "invoke",
    parameters = listOf(OBJECT_DESCRIPTOR),
    returnType = OBJECT_DESCRIPTOR,
    filters = listOf(
        string(TIMELINE_HEADER_KEY_ANCHOR),
        // LazyListScope.item / item$default call in the timeline builder (arity varies across Compose versions).
        methodCall(
            definingClass = LAZY_PACKAGE,
            returnType = "V",
        ),
    ),
)

private data class ReplyFacepileDrawCall(
    val index: Int,
    val inputModifierRegister: Int,
    val resultRegister: Int,
)

private fun Instruction.isDrawModifierCall(): Boolean {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val reference = getReference<MethodReference>() ?: return false
    return reference.definingClass.startsWith("Landroidx/compose/ui/draw/") &&
        reference.returnType == MODIFIER_DESCRIPTOR &&
        reference.parameterTypes.map(CharSequence::toString).filter(String::isObjectDescriptor).sorted() ==
            listOf(MODIFIER_DESCRIPTOR, FUNCTION1_DESCRIPTOR).sorted()
}

/**
 * True when [readIndex] is an `ArrayList` field read whose receiver still holds one of the
 * method's parameters. The reply facepile renderer collects its avatar list from the post model
 * it received, so a list built from a local or an unrelated model must not match the fingerprint.
 */
private fun List<Instruction>.readsArrayListFromParameter(
    readIndex: Int,
    firstParameterRegister: Int,
    registerCount: Int,
): Boolean {
    val read = getOrNull(readIndex) ?: return false
    if (read.opcode != Opcode.IGET_OBJECT) return false
    if (read.getReference<FieldReference>()?.type != ARRAY_LIST_DESCRIPTOR) return false
    val instanceRegister = (read as? TwoRegisterInstruction)?.registerB ?: return false
    if (firstParameterRegister !in 0 until registerCount) return false
    return (firstParameterRegister until registerCount).any { parameterRegister ->
        valueReachesRegister(
            // Method entry is the only definition of a parameter register.
            valueIndex = -1,
            valueRegister = parameterRegister,
            targetIndex = readIndex,
            targetRegister = instanceRegister,
        )
    }
}

private fun Method.readsOneArrayListFieldFromParameter(): Boolean {
    val methodImplementation = implementation ?: return false
    val instructions = methodImplementation.instructions.toList()
    val firstParameterRegister =
        methodImplementation.registerCount - numberOfParameterRegisters
    val listFields =
        instructions.mapIndexedNotNull { index, instruction ->
            if (
                !instructions.readsArrayListFromParameter(
                    readIndex = index,
                    firstParameterRegister = firstParameterRegister,
                    registerCount = methodImplementation.registerCount,
                )
            ) {
                return@mapIndexedNotNull null
            }
            instruction.getReference<FieldReference>() ?: return@mapIndexedNotNull null
        }.distinctBy(FieldReference::toString)
    return listFields.size == 1
}


private fun List<String>.lazyItemKeyIndex(): Int = indexOfFirst { it == OBJECT_DESCRIPTOR || it == STRING_DESCRIPTOR }

/**
 * Returns the argument index of the `Function3` content parameter for a static
 * `LazyListScope.item$default` call (2 for the 4-param shape through 12.50, 3 for the 5-param
 * `(LazyListScope, String, Object, Function3, I)V` shape in 12.52+), or null if not one.
 */
private fun Instruction.lazyListItemContentParameterIndex(): Int? {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return null
    val reference = getReference<MethodReference>() ?: return null
    val parameters = reference.parameterTypes.map(CharSequence::toString)
    if (reference.returnType != "V" || parameters.size !in 4..5) return null
    if (parameters.count { it.startsWith(LAZY_PACKAGE) } != 1) return null
    if (parameters.last() != INSETS_DESCRIPTOR) return null
    if (parameters.count { it == FUNCTION3_DESCRIPTOR } != 1) return null
    // The rest are the key and, since 12.52, the content type.
    if (parameters.lazyItemKeyIndex() < 0 ||
        parameters.dropLast(1).any {
            !it.startsWith(LAZY_PACKAGE) && it != FUNCTION3_DESCRIPTOR && it != OBJECT_DESCRIPTOR && it != STRING_DESCRIPTOR
        }
    ) return null
    return parameters.indexOf(FUNCTION3_DESCRIPTOR)
}

private fun MethodReference.isComposeLambdaWrapperConstructor(): Boolean =
    name == "<init>" &&
        definingClass.startsWith(COMPOSE_RUNTIME_INTERNAL_SCOPE) &&
        returnType == "V" &&
        parameterTypes.map(CharSequence::toString).sorted() ==
            listOf(OBJECT_DESCRIPTOR, "Z", INSETS_DESCRIPTOR).sorted()

/**
 * The module separators are zero-key lazy items whose content lambda is built inline as a runtime
 * `internal/f` wrapper around an obfuscated adapter. The adapter's owner and discriminator churn
 * across releases, so the content is proven to be a divider by resolving the discriminator into the
 * adapter's `invoke` switch and inspecting the resulting case block. The null key may reach the call
 * through `move-object` aliases (12.29), so the key is resolved with the move-following data-flow
 * helper instead of a fixed instruction window.
 */
private fun List<Instruction>.isZeroKeyLazyItem(
    index: Int,
    instruction: Instruction,
): Boolean {
    if (instruction.lazyListItemContentParameterIndex() == null) return false
    val reference = instruction.getReference<MethodReference>() ?: return false
    val keyIndex = reference.parameterTypes.map(CharSequence::toString).lazyItemKeyIndex()
    val keyRegister = instruction.registersUsed.getOrNull(keyIndex) ?: return false
    return resolveConstantOnCurrentPath(index, keyRegister) == 0
}

private data class InlineContentLambda(
    val adapterType: String,
    val discriminator: Int,
)

private fun List<Instruction>.inlineContentLambda(
    contentRegister: Int,
    callIndex: Int,
): InlineContentLambda? {
    val wrapperIndex =
        (callIndex - 1 downTo 0).firstOrNull { index ->
            val instruction = this[index]
            instruction.getReference<MethodReference>()?.isComposeLambdaWrapperConstructor() == true &&
                instruction.registersUsed.firstOrNull() == contentRegister
        } ?: return null
    // A later write to the content register means the wrapper is stale, not the item's lambda.
    if ((wrapperIndex + 1 until callIndex).any { index ->
            this[index].destinationRegisterOrNull() == contentRegister
        }
    ) {
        return null
    }
    val wrapperReference = this[wrapperIndex].getReference<MethodReference>() ?: return null
    val adapterIndex = wrapperReference.parameterTypes.map(CharSequence::toString).indexOf(OBJECT_DESCRIPTOR)
    val adapterRegister = this[wrapperIndex].registersUsed.getOrNull(adapterIndex + 1) ?: return null

    val adapterNewInstanceIndex =
        (wrapperIndex - 1 downTo 0).firstOrNull { index ->
            val instruction = this[index]
            instruction.opcode == Opcode.NEW_INSTANCE &&
                (instruction as? OneRegisterInstruction)?.registerA == adapterRegister
        } ?: return null
    val adapterType =
        this[adapterNewInstanceIndex].getReference<TypeReference>()?.toString() ?: return null

    val adapterConstructorIndex =
        (adapterNewInstanceIndex + 1 until wrapperIndex).firstOrNull { index ->
            val instruction = this[index]
            (instruction.opcode == Opcode.INVOKE_DIRECT ||
                instruction.opcode == Opcode.INVOKE_DIRECT_RANGE) &&
                instruction.registersUsed.firstOrNull() == adapterRegister
        } ?: return null
    val constructorReference =
        this[adapterConstructorIndex].getReference<MethodReference>() ?: return null
    val discriminatorParameter =
        constructorReference.parameterTypes
            .map(CharSequence::toString)
            .withIndex()
            .singleOrNull { (_, parameter) -> parameter == INSETS_DESCRIPTOR || parameter == "B" }
            ?.index ?: return null
    val discriminatorRegister =
        this[adapterConstructorIndex].registersUsed.getOrNull(discriminatorParameter + 1) ?: return null
    val discriminator =
        resolveIntegerLiteralOnCurrentPath(
            instructionIndex = adapterConstructorIndex,
            register = discriminatorRegister,
        ) ?: return null
    return InlineContentLambda(adapterType = adapterType, discriminator = discriminator)
}

/**
 * Zero-key lazy items whose inline content lambda resolves to a case block that draws a Material3
 * divider.
 */
private fun List<Instruction>.timelineModuleDividerItemIndices(): List<Int> =
    indices.filter { index ->
        val contentParamIndex = this[index].lazyListItemContentParameterIndex() ?: return@filter false
        if (!isZeroKeyLazyItem(index, this[index])) return@filter false
        val contentRegister = this[index].registersUsed.getOrNull(contentParamIndex) ?: return@filter false
        val lambda = inlineContentLambda(contentRegister, index) ?: return@filter false
        val block = dividerLambdaCaseBlock(lambda.adapterType, lambda.discriminator) ?: return@filter false
        block.any(Instruction::isMaterial3DividerCall)
    }

private fun dividerLambdaCaseBlock(
    adapterType: String,
    discriminator: Int,
): List<Instruction>? {
    val adapterClass = mutableClassDefBy(adapterType)
    val invoke =
        requireExactlyOne(
            label = "NewX divider lambda adapter invoke in $adapterType",
            candidates =
                adapterClass.methods.filter { method ->
                    method.name == "invoke" &&
                        method.parameterTypes.map(CharSequence::toString) ==
                            listOf(OBJECT_DESCRIPTOR, OBJECT_DESCRIPTOR, OBJECT_DESCRIPTOR) &&
                        method.returnType == OBJECT_DESCRIPTOR
                },
        )
    val instructions = invoke.instructions.toList()
    val switchIndex =
        instructions.indexOfFirst { instruction -> instruction.opcode == Opcode.PACKED_SWITCH }
    if (switchIndex < 0) return instructions
    if (instructions.any { instruction -> instruction.opcode == Opcode.SPARSE_SWITCH }) return null

    val cases = invoke.packedSwitchCases(switchIndex)
    val target = cases.singleOrNull { candidate -> candidate.key == discriminator }
    return if (target != null) {
        instructions.subList(target.startIndex, target.endIndex)
    } else {
        val defaultEnd =
            cases.minOfOrNull { candidate -> candidate.startIndex } ?: instructions.size
        instructions.subList(switchIndex + 1, defaultEnd)
    }
}

private fun Instruction.isMaterial3DividerCall(): Boolean {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val reference = getReference<MethodReference>() ?: return false
    if (!reference.definingClass.startsWith(MATERIAL3_SCOPE) || reference.returnType != "V") return false
    val parameters = reference.parameterTypes.map(CharSequence::toString)
    return parameters.firstOrNull() == "F" &&
        "J" in parameters &&
        COMPOSER_DESCRIPTOR in parameters &&
        MODIFIER_DESCRIPTOR in parameters
}

/**
 * Every post, reply and other timeline item divider is drawn by one shared "content + optional
 * divider" composable. Forcing its boolean parameter off covers the item wrappers whose call
 * sites change between releases, instead of hooking individual calls in one renderer.
 */
private fun patchPostDividerHelper(
    method: MutableMethod,
    setting: ToggleSettingDefinition,
) {
    val showDividerParamIndex =
        method.resolvePostDividerVisibilityParameterIndex()
            ?: throw PatchException("NewX post divider helper visibility parameter could not be resolved: $method")
    val showDividerRegister = method.p0Register + showDividerParamIndex
    if (showDividerRegister > 255) {
        throw PatchException(
            "NewX post divider helper parameter exceeds bytecode register limits: v$showDividerRegister",
        )
    }
    val read =
        setting.injectRead(
            method = method,
            index = 0,
            excludedRegisters = listOf(showDividerRegister),
            registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
        )
    // The helper's original first instruction sits directly behind the injected read, so
    // `Target.Original` keeps a disabled setting on the unmodified path.
    method.insertHook(index = read.nextIndex, relocateBranchTargets = false) {
        ifEqz(read.register, Target.Original)
        constInt(showDividerRegister, 0)
    }
}

private fun resolveReplyFacepileDrawCall(method: Method): ReplyFacepileDrawCall {
    val instructions = method.instructions.toList()
    val drawCallIndex =
        requireExactlyOne(
            label = "NewX reply facepile draw modifier call",
            candidates =
                instructions.mapIndexedNotNull { index, instruction ->
                    index.takeIf { instruction.isDrawModifierCall() }
                },
        )

    val drawCall = instructions[drawCallIndex]
    val inputModifierRegister =
        drawCall.getReference<MethodReference>()?.let { reference ->
            drawCall.argumentRegister(reference, reference.parameterTypes.map(CharSequence::toString).indexOf(MODIFIER_DESCRIPTOR))
        }
            ?: throw PatchException(
                "NewX reply facepile draw modifier call has no input modifier register: " +
                    drawCall,
            )
    val drawResult = instructions.getOrNull(drawCallIndex + 1) as? OneRegisterInstruction
    if (drawResult?.opcode != Opcode.MOVE_RESULT_OBJECT) {
        throw PatchException(
            "NewX reply facepile draw modifier call has no move-result-object: " +
                drawCall,
        )
    }
    if (instructions.getOrNull(drawCallIndex + 2) == null) {
        throw PatchException("NewX reply facepile draw modifier call has no continuation")
    }
    val resultRegister = drawResult.registerA
    if (inputModifierRegister !in 0..0xffff || resultRegister !in 0..0xffff) {
        throw PatchException(
            "NewX reply facepile draw modifier call requires 16-bit registers: " +
                "input v$inputModifierRegister, result v$resultRegister",
        )
    }
    return ReplyFacepileDrawCall(
        index = drawCallIndex,
        inputModifierRegister = inputModifierRegister,
        resultRegister = resultRegister,
    )
}

private fun patchReplyFacepileDivider(
    setting: ToggleSettingDefinition,
) {
    val renderer =
        requireExactlyOne(
            label = "NewX reply facepile divider renderer",
            candidates = NewXReplyFacepileDividerFingerprint.scopedMatchAllOrNull().orEmpty(),
        )
    val originalMethod = renderer.method
    val originalRegisterCount =
        originalMethod.implementation?.registerCount
            ?: throw PatchException("NewX reply facepile divider renderer has no implementation")
    val owner = mutableClassDefBy(renderer.originalClassDef.type)
    val method =
        originalMethod.cloneMutable(
            additionalRegisters = originalMethod.numberOfParameterRegisters + 2,
        )
    owner.methods.remove(originalMethod)
    owner.methods.add(method)

    val drawCall = resolveReplyFacepileDrawCall(method)
    val settingRegister = originalRegisterCount
    val read =
        setting.injectReadWithDefault(
            method = method,
            index = drawCall.index,
            defaultValue = false,
            registerRange = settingRegister..settingRegister + 1,
        )
    method.insertHook(index = read.nextIndex, relocateBranchTargets = false) {
        // Draw the native modifier when the setting is off, otherwise skip the draw call and keep
        // the modifier the caller passed (two instructions past the call).
        ifEqz(read.register, Target.Original)
        move(drawCall.resultRegister, drawCall.inputModifierRegister, OBJECT_DESCRIPTOR)
        goto(Target.AfterOriginal(2))
    }
}

private data class TimelineModuleDividerTarget(
    val method: Method,
    val callIndex: Int,
)

private fun Method.matchesMethodReference(reference: MethodReference): Boolean =
    definingClass == reference.definingClass &&
        name == reference.name &&
        returnType == reference.returnType &&
        parameterTypes.map(CharSequence::toString) ==
        reference.parameterTypes.map(CharSequence::toString)

private fun Method.timelineModuleLazyHelpers(): List<Method> {
    val seen = HashSet<String>()
    val pending = ArrayDeque<Method>()
    pending.addLast(this)
    return buildList {
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            val instructions = current.implementation?.instructions ?: continue
            for (instruction in instructions) {
                if (instruction.opcode != Opcode.INVOKE_STATIC &&
                    instruction.opcode != Opcode.INVOKE_STATIC_RANGE
                ) {
                    continue
                }
                val reference = instruction.getReference<MethodReference>() ?: continue
                if (reference.definingClass.startsWith(LAZY_PACKAGE)) continue
                // The lazy scope is not always the first parameter: 12.57 passes the timeline model first.
                if (reference.parameterTypes.none { it.toString().startsWith(LAZY_PACKAGE) }) continue
                val signature =
                    "${reference.definingClass}->${reference.name}" +
                        "(${reference.parameterTypes.joinToString("")})${reference.returnType}"
                if (!seen.add(signature)) continue
                val owner = classDefByOrNull(reference.definingClass) ?: continue
                val helper =
                    requireAtMostOne(
                        label = "NewX timeline module helper $reference",
                        candidates = owner.methods.filter { it.matchesMethodReference(reference) },
                    ) ?: continue
                add(helper)
                pending.addLast(helper)
            }
        }
    }
}

private fun timelineModuleDividerTargets(builderMethod: Method): List<TimelineModuleDividerTarget> {
    val candidateMethods = listOf(builderMethod) + builderMethod.timelineModuleLazyHelpers()
    return candidateMethods.flatMap { candidate ->
        val instructions = candidate.implementation?.instructions?.toList() ?: return@flatMap emptyList()
        instructions.timelineModuleDividerItemIndices().map { callIndex ->
            TimelineModuleDividerTarget(method = candidate, callIndex = callIndex)
        }
    }
}

private fun patchTimelineModuleDividers(
    setting: ToggleSettingDefinition,
) {
    val builder =
        requireExactlyOne(
            label = "NewX timeline module builder",
            // Other screens reuse the header key; only the timeline builder separates modules.
            candidates = NewXTimelineModuleBuilderFingerprint.scopedMatchAllOrNull().orEmpty()
                .filter { match -> timelineModuleDividerTargets(match.originalMethod).isNotEmpty() },
        )
    val targets = timelineModuleDividerTargets(builder.originalMethod)
    targets
        .groupBy { target -> "${target.method.definingClass}->${target.method.name}(${target.method.parameterTypes.joinToString("")})${target.method.returnType}" }
        .values
        .forEach { groupTargets ->
            val originalMethod = groupTargets.first().method
            val originalRegisterCount =
                originalMethod.implementation?.registerCount
                    ?: throw PatchException("NewX timeline module divider owner has no implementation")
            val (owner, mutableOriginal) =
                originalMethod.resolveMutableMethodOwner("NewX mutable timeline module divider owner")
            val method =
                mutableOriginal.cloneMutable(
                    additionalRegisters = mutableOriginal.numberOfParameterRegisters + 2,
                )
            owner.methods.remove(mutableOriginal)
            owner.methods.add(method)

            // cloneMutable prepends parameter-preserving moves, shifting instruction indices.
            val callIndices = method.instructions.toList().timelineModuleDividerItemIndices()
            if (callIndices.size != groupTargets.size) {
                throw PatchException(
                    "Expected ${groupTargets.size} NewX timeline module divider item(s) after clone " +
                        "in $originalMethod, found ${callIndices.size}: $callIndices",
                )
            }
            val settingRegister = originalRegisterCount
            callIndices.sortedDescending().forEach { callIndex ->
                val read =
                    setting.injectReadWithDefault(
                        method = method,
                        index = callIndex,
                        defaultValue = false,
                        registerRange = settingRegister..settingRegister + 1,
                    )
                method.insertHook(index = read.nextIndex, relocateBranchTargets = false) {
                    // Skip the divider call (the original instruction) when the setting is enabled.
                    ifNez(read.register, Target.AfterOriginal(1))
                }
            }
        }
}

@Suppress("unused")
val newXHidePostDividersPatch =
    patch(
        default = false,
        name = "NewX: Hide post dividers",
        description = "Removes post and reply dividers shown in NewX timelines.",
    ) {
        unsupportedOnMount(default = false)
        compatibleWith(COMPATIBILITY_NEW_X)

        val hidePostDividers =
            newXToggle(
                id = "newx.timeline.hide_post_dividers",
                category = Categories.TIMELINE,
                strings = settingStrings("piko_newx_hide_post_dividers_title", summary = "piko_newx_hide_post_dividers_summary"),
                order = 325,
                defaultValue = false,
            )

        execute {
            val renderer =
                requireExactlyOne(
                    label = "NewX post content divider helper",
                    candidates = NewXPostDividerHelperFingerprint.scopedMatchAllOrNull().orEmpty(),
                )
            patchPostDividerHelper(renderer.method, hidePostDividers)

            patchReplyFacepileDivider(hidePostDividers)
            patchTimelineModuleDividers(hidePostDividers)
        }
    }
