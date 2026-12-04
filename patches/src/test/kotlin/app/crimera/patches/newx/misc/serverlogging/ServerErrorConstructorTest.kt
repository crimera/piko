package app.crimera.patches.newx.misc.serverlogging

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.toInstruction
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.MethodImplementationBuilder
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ServerErrorConstructorTest {
    private val string = "Ljava/lang/String;"
    private val integer = "Ljava/lang/Integer;"
    private val long = "Ljava/lang/Long;"
    private val oldParameters = listOf("I", integer, string, string)
    private val newParameters = listOf("I", string, string, integer, long)

    private fun constructor(parameters: List<String>, owner: String = "HttpException"): ImmutableMethod {
        val type = "Lcom/x/repositories/errors/$owner;"
        val body = MethodImplementationBuilder(parameters.size + 1).apply {
            // Real canonical bodies store each incoming parameter in the error object; the
            // implementation-only fixture does not encode obfuscated field names as a contract.
            val message = parameters.indexOf(string) + 1
            addInstruction("invoke-direct {v0, v$message}, Ljava/lang/Exception;-><init>(Ljava/lang/String;)V".toInstruction())
            parameters.forEachIndexed { index, parameter ->
                val opcode = if (parameter == "I") "iput" else "iput-object"
                addInstruction("$opcode v${index + 1}, v0, $type->field$index:$parameter".toInstruction())
            }
            addInstruction("return-void".toInstruction())
        }
        return ImmutableMethod(type, "<init>", parameters.map { ImmutableMethodParameter(it, emptySet(), null) },
            "V", AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value, emptySet(), emptySet(), body.methodImplementation)
    }

    @Test
    fun `12_46 canonical HttpException constructor remains selected`() {
        val old = constructor(oldParameters)
        assertEquals(old, resolveServerErrorConstructor("HttpException", listOf(old)))
    }

    @Test
    fun `12_47 and 12_48 rate limit reset constructor wins over short overload`() {
        val canonical = constructor(newParameters)
        val short = constructor(listOf("I", string))
        assertEquals(canonical, resolveServerErrorConstructor("HttpException", listOf(short, canonical)))
        assertEquals(canonical, resolveServerErrorConstructor("HttpException", listOf(canonical, short)))
    }

    @Test
    fun `two supported canonical ABIs fail instead of silently choosing one`() {
        assertFailsWith<PatchException> {
            resolveServerErrorConstructor("HttpException", listOf(constructor(oldParameters), constructor(newParameters)))
        }
    }

    @Test
    fun `short only unknown tuple and duplicate signatures remain failures`() {
        val old = constructor(oldParameters)
        for (methods in listOf(listOf(constructor(listOf("I", string))),
            listOf(constructor(newParameters + "Z")), listOf(old, old))) {
            assertFailsWith<PatchException> { resolveServerErrorConstructor("HttpException", methods) }
        }
    }

    @Test
    fun `XErrors constructor contract is unchanged`() {
        val errors = constructor(listOf("Ljava/util/List;", string), "XErrors")
        assertEquals(errors, resolveServerErrorConstructor("XErrors", listOf(errors)))
    }
}
