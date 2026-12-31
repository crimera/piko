/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.timeline

import app.crimera.patches.newx.misc.inlineactions.readsParameter
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.POLL_RESULTS_FORMATTER_DESCRIPTOR
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAllOrNull
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.crimera.patches.common.parameterDescriptors
import app.crimera.patches.newx.misc.inlineactions.parameterRegister
import app.morphe.patcher.string
import app.morphe.patcher.util.p0Register

private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val MAP_DESCRIPTOR = "Ljava/util/Map;"

/**
 * Resolves the small poll binding-value helper rather than the Compose renderer. The helper is a
 * stable leaf across the declared NewX targets and returns the exact String consumed by the UI.
 */
private object PollBindingValueFingerprint : Fingerprint(
    isStatic = true,
    returnType = STRING_DESCRIPTOR,
    filters = listOf(string("choice")),
    custom = { method, _ ->
        val params = method.parameterDescriptors()
        "I" in params &&
            params.count { it == STRING_DESCRIPTOR } == 1 &&
            params.count { it == MAP_DESCRIPTOR } == 1
    },
)

@Suppress("unused")
val newXShowPollResultsPatch =
    patch(
        name = "NewX: Show poll results",
        description = "Adds an option to show NewX poll results without voting.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXExtensionPatch)

        newXToggle(
            id = "newx.content.show_poll_results",
            category = Categories.CONTENT,
            strings = settingStrings("piko_newx_show_poll_results_title", summary = "piko_newx_show_poll_results_summary"),
            order = 350,
            defaultValue = false,
        )

        execute {
            val match = requireExactlyOne(
                "NewX poll binding-value helper",
                PollBindingValueFingerprint.scopedMatchAllOrNull().orEmpty(),
            ) { it.originalMethod.toString() }
            val method = match.method
            if (method.instructions.isEmpty()) {
                throw PatchException(
                    "NewX poll binding-value helper has no instructions: ${match.originalMethod}",
                )
            }
            if (method.p0Register == 0) {
                throw PatchException(
                    "NewX poll binding-value helper has no local scratch register: ${match.originalMethod}",
                )
            }

            val params = method.parameterDescriptors()
            val indexParam = requireExactlyOne(
                "NewX poll binding-value int index parameter in ${match.originalMethod}",
                params.indices.filter { params[it] == "I" && match.originalMethod.readsParameter(it) },
            )
            val keyParam = params.indexOf(STRING_DESCRIPTOR)
            val mapParam = params.indexOf(MAP_DESCRIPTOR)
            method.insertHook(
                index = 0,
                relocateBranchTargets = false,
            ) {
                invokeStatic(
                    methodReference("$POLL_RESULTS_FORMATTER_DESCRIPTOR->formatLabel(ILjava/lang/String;Ljava/util/Map;)Ljava/lang/String;"),
                    method.parameterRegister(indexParam),
                    method.parameterRegister(keyParam),
                    method.parameterRegister(mapParam),
                )
                moveResult(0, STRING_DESCRIPTOR)
                ifEqz(0, Target.Original)
                returnObject(0)
            }
        }
    }
