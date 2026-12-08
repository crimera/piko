package app.crimera.patches.newx.misc.withheld

import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.Groups
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXTENSION_PACKAGE
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.action
import app.crimera.patches.settings.group
import app.crimera.patches.settings.input
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.newInstance
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.returnEarly
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val OKHTTP_BUILDER_DESCRIPTOR = "Lokhttp3/OkHttpClient\$Builder;"
private const val WITHHELD_BYPASS_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/WithheldBypass;"
private const val RELAY_URL_VALIDATOR_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/WithheldRelayUrlValidator;"
private const val PROXY_URL_VALIDATOR_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/WithheldProxyUrlValidator;"
private const val TUTORIAL_ACTION_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/WithheldTutorialAction;"
private const val DEFAULT_RELAY_URL = "https://x-relay-withheld.mr-ahmad-96.workers.dev"

private const val URL_DESCRIPTOR = "Ljava/net/URL;"
private const val URL_CONNECTION_DESCRIPTOR = "Ljava/net/URLConnection;"
private const val CONFIGURE_BUILDER_METHOD =
    "$WITHHELD_BYPASS_DESCRIPTOR->configureBuilder($OKHTTP_BUILDER_DESCRIPTOR)V"
private const val OPEN_MEDIA_CONNECTION_METHOD =
    "$WITHHELD_BYPASS_DESCRIPTOR->openMediaConnection($URL_DESCRIPTOR)$URL_CONNECTION_DESCRIPTOR"
private const val FILTER_WITHHELD_SCOPE_METHOD =
    "$WITHHELD_BYPASS_DESCRIPTOR->filterWithheldScope($STRING_DESCRIPTOR)$STRING_DESCRIPTOR"
private const val FILTER_WITHHELD_COUNTRIES_METHOD =
    "$WITHHELD_BYPASS_DESCRIPTOR->filterWithheldCountries($LIST_DESCRIPTOR)$LIST_DESCRIPTOR"

private object OkHttpBuilderBuildFingerprint : Fingerprint(
    definingClass = OKHTTP_BUILDER_DESCRIPTOR,
    name = "build",
    returnType = "Lokhttp3/OkHttpClient;",
    parameters = emptyList(),
)

private object Media3HttpOpenConnectionFingerprint : Fingerprint(
    definingClass = "Landroidx/media3/datasource/",
    returnType = "Ljava/net/HttpURLConnection;",
    filters = listOf(
        methodCall(
            definingClass = URL_DESCRIPTOR,
            name = "openConnection",
            parameters = emptyList(),
            returnType = URL_CONNECTION_DESCRIPTOR,
        ),
    ),
)

private object WithheldFragmentAdapterFingerprint : Fingerprint(
    definingClass = "Lcom/x/android/core/fragment/",
    returnType = "Ljava/lang/Object;",
    filters = listOf(
        string("withheld_scope"),
        string("withheld_in_countries"),
        newInstance("Lcom/x/android/core/fragment/"),
    ),
)

private object TwitterUserWithheldCountriesFingerprint : Fingerprint(
    definingClass = "Lcom/x/thrift/onboarding/task/service/flows/subtasks/thriftjava/TwitterUser;",
    name = "getWithheldInCountries",
    parameters = emptyList(),
)

/**
 * Unblocks country-withheld posts and profiles in NewX via fallback resolution, an optional
 * serverless API relay, or an optional per-app SOCKS5/HTTP proxy, and clears local withheld flags.
 */
@Suppress("unused")
val newXBypassWithheldPatch =
    patch(
        name = "NewX: Bypass withheld restrictions",
        description =
            "Unblocks country-withheld posts, replies, profiles, searches, media, and Spaces via fallback API, " +
                "optional serverless API relay, or per-app proxy without a system VPN. " +
                "Setup guide: https://github.com/crimera/piko/blob/dev/docs/withheld_bypass_relay.md",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(newXExtensionPatch)

        val relayUrl by stringOption(
            key = "relayUrl",
            default = DEFAULT_RELAY_URL,
            title = "API relay URL (default: US Cloudflare Worker)",
            description =
                "Pre-configured US-pinned Cloudflare Worker URL, or replace with your own Cloudflare Workers, " +
                    "Deno Deploy, or AWS Lambda URL (clear to disable). Setup guide: " +
                    "https://github.com/crimera/piko/blob/dev/docs/withheld_bypass_relay.md",
        ) {
            val trimmed = it?.trim().orEmpty()
            trimmed.isEmpty() || trimmed.startsWith("http://") || trimmed.startsWith("https://")
        }

        val selectiveRelay by booleanOption(
            key = "selectiveRelay",
            default = true,
            title = "Selective on-demand relay",
            description =
                "Routes normal traffic directly and only uses your relay for withheld content or blocked " +
                    "Spaces (~95% fewer relay requests).",
        )

        newXSettings {
            category(Categories.CONTENT) {
                group(Groups.WITHHELD_BYPASS) {
                    toggle(
                        id = "newx.content.withheld_bypass.enabled",
                        strings = settingStrings("piko_newx_withheld_bypass_enabled"),
                        order = 100,
                        defaultValue = true,
                    )
                    action(
                        id = "newx.content.withheld_bypass.tutorial",
                        strings = settingStrings("piko_newx_withheld_tutorial"),
                        order = 150,
                        handlerClassDescriptor = TUTORIAL_ACTION_DESCRIPTOR,
                    )
                    input(
                        id = "newx.content.withheld_bypass.relay_url",
                        strings = settingStrings("piko_newx_withheld_relay_url"),
                        order = 200,
                        defaultValue = DEFAULT_RELAY_URL,
                        rebootApp = true,
                        validatorClassDescriptor = RELAY_URL_VALIDATOR_DESCRIPTOR,
                    )
                    toggle(
                        id = "newx.content.withheld_bypass.selective_relay",
                        strings = settingStrings("piko_newx_withheld_selective_relay"),
                        order = 250,
                        defaultValue = true,
                    )
                    input(
                        id = "newx.content.withheld_bypass.proxy_url",
                        strings = settingStrings("piko_newx_withheld_proxy_url"),
                        order = 300,
                        defaultValue = "",
                        rebootApp = true,
                        validatorClassDescriptor = PROXY_URL_VALIDATOR_DESCRIPTOR,
                    )
                    input(
                        id = "newx.content.withheld_bypass.fallback_url",
                        strings = settingStrings("piko_newx_withheld_fallback_url"),
                        order = 400,
                        defaultValue = "https://api.fxtwitter.com",
                        validatorClassDescriptor = RELAY_URL_VALIDATOR_DESCRIPTOR,
                    )
                }
            }
        }

        execute {
            val configuredRelayUrl = relayUrl?.trim().orEmpty()
            if (configuredRelayUrl != DEFAULT_RELAY_URL) {
                Fingerprint(
                    definingClass = WITHHELD_BYPASS_DESCRIPTOR,
                    name = "defaultRelayUrl",
                ).method.returnEarly(configuredRelayUrl)
            }
            if (selectiveRelay == false) {
                Fingerprint(
                    definingClass = WITHHELD_BYPASS_DESCRIPTOR,
                    name = "defaultSelectiveRelay",
                ).method.returnEarly(false)
            }

            val buildMatch =
                requireExactlyOne(
                    label = "NewX OkHttpClient.Builder.build",
                    candidates = OkHttpBuilderBuildFingerprint.matchAllOrNull().orEmpty(),
                )
            val buildMethod = buildMatch.method
            buildMethod.insertHook(0, relocateBranchTargets = false) {
                invokeStatic(
                    methodReference(CONFIGURE_BUILDER_METHOD),
                    buildMethod.p0Register,
                )
            }

            patchMedia3HttpDataSource()
            patchWithheldFragmentConstructors()
            patchOnboardingWithheldCountries()
        }
    }

private fun patchMedia3HttpDataSource() {
    val openMatch =
        requireAtMostOne(
            label = "NewX Media3 DefaultHttpDataSource.makeConnection",
            candidates = Media3HttpOpenConnectionFingerprint.matchAllOrNull().orEmpty(),
        ) ?: return

    val callMatch = openMatch.instructionMatches.firstOrNull() ?: return
    val urlRegister =
        (callMatch.instruction as? FiveRegisterInstruction)?.registerC
            ?: (callMatch.instruction as? RegisterRangeInstruction)?.startRegister
            ?: return
    val invokeSmali =
        if (urlRegister <= 15) {
            "invoke-static { v$urlRegister }, $OPEN_MEDIA_CONNECTION_METHOD"
        } else {
            "invoke-static/range { v$urlRegister .. v$urlRegister }, $OPEN_MEDIA_CONNECTION_METHOD"
        }
    openMatch.method.replaceInstruction(callMatch.index, invokeSmali)
}

private fun patchWithheldFragmentConstructors() {
    val adapterMatch =
        requireAtMostOne(
            label = "NewX withheld fragment adapter",
            candidates = WithheldFragmentAdapterFingerprint.matchAllOrNull().orEmpty(),
        ) ?: return

    val modelTypes =
        adapterMatch.method.instructions
            .filter { it.opcode == Opcode.NEW_INSTANCE }
            .map { (it as ReferenceInstruction).getReference<TypeReference>()?.type }
            .filter { type -> type != null && type.startsWith("Lcom/x/android/core/fragment/") }
            .distinct()

    for (modelType in modelTypes) {
        if (modelType == null) continue
        val modelClass = mutableClassDefBy(modelType)
        val constructors =
            modelClass.methods.filter { method ->
                if (method.name != "<init>") return@filter false
                val params = method.parameterTypes.map(CharSequence::toString)
                params.size == 2 &&
                    params.take(1) == listOf(STRING_DESCRIPTOR) &&
                    params.drop(1).all { param -> param.endsWith("List;") }
            }
        val constructor =
            requireAtMostOne(
                label = "NewX withheld fragment constructor on $modelType",
                candidates = constructors,
            ) ?: continue

        constructor.insertHook(0, relocateBranchTargets = false) {
            val scopeRegister = constructor.p0Register + 1
            invokeStatic(methodReference(FILTER_WITHHELD_SCOPE_METHOD), scopeRegister)
            moveResult(scopeRegister, STRING_DESCRIPTOR)

            val countriesRegister = constructor.p0Register + 2
            invokeStatic(methodReference(FILTER_WITHHELD_COUNTRIES_METHOD), countriesRegister)
            moveResult(countriesRegister, LIST_DESCRIPTOR)
        }
    }
}

private fun patchOnboardingWithheldCountries() {
    val getterMatch =
        requireAtMostOne(
            label = "NewX onboarding TwitterUser.getWithheldInCountries",
            candidates = TwitterUserWithheldCountriesFingerprint.matchAllOrNull().orEmpty(),
        ) ?: return

    val method = getterMatch.method
    val instructions = method.instructions
    val returnIndices =
        instructions.mapIndexedNotNull { index, instruction ->
            index.takeIf { instruction.opcode == Opcode.RETURN_OBJECT }
        }
    for (returnIndex in returnIndices.asReversed()) {
        val register = (instructions.get(returnIndex) as? OneRegisterInstruction)?.registerA ?: continue
        method.insertHook(returnIndex, relocateBranchTargets = true) {
            invokeStatic(methodReference(FILTER_WITHHELD_COUNTRIES_METHOD), register)
            moveResult(register, LIST_DESCRIPTOR)
        }
    }
}
