package app.crimera.patches.newx.misc.inlineactions

import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.models.replaceBridge
import app.crimera.patches.newx.models.requireSingle
import app.crimera.patches.newx.models.resolveMutableMethodOwner
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.bytecode.Target
import app.crimera.bytecode.fieldReference
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val BRIDGE_DESCRIPTOR =
    "Lapp/morphe/extension/newx/misc/NewXInAppNotification;"
private const val BRIDGE_FACADE_FIELD =
    "$BRIDGE_DESCRIPTOR->facade:Ljava/lang/Object;"
private const val API_SCOPE = "Lcom/x/inappnotification/api/"
private const val IMPL_SCOPE = "Lcom/x/inappnotification/impl/"
private const val MODEL_SCOPE = "Lcom/x/models/"
private const val COROUTINE_SCOPE = "Lkotlinx/coroutines/"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val INT_DESCRIPTOR = "I"
private const val VOID_DESCRIPTOR = "V"
private const val SEND_HELPER = "send"
// Locals the bridge body reserves besides the constructor operands: the facade, the API receiver
// and the literal. The constructor operands themselves are sized from the resolved constructor.
private const val FIXED_LOCAL_REGISTER_COUNT = 3
// Leading parameters the body supplies explicitly: the message model.
private const val SUPPLIED_PARAMETER_COUNT = 1
private const val UNAVAILABLE_LABEL = "piko_newx_in_app_notification_unavailable"

private data class FacadeCandidate(
    val classDef: ClassDef,
    val constructors: List<Method>,
    val senders: List<Method>,
) {
    override fun toString(): String = classDef.type
}

private data class ResolvedNotificationRuntime(
    val facadeDescriptor: String,
    val facadeConstructor: MethodReference,
    val sender: MethodReference,
    val apiDescriptor: String,
    val apiConstructor: MethodReference,
    val literalDescriptor: String,
    val literalConstructor: MethodReference,
)

/**
 * Captures the native facade and fills the Object/String-only extension bridge with the
 * release-specific notification model calls.  The extension deliberately keeps the Toast
 * fallback, so a notification facade that is not ready at runtime cannot lose a status message.
 */
private object InAppNotificationApiModelFingerprint : Fingerprint(
    definingClass = API_SCOPE,
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    parameters = emptyList(),
    filters = listOf(
        string("InAppNotification(message="),
        string(", messageBoldRanges="),
        string(", priority="),
    ),
)

internal val newXInAppNotificationPatch =
    patch(default = false) {
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXExtensionPatch)

        execute {
            val runtime = resolveNotificationRuntime()
            patchFacadeConstructor(runtime)
            patchNotificationBridge(runtime)
        }
    }

private fun resolveNotificationRuntime(): ResolvedNotificationRuntime {
    val apiClass = InAppNotificationApiModelFingerprint.requireSingle("in-app notification API model").originalClassDef
    val apiConstructor = resolveApiConstructor(apiClass)
    val baseDescriptor = apiConstructor.parameterTypes[0].toString()

    val literalClass = Fingerprint(
        definingClass = MODEL_SCOPE,
        name = "toString",
        returnType = STRING_DESCRIPTOR,
        parameters = emptyList(),
        filters = listOf(string("Literal(text="), string(")")),
        custom = { _, classDef -> classDef.superclass == baseDescriptor },
    ).requireSingle("in-app notification Literal model").originalClassDef
    val literalConstructor = requireExactlyOne(
        "NewX in-app notification Literal(String) constructor in ${literalClass.type}",
        literalClass.methods.filter { method ->
            method.name == "<init>" &&
                method.returnType == VOID_DESCRIPTOR &&
                method.parameterTypes.map(CharSequence::toString) == listOf(STRING_DESCRIPTOR)
        },
    )

    val facade = resolveFacade(apiClass.type)
    val facadeConstructor = requireExactlyOne(
        "NewX in-app notification facade constructor in ${facade.classDef.type}",
        facade.constructors,
    )
    val sender = requireExactlyOne(
        "NewX in-app notification generic sender in ${facade.classDef.type}",
        facade.senders,
    )

    return ResolvedNotificationRuntime(
        facadeDescriptor = facade.classDef.type,
        facadeConstructor = facadeConstructor,
        sender = sender,
        apiDescriptor = apiClass.type,
        apiConstructor = apiConstructor,
        literalDescriptor = literalClass.type,
        literalConstructor = literalConstructor,
    )
}

/**
 * The model gains and loses optional API-typed fields between releases (12.32 added one before the
 * trailing String), so the arity is not part of the contract. The invariants are: a leading model
 * parameter, the API-typed pair, the List and second model parameter, any run of API-typed
 * parameters, then the trailing String and the Kotlin default mask.
 */
private fun isApiConstructorShape(parameters: List<String>): Boolean {
    if (parameters.size < 10) return false
    val last = parameters.lastIndex
    return parameters[0].startsWith(MODEL_SCOPE) &&
        parameters[1].startsWith(API_SCOPE) &&
        parameters[2].startsWith(API_SCOPE) &&
        parameters[3] == LIST_DESCRIPTOR &&
        parameters[4].startsWith(MODEL_SCOPE) &&
        (5 until last - 1).all { index -> parameters[index].startsWith(API_SCOPE) } &&
        parameters[last - 1] == STRING_DESCRIPTOR &&
        parameters[last] == INT_DESCRIPTOR
}

private fun resolveApiConstructor(apiClass: ClassDef): Method {
    val constructors = apiClass.methods.filter { method ->
        method.name == "<init>" &&
            method.returnType == VOID_DESCRIPTOR &&
            isApiConstructorShape(method.parameterTypes.map(CharSequence::toString))
    }
    return requireExactlyOne(
        "NewX in-app notification API default-mask constructor in ${apiClass.type}",
        constructors,
    )
}

private fun resolveFacade(apiDescriptor: String): FacadeCandidate {
    val candidates = mutableListOf<FacadeCandidate>()
    classDefForEach { classDef ->
        if (!classDef.type.startsWith(IMPL_SCOPE)) return@classDefForEach

        val constructors = classDef.methods.filter { method ->
            val parameters = method.parameterTypes.map(CharSequence::toString)
            method.name == "<init>" &&
                method.returnType == VOID_DESCRIPTOR &&
                parameters.size == 2 &&
                parameters[0].startsWith(API_SCOPE) &&
                parameters[1].startsWith(COROUTINE_SCOPE) &&
                classDef.fields.count { field ->
                    !AccessFlags.STATIC.isSet(field.accessFlags) && field.type == parameters[0]
                } == 1 &&
                classDef.fields.count { field ->
                    !AccessFlags.STATIC.isSet(field.accessFlags) && field.type == parameters[1]
                } == 1
        }
        val senders = classDef.methods.filter { method ->
            val parameters = method.parameterTypes.map(CharSequence::toString)
            AccessFlags.PUBLIC.isSet(method.accessFlags) &&
                AccessFlags.STATIC.isSet(method.accessFlags) &&
                method.returnType == VOID_DESCRIPTOR &&
                parameters == listOf(classDef.type, apiDescriptor)
        }
        if (constructors.isNotEmpty() && senders.isNotEmpty()) {
            candidates += FacadeCandidate(classDef, constructors, senders)
        }
    }

    return requireExactlyOne("NewX in-app notification facade", candidates)
}

private fun patchFacadeConstructor(runtime: ResolvedNotificationRuntime) {
    val (_, constructor) = runtime.facadeConstructor.resolveMutableMethodOwner(
        "NewX in-app notification mutable facade constructor",
    )
    val exitIndex = requireExactlyOne(
        "NewX in-app notification facade constructor return",
        constructor.instructions.mapIndexedNotNull { index, instruction ->
            index.takeIf { instruction.opcode == Opcode.RETURN_VOID }
        },
    )
    constructor.insertHook(
        index = exitIndex,
        relocateBranchTargets = false,
    ) {
        invokeStatic(
            methodReference("$BRIDGE_DESCRIPTOR->capture($OBJECT_DESCRIPTOR)V"),
            constructor.p0Register,
        )
    }
}

private fun patchNotificationBridge(runtime: ResolvedNotificationRuntime) {
    val localCount = FIXED_LOCAL_REGISTER_COUNT + runtime.apiConstructor.parameterTypes.size
    mutableClassDefBy(BRIDGE_DESCRIPTOR).replaceBridge(
        name = SEND_HELPER,
        parameters = STRING_DESCRIPTOR,
        returnType = "Z",
        minLocals = localCount,
    ) { helper ->
        val messageRegister = helper.p0Register
        sget(0, fieldReference(BRIDGE_FACADE_FIELD))
        ifEqz(0, Target.Local(UNAVAILABLE_LABEL))
        checkCast(0, runtime.facadeDescriptor)
        newInstance(1, runtime.apiDescriptor)
        newInstance(2, runtime.literalDescriptor)
        invokeDirect(runtime.literalConstructor, 2, messageRegister)
        // Parameter 0 is the literal; the middle parameters stay null and the trailing int is the
        // Kotlin default mask. Registers follow the resolved arity: receiver v1, parameters v2..v(n+1).
        val parameterCount = runtime.apiConstructor.parameterTypes.size
        val maskRegister = parameterCount + 1
        (SUPPLIED_PARAMETER_COUNT + 2 until maskRegister).forEach { register -> constInt(register, 0) }
        // Every parameter after the message defaults: one bit per real parameter, past the message bit.
        constInt(maskRegister, (1 shl parameterCount) - 2)
        invokeDirect(runtime.apiConstructor, 1, *IntArray(parameterCount) { index -> index + 2 })
        invokeStatic(runtime.sender, 0, 1)
        constInt(0, 1)
        returnValue(0)

        label(UNAVAILABLE_LABEL)
        constInt(0, 0)
        returnValue(0)
    }
}
