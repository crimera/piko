package app.crimera.patches.newx.misc.inlineactions

import app.crimera.patches.newx.misc.featureflags.featureFlagPatch
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.models.newXInlineActionBarModelResolutionPatch
import app.crimera.patches.newx.models.newXInlineActionModelResolutionPatch
import app.crimera.patches.newx.models.patchBridge
import app.crimera.patches.newx.models.requireBridge
import app.crimera.patches.newx.models.requirePublicFields
import app.crimera.patches.newx.models.resolveMutableMethodOwner
import app.crimera.patches.newx.models.resolvedNewXInlineActionBarModels
import app.crimera.patches.newx.models.resolvedNewXInlineActionModels
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.injectReadWithRegister
import app.crimera.patches.settings.multiChoice
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.INLINE_ACTION_FILTER_DESCRIPTOR
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.util.cloneMutable
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.numberOfParameterRegisters
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

@Suppress("unused")
val customizeNewXInlineActionsPatch =
    patch(
        name = "NewX: Customize inline actions",
        description = "Lets you hide selected actions from NewX post action bars.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        // Grok is not an inline action entry: a feature switch moves the header button into the bar,
        // so its option is applied by InlineActionFilter through the feature-switch accessors.
        dependsOn(
            newXInlineActionModelResolutionPatch,
            newXInlineActionBarModelResolutionPatch,
            featureFlagPatch,
        )

        val hiddenInlineActions =
            newXSettings {
                category(Categories.POST_ACTIONS_MEDIA) {
                    multiChoice(
                        id = "newx.content.hidden_inline_actions",
                        strings = settingStrings("piko_newx_inline_actions_title", summary = "piko_newx_inline_actions_summary"),
                        order = 100,
                        defaultValue = emptySet(),
                        options =
                            listOf(
                                choice("Reply", "piko_newx_inline_action_reply"),
                                choice("Retweet", "piko_newx_inline_action_repost"),
                                choice("Favorite", "piko_newx_inline_action_like"),
                                choice("Dislike", "piko_newx_inline_action_dislike"),
                                choice("ViewCount", "piko_newx_inline_action_view_count"),
                                choice("Grok", "piko_newx_inline_action_grok"),
                                choice("AddRemoveBookmarks", "piko_newx_inline_action_bookmark"),
                                choice("TwitterShare", "piko_newx_inline_action_share"),
                            ),
                    )
                }
            }

        execute {
            val entryModels = resolvedNewXInlineActionModels()
            val barModels = resolvedNewXInlineActionBarModels()
            patchActionNameBridge(entryModels)

            val (inlineActionBarClass, originalMethod) =
                barModels.inlineActionStateBuilder.resolveMutableMethodOwner(
                    "inline action state builder",
                )
            // m0->d() is a dense Compose presenter: every low register is live at the
            // conversion hook, so liveness-based allocation finds no free register. Reserve three
            // fresh locals below the parameter block for the direct filter call.
            val originalRegisterCount =
                originalMethod.implementation?.registerCount
                    ?: throw PatchException("NewX inline action state builder has no implementation: $originalMethod")
            val method =
                originalMethod.cloneMutable(
                    additionalRegisters = originalMethod.numberOfParameterRegisters + 3,
                )
            inlineActionBarClass.methods.remove(originalMethod)
            inlineActionBarClass.methods.add(method)
            if (AccessFlags.STATIC.isSet(method.accessFlags)) {
                throw PatchException("NewX inline action state builder is unexpectedly static: $method")
            }

            val inlineActionListType = barModels.canonicalPostInlineActionEntryField.type
            val conversionInstruction =
                requireExactlyOne(
                    "NewX inline action list conversion in $method",
                    method.instructions
                        .mapIndexedNotNull { index, instruction ->
                            val reference = instruction.getReference<MethodReference>()
                                ?: return@mapIndexedNotNull null
                            if (instruction.opcode !in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)) {
                                return@mapIndexedNotNull null
                            }
                            if (reference.returnType != inlineActionListType) return@mapIndexedNotNull null
                            index to reference
                        },
                )
            val conversionIndex = conversionInstruction.first
            val conversionReference = conversionInstruction.second
            val resultIndex = conversionIndex + 1
            val resultInstruction = method.getInstruction<OneRegisterInstruction>(resultIndex)
            if (resultInstruction.opcode != Opcode.MOVE_RESULT_OBJECT) {
                throw PatchException("NewX inline action list conversion result not found in $method")
            }
            val resultRegister = resultInstruction.registerA
            // Explicit scratch locals: list, setting, presenter. They are contiguous so the
            // invoke-range can pass all three values without ThreadLocal staging.
            val listRegister = originalRegisterCount
            val settingRegister = originalRegisterCount + 1
            val presenterRegister = originalRegisterCount + 2
            if (presenterRegister > 255) {
                throw PatchException(
                    "NewX inline action scratch registers exceed v255 in $method: " +
                        "v$listRegister, v$settingRegister, v$presenterRegister",
                )
            }
            val read =
                hiddenInlineActions.injectReadWithRegister(
                    method = method,
                    index = resultIndex + 1,
                    register = settingRegister,
                )

            // Loop exits target the immutable conversion. Pass the set and presenter directly to
            // the extension, then restore the exact immutable representation for the consumer.
            //
            // Hidden actions must stay *removed* from the list. The bar measures one packed slot
            // per entry (Compose measure policy, `f1` kinds CountedPill/Countless/IconOnly) and
            // every kind floors at style width + icon size, so an entry that is kept and merely
            // rendered invisible still reserves its slot and one gap: that leaves a hole at the
            // action's position and pushes the trailing icon-only group to the right edge. Removal
            // is what the app itself does for an action a post does not offer, so the surviving
            // slots redistribute exactly like a native bar.
            method.insertHook(read.nextIndex, relocateBranchTargets = false) {
                move(presenterRegister, method.p0Register, "Ljava/lang/Object;")
                move(listRegister, resultRegister, inlineActionListType)
                invokeStatic(
                    methodReference(
                        "$INLINE_ACTION_FILTER_DESCRIPTOR->filter(Ljava/util/List;Ljava/util/Set;Ljava/lang/Object;)Ljava/util/List;",
                    ),
                    listRegister,
                    settingRegister,
                    presenterRegister,
                )
                moveResult(resultRegister, "Ljava/util/List;")
                invokeStatic(conversionReference, resultRegister)
                moveResult(resultRegister, conversionReference.returnType)
            }
        }
    }

private fun patchActionNameBridge(models: app.crimera.patches.newx.models.ResolvedNewXInlineActionModels) {
    val inlineActionEntryClass = mutableClassDefBy(models.inlineActionEntryDescriptor)
    val actionTypeGetter =
        requireAtMostOne(
            label = "NewX inline-action getActionType getter in ${inlineActionEntryClass.type}",
            candidates =
                inlineActionEntryClass.methods.filter { method ->
                    method.name == "getActionType" &&
                        method.parameterTypes.isEmpty() &&
                        method.returnType == models.postActionTypeDescriptor
                },
        )
    // Prefer the generated getter when the model exposes one. Otherwise the obfuscated field has
    // to remain public before it can be read directly.
    val actionTypeField =
        models.inlineActionTypeField.also { field ->
            if (actionTypeGetter == null) {
                inlineActionEntryClass.requirePublicFields(listOf(field))
            }
        }
    val extensionClass = mutableClassDefBy(INLINE_ACTION_FILTER_DESCRIPTOR)
    val helper = extensionClass.requireBridge(
        "getActionName",
        "Ljava/lang/Object;",
        "Ljava/lang/String;",
    )
    // `p0` is the entry passed to the bridge: cast it, read its action type and return the enum
    // name of that type.
    val entryRegister = helper.p0Register
    helper.patchBridge {
        checkCast(entryRegister, models.inlineActionEntryDescriptor)
        if (actionTypeGetter != null) {
            invokeVirtual(actionTypeGetter, entryRegister)
            moveResult(entryRegister, actionTypeGetter.returnType)
        } else {
            iget(entryRegister, entryRegister, actionTypeField)
        }
        invokeVirtual(methodReference("Ljava/lang/Enum;->name()Ljava/lang/String;"), entryRegister)
        moveResult(entryRegister, "Ljava/lang/String;")
        returnObject(entryRegister)
    }
}
