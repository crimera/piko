package app.crimera.patches.newx.misc.dynamiccolor

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.classDefByOrNull
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

private const val COMPOSER_DESCRIPTOR = "Landroidx/compose/runtime/Composer;"

/**
 * Finds the semantic Compose palette provider by its lazy cache reads (three through 12.50, two
 * since 12.52 dropped the DIM variant). Horizon is the app default and its own singleton; Grok
 * ships another provider of the same shape that is not.
 * Cache, palette, and factory descriptors are deliberately resolved from the match.
 */
internal object HorizonThemePaletteProviderFingerprint : Fingerprint(
    returnType = "L",
    custom = { _, classDef -> classDef.staticFields.any { it.type == classDef.type } },
    parameters = listOf("L", COMPOSER_DESCRIPTOR),
    filters = listOf(
        methodCall(smali = "Ljava/lang/Enum;->ordinal()I"),
        opcode(Opcode.MOVE_RESULT),
        opcode(Opcode.AGET),
        opcode(Opcode.SGET_OBJECT),
        opcode(Opcode.INVOKE_VIRTUAL),
        opcode(Opcode.MOVE_RESULT_OBJECT),
        opcode(Opcode.CHECK_CAST),
        opcode(Opcode.SGET_OBJECT),
        opcode(Opcode.INVOKE_VIRTUAL),
        opcode(Opcode.MOVE_RESULT_OBJECT),
        opcode(Opcode.CHECK_CAST),
    ),
)

/**
 * Finds the full NewX color-scale provider. Through 12.50 DIM and LIGHTS_OUT intentionally share
 * one cached dark palette, so the first lazy cache is read twice before the standard cache; 12.52
 * dropped DIM and reads each cache once. Only the common prefix is matched.
 */
internal object NewXDynamicColorPaletteProviderFingerprint : Fingerprint(
    parameters = listOf("L", COMPOSER_DESCRIPTOR),
    // The scale is an interface with one implementation per theme; Grok's provider is no singleton.
    custom = { method, classDef ->
        classDef.staticFields.any { it.type == classDef.type } &&
            classDefByOrNull(method.returnType)?.let { AccessFlags.INTERFACE.isSet(it.accessFlags) } == true
    },
    filters = listOf(
        methodCall(smali = "Ljava/lang/Enum;->ordinal()I"),
        opcode(Opcode.MOVE_RESULT),
        opcode(Opcode.AGET),
        opcode(Opcode.SGET_OBJECT),
        opcode(Opcode.INVOKE_VIRTUAL),
        opcode(Opcode.MOVE_RESULT_OBJECT),
        opcode(Opcode.CHECK_CAST),
    ),
)
