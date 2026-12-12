/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.textselection

import app.crimera.bytecode.Block
import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.common.valueReachesRegister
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
import app.morphe.util.cloneMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val COMPOSE_SELECTION_SCOPE = "Landroidx/compose/foundation/text/selection/"
private const val COMPOSE_CONTEXT_MENU_SCOPE = "Landroidx/compose/foundation/text/contextmenu/"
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
 * strictly contiguous run. Anything else must be adapted through low locals first.
 */
internal fun canInvokeStaticDirectly(registers: List<Int>): Boolean {
    val fitsFourBit = registers.size <= 5 && registers.all { it in 0..15 }
    val contiguous = registers.zipWithNext().all { (current, next) -> next == current + 1 }
    return fitsFourBit || contiguous
}

/** `Context`, `Z`, `CharSequence`, and the wide `J` pair copied into `v0..v4` for the adapted call. */
private val ADAPTED_RECORD_SELECTION_ARGUMENTS = intArrayOf(0, 1, 2, 3, 4)

private fun firstParameterRegister(method: Method): Int {
    val implementation =
        method.implementation
            ?: throw PatchException("NewX Compose ProcessText builder has no implementation: $method")
    val parameterWords =
        method.parameterTypes.sumOf { registerWidth(it.toString()) } +
            if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1
    return implementation.registerCount - parameterWords
}

/**
 * Hooks the Compose `ProcessText` builder entry with `recordSelection(Context, Z, CharSequence, J)`.
 * Calls directly when the resolved registers fit `invoke-static(/range)`; otherwise (auxiliary
 * parameters scattered between them above `v15`) copies them into the entry-dead locals `v0..v4`,
 * widening the method first when it has fewer than five locals. Returns the method that now holds
 * the hook, which the caller must swap into its class if it differs from [method].
 */
internal fun patchComposeProcessTextBuilder(method: MutableMethod): MutableMethod {
    val direct = resolveProcessTextParameterRegisters(method)
    if (canInvokeStaticDirectly(direct.invokeArguments)) {
        method.insertRecordSelectionHook(direct.invokeArguments.toIntArray()) {}
        return method
    }

    val missingLocals = ADAPTED_RECORD_SELECTION_ARGUMENTS.size - firstParameterRegister(method)
    val target = if (missingLocals > 0) method.cloneMutable(additionalRegisters = missingLocals) else method
    val registers = resolveProcessTextParameterRegisters(target)
    if (registers.invokeArguments.any { it < ADAPTED_RECORD_SELECTION_ARGUMENTS.size }) {
        throw PatchException(
            "NewX Compose ProcessText parameters overlap the adapted argument locals: " +
                "${registers.invokeArguments} in $target",
        )
    }
    // Method entry with the original first instruction keeping its labels: v0..v4 are undefined
    // here, and every original path writes them before reading.
    target.insertRecordSelectionHook(ADAPTED_RECORD_SELECTION_ARGUMENTS) {
        move(0, registers.context, CONTEXT_DESCRIPTOR)
        move(1, registers.editable, BOOLEAN_DESCRIPTOR)
        move(2, registers.text, CHAR_SEQUENCE_DESCRIPTOR)
        move(3, registers.selectionLow, LONG_DESCRIPTOR)
    }
    return target
}

private fun MutableMethod.insertRecordSelectionHook(
    arguments: IntArray,
    prepareArguments: Block.() -> Unit,
) {
    insertHook(
        index = 0,
        relocateBranchTargets = false,
    ) {
        prepareArguments()
        val handledRegister = scratchRegister(RegisterLimit.BYTE)
        invokeStatic(methodReference(RECORD_SELECTION_METHOD), *arguments)
        moveResult(handledRegister, BOOLEAN_DESCRIPTOR)
        ifEqz(handledRegister, Target.Original)
        returnVoid()
    }
}

/**
 * Compose's `TextActionModeCallback.onCreateActionMode`: the `ActionMode.Callback2` subclass in the
 * text context-menu scope that populates the menu and then queries `Menu.size()`. Anchored on the
 * framework superclass and call rather than the `internal/` subpackage, which R8 or a Compose
 * refactor can move; unique on 12.48.1, 12.49.0, and 12.50.0 even without the package scope.
 */
private object ComposeTextActionModeOnCreateFingerprint : Fingerprint(
    definingClass = COMPOSE_CONTEXT_MENU_SCOPE,
    name = "onCreateActionMode",
    returnType = BOOLEAN_DESCRIPTOR,
    parameters = listOf(ACTION_MODE_DESCRIPTOR, MENU_DESCRIPTOR),
    filters = listOf(methodCall(definingClass = MENU_DESCRIPTOR, name = "size")),
    custom = { _, classDef -> classDef.superclass == ACTION_MODE_CALLBACK2_DESCRIPTOR },
)

/** The `ComposeFoundationFlags.isNewContextMenuEnabled` field and its `MainActivity.onCreate` write. */
internal data class NewContextMenuFlagOverride(
    val flagField: FieldReference,
    val writeIndex: Int,
) {
    override fun toString(): String = "$flagField written at MainActivity.onCreate#$writeIndex"
}

/**
 * Resolves `ComposeFoundationFlags.isNewContextMenuEnabled` and the `MainActivity.onCreate` write
 * that disables it as one semantic tuple: a static boolean that `SelectionManager.updateSelectionToolbar()`
 * reads into a conditional branch (choosing the new `TextContextMenu` path over the legacy
 * `LocalTextToolbar`), intersected with the static booleans `MainActivity.onCreate` writes. No package
 * filter: R8 may repackage the flags holder, and the read/write linkage is what proves identity.
 * Exactly one (field, write) tuple must exist; an unrelated toolbar read that the activity does not
 * write drops out, while a second shared field or a duplicated write fails closed.
 */
internal fun resolveNewContextMenuFlagOverride(
    toolbarMethod: Method,
    onCreateMethod: Method,
): NewContextMenuFlagOverride {
    val toolbarFlags = branchGatingStaticBooleanReads(toolbarMethod).map(FieldReference::toString).toSet()
    val onCreateInstructions = onCreateMethod.implementation?.instructions?.toList().orEmpty()
    val tuples =
        onCreateInstructions.indices.mapNotNull { index ->
            val instruction = onCreateInstructions[index]
            if (instruction.opcode != Opcode.SPUT_BOOLEAN) return@mapNotNull null
            val field = instruction.getReference<FieldReference>() ?: return@mapNotNull null
            if (field.type != BOOLEAN_DESCRIPTOR || field.toString() !in toolbarFlags) return@mapNotNull null
            NewContextMenuFlagOverride(field, index)
        }
    return requireExactlyOne(
        "NewX ComposeFoundationFlags.isNewContextMenuEnabled (toolbar read, MainActivity write) tuple " +
            "in $toolbarMethod / $onCreateMethod",
        tuples,
    )
}

/**
 * Static boolean fields read by `sget-boolean` whose value reaches an `if-eqz`/`if-nez` within the
 * straight-line region that follows the read.
 */
private fun branchGatingStaticBooleanReads(method: Method): List<FieldReference> {
    val instructions = method.implementation?.instructions?.toList().orEmpty()
    return instructions.indices.mapNotNull { index ->
        val read = instructions[index]
        if (read.opcode != Opcode.SGET_BOOLEAN) return@mapNotNull null
        val field = read.getReference<FieldReference>() ?: return@mapNotNull null
        if (field.type != BOOLEAN_DESCRIPTOR) return@mapNotNull null
        val valueRegister = (read as OneRegisterInstruction).registerA
        val branchIndex =
            (index + 1 until instructions.size).firstOrNull { candidate ->
                val opcode = instructions[candidate].opcode
                instructions[candidate] is OffsetInstruction || !opcode.canContinue()
            } ?: return@mapNotNull null
        val branch = instructions[branchIndex]
        if (branch.opcode != Opcode.IF_EQZ && branch.opcode != Opcode.IF_NEZ) return@mapNotNull null
        val branchRegister = (branch as OneRegisterInstruction).registerA
        field.takeIf { instructions.valueReachesRegister(index, valueRegister, branchIndex, branchRegister) }
    }.distinctBy(FieldReference::toString)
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
            val mainActivityMatch =
                requireExactlyOne(
                    "NewX MainActivity.onCreate",
                    MainActivityOnCreateFingerprint.scopedMatchAllOrNull().orEmpty(),
                )
            val flagOverride =
                resolveNewContextMenuFlagOverride(
                    toolbarMethod = selectionToolbarMatch.originalMethod,
                    onCreateMethod = mainActivityMatch.originalMethod,
                )
            patchMainActivityContextMenuFlag(
                onCreateMethod = mainActivityMatch.method,
                sputIndex = flagOverride.writeIndex,
                flagField = flagOverride.flagField,
                nativeTextSelectionMenu = nativeTextSelectionMenu,
            )

            val processTextMatch =
                requireExactlyOne(
                    "NewX Compose ProcessText context-menu builder",
                    ComposeProcessTextItemsFingerprint.scopedMatchAllOrNull().orEmpty(),
                )
            val processTextMethod = processTextMatch.method
            val hookedProcessTextMethod = patchComposeProcessTextBuilder(processTextMethod)
            if (hookedProcessTextMethod !== processTextMethod) {
                val processTextClass = mutableClassDefBy(processTextMatch.originalClassDef.type)
                processTextClass.methods.remove(processTextMethod)
                processTextClass.methods.add(hookedProcessTextMethod)
            }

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
                // A manifest may split <queries> across several elements; look in all of them and
                // append only to the first (or a new one) when a declaration is missing.
                val existingQueries = manifest.root.elements("queries").toList()
                val queries = existingQueries.firstOrNull() ?: manifest.root.appendChild("queries") {}

                val hasProcessTextQuery =
                    existingQueries.flatMap { it.elements("intent") }.any { intent ->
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
                    existingQueries.flatMap { it.elements("package") }.any { pkg ->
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
