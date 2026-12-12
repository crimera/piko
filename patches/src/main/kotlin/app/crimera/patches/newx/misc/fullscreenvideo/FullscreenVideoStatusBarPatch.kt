/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.fullscreenvideo

import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.fieldReference
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.newx.models.fieldForToStringLabel
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXTENSION_PACKAGE
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val COMPOSE_RUNTIME = "Landroidx/compose/runtime/"
private const val COMPOSER = "Landroidx/compose/runtime/Composer;"
private const val OBJECT = "Ljava/lang/Object;"
private const val WINDOW = "Landroid/view/Window;"
private const val EFFECT = "$EXTENSION_PACKAGE/misc/FullscreenVideoStatusBar;"
private const val CLEANUP = "$EXTENSION_PACKAGE/misc/FullscreenVideoStatusBar\$Cleanup;"
private const val VIDEO_TAB = "Lcom/x/video/tab/"
private const val VIDEO_ARGUMENTS_LABEL = "VideoTabArgs(pinnedPost="
private const val PLAYLIST_LABEL = ", boundedPlaylist="
private const val CHROME_STATE = "Lcom/x/ui/immersive/chrome/s;"
private const val FUNCTION0 = "Lkotlin/jvm/functions/Function0;"
private const val FUNCTION1 = "Lkotlin/jvm/functions/Function1;"
private const val GET_WINDOW = "Lcom/x/ui/common/ports/c;->m($COMPOSER)$WINDOW"
private const val OPEN_EFFECT = "$EFFECT->effect(${WINDOW}Z)$FUNCTION1"
private const val CONTROLS_CHANGED = "$EFFECT->controlsChanged(${WINDOW}Z)V"
private const val DISMISS_ON_BACK = "$EFFECT->dismissOnBack($WINDOW$FUNCTION0$OBJECT)Z"
private val videoBackHandlerParameters = List(5) { FUNCTION0 } + listOf(COMPOSER, "I")
private val videoRendererParameters = listOf(
    VIDEO_TAB, "Landroidx/compose/ui/Modifier;", "Z", VIDEO_TAB, "Z", "Lcom/x/ui/common/ads/d;",
) + List(6) { "Z" } + listOf(VIDEO_TAB, "Lcom/x/ui/immersive/chrome/r;", COMPOSER, "I")

// DisposableEffect(key, callback, composer) creates a lifecycle observer from the callback.
private object DisposableEffectFingerprint : Fingerprint(
    definingClass = COMPOSE_RUNTIME,
    parameters = listOf(OBJECT, FUNCTION1, COMPOSER),
    returnType = "V",
    filters = listOf(
        methodCall(
            definingClass = COMPOSE_RUNTIME,
            name = "<init>",
            parameters = listOf(FUNCTION1),
            returnType = "V",
            opcodes = listOf(Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE),
        ),
    ),
    custom = { method, _ -> AccessFlags.STATIC.isSet(method.accessFlags) },
)

private fun resolveCleanupInterface(observerConstructor: MethodReference): String {
    val observers = classDefBy(observerConstructor.definingClass).methods
    val disposalInterfaces = observers
        .flatMap { it.implementation?.instructions?.toList().orEmpty() }
        .filter { it.opcode == Opcode.INVOKE_INTERFACE || it.opcode == Opcode.INVOKE_INTERFACE_RANGE }
        .mapNotNull { it.getReference<MethodReference>() }
        .filter {
            it.name == "dispose" && it.parameterTypes.isEmpty() && it.returnType == "V" &&
                it.definingClass.startsWith(COMPOSE_RUNTIME)
        }
        .map { it.definingClass }
        .distinct()
    val cleanupInterface = requireExactlyOne("NewX Compose disposal interface", disposalInterfaces)
    if (!AccessFlags.INTERFACE.isSet(classDefBy(cleanupInterface).accessFlags)) {
        throw PatchException("Expected the NewX Compose disposal interface: $cleanupInterface")
    }
    return cleanupInterface
}

// The immersive player has a separate route from the media gallery. Its screen
// stays composed while the active video changes or while its controls are hidden.
private fun immersiveVideoFingerprint(videoScreen: String) = Fingerprint(
    definingClass = "Lcom/x/android/main/helpers/",
    name = "invoke",
    returnType = OBJECT,
    filters = listOf(
        methodCall(
            definingClass = videoScreen,
            parameters = videoRendererParameters,
            returnType = "V",
            opcodes = listOf(Opcode.INVOKE_STATIC_RANGE),
        ),
    ),
)

// The viewer's Back handler reads the current chrome state at the pager level.
// Each pager page can also compose chrome, including pages that aren't visible.
private fun videoChromeStateFingerprint(backHandler: MethodReference) = Fingerprint(
    definingClass = backHandler.definingClass,
    returnType = "V",
    filters = listOf(methodCall(reference = backHandler)),
)

private object VideoBackHandlerFingerprint : Fingerprint(
    definingClass = VIDEO_TAB,
    parameters = videoBackHandlerParameters,
    returnType = "V",
    filters = listOf(
        fieldAccess(opcode = Opcode.SGET_OBJECT, definingClass = CHROME_STATE, name = "VISIBLE", type = CHROME_STATE),
        methodCall(
            parameters = listOf("I", "I", COMPOSER, FUNCTION0, "Z"),
            returnType = "V",
            opcodes = listOf(Opcode.INVOKE_STATIC),
        ),
    ),
    custom = { method, _ -> AccessFlags.STATIC.isSet(method.accessFlags) },
)

private object VideoArgumentsFingerprint : Fingerprint(
    definingClass = "Lcom/x/navigation/",
    name = "toString",
    returnType = "Ljava/lang/String;",
    filters = listOf(string(VIDEO_ARGUMENTS_LABEL), string(PLAYLIST_LABEL)),
)

private fun resolveRouteArgumentsField(route: Method, argumentsType: String): FieldReference {
    val instructions = route.implementation?.instructions?.toList().orEmpty()
    val cast = requireExactlyOne(
        "NewX VideoTabArgs cast",
        instructions.filter {
            it.opcode == Opcode.CHECK_CAST && it.getReference<TypeReference>()?.type == argumentsType
        },
    ) as OneRegisterInstruction

    // R8 loads the lambda's captured fields before dispatching its different invoke bodies.
    val captures = instructions.takeWhile { it.opcode != Opcode.PACKED_SWITCH && it.opcode != Opcode.SPARSE_SWITCH }
        .mapNotNull {
            if (it.opcode != Opcode.IGET_OBJECT || (it as TwoRegisterInstruction).registerA != cast.registerA) {
                null
            } else {
                it.getReference<FieldReference>()?.takeIf { field ->
                    field.definingClass == route.definingClass && field.type == OBJECT
                }
            }
        }
    return requireExactlyOne("NewX captured VideoTabArgs field", captures)
}

@Suppress("unused")
val newXFullscreenVideoStatusBarPatch =
    patch(
        name = "NewX: Hide status bar in fullscreen video",
        description = "Adds a setting to fade the status bar and gesture indicator with fullscreen video controls.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        newXToggle(
            id = "newx.post_actions_media.hide_fullscreen_video_status_bar",
            category = Categories.POST_ACTIONS_MEDIA,
            strings = settingStrings("piko_newx_hide_fullscreen_video_status_bar"),
            order = 120,
            defaultValue = false,
        )

        execute {
            val disposableEffect = requireExactlyOne(
                "NewX single-key DisposableEffect",
                DisposableEffectFingerprint.scopedMatchAllOrNull().orEmpty(),
            )
            val observerConstructor = disposableEffect.instructionMatches.single()
                .instruction.getReference<MethodReference>()
                ?: throw PatchException("Expected the NewX Compose lifecycle observer constructor")
            val cleanupInterface = resolveCleanupInterface(observerConstructor)
            val backHandler = requireExactlyOne(
                "NewX video Back handler",
                VideoBackHandlerFingerprint.scopedMatchAllOrNull().orEmpty(),
            )
            val immersive = requireExactlyOne(
                "NewX immersive video route",
                immersiveVideoFingerprint(backHandler.originalMethod.definingClass).scopedMatchAllOrNull().orEmpty(),
            )
            val arguments = requireExactlyOne(
                "NewX VideoTabArgs",
                VideoArgumentsFingerprint.scopedMatchAllOrNull().orEmpty(),
            )
            val argumentsType = arguments.originalMethod.definingClass
            val argumentsField = resolveRouteArgumentsField(immersive.originalMethod, argumentsType)
            val pinnedPostField = arguments.fieldForToStringLabel(VIDEO_ARGUMENTS_LABEL)
            val boundedPlaylistField = arguments.fieldForToStringLabel(PLAYLIST_LABEL)
            val render = immersive.instructionMatches.single()
            val renderCall = render.instruction as? RegisterRangeInstruction
                ?: throw PatchException("Expected the NewX immersive video range invocation")
            if (renderCall.registerCount != 16) {
                throw PatchException("Unexpected NewX immersive video registers")
            }
            val routeComposer = renderCall.startRegister + 14
            val routeReceiver = immersive.method.p0Register
            val screen = requireExactlyOne(
                "NewX fullscreen video chrome state",
                videoChromeStateFingerprint(backHandler.originalMethod).scopedMatchAllOrNull().orEmpty(),
            )
            val state = screen.instructionMatches.single()
            val stateCall = state.instruction as? RegisterRangeInstruction
                ?: throw PatchException("Expected the NewX fullscreen video chrome range invocation")
            if (stateCall.registerCount != 7) {
                throw PatchException("Unexpected NewX fullscreen video chrome registers")
            }
            val stateSupplier = stateCall.startRegister
            val screenComposer = stateSupplier + 5
            val backDelegate = backHandler.instructionMatches.last()
            val backCall = backDelegate.instruction as? FiveRegisterInstruction
                ?: throw PatchException("Expected the NewX video Back handler invocation")
            if (backCall.registerCount != 5) throw PatchException("Unexpected NewX video Back handler arguments")
            val backComposer = backCall.registerE
            val backEnabled = backCall.registerG
            val backControls = backHandler.method.p0Register

            // Cleanup already declares dispose(). Bind it to the interface used by the host APK.
            mutableClassDefBy(CLEANUP).interfaces.add(cleanupInterface)

            // A pinned post or bounded playlist is opened over another screen.
            // The standalone Videos tab has neither.
            immersive.method.insertHook(
                index = render.index + 1,
                excludedRegisters = listOf(routeReceiver, routeComposer),
                relocateBranchTargets = false,
            ) {
                val window = scratchRegister(RegisterLimit.FOUR_BIT)
                val opened = scratchRegister(RegisterLimit.FOUR_BIT)
                val composer = scratchRegister(RegisterLimit.FOUR_BIT)

                move(window, routeReceiver, argumentsField.definingClass)
                iget(window, window, argumentsField)
                checkCast(window, argumentsType)
                iget(opened, window, pinnedPostField)
                ifNez(opened, Target.Local("opened_video"))
                iget(opened, window, boundedPlaylistField)
                ifNez(opened, Target.Local("opened_video"))
                constInt(opened, 0)
                goto(Target.Local("apply_effect"))
                label("opened_video")
                constInt(opened, 1)
                label("apply_effect")
                move(composer, routeComposer, COMPOSER)
                invokeStatic(methodReference(GET_WINDOW), composer)
                moveResult(window, WINDOW)
                invokeStatic(methodReference(OPEN_EFFECT), window, opened)
                moveResult(opened, FUNCTION1)
                invokeStatic(disposableEffect.originalMethod, window, opened, composer)
            }

            screen.method.insertHook(
                index = state.index + 1,
                excludedRegisters = listOf(stateSupplier, screenComposer),
                relocateBranchTargets = false,
            ) {
                val hidden = scratchRegister(RegisterLimit.FOUR_BIT)
                val window = scratchRegister(RegisterLimit.FOUR_BIT)

                invokeInterface(methodReference("$FUNCTION0->invoke()$OBJECT"), stateSupplier)
                moveResult(hidden, OBJECT)
                sget(window, fieldReference("$CHROME_STATE->HIDDEN:$CHROME_STATE"))
                ifNe(hidden, window, Target.Local("controls_visible"))
                constInt(hidden, 1)
                goto(Target.Local("update_bars"))
                label("controls_visible")
                constInt(hidden, 0)
                label("update_bars")
                invokeStatic(methodReference(GET_WINDOW), screenComposer)
                moveResult(window, WINDOW)
                invokeStatic(methodReference(CONTROLS_CHANGED), window, hidden)
            }

            // The native handler can reveal controls or leave landscape before dismissing the viewer.
            backHandler.method.insertHook(
                index = backDelegate.index,
                excludedRegisters = listOf(backComposer, backEnabled, backControls),
                relocateBranchTargets = false,
            ) {
                val window = scratchRegister(RegisterLimit.FOUR_BIT)
                val hidden = scratchRegister(RegisterLimit.FOUR_BIT)
                ifEqz(backEnabled, Target.Original)
                invokeStatic(methodReference(GET_WINDOW), backComposer)
                moveResult(window, WINDOW)
                sget(hidden, fieldReference("$CHROME_STATE->HIDDEN:$CHROME_STATE"))
                invokeStatic(methodReference(DISMISS_ON_BACK), window, backControls, hidden)
                moveResult(window, "Z")
                ifEqz(window, Target.Original)
                constInt(backEnabled, 0)
            }
        }
    }
