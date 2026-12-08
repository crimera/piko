package app.crimera.patches.newx.misc.featureflags

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.Groups
import app.crimera.patches.settings.action
import app.crimera.patches.settings.customScreen
import app.crimera.patches.settings.group
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXTENSION_PACKAGE
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.misc.inlineactions.provesParameterValue
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstructions
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.cloneParameters
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val STRING_TYPE = "Ljava/lang/String;"
private const val LIST_TYPE = "Ljava/util/List;"
private const val OBJECT_TYPE = "Ljava/lang/Object;"
private const val FEATURE_SWITCH_STORE_DESCRIPTOR =
    "$EXTENSION_PACKAGE/featureswitches/FeatureSwitchStore;"
private const val FEATURE_SWITCH_IMPORT_EXPORT_DESCRIPTOR =
    "$EXTENSION_PACKAGE/featureswitches/FeatureSwitchImportExport"

private const val FEATURE_SWITCHES_SCOPE = "Lcom/x/featureswitches/"

// The repository owner and accessor names are obfuscated; resolve the server-backed contract.
private object NewXFeatureSwitchRepositoryFingerprint : Fingerprint(
    definingClass = FEATURE_SWITCHES_SCOPE,
    name = "getBoolean",
    parameters = listOf(STRING_TYPE, "Z"),
    returnType = "Z",
    custom = { method, classDef ->
        AccessFlags.PUBLIC.isSet(method.accessFlags) &&
            !AccessFlags.STATIC.isSet(method.accessFlags) &&
            !AccessFlags.INTERFACE.isSet(classDef.accessFlags) &&
            !AccessFlags.ABSTRACT.isSet(classDef.accessFlags) &&
            requireAtMostOne(
                label = "private NewX server-backed feature-switch lookup in ${classDef.type}",
                candidates = classDef.methods.privateServerLookupMethods(),
            )?.let { lookup ->
                method.hasFeatureSwitchLookup(expectedMode = true, lookupMethod = lookup)
            } == true
    },
)

private data class FeatureSwitchRepositoryResolution(
    val descriptor: String,
    val accessors: List<FeatureSwitchAccessor>,
    val lookupMethod: Method?,
)

internal data class FeatureSwitchAccessor(
    val typeName: String,
    val parameterTypes: List<String>,
    val returnType: String,
    val extensionMethod: String,
) {
    val returnOpcode =
        when {
            returnType == "J" || returnType == "D" -> Opcode.RETURN_WIDE
            returnType.startsWith("L") -> Opcode.RETURN_OBJECT
            else -> Opcode.RETURN
        }
    val moveResultOpcode =
        when {
            returnOpcode == Opcode.RETURN_WIDE -> "move-result-wide"
            returnOpcode == Opcode.RETURN_OBJECT -> "move-result-object"
            else -> "move-result"
        }
}

private val FEATURE_SWITCH_ACCESSORS =
    listOf(
        FeatureSwitchAccessor(
            "Boolean",
            listOf(STRING_TYPE, "Z"),
            "Z",
            "resolveBoolean",
        ),
        FeatureSwitchAccessor(
            "Float",
            listOf(STRING_TYPE, "F"),
            "F",
            "resolveFloat",
        ),
        FeatureSwitchAccessor(
            "Int",
            listOf(STRING_TYPE, "I"),
            "I",
            "resolveInt",
        ),
        FeatureSwitchAccessor(
            "Long",
            listOf(STRING_TYPE, "J"),
            "J",
            "resolveLong",
        ),
        FeatureSwitchAccessor(
            "Double",
            listOf(STRING_TYPE, "D"),
            "D",
            "resolveDouble",
        ),
        FeatureSwitchAccessor(
            "String",
            listOf(STRING_TYPE, STRING_TYPE),
            STRING_TYPE,
            "resolveString",
        ),
        FeatureSwitchAccessor(
            "List",
            listOf(STRING_TYPE),
            LIST_TYPE,
            "resolveList",
        ),
    )

@Suppress("unused")
val featureFlagPatch =
    patch(
        name = "NewX: Feature switch overrides",
        description = "Adds searchable, typed NewX feature switch overrides.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(newXExtensionPatch)

        newXSettings {
            category(Categories.ADVANCED) {
                group(Groups.FEATURE_SWITCHES) {
                    customScreen(
                        id = "newx.advanced.feature_switches.manage",
                        strings = settingStrings("piko_newx_feature_switch_manage"),
                        order = 100,
                        fragmentClassDescriptor =
                            "Lapp/morphe/extension/newx/featureswitches/FeatureSwitchFragment;",
                    )
                    action(
                        id = "newx.advanced.feature_switches.import",
                        strings = settingStrings("piko_newx_feature_switch_import"),
                        order = 200,
                        handlerClassDescriptor =
                            "$FEATURE_SWITCH_IMPORT_EXPORT_DESCRIPTOR\$ImportAction;",
                    )
                    action(
                        id = "newx.advanced.feature_switches.export",
                        strings = settingStrings("piko_newx_feature_switch_export"),
                        order = 300,
                        handlerClassDescriptor =
                            "$FEATURE_SWITCH_IMPORT_EXPORT_DESCRIPTOR\$ExportAction;",
                    )
                }
            }
        }

        execute {
            val repositoryClass = requireExactlyOne(
                label = "NewX feature-switch repository in $FEATURE_SWITCHES_SCOPE",
                candidates = NewXFeatureSwitchRepositoryFingerprint.scopedMatchAllOrNull().orEmpty(),
                describe = { it.originalClassDef.type },
            ).originalClassDef
            val lookupMethod = requireExactlyOne(
                label = "private NewX server-backed feature-switch lookup in ${repositoryClass.type}",
                candidates = repositoryClass.methods.privateServerLookupMethods(),
            )
            val repositoryResolution = FeatureSwitchRepositoryResolution(
                descriptor = repositoryClass.type,
                accessors = FEATURE_SWITCH_ACCESSORS,
                lookupMethod = lookupMethod,
            )
            val repository = mutableClassDefBy(repositoryResolution.descriptor)
            repositoryResolution.accessors.forEach { accessor ->
                val matches = resolveAccessorMethods(
                    methods = repository.methods,
                    accessor = accessor,
                    lookupMethod = repositoryResolution.lookupMethod,
                )
                matches.forEach { it.cloneParameters().hookReturns(accessor) }
            }
        }
    }

internal fun resolveAccessorMethods(
    methods: Collection<MutableMethod>,
    accessor: FeatureSwitchAccessor,
    lookupMethod: Method?,
): List<MutableMethod> {
    val serverMatch = requireExactlyOne(
        label = "NewX ${accessor.typeName.lowercase()} server-backed feature-switch accessor",
        candidates = methods.matching(accessor = accessor, expectedMode = true, lookupMethod = lookupMethod),
    )
    val peekMatch = requireAtMostOne(
        label = "NewX ${accessor.typeName.lowercase()} local peek feature-switch accessor",
        candidates = methods.matching(accessor = accessor, expectedMode = false, lookupMethod = lookupMethod),
    )
    return listOfNotNull(serverMatch, peekMatch)
}

private fun Collection<MutableMethod>.matching(
    accessor: FeatureSwitchAccessor,
    expectedMode: Boolean,
    lookupMethod: Method?,
) = filter { method ->
    AccessFlags.PUBLIC.isSet(method.accessFlags) &&
        !AccessFlags.STATIC.isSet(method.accessFlags) &&
        method.parameterTypes.map(CharSequence::toString) == accessor.parameterTypes &&
        method.returnType == accessor.returnType &&
        method.hasFeatureSwitchLookup(expectedMode = expectedMode, lookupMethod = lookupMethod)
}

/**
 * Repository accessors have unstable names, but retain the typed call to the repository's private
 * feature-value lookup on `(this, key)`. The narrow literal reaching the mode argument on every path
 * distinguishes the server-backed path (`1`) from the local peek path (`0`); it need not be adjacent
 * to the call.
 */
private fun Method.hasFeatureSwitchLookup(
    expectedMode: Boolean?,
    lookupMethod: Method?,
): Boolean {
    val methodInstructions = implementation?.instructions?.toList().orEmpty()
    val lookupCalls = methodInstructions.mapIndexedNotNull { index, instruction ->
        if (
            instruction.opcode !in
                setOf(
                    Opcode.INVOKE_DIRECT,
                    Opcode.INVOKE_DIRECT_RANGE,
                    Opcode.INVOKE_VIRTUAL,
                    Opcode.INVOKE_VIRTUAL_RANGE,
                )
        ) {
            return@mapIndexedNotNull null
        }
        val reference = instruction.getReference<MethodReference>() ?: return@mapIndexedNotNull null
        if (reference.parameterTypes.map(CharSequence::toString) != listOf(STRING_TYPE, "Z") ||
            reference.returnType != OBJECT_TYPE ||
            (lookupMethod != null && !reference.matches(lookupMethod))
        ) {
            return@mapIndexedNotNull null
        }

        val arguments = instruction.registersUsed
        if (arguments.size != 3 ||
            !provesParameterValue(index, arguments[0], p0Register) ||
            !provesParameterValue(index, arguments[1], p0Register + 1)
        ) {
            return@mapIndexedNotNull null
        }
        val mode = modeLiteralReaching(methodInstructions, index, arguments[2])
            ?: return@mapIndexedNotNull null
        if (expectedMode != null && mode != if (expectedMode) 1 else 0) {
            return@mapIndexedNotNull null
        }
        if (methodInstructions.getOrNull(index + 1)?.opcode != Opcode.MOVE_RESULT_OBJECT) {
            return@mapIndexedNotNull null
        }
        reference
    }
    return lookupCalls.size == 1
}

/**
 * The `0`/`1` literal that every path delivers into [register] at [targetIndex], possibly through
 * register moves, or null when no single literal value is proven. Writes of the same literal into
 * the same register are one value, so a literal re-materialized on each branch still proves.
 */
private fun Method.modeLiteralReaching(
    methodInstructions: List<Instruction>,
    targetIndex: Int,
    register: Int,
): Int? {
    val literalWrites = methodInstructions.withIndex()
        .filter { (_, instruction) ->
            instruction.opcode in MODE_LITERAL_OPCODES &&
                (instruction as NarrowLiteralInstruction).narrowLiteral in 0..1
        }
        .groupBy(
            { (_, instruction) ->
                (instruction as OneRegisterInstruction).registerA to
                    (instruction as NarrowLiteralInstruction).narrowLiteral
            },
            { it.index },
        )
    return literalWrites.entries
        .filter { (source, sourceIndices) ->
            provesValueFromInstructions(sourceIndices, source.first, targetIndex, register)
        }
        .map { (source, _) -> source.second }
        .distinct()
        .singleOrNull()
}

private val MODE_LITERAL_OPCODES = setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST)

private fun Iterable<Method>.privateServerLookupMethods(): List<Method> = filter { method ->
    AccessFlags.PRIVATE.isSet(method.accessFlags) &&
        !AccessFlags.STATIC.isSet(method.accessFlags) &&
        method.parameterTypes.map(CharSequence::toString) == listOf(STRING_TYPE, "Z") &&
        method.returnType == OBJECT_TYPE &&
        method.implementation != null
}

private fun MethodReference.matches(method: Method): Boolean =
    definingClass == method.definingClass &&
        name == method.name &&
        returnType == method.returnType &&
        parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)

private fun MutableMethod.hookReturns(accessor: FeatureSwitchAccessor) {
    val returnIndices =
        instructions.indices.filter { instructions[it].opcode == accessor.returnOpcode }.asReversed()
    if (returnIndices.isEmpty()) {
        throw PatchException(
            "No ${accessor.returnOpcode} found in NewX ${accessor.typeName.lowercase()} accessor: $this",
        )
    }

    val keyRegister = p0Register + 1
    returnIndices.forEach { returnIndex ->
        val valueRegister = getInstruction<OneRegisterInstruction>(returnIndex).registerA
        val lastValueRegister =
            valueRegister + if (accessor.returnOpcode == Opcode.RETURN_WIDE) 1 else 0
        if (keyRegister > 15 || lastValueRegister > 15) {
            throw PatchException(
                "NewX ${accessor.typeName.lowercase()} accessor uses registers outside " +
                    "the invoke-static 35c range: key=v$keyRegister, value=v$valueRegister",
            )
        }
        val valueArgument =
            if (accessor.returnOpcode == Opcode.RETURN_WIDE) {
                "v$valueRegister, v${valueRegister + 1}"
            } else {
                "v$valueRegister"
            }
        addInstructionsAtControlFlowLabel(
            returnIndex,
            """
                invoke-static {p1, $valueArgument}, $FEATURE_SWITCH_STORE_DESCRIPTOR->${accessor.extensionMethod}(Ljava/lang/String;${accessor.returnType})${accessor.returnType}
                ${accessor.moveResultOpcode} v$valueRegister
            """.trimIndent(),
        )
    }
}
