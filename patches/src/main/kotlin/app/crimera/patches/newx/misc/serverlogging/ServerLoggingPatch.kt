package app.crimera.patches.newx.misc.serverlogging

import app.crimera.patches.newx.misc.inlineactions.findLiveParameterRegister
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.Groups
import app.crimera.patches.settings.action
import app.crimera.patches.settings.group
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXTENSION_PACKAGE
import app.crimera.patches.common.requireExactlyOne
import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val ERROR_PACKAGE = "Lcom/x/repositories/errors/"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val POST_FAILURE_FIELD_NAME = "POST_FAILURE"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val THROWABLE_DESCRIPTOR = "Ljava/lang/Throwable;"
private const val SERVER_ERROR_HANDLER_DESCRIPTOR =
    "$EXTENSION_PACKAGE/settings/ServerLogExportAction;"
private const val LOGGER_DESCRIPTOR = "$EXTENSION_PACKAGE/settings/NewXLogger;"

private object UploadV2SubmitFailureFingerprint : Fingerprint(
    returnType = "V",
    isStatic = false,
    parameters = listOf("L", THROWABLE_DESCRIPTOR),
    filters = listOf(
        string("validated_network"),
        fieldAccess(opcode = Opcode.SGET_OBJECT, name = "SUBMIT"),
        fieldAccess(opcode = Opcode.SGET_OBJECT, name = "FAILURE"),
        fieldAccess(opcode = Opcode.SGET_OBJECT, name = POST_FAILURE_FIELD_NAME),
    ),
    custom = { method, _ ->
        method.parameterTypes.firstOrNull()?.toString()?.startsWith("Lcom/x/models/drafts/") == true
    },
)

private const val EXCEPTION_DESCRIPTOR = "Ljava/lang/Exception;"

private data class ServerErrorConstructor(
    val className: String,
    val marker: String,
)

private val SERVER_ERROR_CONSTRUCTORS = listOf(
    ServerErrorConstructor(
        className = "XErrors",
        marker = "XErrors(errors=",
    ),
    ServerErrorConstructor(
        className = "HttpException",
        marker = "HttpException(code=",
    ),
)

@Suppress("unused")
val newXServerLoggingPatch =
    patch(
        name = "NewX: Server error logging",
        description = "Captures parsed NewX server errors in memory and exports them on demand.",
        default = false,
    ) {
        unsupportedOnMount(default = false)
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXExtensionPatch)

        newXSettings {
            category(Categories.ADVANCED) {
                group(Groups.DEBUG_TOOLS) {
                    toggle(
                        id = "newx.advanced.debug_tools.server_logging",
                        strings = settingStrings("piko_newx_server_logging_title", summary = "piko_newx_server_logging_summary"),
                        order = 150,
                        defaultValue = true,
                    )
                    action(
                        id = "newx.advanced.debug_tools.save_server_logs",
                        strings = settingStrings("piko_newx_save_server_logs_title", summary = "piko_newx_save_server_logs_summary"),
                        order = 200,
                        handlerClassDescriptor = SERVER_ERROR_HANDLER_DESCRIPTOR,
                    )
                }
            }
        }

        execute {
            patchServerErrorConstructors()
            patchSubmitFailureHandler()
        }
    }

private fun patchServerErrorConstructors() {
    SERVER_ERROR_CONSTRUCTORS.forEach { target ->
        val classDescriptor = "$ERROR_PACKAGE${target.className};"
        val errorClass = mutableClassDefBy(classDescriptor)
        if (errorClass.superclass != EXCEPTION_DESCRIPTOR) {
            throw PatchException(
                "NewX ${target.className} is not an Exception: ${errorClass.superclass}",
            )
        }

        val constructor =
            requireExactlyOne(
                label = "NewX ${target.className} primary constructor",
                candidates =
                    errorClass.methods.filter { method ->
                        method.name == "<init>" &&
                            !AccessFlags.SYNTHETIC.isSet(method.accessFlags) &&
                            method.implementation?.instructions?.none { instruction ->
                                instruction.opcode in setOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE) &&
                                    instruction.getReference<MethodReference>()?.let { ref ->
                                        ref.definingClass == classDescriptor && ref.name == "<init>"
                                    } == true
                            } == true
                    },
            )

        val toStringMethod =
            requireExactlyOne(
                label = "NewX ${target.className} toString method",
                candidates =
                    errorClass.methods.filter { method ->
                        method.name == "toString" &&
                            method.parameterTypes.isEmpty() &&
                            method.returnType == STRING_DESCRIPTOR
                    },
            )
        val toStringImplementation = toStringMethod.implementation
            ?: throw PatchException("NewX ${target.className} toString has no implementation")
        val markerFound = toStringImplementation.instructions.any { instruction ->
            instruction.opcode == Opcode.CONST_STRING &&
                instruction.getReference<StringReference>()?.string == target.marker
        }
        if (!markerFound) {
            throw PatchException(
                "NewX ${target.className} toString marker was not found: ${target.marker}",
            )
        }

        val implementation = constructor.implementation
            ?: throw PatchException("NewX ${target.className} constructor has no implementation")
        val returnIndex = requireExactlyOne(
            "return in NewX ${target.className} constructor",
            implementation.instructions.mapIndexedNotNull { index, instruction ->
                index.takeIf { instruction.opcode == Opcode.RETURN_VOID }
            },
        )

        val errorRegister = constructor.findLiveParameterRegister(returnIndex, constructor.p0Register)
            ?: throw PatchException("NewX ${target.className} is not live at its constructor return: $constructor")
        // `insertHook` emits `invoke-static/range` itself when the
        // receiver does not fit the four-bit operand of `invoke-static`.
        constructor.insertHook(returnIndex, relocateBranchTargets = false) {
            invokeStatic(
                methodReference("$LOGGER_DESCRIPTOR->captureServerError($THROWABLE_DESCRIPTOR)V"),
                errorRegister,
            )
        }
    }
}

private fun patchSubmitFailureHandler() {
    val match =
        requireExactlyOne(
            label = "NewX upload v2 submit failure handler",
            candidates = UploadV2SubmitFailureFingerprint.matchAllOrNull().orEmpty(),
        )
    val method = match.method
    val throwableRegister = method.p0Register + 2
    method.insertHook(0, relocateBranchTargets = false) {
        val operationRegister = scratchRegister(RegisterLimit.FOUR_BIT)
        val capturedThrowable =
            if (throwableRegister in 0..15) {
                throwableRegister
            } else {
                scratchRegister(RegisterLimit.FOUR_BIT).also {
                    move(it, throwableRegister, THROWABLE_DESCRIPTOR)
                }
            }
        constString(operationRegister, "SUBMIT")
        invokeStatic(
            methodReference(
                "$LOGGER_DESCRIPTOR->captureSubmitFailure(${THROWABLE_DESCRIPTOR}$OBJECT_DESCRIPTOR)V",
            ),
            capturedThrowable,
            operationRegister,
        )
    }
}
