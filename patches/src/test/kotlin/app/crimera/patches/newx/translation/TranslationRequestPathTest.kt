package app.crimera.patches.newx.translation

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.toInstruction
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MethodImplementationBuilder
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class TranslationRequestPathTest {
    private val string = "Ljava/lang/String;"
    private val objectType = "Ljava/lang/Object;"
    private val presenter = "Lcom/x/urt/items/post/translate/grok/Presenter;"
    private val repository = "Lcom/x/repositories/translation/Repository;"
    private val request = "Lcom/x/ai/grok/Request;"
    private val api = "Lcom/x/http/translation/Api;"
    private val flow = "Lkotlinx/coroutines/flow/Flow;"
    private val constructor = ImmutableMethodReference(request, "<init>", List(3) { string }, "V")

    @Test fun legacy12461ConstructsAndDispatchesTheTypedPostRequest() {
        assertTrue(isPostTranslationRequestHandler(direct(), constructor) { null })
    }

    @Test fun beta1247AndProd12481DelegateToTheTypedRepositoryBuilder() {
        val factory = builder()
        assertTrue(isPostTranslationRequestHandler(delegated(factory), constructor) {
            factory.takeIf { method -> method.toString() == it.toString() }
        })
    }

    @Test fun bioDeadPostLiteralWrongRequestAndWrongDispatchAreRejected() {
        for (shape in listOf("bio", "deadPost", "wrongType", "wrongDispatch", "branchClobber")) {
            assertFalse(isPostTranslationRequestHandler(direct(shape), constructor) { null }, shape)
            val factory = builder(shape)
            assertFalse(isPostTranslationRequestHandler(delegated(factory), constructor) { factory }, shape)
        }
    }

    @Test fun repositoryArgumentsMustReachIdAndLanguageWithoutSwapping() {
        val factory = builder("swapped")
        assertFalse(isPostTranslationRequestHandler(delegated(factory), constructor) { factory })
    }

    @Test fun unrelatedPackagesAndUnresolvedOrMismatchedHelpersAreRejected() {
        val factory = builder()
        assertFalse(isPostTranslationRequestHandler(delegated(factory, owner = "Lcom/x/profile/header/Presenter;"), constructor) { factory })
        assertFalse(isPostTranslationRequestHandler(delegated(factory), constructor) { null })
        assertFalse(isPostTranslationRequestHandler(delegated(factory), constructor) { direct() })
        assertFalse(isPostTranslationRequestHandler(factory, constructor) { null })
    }

    @Test fun duplicateRequestsRemainAmbiguous() {
        val factory = builder()
        assertFailsWith<PatchException> {
            isPostTranslationRequestHandler(delegated(factory, duplicate = true), constructor) { factory }
        }
    }

    @Test fun outerSwappedIdAndLanguageAreRejected() = rejectsOuter("swapped")
    @Test fun outerClobberedIdIsRejected() = rejectsOuter("clobberId")
    @Test fun outerClobberedLanguageIsRejected() = rejectsOuter("clobberLanguage")
    @Test fun outerAlternateLanguageProducerIsRejected() = rejectsOuter("otherLanguage")
    @Test fun outerWrongRepositoryReceiverIsRejected() = rejectsOuter("wrongReceiver")
    @Test fun outerRepositoryFieldMustBelongToPresenter() = rejectsOuter("wrongOwner")
    @Test fun outerRepositoryFieldMustBeReadFromPresenter() = rejectsOuter("foreignReceiver")
    @Test fun outerBypassedRepositoryLoadIsRejected() = rejectsOuter("bypassRepository")
    @Test fun outerBypassedLanguageProducerIsRejected() = rejectsOuter("bypassLanguage")
    @Test fun outerBranchClobberedIdIsRejected() = rejectsOuter("branchClobberId")
    @Test fun outerDeadDelegateCallIsRejected() = rejectsOuter("dead")

    @Test fun outerAliasesAndStaticPresenterKeepProvenArgumentRoles() {
        val factory = builder()
        for (shape in listOf("aliases", "branchAliases", "static")) {
            assertTrue(isPostTranslationRequestHandler(delegated(factory, shape = shape), constructor) { factory }, shape)
        }
    }

    private fun rejectsOuter(shape: String) {
        val factory = builder()
        assertFalse(isPostTranslationRequestHandler(delegated(factory, shape = shape), constructor) { factory }, shape)
    }

    private fun direct(shape: String = ""): Method {
        val body = MethodImplementationBuilder(12)
        body.add("const-string v2, \"en\"")
        emitRequest(body, shape, 9, 2)
        body.add("return-object v0")
        return method(presenter, "fetch", listOf(string, "Lkotlin/jvm/functions/Function1;", "Lkotlin/coroutines/Continuation;"),
            objectType, body)
    }

    private fun builder(shape: String = ""): Method {
        val body = MethodImplementationBuilder(6)
        emitRequest(body, shape, if (shape == "swapped") 5 else 4, if (shape == "swapped") 4 else 5)
        body.add("return-object v0")
        return method(repository, "post", listOf(string, string), flow, body)
    }

    private fun emitRequest(body: MethodImplementationBuilder, shape: String, id: Int, language: Int) {
        val ctor = if (shape == "wrongType") "Lfixture/OtherRequest;-><init>($string$string$string)V" else constructor.toString()
        body.add("new-instance v0, $request")
        body.add("const-string v1, \"POST\"")
        if (shape in listOf("bio", "deadPost")) body.add("const-string v1, \"BIO\"")
        if (shape == "branchClobber") {
            body.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 3, body.getLabel("construct")))
            body.add("const-string v1, \"BIO\"")
            body.addLabel("construct")
        }
        body.add("invoke-direct {v0, v$id, v1, v$language}, $ctor")
        // v3 carries an unrelated receiver in these fixtures; only the request argument is relevant.
        if (shape == "wrongDispatch") body.add("const/4 v0, 0x0")
        body.add("invoke-interface {v3, v0}, $api->translate($request)$flow")
        body.add("move-result-object v0")
    }

    private fun delegated(factory: Method, owner: String = presenter, duplicate: Boolean = false, shape: String = ""): Method {
        val body = MethodImplementationBuilder(12).apply {
            add("const-string v2, \"en\"")
            add("invoke-static {v2}, Ljava/util/Locale;->forLanguageTag(Ljava/lang/String;)Ljava/util/Locale;")
            add("move-result-object v2")
            if (shape == "bypassLanguage") addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 7, getLabel("languageReady")))
            add(if (shape == "otherLanguage")
                "invoke-virtual {v2}, Ljava/util/Locale;->getDisplayLanguage()Ljava/lang/String;"
                else "invoke-virtual {v2}, Ljava/util/Locale;->getLanguage()Ljava/lang/String;")
            add("move-result-object v1")
            addLabel("languageReady")
            if (shape == "bypassRepository") addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 7, getLabel("repositoryReady")))
            val fieldOwner = if (shape == "wrongOwner") "Lfixture/Other;" else owner
            val fieldReceiver = if (shape == "foreignReceiver") 7 else 8
            add("iget-object v0, v$fieldReceiver, $fieldOwner->repository:$repository")
            addLabel("repositoryReady")
            when (shape) {
                "clobberId" -> add("const-string v9, \"other-post\"")
                "clobberLanguage" -> add("const-string v1, \"other-language\"")
                "wrongReceiver" -> add("const/4 v0, 0x0")
                "branchClobberId" -> {
                    addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 7, getLabel("call")))
                    add("const-string v9, \"other-post\"")
                }
                "dead" -> addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("end")))
            }
            if (shape in listOf("aliases", "branchAliases")) {
                add("move-object v4, v0")
                add("move-object v6, v1")
                if (shape == "branchAliases") {
                    addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 7, getLabel("otherAlias")))
                    add("move-object v5, v9")
                    addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("call")))
                    addLabel("otherAlias")
                }
                add("move-object v5, v9")
            }
            addLabel("call")
            add(when (shape) {
                "swapped" -> "invoke-virtual {v0, v1, v9}, $factory"
                "aliases", "branchAliases" -> "invoke-virtual/range {v4 .. v6}, $factory"
                else -> "invoke-virtual {v0, v9, v1}, $factory"
            })
            add("move-result-object v0")
            if (duplicate) {
                add("iget-object v0, v8, $owner->repository:$repository")
                add("invoke-virtual {v0, v9, v1}, $factory")
                add("move-result-object v0")
            }
            addLabel("end")
            add("return-object v0")
        }
        return method(owner, "fetch", (if (shape == "static") listOf(owner) else emptyList()) +
            listOf(string, "Lkotlin/jvm/functions/Function1;", "Lkotlin/coroutines/Continuation;"),
            objectType, body, static = shape == "static")
    }

    private fun MethodImplementationBuilder.add(code: String) = addInstruction(code.toInstruction())
    private fun method(owner: String, name: String, parameters: List<String>, result: String, body: MethodImplementationBuilder, static: Boolean = false): Method =
        ImmutableMethod(owner, name, parameters.map { ImmutableMethodParameter(it, emptySet(), null) }, result,
            AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0), emptySet(), emptySet(), body.methodImplementation)
}
