package app.crimera.patches.newx.misc.navbar

import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** Drawer resolution can run after navbar emission; trace through only our proven icon wrapper. */
internal fun resolveNavBarIconUse(method: Method, rendererIndex: Int, iconRegister: Int): Pair<Int, Int> {
    val code = method.implementation?.instructions?.toList().orEmpty()
    val wrappers = code.indices.filter { index ->
        code[index].opcode in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE) &&
            code[index].getReference<MethodReference>()?.toString() ==
                "Lapp/morphe/extension/newx/misc/NavBarReplacement;->overrideIcon(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"
    }
    if (wrappers.isEmpty()) return rendererIndex to iconRegister
    return requireExactlyOne("NewX original icon before replacement", wrappers.mapNotNull { index ->
        val result = code.getOrNull(index + 1) as? OneRegisterInstruction ?: return@mapNotNull null
        val arguments = code[index].registersUsed
        if (arguments.size != 2 || result.opcode != Opcode.MOVE_RESULT_OBJECT ||
            !method.provesValueFromInstruction(index + 1, result.registerA, rendererIndex, iconRegister)
        ) return@mapNotNull null
        index to arguments[1]
    })
}
