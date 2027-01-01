package app.crimera.patches.newx.timeline

import app.crimera.bytecode.Block
import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.fieldReference
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.misc.inlineactions.normalControlFlowSuccessors
import app.crimera.patches.newx.misc.inlineactions.parameterRegister
import app.crimera.patches.newx.misc.inlineactions.reachableIndicesFrom
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.SettingsRegistrationState
import app.crimera.patches.settings.ToggleSettingDefinition
import app.crimera.patches.settings.injectRead
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.util.MethodUtil

private const val OBJECT = "Ljava/lang/Object;"
private const val MOSAIC = "Lapp/morphe/extension/newx/timeline/TimelinePhotoMosaic;"
private const val GRID_GUARD = "$MOSAIC->supportsGrid(Ljava/util/List;)Z"

/**
 * R8 renames these models and moves composables between unrelated classes on every build, so the
 * data classes are found by their generated `toString` text and everything else by relationship.
 */
private fun mediaModel(label: String) = Fingerprint(
    definingClass = "Lcom/x/models/",
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(string("MediaContent$label(mediaId=")),
)

private fun modelType(label: String, text: String) = requireExactlyOne(
    "NewX $label",
    Fingerprint(
        definingClass = "Lcom/x/",
        name = "toString",
        returnType = "Ljava/lang/String;",
        parameters = emptyList(),
        filters = listOf(string(text)),
    ).scopedMatchAll(),
).originalMethod.definingClass

private class GridModels(
    val regularMedia: String,
    val carouselStyle: String,
    val mediaState: String,
    val mediaList: String,
    val mediaStyle: String,
    val nativeGridStyle: String,
    val nativeGridField: String,
    val sensitiveField: String,
    val itemTypes: List<String>,
)

/** Jumps to the stock code unless [media] is ordinary media with no per-item warning. Clobbers [work]. */
private fun Block.keepStockUnlessUncovered(models: GridModels, media: Int, work: Int) {
    instanceOf(work, media, models.regularMedia)
    ifEqz(work, Target.Original)
    checkCast(media, models.regularMedia)
    iget(work, media, fieldReference(models.sensitiveField))
    ifNez(work, Target.Original)
}

/** Jumps to the stock code unless the grid can draw [items]. Clobbers [work]. */
private fun Block.keepStockUnlessGridItems(items: Int, work: Int) {
    invokeStatic(methodReference(GRID_GUARD), items)
    moveResult(work, "Z")
    ifEqz(work, Target.Original)
}

/** Finds every X class and field the grid hook needs. */
private fun resolveGridModels(): GridModels {
    fun onlyInterface(type: String) =
        requireExactlyOne("interface of $type", classDefBy(type).interfaces.toList())

    fun onlyField(owner: String, type: String): String {
        val field = requireExactlyOne("$type field of $owner", classDefBy(owner).fields.filter { it.type == type })
        return "$owner->${field.name}:$type"
    }

    val regularMedia = modelType("regular media state", "RegularMedia(media=")
    val sensitiveMedia = modelType("per-item sensitive media", "PerItemSensitiveMedia(coveredMediaIds=")
    val carouselStyle = modelType("carousel style", "Carousel(showPageIndicator=")
    val mediaStyle = onlyInterface(carouselStyle)
    // The immutable list interface has a different short name per build.
    fun extendsList(type: String, seen: MutableSet<String> = mutableSetOf()): Boolean =
        type == "Ljava/util/List;" || seen.add(type) &&
            classDefByOrNull(type)?.interfaces?.any { extendsList(it, seen) } == true
    val mediaList = requireExactlyOne("NewX display media list type", classDefBy(regularMedia).fields
        .map { it.type }.filter { it.startsWith("Lkotlinx/collections/immutable/") && extendsList(it) }.distinct())
    val nativeGridStyle = requireExactlyOne("NewX native grid style", Fingerprint(
        definingClass = "Lcom/x/", name = "toString", returnType = "Ljava/lang/String;", parameters = emptyList(),
        filters = listOf(string("Default")),
        custom = { _, classDef -> classDef.interfaces.contains(mediaStyle) },
    ).scopedMatchAll()).originalMethod.definingClass

    val itemTypes = listOf("Image", "Video", "Gif").map { label ->
        requireExactlyOne("NewX $label grid media model", mediaModel(label).scopedMatchAll())
            .originalMethod.definingClass
    }
    if (itemTypes.distinct().size != 3) throw PatchException("NewX grid media models are not distinct")
    return GridModels(
        regularMedia = regularMedia,
        carouselStyle = carouselStyle,
        mediaState = onlyInterface(regularMedia),
        mediaList = mediaList,
        mediaStyle = mediaStyle,
        nativeGridStyle = nativeGridStyle,
        nativeGridField = requireExactlyOne("NewX native grid instance", classDefBy(nativeGridStyle).fields.filter {
            AccessFlags.STATIC.isSet(it.accessFlags) && it.type == nativeGridStyle
        }).let { "$nativeGridStyle->${it.name}:$nativeGridStyle" },
        sensitiveField = onlyField(regularMedia, sensitiveMedia),
        itemTypes = itemTypes,
    )
}

private fun Method.drawsCarousel(carouselStyle: String): Boolean = implementation?.instructions?.any {
    it.opcode == Opcode.INSTANCE_OF && it.getReference<TypeReference>()?.type == carouselStyle
} == true

private fun Method.calls(): List<MethodReference> =
    implementation?.instructions?.mapNotNull { it.getReference<MethodReference>() }.orEmpty()

private fun ClassDef.method(reference: MethodReference): Method? =
    methods.singleOrNull { MethodUtil.methodSignaturesMatch(it, reference) }

/**
 * Proves what the native style draws: [dispatcher] hands the list and style to one gallery, whose
 * two, three and four item layouts all end in the tile that handles images, videos and GIFs.
 */
private fun GridModels.requireNativeGridChain(dispatcher: Method) {
    val gallery = requireExactlyOne("NewX post media gallery", dispatcher.calls().filter { reference ->
        val parameters = reference.parameterTypes.map(CharSequence::toString)
        mediaList in parameters && mediaStyle in parameters
    }.mapNotNull { classDefByOrNull(it.definingClass)?.method(it) }
        .filter { it.drawsCarousel(carouselStyle) }.distinctBy { it.toString() })
    val owner = classDefBy(gallery.definingClass)
    val tile = requireExactlyOne("NewX native grid tile", owner.methods.filter { method ->
        method.implementation?.instructions?.filter { it.opcode == Opcode.INSTANCE_OF }
            ?.mapNotNull { it.getReference<TypeReference>()?.type }.orEmpty().containsAll(itemTypes)
    })

    fun ownCalls(method: Method) = method.calls()
        .filter { it.definingClass == owner.type }.mapNotNull { owner.method(it) }.distinctBy { it.toString() }

    fun reachesTile(method: Method, seen: MutableSet<String> = mutableSetOf()): Boolean =
        method.toString() == tile.toString() ||
            seen.add(method.toString()) && ownCalls(method).any { reachesTile(it, seen) }

    val layouts = ownCalls(gallery).filter { layout -> layout.parameterTypes.any { it.toString() == mediaList } }
    if (layouts.size != 3 || !layouts.all { reachesTile(it) }) {
        throw PatchException("NewX native grid layouts no longer draw the resolved media types: $gallery")
    }

    // All three must be drawn when the style is not a carousel, which is the path the hook selects.
    val code = gallery.instructions.toList()
    // The "Default" match has to be the style the gallery itself falls back to.
    if (code.none {
            it.opcode == Opcode.SGET_OBJECT && it.getReference<FieldReference>()?.toString() == nativeGridField
        }
    ) {
        throw PatchException("NewX gallery no longer defaults to the resolved grid style: $nativeGridField")
    }
    val check = requireExactlyOne("NewX gallery carousel check", code.indices.filter {
        code[it].opcode == Opcode.INSTANCE_OF && code[it].getReference<TypeReference>()?.type == carouselStyle
    })
    val isCarousel = (code[check] as OneRegisterInstruction).registerA
    val branch = (check + 1 until code.size).firstOrNull {
        code[it].opcode == Opcode.IF_EQZ && (code[it] as OneRegisterInstruction).registerA == isCarousel
    } ?: throw PatchException("NewX gallery no longer branches on the carousel style: $gallery")
    // The branch has to test the type check itself, not a value written to the register afterwards.
    if ((check + 1 until branch).any {
            code[it].opcode.setsRegister() && (code[it] as? OneRegisterInstruction)?.registerA == isCarousel
        }
    ) {
        throw PatchException("NewX gallery carousel check result is overwritten before its branch: $gallery")
    }
    val successors = gallery.normalControlFlowSuccessors()
        ?: throw PatchException("NewX gallery control flow is invalid: $gallery")
    val otherStyles = successors[branch].singleOrNull { it != branch + 1 }
        ?.let { successors.reachableIndicesFrom(it) }
        ?: throw PatchException("NewX gallery carousel branch changed: $gallery")
    val drawn = otherStyles.mapNotNull { code[it].getReference<MethodReference>() }
        .filter { it.definingClass == owner.type }.mapNotNull { owner.method(it) }
        .map { it.toString() }.toSet()
    if (!layouts.all { it.toString() in drawn }) {
        throw PatchException("NewX gallery no longer draws the grid layouts for a non carousel style: $gallery")
    }
}

/**
 * Timeline, post card and video tab media, and the opened post on the builds where that path could
 * be traced, hand their media state and layout style to one composable, which either pages a carousel or calls the shared gallery.
 * Changing the style on entry keeps all of the app's own layout and click code.
 */
private fun GridModels.hookPostMedia(showGrid: ToggleSettingDefinition) {
    val method = requireExactlyOne("NewX post media composable", Fingerprint(
        definingClass = "Lcom/x/",
        returnType = "V",
        custom = { method, _ ->
            val parameters = method.parameterTypes.map(CharSequence::toString)
            parameters.count { it == mediaState } == 1 && parameters.count { it == mediaStyle } == 1 &&
                method.drawsCarousel(carouselStyle)
        },
    ).scopedMatchAll()).method

    requireNativeGridChain(method)

    val parameters = method.parameterTypes.map(CharSequence::toString)
    val state = method.parameterRegister(parameters.indexOf(mediaState))
    val style = method.parameterRegister(parameters.indexOf(mediaStyle))
    // Regular media holds more than one list; take the one this composable draws.
    val listField = requireExactlyOne("NewX displayed media list", method.instructions
        .filter { it.opcode == Opcode.IGET_OBJECT }.mapNotNull { it.getReference<FieldReference>() }
        .filter { it.definingClass == regularMedia && it.type == mediaList }.distinctBy { it.toString() })

    val setting = showGrid.injectRead(
        method = method,
        index = 0,
        excludedRegisters = listOf(state, style),
        registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
    )
    method.insertHook(
        index = setting.nextIndex,
        excludedRegisters = listOf(state, style, setting.register),
        relocateBranchTargets = false,
    ) {
        val work = setting.register
        val value = scratchRegister(RegisterLimit.FOUR_BIT)
        ifEqz(work, Target.Original)
        move(value, style, OBJECT)
        instanceOf(work, value, carouselStyle)
        ifEqz(work, Target.Original)
        move(value, state, OBJECT)
        keepStockUnlessUncovered(this@hookPostMedia, media = value, work = work)
        iget(value, value, fieldReference(listField.toString()))
        keepStockUnlessGridItems(items = value, work = work)
        sget(work, fieldReference(nativeGridField))
        move(style, work, mediaStyle)
    }
}

/** The extension checks item types by class, so hand it the three resolved classes at startup. */
private fun GridModels.registerItemTypes() {
    SettingsRegistrationState.inject {
        val photo = scratchRegister(RegisterLimit.FOUR_BIT)
        val video = scratchRegister(RegisterLimit.FOUR_BIT)
        val gif = scratchRegister(RegisterLimit.FOUR_BIT)
        constClass(photo, itemTypes[0]); constClass(video, itemTypes[1]); constClass(gif, itemTypes[2])
        invokeStatic(methodReference("$MOSAIC->registerGridMediaTypes(Ljava/lang/Class;Ljava/lang/Class;Ljava/lang/Class;)V"),
            photo, video, gif)
    }
}

@Suppress("unused")
val timelinePhotoMosaicPatch = patch(
    name = "NewX: Classic media grid",
    description = "Show two to four photos, videos, or GIFs together in the classic grid instead of a carousel in post media.",
    default = false,
) {
    unsupportedOnMount(default = false)
    compatibleWith(COMPATIBILITY_NEW_X)
    category("NewX patches")
    dependsOn(newXExtensionPatch)

    val showGrid = newXToggle(
        id = "newx.timeline_photo_mosaic",
        category = Categories.POST_ACTIONS_MEDIA,
        strings = settingStrings(
            "piko_newx_timeline_photo_mosaic_title",
            summary = "piko_newx_timeline_photo_mosaic_summary",
        ),
        order = 30,
        defaultValue = true,
        // The composable keeps the style it was given, so a toggle change needs a fresh start.
        rebootApp = true,
    )

    execute {
        val models = resolveGridModels()
        models.hookPostMedia(showGrid)
        models.registerItemTypes()
    }
}
