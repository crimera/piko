package app.crimera.patches.newx.timeline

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

private const val URT_UI_SCOPE = "Lcom/x/urt/ui/"
private const val COMPOSE_RUNTIME_INTERNAL_SCOPE = "Landroidx/compose/runtime/internal/"
private const val MATERIAL3_SCOPE = "Landroidx/compose/material3/"
private const val LAZY_PACKAGE = "Landroidx/compose/foundation/lazy/"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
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

/** The boolean must guard only the Material divider after the captured content was rendered. */
internal fun Method.isPostDividerContentHelper(): Boolean {
    if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != "V") return false
    val parameters = parameterDescriptors()
    if (parameters.count { it == MODIFIER_DESCRIPTOR } != 1 ||
        parameters.count { it == "Z" } != 1 ||
        parameters.count { it == COMPOSER_DESCRIPTOR } != 1 ||
        parameters.count { it.startsWith(COMPOSE_RUNTIME_INTERNAL_SCOPE) } != 1 ||
        parameters.none { it == INSETS_DESCRIPTOR } ||
        parameters.any {
            it !in setOf(MODIFIER_DESCRIPTOR, "Z", COMPOSER_DESCRIPTOR, INSETS_DESCRIPTOR) &&
                !it.startsWith(COMPOSE_RUNTIME_INTERNAL_SCOPE)
        }
    ) return false
    val implementation = implementation ?: return false
    val code = instructions.toList()
    val parameterStart = implementation.registerCount - parameters.size
    val contentRegister = parameterStart + parameters.indexOfFirst { it.startsWith(COMPOSE_RUNTIME_INTERNAL_SCOPE) }
    val visibleRegister = parameterStart + parameters.indexOf("Z")
    val contentCalls = code.indices.filter { index ->
        val call = code[index].getReference<MethodReference>() ?: return@filter false
        call.definingClass.startsWith(COMPOSE_RUNTIME_INTERNAL_SCOPE) &&
            call.name == "invoke" && call.parameterTypes.map(CharSequence::toString) ==
            listOf(OBJECT_DESCRIPTOR, OBJECT_DESCRIPTOR) && call.returnType == OBJECT_DESCRIPTOR &&
            code[index].opcode in setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE) &&
            code[index].registersUsed.firstOrNull()?.let {
                code.valueReachesRegister(-1, contentRegister, index, it)
            } == true
    }
    if (contentCalls.size != 1) return false
    val dividers = code.indices.filter { code[it].isMaterial3DividerCall() }
    if (dividers.size != 1) return false
    val contentIndex = contentCalls.single()
    val dividerIndex = dividers.single()
    val addresses = code.runningFold(0) { offset, instruction -> offset + instruction.codeUnits }
    return code.indices.count { index ->
        val branch = code[index]
        index > contentIndex && index < dividerIndex && branch.opcode == Opcode.IF_EQZ &&
            (branch as? OneRegisterInstruction)?.registerA == visibleRegister &&
            code.take(index).none { it.destinationRegisterOrNull() == visibleRegister } &&
            (branch as? OffsetInstruction)?.let {
                val target = addresses[index] + it.codeOffset
                target > addresses[dividerIndex] && target in addresses.dropLast(1)
            } == true
    } == 1
}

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
        methodCall(
            definingClass = "Ljava/lang/Iterable;",
            name = "iterator",
            parameters = emptyList(),
            returnType = "Ljava/util/Iterator;",
        ),
        methodCall(
            definingClass = "Ljava/util/Iterator;",
            name = "hasNext",
            parameters = emptyList(),
            returnType = "Z",
        ),
        methodCall(
            definingClass = "Ljava/util/Iterator;",
            name = "next",
            parameters = emptyList(),
            returnType = OBJECT_DESCRIPTOR,
        ),
        // Draws the connector behind the avatars.
        methodCall(
            definingClass = "Landroidx/compose/ui/draw/",
            parameters = listOf(MODIFIER_DESCRIPTOR, FUNCTION1_DESCRIPTOR),
            returnType = MODIFIER_DESCRIPTOR,
        ),
    ),
    custom = { method, _ ->
        method.parameterDescriptors().hasComposeShape(
            required = listOf(MODIFIER_DESCRIPTOR, COMPOSER_DESCRIPTOR),
            last = INSETS_DESCRIPTOR,
        ) && method.readsOneArrayListFieldFromParameter()
    },
)

/** The URT timeline content builder that adds timeline items and inter-module divider separators. */
private object NewXTimelineModuleBuilderFingerprint : Fingerprint(
    definingClass = URT_UI_SCOPE,
    name = "invoke",
    parameters = listOf(OBJECT_DESCRIPTOR),
    returnType = OBJECT_DESCRIPTOR,
    filters = listOf(
        string(TIMELINE_HEADER_KEY_ANCHOR),
        // LazyListScope.item(key, contentType, content) of the header.
        methodCall(
            parameters = listOf(LAZY_PACKAGE, OBJECT_DESCRIPTOR, FUNCTION3_DESCRIPTOR, INSETS_DESCRIPTOR),
            returnType = "V",
        ),
    ),
    custom = { _, classDef ->
        !classDef.type.removePrefix(URT_UI_SCOPE).contains('/')
    },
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
        reference.parameterTypes.map(CharSequence::toString) ==
            listOf(MODIFIER_DESCRIPTOR, FUNCTION1_DESCRIPTOR)
}

/**
 * True when [readIndex] is an `ArrayList` field read whose receiver still holds one of the
 * method's parameters. The reply facepile renderer collects its avatar list from the post model
 * it received, so a list built from a local or an unrelated model must not match the fingerprint.
 */
internal fun List<Instruction>.readsArrayListFromParameter(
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


private fun Instruction.isLazyListItemCall(): Boolean {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val reference = getReference<MethodReference>() ?: return false
    val parameters = reference.parameterTypes.map(CharSequence::toString)
    return reference.returnType == "V" &&
        parameters.size == 4 &&
        parameters[0].startsWith(LAZY_PACKAGE) &&
        parameters[1] == OBJECT_DESCRIPTOR &&
        parameters[2] == FUNCTION3_DESCRIPTOR &&
        parameters[3] == INSETS_DESCRIPTOR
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
    if (!instruction.isLazyListItemCall()) return false
    val keyRegister = instruction.registersUsed.getOrNull(1) ?: return false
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
 * divider. The block lookup is injected so the selection predicate can be exercised against fixture
 * bytecode without an APK being patched.
 */
internal fun List<Instruction>.timelineModuleDividerItemIndices(
    contentLambdaBlock: (adapterType: String, discriminator: Int) -> List<Instruction>?,
): List<Int> =
    indices.filter { index ->
        if (!isZeroKeyLazyItem(index, this[index])) return@filter false
        val contentRegister = this[index].registersUsed.getOrNull(2) ?: return@filter false
        val lambda = inlineContentLambda(contentRegister, index) ?: return@filter false
        val block =
            contentLambdaBlock(lambda.adapterType, lambda.discriminator) ?: return@filter false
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
    helper: MethodReference,
    setting: ToggleSettingDefinition,
) {
    val helperClass = mutableClassDefBy(helper.definingClass)
    val parameterTypes = helper.parameterTypes.map(CharSequence::toString)
    val method =
        requireExactlyOne(
            "NewX post divider helper method",
            helperClass.methods.filter { candidate ->
                candidate.name == helper.name &&
                    candidate.parameterTypes.map(CharSequence::toString) == parameterTypes
            },
        ) { it.toString() }
    val modifierRegister = method.p0Register + requireExactlyOne(
        "NewX post divider helper modifier parameter",
        parameterTypes.indices.filter { parameterTypes[it] == MODIFIER_DESCRIPTOR },
    )
    val showDividerRegister = method.p0Register + requireExactlyOne(
        "NewX post divider helper visibility parameter",
        parameterTypes.indices.filter { parameterTypes[it] == "Z" },
    )
    if (modifierRegister > 255 || showDividerRegister > 255) {
        throw PatchException(
            "NewX post divider helper parameters exceed bytecode register limits: " +
                "v$modifierRegister, v$showDividerRegister",
        )
    }
    val read =
        setting.injectRead(
            method = method,
            index = 0,
            excludedRegisters = listOf(modifierRegister, showDividerRegister),
            registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
        )
    if (read.register == modifierRegister || read.register == showDividerRegister) {
        throw PatchException(
            "NewX post divider setting register aliases a helper parameter: v${read.register}",
        )
    }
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
        drawCall.registersUsed.firstOrNull()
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
    val instructions = implementation?.instructions ?: return emptyList()
    val seen = HashSet<String>()
    return buildList {
        for (instruction in instructions) {
            if (instruction.opcode != Opcode.INVOKE_STATIC &&
                instruction.opcode != Opcode.INVOKE_STATIC_RANGE
            ) {
                continue
            }
            val reference = instruction.getReference<MethodReference>() ?: continue
            val firstParameter = reference.parameterTypes.firstOrNull()?.toString() ?: continue
            if (!firstParameter.startsWith(LAZY_PACKAGE)) continue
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
        }
    }
}

private fun resolveTimelineModuleDividerTargets(builderMethod: Method): List<TimelineModuleDividerTarget> {
    val candidateMethods = listOf(builderMethod) + builderMethod.timelineModuleLazyHelpers()
    val targets =
        candidateMethods.flatMap { candidate ->
            val instructions = candidate.implementation?.instructions?.toList() ?: return@flatMap emptyList()
            instructions.timelineModuleDividerItemIndices { adapterType, discriminator ->
                dividerLambdaCaseBlock(adapterType, discriminator)
            }.map { callIndex ->
                TimelineModuleDividerTarget(method = candidate, callIndex = callIndex)
            }
        }
    if (targets.isEmpty()) {
        throw PatchException(
            "Expected at least one NewX timeline module divider item in $builderMethod",
        )
    }
    return targets
}

private fun patchTimelineModuleDividers(
    setting: ToggleSettingDefinition,
) {
    val builder =
        requireExactlyOne(
            label = "NewX timeline module builder",
            candidates = NewXTimelineModuleBuilderFingerprint.scopedMatchAllOrNull().orEmpty(),
        )
    val targets = resolveTimelineModuleDividerTargets(builder.originalMethod)
    targets
        .groupBy { target -> "${target.method.definingClass}->${target.method.name}(${target.method.parameterTypes.joinToString("")})${target.method.returnType}" }
        .values
        .forEach { groupTargets ->
            val originalMethod = groupTargets.first().method
            val originalRegisterCount =
                originalMethod.implementation?.registerCount
                    ?: throw PatchException("NewX timeline module divider owner has no implementation")
            val owner = mutableClassDefBy(originalMethod.definingClass)
            val mutableOriginal =
                requireExactlyOne(
                    label = "NewX mutable timeline module divider owner",
                    candidates = owner.methods.filter { method ->
                        method.name == originalMethod.name &&
                            method.returnType == originalMethod.returnType &&
                            method.parameterTypes.map(CharSequence::toString) ==
                            originalMethod.parameterTypes.map(CharSequence::toString)
                    },
                )
            val method =
                mutableOriginal.cloneMutable(
                    additionalRegisters = mutableOriginal.numberOfParameterRegisters + 2,
                )
            owner.methods.remove(mutableOriginal)
            owner.methods.add(method)

            // cloneMutable prepends parameter-preserving moves, shifting instruction indices.
            val callIndices =
                method.instructions.toList().timelineModuleDividerItemIndices { adapterType, discriminator ->
                    dividerLambdaCaseBlock(adapterType, discriminator)
                }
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
        category("NewX patches")

        val hidePostDividers =
            newXToggle(
                id = "newx.timeline.hide_post_dividers",
                category = Categories.TIMELINE,
                strings = settingStrings("piko_newx_hide_post_dividers"),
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
