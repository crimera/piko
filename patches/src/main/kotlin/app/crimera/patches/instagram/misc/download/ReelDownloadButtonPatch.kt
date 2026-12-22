/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.download

import app.crimera.patches.instagram.entity.decoder.CURRENT_MEDIA_FIELD
import app.crimera.patches.instagram.entity.decoder.MEDIA_CLASS_NAME
import app.crimera.patches.instagram.entity.decoder.decoderEntity
import app.crimera.patches.instagram.misc.extension.sharedExtensionPatch
import app.crimera.patches.instagram.misc.overflowMenuButton.reels.ClipsItemStateToStringFingerprint
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.DOWNLOAD_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.PREF_DESCRIPTOR
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.newInstance
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resourceLiteral
import app.morphe.patcher.string
import app.morphe.patcher.util.getMutableMethod
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.util.MethodUtil

private const val REEL_DOWNLOAD_DESCRIPTOR = "$DOWNLOAD_DESCRIPTOR/ReelDownload;"

private const val CONTEXT_DESCRIPTOR = "Landroid/content/Context;"
private const val COLOR_FILTER_DESCRIPTOR = "Landroid/graphics/ColorFilter;"
private const val COLOR_STATE_LIST_DESCRIPTOR = "Landroid/content/res/ColorStateList;"
private const val DRAWABLE_DESCRIPTOR = "Landroid/graphics/drawable/Drawable;"
private const val SCALE_TYPE_DESCRIPTOR = "Landroid/widget/ImageView\$ScaleType;"
private const val CHAR_SEQUENCE_DESCRIPTOR = "Ljava/lang/CharSequence;"
private const val FUNCTION1_DESCRIPTOR = "Lkotlin/jvm/functions/Function1;"
private const val IS_RESUMED = "Landroidx/fragment/app/Fragment;->isResumed()Z"

/** Names of the view properties the tap and long press handlers are stored under. */
private const val ON_CLICK_PROPERTY = "ON_CLICK"
private const val ON_LONG_CLICK_PROPERTY = "ON_LONG_CLICK"

/** The reels save button: its component sets this id and tag on its icon. */
private const val REEL_SAVE_BUTTON_ID = "save_button"

private const val IS_ENABLED = "$REEL_DOWNLOAD_DESCRIPTOR->isEnabled()Z"
private const val REGISTER = "$REEL_DOWNLOAD_DESCRIPTOR->register($OBJECT_DESCRIPTOR)V"
private const val BEGIN = "$REEL_DOWNLOAD_DESCRIPTOR->begin($OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR)V"
private const val ICON = "$REEL_DOWNLOAD_DESCRIPTOR->icon($DRAWABLE_DESCRIPTOR)$DRAWABLE_DESCRIPTOR"
private const val SELECTED = "$REEL_DOWNLOAD_DESCRIPTOR->selected(Z)Z"
private const val DESCRIPTION =
    "$REEL_DOWNLOAD_DESCRIPTOR->description($CHAR_SEQUENCE_DESCRIPTOR)$CHAR_SEQUENCE_DESCRIPTOR"
private const val VIEW_ID = "$REEL_DOWNLOAD_DESCRIPTOR->viewId(I)I"
private const val CLICK = "$REEL_DOWNLOAD_DESCRIPTOR->click($FUNCTION1_DESCRIPTOR)$FUNCTION1_DESCRIPTOR"
private const val LONG_CLICK = "$REEL_DOWNLOAD_DESCRIPTOR->longClick($FUNCTION1_DESCRIPTOR)$FUNCTION1_DESCRIPTOR"

private val STATIC_INVOKE_OPCODES = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)

internal val reelDialogPlaybackPatch = patch {
    compatibleWith(COMPATIBILITY_INSTAGRAM)
    dependsOn(sharedExtensionPatch)
    execute {
        bridgeDialogPlayback()
    }
}

/**
 * Reels download button. The reels action column is a Litho UFI: like, comment, repost, share and save
 * are separate components, and views added by hand are rejected. The save button component (the
 * `ClipsSaveButtonComponent`) is therefore built a second time, right before the real one, and
 * registered with the extension. The hooks in its render method change only registered copies: the
 * icon, the tap and long press handlers, the selected state and the view id. The other handlers the
 * render method sets (impression logging) are left alone: the impression one fires whenever a reel is
 * shown.
 *
 * Every obfuscated member is resolved by behavior:
 *  - the component is the one render method that sets the `save_button` id and tag,
 *  - the builder is the one method that returns that component by constructing it,
 *  - the `Media` is reached through the one field path from the component to a `Media`
 *    (component state, then the item model), and the context through the one field path from the
 *    render composer to a `Context`.
 */
val reelDownloadButtonPatch = patch {
    compatibleWith(COMPATIBILITY_INSTAGRAM)
    dependsOn(sharedExtensionPatch, settingsPatch, decoderEntity, reelDialogPlaybackPatch)
    execute {
        injectReelDownloadButton()
        enableSettings("reelDownloadButton")
    }
}

/** The route from the save component to its `Media`: component field, then model field, then `Media` field. */
private class ReelMediaPath(
    val state: FieldReference,
    val model: FieldReference,
    val media: FieldReference,
)

private class ReelContextPath(
    val holder: FieldReference,
    val context: FieldReference,
)

private fun ClassDef.fieldsOfType(type: String): List<Field> = instanceFields.filter { it.type == type }

private fun injectReelDownloadButton() {
    val render = ReelSaveButtonRenderFingerprint.method
    val componentType = render.definingClass
    val componentClass = classDefBy(componentType)
    val composerType = render.parameterTypes.single().toString()

    val userSessionField =
        requireOne("UserSession field of $componentType", componentClass.fieldsOfType(USER_SESSION_DESCRIPTOR))
    val tintField =
        requireOne("ColorFilter field of $componentType", componentClass.fieldsOfType(COLOR_FILTER_DESCRIPTOR))
    val mediaPath = reelMediaPath(componentClass)
    val itemState = ClipsItemStateToStringFingerprint.originalClassDef
    val itemStateField = requireOne("reel item state field",
        classDefBy(mediaPath.state.type).fieldsOfType(itemState.type))
    val carouselStateField = requireOne("reel carousel state field", itemState.fieldsOfType(CURRENT_MEDIA_FIELD.definingClass))
    val contextPath = reelContextPath(composerType)

    val builder = reelSaveBuilderFingerprint(componentType).originalMethod
    val builderCallSites = reelBuilderCallSites(builder, componentType)

    hookSaveRender(render, composerType, mediaPath.state.type)
    hookBuilderCallSites(builder, builderCallSites)
    bridgeClickView()

    bridge("media", 2, """
        check-cast p0, $componentType
        iget-object v0, p0, ${mediaPath.state}
        if-eqz v0, :none
        iget-object v0, v0, ${mediaPath.model}
        if-eqz v0, :none
        iget-object v0, v0, ${mediaPath.media}
        return-object v0
        :none
        const/4 v0, 0
        return-object v0
    """)
    bridge("currentIndex", 2, """
        check-cast p0, $componentType
        iget-object v0, p0, ${mediaPath.state}
        if-eqz v0, :first
        iget-object v0, v0, $itemStateField
        if-eqz v0, :first
        iget-object v0, v0, $carouselStateField
        if-eqz v0, :first
        iget v0, v0, $CURRENT_MEDIA_FIELD
        return v0
        :first
        const/4 v0, 0
        return v0
    """)
    bridge("session", 2, """
        check-cast p0, $componentType
        iget-object v0, p0, $userSessionField
        return-object v0
    """)
    bridge("tint", 2, """
        check-cast p0, $componentType
        iget-object v0, p0, $tintField
        return-object v0
    """)
    bridge("context", 2, """
        check-cast p0, $composerType
        iget-object v0, p0, ${contextPath.holder}
        if-eqz v0, :none
        iget-object v0, v0, ${contextPath.context}
        return-object v0
        :none
        const/4 v0, 0
        return-object v0
    """)
}

private fun bridgeClickView() {
    val view = "Landroid/view/View;"
    val click = Fingerprint(
        name = "onClick", parameters = listOf(view), returnType = "V",
        filters = listOf(
            string("onClick_<cls>"),
            fieldAccess(opcode = Opcode.IPUT_OBJECT, type = view),
            methodCall(
                opcode = Opcode.INVOKE_VIRTUAL, parameters = listOf(OBJECT_DESCRIPTOR),
                returnType = OBJECT_DESCRIPTOR, location = MatchAfterImmediately(),
            ),
        ),
    ).instructionMatches
    val tapView = click[1].fieldReference
    val longPressView = Fingerprint(
        name = "onLongClick", parameters = listOf(view), returnType = "Z",
        filters = listOf(
            fieldAccess(opcode = Opcode.IPUT_OBJECT, type = view),
            methodCall(smali = click[2].methodReference.toString(), location = MatchAfterImmediately()),
        ),
    ).instructionMatches.first().fieldReference

    // Litho dispatches a different event class for a long press.
    bridge("eventView", 2, """
        instance-of v0, p0, ${tapView.definingClass}
        if-eqz v0, :long_press
        check-cast p0, ${tapView.definingClass}
        iget-object v0, p0, $tapView
        return-object v0
        :long_press
        instance-of v0, p0, ${longPressView.definingClass}
        if-eqz v0, :none
        check-cast p0, ${longPressView.definingClass}
        iget-object v0, p0, $longPressView
        return-object v0
        :none
        const/4 v0, 0
        return-object v0
    """)
}

private fun bridgeDialogPlayback() {
    // More options can be installed without the download button. Read the item type from the player.
    val pauseFingerprint = Fingerprint(
        isStatic = false, parameters = listOf("Ljava/lang/String;", "Z", "Z"), returnType = "V",
        filters = listOf(
            methodCall(
                name = "getId", parameters = emptyList(), returnType = "Ljava/lang/String;",
                opcode = Opcode.INVOKE_VIRTUAL,
            ),
            string("ClipsVideoPlayerController.pauseCurrentPlayer pauseReason=", location = MatchAfterImmediately()),
        ),
    )
    val pause = pauseFingerprint.originalMethod
    val itemType = pauseFingerprint.instructionMatches.first().methodReference.definingClass
    val controller = pause.definingClass
    bridgePlayerController(pause)
    bridgeUnpausedItem(controller, itemType, ClipsItemStateToStringFingerprint.originalClassDef.type)

    // Use the native dialog's player calls without also hiding its unrelated overlay.
    val dialog = Fingerprint(
        parameters = emptyList(), returnType = "V",
        filters = listOf(string("dialog"), methodCall(smali = pause.toString())),
    ).originalClassDef
    val resume = Fingerprint(
        definingClass = dialog.type, parameters = emptyList(), returnType = "V",
        filters = listOf(
            string("resume"),
            methodCall(
                definingClass = controller, parameters = listOf("Ljava/lang/String;"),
                returnType = "V", opcode = Opcode.INVOKE_VIRTUAL,
            ),
        ),
    ).instructionMatches.last().methodReference
    bridge("pausePlayer", 4, """
        check-cast p0, $controller
        const-string v0, "dialog"
        const/4 v1, 0
        const/4 v2, 1
        invoke-virtual {p0, v0, v1, v2}, $pause
        return-void
    """)
    bridge("resumePlayer", 2, """
        check-cast p0, $controller
        const-string v0, "resume"
        invoke-virtual {p0, v0}, $resume
        return-void
    """)
}

private fun bridgePlayerController(pause: MethodReference) {
    val viewer = Fingerprint(
        isStatic = false, parameters = emptyList(), returnType = "V",
        filters = listOf(
            fieldAccess(definingClass = "this", opcode = Opcode.IGET_OBJECT),
            string("clipsViewerFragmentController"),
            fieldAccess(type = pause.definingClass, opcode = Opcode.IGET_OBJECT),
            string("swipe_to_camera", location = MatchAfterImmediately()),
            methodCall(smali = pause.toString()),
        ),
    ).instructionMatches
    val host = viewer[0].fieldReference
    val player = viewer[2].fieldReference
    require(host.type == player.definingClass) { "Unexpected Reels viewer controller path" }
    bridge("playerController", 2, """
        instance-of v0, p0, ${host.definingClass}
        if-eqz v0, :none
        check-cast p0, ${host.definingClass}
        invoke-virtual {p0}, $IS_RESUMED
        move-result v0
        if-eqz v0, :none
        iget-object v0, p0, $host
        if-eqz v0, :none
        iget-object v0, v0, $player
        return-object v0
        :none
        const/4 v0, 0
        return-object v0
    """)
}

private fun bridgeUnpausedItem(controller: String, itemType: String, stateType: String) {
    // The viewer distinguishes a manual pause from the position saved when leaving a reel.
    val selection = Fingerprint(
        definingClass = controller, isStatic = false, parameters = emptyList(), returnType = "Z",
        filters = listOf(
            methodCall(definingClass = "this", parameters = emptyList(), returnType = "L", opcode = Opcode.INVOKE_VIRTUAL),
            methodCall(parameters = emptyList(), returnType = itemType, opcode = Opcode.INVOKE_INTERFACE),
            methodCall(smali = IS_RESUMED),
            methodCall(parameters = listOf(itemType), returnType = stateType, opcode = Opcode.INVOKE_INTERFACE),
            methodCall(definingClass = stateType, parameters = emptyList(), returnType = "Z", opcode = Opcode.INVOKE_VIRTUAL),
        ),
    ).instructionMatches
    val pager = selection[0].methodReference
    val current = selection[1].methodReference
    val state = selection[3].methodReference
    val paused = selection[4].methodReference
    require(pager.returnType == current.definingClass && pager.returnType == state.definingClass) {
        "Unexpected Reels pager for the selected item and playback state"
    }
    bridge("unpausedItem", 3, """
        check-cast p0, $controller
        invoke-virtual {p0}, $pager
        move-result-object v0
        invoke-interface {v0}, $current
        move-result-object v1
        if-eqz v1, :none
        invoke-interface {v0, v1}, $state
        move-result-object v0
        invoke-virtual {v0}, $paused
        move-result v0
        if-nez v0, :none
        return-object v1
        :none
        const/4 v1, 0
        return-object v1
    """)
}

/**
 * The save button component's render method: the only one that carries the [REEL_SAVE_BUTTON_ID]
 * id literal together with the [REEL_SAVE_BUTTON_ID] tag string.
 */
private object ReelSaveButtonRenderFingerprint : Fingerprint(
    isStatic = false,
    parameters = listOf("L"),
    filters = listOf(
        resourceLiteral(ResourceType.ID, REEL_SAVE_BUTTON_ID),
        string(REEL_SAVE_BUTTON_ID),
    )
)

private fun reelMediaPath(componentClass: ClassDef): ReelMediaPath =
    requireOne(
        "Media field path from ${componentClass.type}",
        componentClass.instanceFields.flatMap { state ->
            val stateClass = classDefByOrNull(state.type) ?: return@flatMap emptyList()
            stateClass.instanceFields.flatMap { model ->
                val modelClass = classDefByOrNull(model.type) ?: return@flatMap emptyList()
                modelClass.fieldsOfType(MEDIA_CLASS_NAME).map { media -> ReelMediaPath(state, model, media) }
            }
        },
        describe = { "${it.state}.${it.model}.${it.media}" },
    )

private fun reelContextPath(composerType: String): ReelContextPath =
    requireOne(
        "Context field path from $composerType",
        classDefBy(composerType).instanceFields.flatMap { holder ->
            val holderClass = classDefByOrNull(holder.type) ?: return@flatMap emptyList()
            holderClass.fieldsOfType(CONTEXT_DESCRIPTOR).map { context -> ReelContextPath(holder, context) }
        },
        describe = { "${it.holder}.${it.context}" },
    )

/** The method outside the component that returns it by constructing it. */
private fun reelSaveBuilderFingerprint(componentType: String) = Fingerprint(
    returnType = componentType,
    filters = listOf(newInstance(componentType)),
    custom = { _, classDef ->
        classDef.type != componentType
    }
)

private class BuilderCallSite(
    val method: Method,
    val index: Int,
)

/** Every call of [builder] in its own class: the action column builds the save button in each of its layouts. */
private fun reelBuilderCallSites(
    builder: Method,
    componentType: String,
): List<BuilderCallSite> {
    val sites =
        classDefBy(builder.definingClass).methods.flatMap { method ->
            val instructions = method.implementation?.instructions?.toList().orEmpty()
            instructions.indices
                .filter { index -> instructions[index].getReference<MethodReference>()?.sameSignatureAs(builder) == true }
                .map { index -> BuilderCallSite(method, index) }
        }
    if (sites.isEmpty()) throw PatchException("No call of the reels save component builder $builder")
    if (builder.returnType != componentType) throw PatchException("Builder $builder does not return $componentType")
    return sites
}

/**
 * Builds a second save component before every real one and registers it. The call is re-issued with the
 * registers it already uses, and the copy goes into the same list right before the real component.
 */
private fun hookBuilderCallSites(
    builder: Method,
    sites: List<BuilderCallSite>,
) {
    val caller = requireOne("caller of $builder", sites.map { it.method }.distinct())
    val instructions = caller.implementation!!.instructions.toList()
    val mutableCaller = caller.getMutableMethod()
    val countBuilder = Fingerprint(
        definingClass = builder.definingClass,
        filters = listOf(string("save_count")),
    ).method
    sites.sortedByDescending { it.index }.forEach { site ->
        val call = instructions[site.index]
        val result = instructions[site.index + 1]
        if (result.opcode != Opcode.MOVE_RESULT_OBJECT || result.registersUsed.size != 1) {
            throw PatchException("Builder call does not keep its result in $caller")
        }
        val resultRegister = result.registersUsed.single()
        val addIndex = site.index + 2
        val add = instructions[addIndex]
        val addReference = add.getReference<MethodReference>()
            ?: throw PatchException("Missing collector after $builder")
        val addRegisters = add.registersUsed
        if (add.opcode != Opcode.INVOKE_VIRTUAL || addRegisters.size != 2 ||
            addRegisters[1] != resultRegister || addReference.parameterTypes.size != 1 ||
            addReference.returnType != "V"
        ) throw PatchException("Unexpected collector after $builder")
        val collector = addRegisters.first()
        val countCall = instructions[addIndex + 1]
        val countResult = instructions[addIndex + 2]
        val countAdd = instructions[addIndex + 3]
        if (countCall.getReference<MethodReference>()?.sameSignatureAs(countBuilder) != true ||
            countCall.registersUsed != call.registersUsed ||
            countResult.opcode != Opcode.MOVE_RESULT_OBJECT ||
            countResult.registersUsed != listOf(resultRegister) ||
            countAdd.getReference<MethodReference>() != addReference ||
            countAdd.opcode != add.opcode || countAdd.registersUsed != addRegisters
        ) throw PatchException("Expected the save count immediately after the save icon in $caller")

        // The native save state also creates a separate count component. Hide both, keeping the download copy.
        val show = mutableCaller.reserveFreeRegisters(
            addIndex, 1, 255, mutableCaller.parameterBlock() + addRegisters,
        ).single()
        mutableCaller.addInstructions(
            addIndex,
            """
                const/16 v$show, 1
                invoke-static/range {v$show .. v$show}, $PREF_DESCRIPTOR->showReelSaveIcon(Z)Z
                move-result v$show
                if-eqz v$show, :after_save_count
            """.trimIndent(),
            ExternalLabel("after_save_count", mutableCaller.getInstruction(addIndex + 4)),
        )

        val registers = mutableCaller.reserveFreeRegisters(
            site.index, 2, 15,
            mutableCaller.parameterBlock() + call.registersUsed + collector,
        )
        val copy = registers[0]
        val list = registers[1]
        mutableCaller.addInstructions(
            site.index,
            """
                invoke-static {}, $IS_ENABLED
                move-result v$copy
                if-eqz v$copy, :original_save
                ${invokeOriginal(call, builder)}
                move-result-object v$copy
                if-eqz v$copy, :original_save
                invoke-static {v$copy}, $REGISTER
                move-object/from16 v$list, v$collector
                invoke-virtual {v$list, v$copy}, $addReference
            """.trimIndent(),
            ExternalLabel("original_save", mutableCaller.getInstruction(site.index)),
        )
    }
}

private fun invokeOriginal(instruction: Instruction, method: MethodReference): String {
    val registers = instruction.registersUsed
    val opcode = instruction.opcode.name
    val operands = if (opcode.endsWith("/range")) {
        if (registers.zipWithNext().any { (a, b) -> b != a + 1 }) {
            throw PatchException("Nonconsecutive range invocation of $method")
        }
        "{v${registers.first()} .. v${registers.last()}}"
    } else registers.joinToString(prefix = "{", postfix = "}") { "v$it" }
    return "$opcode $operands, $method"
}

private fun MethodReference.sameSignatureAs(other: MethodReference): Boolean =
    MethodUtil.methodSignaturesMatch(this, other)

private fun bridge(name: String, registers: Int, body: String) {
    val original = Fingerprint(definingClass = REEL_DOWNLOAD_DESCRIPTOR, name = name).method
    val replacement = ImmutableMethod(
        original.definingClass, original.name, original.parameters, original.returnType,
        original.accessFlags, original.annotations, original.hiddenApiRestrictions,
        MutableMethodImplementation(registers),
    ).toMutable().apply { addInstructions(0, body.trimIndent()) }
    mutableClassDefBy(original.definingClass).methods.apply {
        remove(original)
        add(replacement)
    }
}

/**
 * True when the setter [reference] stores its value under the view property named [propertyName]: the
 * setter reads an enum constant, and that enum's static initializer names the constant.
 */
internal fun setsViewProperty(
    reference: MethodReference,
    propertyName: String,
): Boolean {
    val setter =
        requireOne(
            "modifier setter $reference",
            classDefBy(reference.definingClass).methods.filter { it.sameSignatureAs(reference) },
        )
    return setter.implementation?.instructions?.toList().orEmpty().any { instruction ->
        val field = instruction.getReference<FieldReference>()
        instruction.opcode == Opcode.SGET_OBJECT && field != null && enumConstantName(field) == propertyName
    }
}

/** The name an enum constant is created with, read from the static initializer that stores it. */
private fun enumConstantName(constant: FieldReference): String? {
    val enumClass = classDefByOrNull(constant.definingClass) ?: return null
    if (!AccessFlags.ENUM.isSet(enumClass.accessFlags)) return null
    val initializer =
        requireOne(
            "static initializer of ${enumClass.type}",
            enumClass.methods.filter { it.name == "<clinit>" },
        )
    // The constant's name is the last string loaded before the store that keeps the constant.
    var lastString: String? = null
    initializer.implementation?.instructions?.toList().orEmpty().forEach { instruction ->
        instruction.getReference<StringReference>()?.let { lastString = it.string }
        val stored = instruction.getReference<FieldReference>()
        if (instruction.opcode == Opcode.SPUT_OBJECT && stored != null && stored.name == constant.name) return lastString
    }
    return null
}

/**
 * The render context identifies registered copies; ordinary save components keep their original values.
 */
private fun hookSaveRender(
    render: MutableMethod,
    composerType: String,
    stateType: String,
) {
    val instructions = render.implementation?.instructions?.toList().orEmpty()
    val thisRegister = render.p0Register
    val composerRegister = render.parameterRegister(composerType)

    fun staticCalls(matches: (MethodReference) -> Boolean): List<Int> =
        instructions.indices.filter { index ->
            val instruction = instructions[index]
            instruction.opcode in STATIC_INVOKE_OPCODES && instruction.getReference<MethodReference>()?.let(matches) == true
        }

    fun parameters(reference: MethodReference) = reference.parameterTypes.map { it.toString() }

    // Modifier setters take the modifier and a value and return the modifier.
    fun modifierSetter(
        reference: MethodReference,
        value: String,
    ) = parameters(reference).size == 2 &&
        parameters(reference)[1] == value &&
        reference.returnType == parameters(reference)[0]

    // Handler setters take a modifier and a Function1 and are told apart by the view property they set.
    val clickSetters =
        staticCalls { reference ->
            modifierSetter(reference, FUNCTION1_DESCRIPTOR) && setsViewProperty(reference, ON_CLICK_PROPERTY)
        }
    // The tap handler is set once on the icon's modifier chain, and once more in the layout that wraps
    // its handlers. The long press handler is set the same way.
    if (clickSetters.size != 2) {
        throw PatchException("Expected two tap handler setters in $render, found ${clickSetters.size}: $clickSetters")
    }
    val longClickSetters =
        staticCalls { reference ->
            modifierSetter(reference, FUNCTION1_DESCRIPTOR) && setsViewProperty(reference, ON_LONG_CLICK_PROPERTY)
        }
    if (longClickSetters.size != 2) {
        throw PatchException("Expected two long press handler setters in $render, found ${longClickSetters.size}: $longClickSetters")
    }
    val idSetters = staticCalls { modifierSetter(it, "I") }
    if (idSetters.size != 2) {
        throw PatchException("Expected two view id setters in $render, found ${idSetters.size}: $idSetters")
    }
    val descriptionSetter = requireOne("content description setter in $render", staticCalls { modifierSetter(it, CHAR_SEQUENCE_DESCRIPTOR) })

    val iconConstructor =
        requireOne(
            "icon constructor in $render",
            instructions.indices.filter { index ->
                val reference = instructions[index].getReference<MethodReference>() ?: return@filter false
                reference.name == "<init>" &&
                    parameters(reference).take(3) == listOf(COLOR_STATE_LIST_DESCRIPTOR, DRAWABLE_DESCRIPTOR, SCALE_TYPE_DESCRIPTOR)
            },
        )
    val savedFlagRead =
        requireOne(
            "saved flag read from $stateType in $render",
            instructions.indices.filter { index ->
                val instruction = instructions[index]
                instruction.opcode == Opcode.IGET_BOOLEAN &&
                    instruction.getReference<FieldReference>()?.definingClass == stateType
            },
        )

    val hooks = mutableListOf<Pair<Int, () -> Unit>>()
    fun insert(index: Int, body: String) {
        hooks += index to { render.addInstructions(index, body.trimIndent()) }
    }

    if (composerRegister != thisRegister + 1) throw PatchException("Unexpected render parameters")
    insert(0, "invoke-static/range {v$thisRegister .. v$composerRegister}, $BEGIN")

    fun replace(index: Int, register: Int, reference: String, objectResult: Boolean) {
        if (register > 255) throw PatchException("Result register too high in $render")
        insert(index, """
            invoke-static/range {v$register .. v$register}, $reference
            ${if (objectResult) "move-result-object" else "move-result"} v$register
        """)
    }

    replace(iconConstructor, instructions[iconConstructor].registersUsed[2], ICON, true)
    clickSetters.forEach { replace(it, instructions[it].registersUsed[1], CLICK, true) }
    for (index in longClickSetters) {
        val (modifier, handler) = instructions[index].registersUsed
        val result = instructions[index + 1]
        if (handler > 255 || result.opcode != Opcode.MOVE_RESULT_OBJECT) {
            throw PatchException("Unexpected long press setter in $render")
        }
        // The native setter requires a handler. Without one, pass the incoming modifier through.
        hooks += index to {
            render.addInstructions(
                index,
                """
                    invoke-static/range {v$handler .. v$handler}, $LONG_CLICK
                    move-result-object v$handler
                    if-nez v$handler, :set_handler
                    move-object/16 v${result.registersUsed.single()}, v$modifier
                    goto :after_setter
                """.trimIndent(),
                ExternalLabel("set_handler", render.getInstruction(index)),
                ExternalLabel("after_setter", render.getInstruction(index + 2)),
            )
        }
    }
    idSetters.forEach { replace(it, instructions[it].registersUsed[1], VIEW_ID, false) }
    replace(descriptionSetter, instructions[descriptionSetter].registersUsed[1], DESCRIPTION, true)
    replace(savedFlagRead + 1, instructions[savedFlagRead].registersUsed[0], SELECTED, false)

    // Clear the rendering context on every normal exit, so the thread cannot retain an Activity.
    instructions.indices.filter { instructions[it].opcode == Opcode.RETURN_OBJECT }.forEach {
        insert(it, "invoke-static {}, $REEL_DOWNLOAD_DESCRIPTOR->end()V")
    }
    hooks.sortedByDescending { it.first }.forEach { (_, applyHook) -> applyHook() }
}
