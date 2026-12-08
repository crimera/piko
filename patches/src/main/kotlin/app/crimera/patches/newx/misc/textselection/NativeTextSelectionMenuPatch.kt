/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.textselection

import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.newx.misc.inlineactions.provesParameterValue
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.NATIVE_TEXT_SELECTION_MENU_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.ToggleSettingDefinition
import app.crimera.patches.settings.injectRead
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val COMPOSE_FOUNDATION_SCOPE = "Landroidx/compose/foundation/"
private const val COMPOSE_SELECTION_SCOPE = "Landroidx/compose/foundation/text/selection/"
private const val COMPOSE_CONTEXT_MENU_SCOPE = "Landroidx/compose/foundation/text/contextmenu/"
private const val COMPOSE_CONTEXT_MENU_INTERNAL_SCOPE =
    "Landroidx/compose/foundation/text/contextmenu/internal/"
private const val MAIN_ACTIVITY_DESCRIPTOR = "Lcom/x/android/main/MainActivity;"
private const val ACTION_MODE_DESCRIPTOR = "Landroid/view/ActionMode;"
private const val ACTION_MODE_CALLBACK2_DESCRIPTOR = "Landroid/view/ActionMode\$Callback2;"
private const val MENU_DESCRIPTOR = "Landroid/view/Menu;"
private const val CONTEXT_DESCRIPTOR = "Landroid/content/Context;"
private const val CHAR_SEQUENCE_DESCRIPTOR = "Ljava/lang/CharSequence;"
private const val BOOLEAN_DESCRIPTOR = "Z"
private const val LONG_DESCRIPTOR = "J"
private const val TOOLBAR_COPY_NAME = "toolbarCopy"
private const val TOOLBAR_COPY_SIGNATURE = "toolbarCopy()V"
private const val SELECT_ALL_NAME = "selectAll"
private const val PROCESS_TEXT_ACTION = "android.intent.action.PROCESS_TEXT"
private const val TEXT_PLAIN_MIME_TYPE = "text/plain"
private const val ANDROID_SETTINGS_PACKAGE = "com.android.settings"

private const val RECORD_SELECTION_METHOD =
    "$NATIVE_TEXT_SELECTION_MENU_DESCRIPTOR->recordSelection(" +
        "$CONTEXT_DESCRIPTOR$BOOLEAN_DESCRIPTOR$CHAR_SEQUENCE_DESCRIPTOR$LONG_DESCRIPTOR)Z"
private const val ON_POPULATE_MENU_METHOD =
    "$NATIVE_TEXT_SELECTION_MENU_DESCRIPTOR->onPopulateActionModeMenu(" +
        "$ACTION_MODE_DESCRIPTOR$MENU_DESCRIPTOR)V"
private const val CLEAR_SELECTION_METHOD =
    "$NATIVE_TEXT_SELECTION_MENU_DESCRIPTOR->clearSelection()V"

private object SelectionManagerUpdateToolbarFingerprint : Fingerprint(
    definingClass = COMPOSE_SELECTION_SCOPE,
    returnType = "V",
    parameters = emptyList(),
    filters =
        listOf(
            string(TOOLBAR_COPY_NAME),
            string(TOOLBAR_COPY_SIGNATURE),
            string(SELECT_ALL_NAME),
        ),
)

private object MainActivityOnCreateFingerprint : Fingerprint(
    definingClass = MAIN_ACTIVITY_DESCRIPTOR,
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)

private object ComposeProcessTextItemsFingerprint : Fingerprint(
    definingClass = COMPOSE_CONTEXT_MENU_SCOPE,
    returnType = "V",
    filters =
        listOf(
            methodCall(definingClass = CONTEXT_DESCRIPTOR, name = "getPackageManager"),
            methodCall(definingClass = "Landroid/content/pm/ResolveInfo;", name = "loadLabel"),
        ),
    custom = { method, _ ->
        val params = method.parameterTypes.map(CharSequence::toString)
        PROCESS_TEXT_SEMANTIC_PARAMETERS.all { descriptor -> params.count { it == descriptor } == 1 }
    },
)

private val PROCESS_TEXT_SEMANTIC_PARAMETERS =
    listOf(CONTEXT_DESCRIPTOR, BOOLEAN_DESCRIPTOR, CHAR_SEQUENCE_DESCRIPTOR, LONG_DESCRIPTOR)

/** Registers of the semantic `ProcessText` builder parameters; the selection is a wide `J` pair. */
internal data class ProcessTextParameterRegisters(
    val context: Int,
    val editable: Int,
    val text: Int,
    val selectionLow: Int,
) {
    val selectionHigh: Int get() = selectionLow + 1

    val invokeArguments: List<Int> get() = listOf(context, editable, text, selectionLow, selectionHigh)
}

/**
 * Resolves the Compose `ProcessText` builder's `Context`, editable `Z`, text `CharSequence`, and
 * packed selection `J` parameter registers by type presence, so added or reordered auxiliary
 * parameters (including wide ones) shift slots without breaking the hook.
 */
internal fun resolveProcessTextParameterRegisters(method: Method): ProcessTextParameterRegisters {
    val implementation =
        method.implementation
            ?: throw PatchException("NewX Compose ProcessText builder has no implementation: $method")
    val params = method.parameterTypes.map(CharSequence::toString)
    val isStatic = AccessFlags.STATIC.isSet(method.accessFlags)
    val parameterWords = params.sumOf(::registerWidth) + if (isStatic) 0 else 1
    val firstParameterRegister = implementation.registerCount - parameterWords
    if (firstParameterRegister < 0) {
        throw PatchException("NewX Compose ProcessText builder has fewer registers than parameters: $method")
    }
    val slots =
        params.runningFold(firstParameterRegister + if (isStatic) 0 else 1) { register, type ->
            register + registerWidth(type)
        }

    fun registerOf(descriptor: String): Int =
        requireExactlyOne(
            "NewX Compose ProcessText builder $descriptor parameter in $method",
            params.indices.filter { params[it] == descriptor },
        ).let(slots::get)

    return ProcessTextParameterRegisters(
        context = registerOf(CONTEXT_DESCRIPTOR),
        editable = registerOf(BOOLEAN_DESCRIPTOR),
        text = registerOf(CHAR_SEQUENCE_DESCRIPTOR),
        selectionLow = registerOf(LONG_DESCRIPTOR),
    )
}

private fun registerWidth(type: String): Int = if (type == "J" || type == "D") 2 else 1

/**
 * Dalvik encodes `invoke-static` with at most five 4-bit registers, or `invoke-static/range` with a
 * strictly contiguous run. Fail closed instead of emitting an instruction the verifier rejects.
 */
internal fun requireInvokeStaticEncodable(label: String, registers: List<Int>) {
    val fitsFourBit = registers.size <= 5 && registers.all { it in 0..15 }
    val contiguous = registers.zipWithNext().all { (current, next) -> next == current + 1 }
    if (!fitsFourBit && !contiguous) {
        throw PatchException("$label argument registers cannot be encoded by invoke-static(/range): $registers")
    }
}

private object ComposeTextActionModeOnCreateFingerprint : Fingerprint(
    definingClass = COMPOSE_CONTEXT_MENU_INTERNAL_SCOPE,
    name = "onCreateActionMode",
    returnType = BOOLEAN_DESCRIPTOR,
    parameters = listOf(ACTION_MODE_DESCRIPTOR, MENU_DESCRIPTOR),
    custom = { _, classDef -> classDef.superclass == ACTION_MODE_CALLBACK2_DESCRIPTOR },
)

/**
 * Resolves `ComposeFoundationFlags.isNewContextMenuEnabled` from Compose's
 * `SelectionManager.updateSelectionToolbar()`, which reads only that foundation boolean flag
 * before choosing between the new native `TextContextMenu` path and legacy `LocalTextToolbar`.
 */
internal fun resolveNewContextMenuFlagField(method: Method): FieldReference {
    val instructions = method.implementation?.instructions?.toList().orEmpty()
    val candidates =
        instructions.mapNotNull { instruction ->
            if (instruction.opcode != Opcode.SGET_BOOLEAN) return@mapNotNull null
            val field = instruction.getReference<FieldReference>() ?: return@mapNotNull null
            field.takeIf {
                it.type == BOOLEAN_DESCRIPTOR &&
                    it.definingClass.startsWith(COMPOSE_FOUNDATION_SCOPE)
            }
        }.distinctBy(FieldReference::toString)
    return requireExactlyOne(
        "NewX ComposeFoundationFlags.isNewContextMenuEnabled field in $method",
        candidates,
    )
}

/**
 * Finds the unique `sput-boolean` in `MainActivity.onCreate` that overrides
 * `ComposeFoundationFlags.isNewContextMenuEnabled`.
 */
internal fun resolveNewContextMenuFlagWriteIndex(
    method: Method,
    flagField: FieldReference,
): Int {
    val instructions = method.implementation?.instructions?.toList().orEmpty()
    val indices =
        instructions.indices.filter { index ->
            val instruction = instructions[index]
            instruction.opcode == Opcode.SPUT_BOOLEAN &&
                instruction.getReference<FieldReference>()?.toString() == flagField.toString()
        }
    return requireExactlyOne(
        "NewX MainActivity write to $flagField in $method",
        indices,
    )
}

/**
 * Finds the unique `Menu.size()` call inside Compose's `ActionMode.Callback2.onCreateActionMode`,
 * right after Compose finishes populating the menu.
 */
internal fun resolveMenuSizeCallIndex(method: Method): Int {
    val instructions = method.implementation?.instructions?.toList().orEmpty()
    val indices =
        instructions.indices.filter { index ->
            val instruction = instructions[index]
            if (instruction.opcode !in setOf(Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE)) {
                return@filter false
            }
            val callee = instruction.getReference<MethodReference>() ?: return@filter false
            callee.definingClass == MENU_DESCRIPTOR &&
                callee.name == "size" &&
                callee.parameterTypes.isEmpty() &&
                callee.returnType == "I"
        }
    return requireExactlyOne("NewX Compose onCreateActionMode Menu.size() call in $method", indices)
}

/**
 * Finds the unique boolean `return` inside Compose's `ActionMode.Callback2.onPrepareActionMode`.
 */
internal fun resolveBooleanReturnIndex(method: Method): Int {
    val instructions = method.implementation?.instructions?.toList().orEmpty()
    val indices =
        instructions.indices.filter { index ->
            instructions[index].opcode == Opcode.RETURN
        }
    return requireExactlyOne("NewX Compose onPrepareActionMode return in $method", indices)
}

private fun patchMainActivityContextMenuFlag(
    onCreateMethod: MutableMethod,
    sputIndex: Int,
    flagField: FieldReference,
    nativeTextSelectionMenu: ToggleSettingDefinition,
) {
    val instructions =
        onCreateMethod.implementation?.instructions?.toList()
            ?: throw PatchException("NewX MainActivity.onCreate has no implementation: $onCreateMethod")
    val sputInstruction =
        instructions.getOrNull(sputIndex) as? OneRegisterInstruction
            ?: throw PatchException(
                "NewX MainActivity flag write at $sputIndex is not a 1-register sput: $onCreateMethod",
            )
    val sputValueRegister = sputInstruction.registerA

    val read =
        nativeTextSelectionMenu.injectRead(
            method = onCreateMethod,
            index = sputIndex + 1,
            excludedRegisters = listOf(sputValueRegister),
            registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
        )
    if (read.register == sputValueRegister) {
        throw PatchException(
            "NewX native text selection menu setting register aliases sput value register: v${read.register}",
        )
    }

    onCreateMethod.insertHook(
        index = read.nextIndex,
        relocateBranchTargets = false,
    ) {
        ifEqz(read.register, Target.Original)
        sput(read.register, flagField)
    }
}

private fun patchComposeProcessTextBuilder(method: MutableMethod) {
    val registers = resolveProcessTextParameterRegisters(method)
    val arguments = registers.invokeArguments
    requireInvokeStaticEncodable("NewX Compose ProcessText recordSelection in $method", arguments)

    method.insertHook(
        index = 0,
        relocateBranchTargets = false,
    ) {
        val handledRegister = scratchRegister(RegisterLimit.BYTE)
        invokeStatic(
            methodReference(RECORD_SELECTION_METHOD),
            *arguments.toIntArray(),
        )
        moveResult(handledRegister, BOOLEAN_DESCRIPTOR)
        ifEqz(handledRegister, Target.Original)
        returnVoid()
    }
}

private fun patchComposeActionModeCallback(callbackClass: MutableClass) {
    val onCreateMethod =
        requireExactlyOne(
            "NewX Compose TextActionModeCallback.onCreateActionMode",
            callbackClass.methods.filter { candidate ->
                candidate.name == "onCreateActionMode" &&
                    candidate.returnType == BOOLEAN_DESCRIPTOR &&
                    candidate.parameterTypes.map(CharSequence::toString) ==
                    listOf(ACTION_MODE_DESCRIPTOR, MENU_DESCRIPTOR)
            },
        )
    val menuSizeIndex = resolveMenuSizeCallIndex(onCreateMethod)
    val onCreateModeRegister = onCreateMethod.p0Register + 1
    val onCreateMenuRegister = onCreateMethod.p0Register + 2
    // All-path provenance: the hook is reached by every branch into Menu.size(), not just fall-through.
    if (!onCreateMethod.provesParameterValue(menuSizeIndex, onCreateModeRegister, onCreateModeRegister) ||
        !onCreateMethod.provesParameterValue(menuSizeIndex, onCreateMenuRegister, onCreateMenuRegister)
    ) {
        throw PatchException(
            "NewX Compose onCreateActionMode clobbers ActionMode/Menu parameter before Menu.size()",
        )
    }
    onCreateMethod.insertHook(
        index = menuSizeIndex,
        relocateBranchTargets = true,
    ) {
        invokeStatic(
            methodReference(ON_POPULATE_MENU_METHOD),
            onCreateModeRegister,
            onCreateMenuRegister,
        )
    }

    val onPrepareMethod =
        requireExactlyOne(
            "NewX Compose TextActionModeCallback.onPrepareActionMode",
            callbackClass.methods.filter { candidate ->
                candidate.name == "onPrepareActionMode" &&
                    candidate.returnType == BOOLEAN_DESCRIPTOR &&
                    candidate.parameterTypes.map(CharSequence::toString) ==
                    listOf(ACTION_MODE_DESCRIPTOR, MENU_DESCRIPTOR)
            },
        )
    val returnIndex = resolveBooleanReturnIndex(onPrepareMethod)
    val onPrepareInstructions =
        onPrepareMethod.implementation?.instructions?.toList()
            ?: throw PatchException("NewX Compose onPrepareActionMode has no implementation: $onPrepareMethod")
    val resultRegister =
        (onPrepareInstructions[returnIndex] as? OneRegisterInstruction)?.registerA
            ?: throw PatchException(
                "NewX Compose onPrepareActionMode return at $returnIndex has no register: $onPrepareMethod",
            )
    val onPrepareModeRegister = onPrepareMethod.p0Register + 1
    val onPrepareMenuRegister = onPrepareMethod.p0Register + 2
    if (!onPrepareMethod.provesParameterValue(returnIndex, onPrepareModeRegister, onPrepareModeRegister) ||
        !onPrepareMethod.provesParameterValue(returnIndex, onPrepareMenuRegister, onPrepareMenuRegister)
    ) {
        throw PatchException(
            "NewX Compose onPrepareActionMode clobbers ActionMode/Menu parameter before return",
        )
    }
    onPrepareMethod.insertHook(
        index = returnIndex,
        relocateBranchTargets = true,
    ) {
        ifEqz(resultRegister, Target.Original)
        invokeStatic(
            methodReference(ON_POPULATE_MENU_METHOD),
            onPrepareModeRegister,
            onPrepareMenuRegister,
        )
    }

    val onDestroyMethod =
        requireExactlyOne(
            "NewX Compose TextActionModeCallback.onDestroyActionMode",
            callbackClass.methods.filter { candidate ->
                candidate.name == "onDestroyActionMode" &&
                    candidate.returnType == "V" &&
                    candidate.parameterTypes.map(CharSequence::toString) == listOf(ACTION_MODE_DESCRIPTOR)
            },
        )
    onDestroyMethod.insertHook(
        index = 0,
        relocateBranchTargets = false,
    ) {
        invokeStatic(methodReference(CLEAR_SELECTION_METHOD))
    }
}

@Suppress("unused")
val newXNativeTextSelectionMenuPatch =
    patch(
        name = "NewX: Native text selection menu",
        description =
            "Restores Android's native floating text selection menu with Share and standard PROCESS_TEXT actions.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        val nativeTextSelectionMenu =
            newXToggle(
                id = "newx.post_actions_media.native_text_selection_menu",
                category = Categories.POST_ACTIONS_MEDIA,
                strings = settingStrings("piko_newx_native_text_selection_menu"),
                order = 120,
                defaultValue = false,
                rebootApp = true,
            )

        execute {
            val selectionToolbarMatch =
                requireExactlyOne(
                    "NewX Compose SelectionManager toolbar method",
                    SelectionManagerUpdateToolbarFingerprint.scopedMatchAllOrNull().orEmpty(),
                )
            val flagField = resolveNewContextMenuFlagField(selectionToolbarMatch.originalMethod)

            val mainActivityMatch =
                requireExactlyOne(
                    "NewX MainActivity.onCreate",
                    MainActivityOnCreateFingerprint.scopedMatchAllOrNull().orEmpty(),
                )
            val sputIndex =
                resolveNewContextMenuFlagWriteIndex(
                    mainActivityMatch.originalMethod,
                    flagField,
                )
            patchMainActivityContextMenuFlag(
                onCreateMethod = mainActivityMatch.method,
                sputIndex = sputIndex,
                flagField = flagField,
                nativeTextSelectionMenu = nativeTextSelectionMenu,
            )

            val processTextMatch =
                requireExactlyOne(
                    "NewX Compose ProcessText context-menu builder",
                    ComposeProcessTextItemsFingerprint.scopedMatchAllOrNull().orEmpty(),
                )
            patchComposeProcessTextBuilder(processTextMatch.method)

            val actionModeCallbackMatch =
                requireExactlyOne(
                    "NewX Compose TextActionModeCallback.onCreateActionMode",
                    ComposeTextActionModeOnCreateFingerprint.scopedMatchAllOrNull().orEmpty(),
                )
            patchComposeActionModeCallback(
                mutableClassDefBy(actionModeCallbackMatch.originalClassDef.type),
            )

            // Android 11+ package visibility requires declaring PROCESS_TEXT (and Settings for
            // OEMs like Samsung One UI that expose a "Manage apps" settings activity) in <queries>.
            resourceXml("AndroidManifest.xml").use { manifest ->
                val queries =
                    manifest.root.elements("queries").firstOrNull()
                        ?: manifest.root.appendChild("queries") {}

                val hasProcessTextQuery =
                    queries.elements("intent").any { intent ->
                        val hasAction =
                            intent.elements("action").any { action ->
                                action.attribute("android:name") == PROCESS_TEXT_ACTION
                            }
                        val hasMimeType =
                            intent.elements("data").any { data ->
                                data.attribute("android:mimeType") == TEXT_PLAIN_MIME_TYPE
                            }
                        hasAction && hasMimeType
                    }

                if (!hasProcessTextQuery) {
                    queries.appendChild("intent") {
                        appendChild("action") {
                            setAttribute("android:name", PROCESS_TEXT_ACTION)
                        }
                        appendChild("data") {
                            setAttribute("android:mimeType", TEXT_PLAIN_MIME_TYPE)
                        }
                    }
                }

                val hasSettingsPackageQuery =
                    queries.elements("package").any { pkg ->
                        pkg.attribute("android:name") == ANDROID_SETTINGS_PACKAGE
                    }
                if (!hasSettingsPackageQuery) {
                    queries.appendChild("package") {
                        setAttribute("android:name", ANDROID_SETTINGS_PACKAGE)
                    }
                }
            }
        }
    }
