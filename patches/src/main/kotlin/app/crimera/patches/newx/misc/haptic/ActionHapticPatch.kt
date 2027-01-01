/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.haptic

import app.crimera.bytecode.methodReference
import app.crimera.bytecode.insertHook
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.misc.extension.newXInitHook
import app.crimera.patches.newx.misc.inlineactions.parameterRegister
import app.crimera.patches.newx.misc.inlineactions.resolveInlineLongPressEventType
import app.crimera.patches.newx.models.newXInlineActionBarModelResolutionPatch
import app.crimera.patches.newx.models.newXInlineActionModelResolutionPatch
import app.crimera.patches.newx.models.resolvedNewXInlineActionBarModels
import app.crimera.patches.newx.models.resolvedNewXInlineActionModels
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXTENSION_PACKAGE
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

private const val ACTION_HAPTIC_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/ActionHaptic;"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"

@Suppress("unused")
val actionHapticPatch =
    patch(
        name = "NewX: Haptic feedback on like, repost and bookmark",
        description = "Restores the haptic response when liking, reposting or bookmarking a post.",
    ) {
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(
            newXInlineActionModelResolutionPatch,
            newXInlineActionBarModelResolutionPatch,
            newXExtensionPatch,
        )

        execute {
            val entryModels = resolvedNewXInlineActionModels()
            val barModels = resolvedNewXInlineActionBarModels()
            val inlinePresenterType = barModels.inlineActionBarDescriptor

            // The presenter's event handler receives every inline action tap. It is the same
            // hook the inline download button uses, so both features compose on one entry.
            val inlineEventHandler =
                requireExactlyOne(
                    "NewX inline-action event handler",
                    Fingerprint(
                        definingClass = inlinePresenterType,
                        returnType = "V",
                        filters =
                            listOf(
                                fieldAccess(
                                    opcode = Opcode.IGET_OBJECT,
                                    definingClass = entryModels.inlineActionEntryDescriptor,
                                    type = entryModels.postActionTypeDescriptor,
                                ),
                                methodCall(
                                    definingClass = "Ljava/lang/Enum;",
                                    name = "ordinal",
                                    parameters = emptyList(),
                                    returnType = "I",
                                ),
                            ),
                    ).scopedMatchAll(),
                )
            val longPressEventType =
                resolveInlineLongPressEventType(
                    inlineEventHandler.originalMethod,
                    entryModels.inlineActionEntryDescriptor,
                )

            inlineEventHandler.method.apply {
                if (!AccessFlags.STATIC.isSet(accessFlags)) {
                    throw PatchException("NewX inline-action event handler is not static: $this")
                }
                if (parameterTypes.firstOrNull().toString() != inlinePresenterType) {
                    throw PatchException(
                        "NewX inline event handler presenter parameter changed: $this",
                    )
                }
                val eventRegister = parameterRegister(parameterTypes.lastIndex)
                // The handler keeps running: haptics never consume or change the native action.
                insertHook(0, relocateBranchTargets = false) {
                    val eventScratch = scratchRegister()
                    move(eventScratch, eventRegister, OBJECT_DESCRIPTOR)
                    val longPressRegister = scratchRegister()
                    instanceOf(longPressRegister, eventScratch, longPressEventType)
                    invokeStatic(
                        methodReference(
                            "$ACTION_HAPTIC_DESCRIPTOR->perform(Ljava/lang/Object;Z)V",
                        ),
                        eventScratch,
                        longPressRegister,
                    )
                }
            }

            // Standalone selection still needs the activity registry for the haptic window.
            val applicationOnCreate = newXInitHook.fingerprint.method
            applicationOnCreate.insertHook(0, relocateBranchTargets = false) {
                invokeStatic(
                    methodReference(
                        "$ACTION_HAPTIC_DESCRIPTOR->initialize(Landroid/content/Context;)V",
                    ),
                    applicationOnCreate.p0Register,
                )
            }
        }
    }
