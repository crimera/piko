package app.crimera.tools.newx

import app.crimera.patches.newx.misc.blur.resolveBlurEnabledField
import app.crimera.patches.newx.misc.blur.resolveHazeBlurEnabledConstructor
import app.crimera.patches.newx.misc.textselection.canInvokeStaticDirectly
import app.crimera.patches.newx.misc.textselection.patchComposeProcessTextBuilder
import app.crimera.patches.newx.misc.textselection.resolveBooleanReturnIndex
import app.crimera.patches.newx.misc.textselection.resolveMenuSizeCallIndex
import app.crimera.patches.newx.misc.textselection.resolveNewContextMenuFlagOverride
import app.crimera.patches.newx.misc.textselection.resolveProcessTextParameterRegisters
import app.crimera.patches.newx.misc.bookmarks.resolveInlineActionLongClickHookSite
import app.crimera.patches.newx.misc.bringbacktwitter.hasObjectAndIntParameterShape
import app.crimera.patches.newx.misc.bringbacktwitter.isLaunchRevealRenderer
import app.crimera.patches.newx.misc.bringbacktwitter.resolveLaunchRevealRenderer
import app.crimera.patches.newx.misc.bringbacktwitter.resolveLaunchRevealRendererCandidates
import app.crimera.patches.newx.misc.dynamiccolor.collectNamedAccentGetters
import app.crimera.patches.newx.misc.dynamiccolor.isDefaultPaletteConstructorAdapter
import app.crimera.patches.newx.misc.dynamiccolor.isMediaViewerButtonContent
import app.crimera.patches.newx.misc.dynamiccolor.resolveFoldedDarkBackgroundSite
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstructionOnSourcePaths
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstructions
import app.crimera.patches.newx.misc.dynamiccolor.defaultPaletteConstructorRejection
import app.crimera.patches.newx.misc.postdetails.MediaInlineComposerFactoryGate
import app.crimera.patches.newx.misc.postdetails.MediaInlineComposerSlotSkip
import app.crimera.patches.newx.misc.postdetails.resolveMediaInlineComposerFactoryGate
import app.crimera.patches.newx.misc.postdetails.resolveMediaInlineComposerSlotSkip
import app.crimera.patches.newx.misc.mediatab.isInitialSubTabSeed
import app.crimera.patches.newx.misc.mediatab.isPendingSubTabStore
import app.crimera.patches.newx.misc.mediatab.resolveItemClickConsumerTargets
import app.crimera.patches.newx.misc.mediatab.resolveRequiredItemEventDispatcherOwners
import app.crimera.patches.newx.models.isInlineActionKindModelConstructor
import app.crimera.patches.newx.models.ResolvedNewXInlineActionModels
import app.crimera.patches.newx.models.resolveInlineActionKindLayoutMethod
import app.crimera.patches.newx.misc.drawer.parseItemBranches
import app.crimera.patches.newx.timeline.resolveSpacesBarItemsStateFlowUpdate
import app.crimera.patches.newx.misc.inlineactions.resolveInlineActionKindRenderCall
import app.crimera.patches.newx.misc.inlineactions.resolveInlineIconSizeHook
import app.crimera.patches.newx.misc.inlineactions.resolveGalleryViewerSaveSite
import app.crimera.patches.newx.misc.inlineactions.isCapturedInlineActionEntryRenderer
import app.crimera.patches.newx.misc.postdetails.resolveToStringFieldFollowingLabel
import app.crimera.patches.newx.timeline.isPostDividerContentHelper
import app.crimera.patches.newx.timeline.resolvePostDividerVisibilityParameterIndex
import app.crimera.patches.newx.settings.resolveNavigateToIntentConstructor
import app.crimera.patches.newx.settings.resolveRowModelFullConstructor
import app.crimera.patches.newx.settings.resolveSettingsRowModelTargetInMethod
import app.crimera.patches.newx.settings.resolveSettingsSectionListHookSite
import app.crimera.patches.newx.timeline.resolveInlineResumePositionFactory
import app.crimera.patches.newx.timeline.postfilter.fieldForToStringLabelThroughAppendHelper
import app.crimera.patches.newx.timeline.resumeFactoryInputs
import app.crimera.patches.newx.timeline.wideReadHighRegisters
import app.crimera.patches.newx.timeline.resolveResumePositionValidation
import app.crimera.patches.newx.premium.resolveVideoDownloadSubscriptionResults
import app.crimera.patches.newx.premium.resolveMediaDownloadability
import app.crimera.patches.newx.premium.forceBooleanFieldWrites
import app.crimera.patches.newx.timeline.TimelineTabsVariant
import app.crimera.patches.newx.timeline.timelineTabsVariant
import app.crimera.patches.newx.premium.resolveTimelineDownloadSubscriptionResults
import app.crimera.patches.newx.translation.resolveNotePostBodyTextField
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderPackedSwitchPayload
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import app.crimera.patches.newx.misc.postoptions.postOptionsParameterOffset
import app.crimera.patches.newx.misc.postoptions.postOptionsFeedbackLookups
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction22t
import com.android.tools.smali.dexlib2.Opcode
import app.crimera.patches.newx.timeline.readsArrayListFromParameter
import app.crimera.patches.newx.timeline.timelineModuleDividerItemIndices
import app.crimera.patches.newx.misc.dynamiccolor.resolveTabIndicatorTintSite
import app.crimera.patches.newx.misc.replysorting.installReplySortingSelectionHook
import app.crimera.patches.newx.misc.replysorting.ReplySortingSeed
import app.crimera.patches.newx.misc.replysorting.enumSeeds
import app.crimera.patches.newx.misc.replysorting.insertReplySortingDefault
import app.crimera.patches.newx.misc.replysorting.isStateFlowFactoryArgument
import app.crimera.patches.newx.misc.drawer.isItemTitleMapperShape
import app.crimera.patches.newx.misc.replysorting.resolveReplySortingSelectionSite
import app.crimera.tools.lint.ResolverLinter
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.toInstruction
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.HiddenApiRestriction
import com.android.tools.smali.dexlib2.builder.MethodImplementationBuilder
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.immutable.ImmutableAnnotation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import java.nio.file.Files
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import app.crimera.patches.newx.misc.dynamiccolor.factoryResultFeedsStore
import app.crimera.patches.newx.misc.dynamiccolor.injectActivatedLikeTint
import app.crimera.patches.newx.misc.dynamiccolor.isTabSlotColors
import app.crimera.patches.newx.misc.postoptions.resolvePostOptionsRowDelegate
import app.crimera.patches.newx.misc.postoptions.resolvePostOptionsRowIconConsumer
import app.crimera.patches.newx.timeline.resolveProvenForYouCurrentPageRefreshBridges
import app.crimera.patches.newx.misc.drawer.resolveDrawerItemModel
import app.crimera.patches.newx.misc.drawer.requireRegistersDeadAt
import app.crimera.patches.newx.misc.navbar.isNavBarItemRenderer
import app.crimera.patches.newx.misc.navbar.resolveNavBarRendererCallRegisters
import app.crimera.patches.newx.misc.navbar.toSmaliDescriptor

private const val DRAWER_OWNER = "Lcom/x/main/drawer/Owner;"
private const val DRAWER_ITEM = "Lcom/x/main/drawer/Item;"
private const val DRAWER_PROFILE = "Lcom/x/main/drawer/ItemProfile;"
private const val DRAWER_NESTED = "Lcom/x/main/drawer/ItemNested;"
private const val DRAWER_ICONS = "Lcom/x/icons/Icons;"
private const val DRAWER_COMPOSER = "Landroidx/compose/runtime/Composer;"
private const val FUNCTION0_FIXTURE = "Lkotlin/jvm/functions/Function0;"
private const val DRAWER_PROFILE_ID = 0x7f140001
private const val DRAWER_NESTED_ID = 0x7f140002

class NewXResolverLinterTest {
    @Test
    fun `launch reveal marker fails closed while renderer matching follows its SurfaceControl work`() {
        val marker =
            ImmutableMethod(
                "Lfixture/LaunchRevealMarker;",
                "marker",
                emptyList<ImmutableMethodParameter>(),
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
                emptySet<ImmutableAnnotation>(),
                emptySet<HiddenApiRestriction>(),
                MethodImplementationBuilder(1).apply {
                    addInstruction("const-string v0, \"LaunchReveal\"".toInstruction())
                    addInstruction("return-void".toInstruction())
                }.methodImplementation,
            )
        fun renderer(parameters: List<String>): Method =
            ImmutableMethod(
                "Lfixture/LaunchRevealRenderer;",
                "render",
                parameters.map { ImmutableMethodParameter(it, emptySet(), null) },
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
                emptySet<ImmutableAnnotation>(),
                emptySet<HiddenApiRestriction>(),
                MethodImplementationBuilder(4).apply {
                    addInstruction("invoke-virtual {v2}, Landroid/view/SurfaceControl\$Builder;->build()Landroid/view/SurfaceControl;".toInstruction())
                    addInstruction("invoke-interface {v0, v3}, Landroid/view/AttachedSurfaceControl;->buildReparentTransaction(Landroid/view/SurfaceControl;)Landroid/view/SurfaceControl\$Transaction;".toInstruction())
                    addInstruction("return-void".toInstruction())
                }.methodImplementation,
            )
        val renderer = renderer(listOf("Landroid/view/View;", "I"))
        val swappedRenderer = renderer(listOf("I", "Landroid/view/View;"))
        val invalidRenderer = renderer(listOf("Landroid/view/View;", "Ljava/lang/String;"))

        assertNull(resolveLaunchRevealRenderer(emptyList(), emptyList()))
        assertFailsWith<PatchException> {
            resolveLaunchRevealRenderer(listOf(marker), emptyList())
        }
        assertTrue(isLaunchRevealRenderer(renderer))
        assertEquals(renderer, resolveLaunchRevealRenderer(listOf(marker), listOf(renderer)))
        assertTrue(isLaunchRevealRenderer(swappedRenderer))
        assertEquals(swappedRenderer, resolveLaunchRevealRenderer(listOf(marker), listOf(swappedRenderer)))
        assertFalse(isLaunchRevealRenderer(invalidRenderer))
        assertTrue(hasObjectAndIntParameterShape(listOf("I", "Lfixture/Callback;"), "Lfixture/Callback;"))
        assertTrue(
            hasObjectAndIntParameterShape(
                listOf("Landroid/window/SplashScreenView;", "I", "I", "Lkotlin/jvm/functions/Function1;"),
                "Landroid/window/SplashScreenView;",
            ),
        )
        assertFalse(hasObjectAndIntParameterShape(listOf("I", "Lfixture/OtherCallback;"), "Lfixture/Callback;"))

        // 12.48.1-prod.01: R8 outlines SurfaceControl$Builder.build() into an unrelated class
        // while buildReparentTransaction stays in the reveal renderer and an unrelated Window helper
        // (returning Z) also calls both.
        val outlinedSurfaceHelper =
            ImmutableMethod(
                "Lfixture/unrelated/Helper;",
                "buildSurface",
                listOf(ImmutableMethodParameter("Landroid/view/ViewGroup;", emptySet(), null)),
                "Landroid/view/SurfaceControl;",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
                emptySet<ImmutableAnnotation>(),
                emptySet<HiddenApiRestriction>(),
                MethodImplementationBuilder(2).apply {
                    addInstruction("const-string v0, \"LaunchReveal\"".toInstruction())
                    addInstruction("invoke-virtual {v0}, Landroid/view/SurfaceControl\$Builder;->build()Landroid/view/SurfaceControl;".toInstruction())
                    addInstruction("return-object v0".toInstruction())
                }.methodImplementation,
            )
        val splitSplashRenderer =
            ImmutableMethod(
                "Lfixture/launchreveal/Renderer;",
                "render",
                listOf(
                    ImmutableMethodParameter("Landroid/window/SplashScreenView;", emptySet(), null),
                    ImmutableMethodParameter("I", emptySet(), null),
                    ImmutableMethodParameter("I", emptySet(), null),
                    ImmutableMethodParameter("Lkotlin/jvm/functions/Function1;", emptySet(), null),
                ),
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
                emptySet<ImmutableAnnotation>(),
                emptySet<HiddenApiRestriction>(),
                MethodImplementationBuilder(5).apply {
                    addInstruction("invoke-static {v0}, Lfixture/unrelated/Helper;->buildSurface(Landroid/view/ViewGroup;)Landroid/view/SurfaceControl;".toInstruction())
                    addInstruction("invoke-interface {v0, v1}, Landroid/view/AttachedSurfaceControl;->buildReparentTransaction(Landroid/view/SurfaceControl;)Landroid/view/SurfaceControl\$Transaction;".toInstruction())
                    addInstruction("return-void".toInstruction())
                }.methodImplementation,
            )
        val unrelatedWindowReveal =
            ImmutableMethod(
                "Lfixture/unrelated/Playback;",
                "renderWindow",
                listOf(
                    ImmutableMethodParameter("Landroid/view/Window;", emptySet(), null),
                    ImmutableMethodParameter("I", emptySet(), null),
                    ImmutableMethodParameter("J", emptySet(), null),
                ),
                "Z",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
                emptySet<ImmutableAnnotation>(),
                emptySet<HiddenApiRestriction>(),
                MethodImplementationBuilder(5).apply {
                    addInstruction("invoke-static {v0}, Lfixture/unrelated/Helper;->buildSurface(Landroid/view/ViewGroup;)Landroid/view/SurfaceControl;".toInstruction())
                    addInstruction("invoke-interface {v0, v1}, Landroid/view/AttachedSurfaceControl;->buildReparentTransaction(Landroid/view/SurfaceControl;)Landroid/view/SurfaceControl\$Transaction;".toInstruction())
                    addInstruction("return v0".toInstruction())
                }.methodImplementation,
            )
        assertEquals(
            listOf(splitSplashRenderer),
            resolveLaunchRevealRendererCandidates(
                surfaceMethods = listOf(outlinedSurfaceHelper),
                reparentMethods = listOf(unrelatedWindowReveal, splitSplashRenderer),
                classMethodsByDescriptor = { emptyList() },
            ),
        )
    }

    @Test
    fun `branch local tint must survive every path from its load without dominating other colors`() {
        fun candidate(clobber: Boolean): Method {
            val body = MethodImplementationBuilder(4).apply {
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 3, getLabel("otherColor")))
                addInstruction("sget-wide v0, Lfixture/Colors;->active:J".toInstruction())
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 3, getLabel("shared")))
                if (clobber) addInstruction("const-wide/16 v0, 0x0".toInstruction())
                else addInstruction("nop".toInstruction())
                addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("shared")))
                addLabel("otherColor")
                addInstruction("sget-wide v0, Lfixture/Colors;->other:J".toInstruction())
                addLabel("shared")
                addInstruction("invoke-static {v0, v1}, Lfixture/Renderer;->render(J)V".toInstruction())
                addInstruction("return-void".toInstruction())
            }.methodImplementation
            return ImmutableMethod("Lfixture/Tints;", "render",
                listOf(ImmutableMethodParameter("Z", emptySet(), null)), "V",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, emptySet(), emptySet(), body)
        }
        assertFalse(candidate(false).provesValueFromInstruction(1, 0, 6, 0))
        assertTrue(candidate(false).provesValueFromInstructionOnSourcePaths(1, 0, 6, 0))
        assertFalse(candidate(true).provesValueFromInstructionOnSourcePaths(1, 0, 6, 0))
    }

    @Test
    fun `mapper result and its null fallback stay one value across loop passes`() {
        // 12.45.1 footer rows: each pass maps the item's icon, falls back on null, then renders it.
        fun candidate(clobber: Boolean): Method {
            val body = MethodImplementationBuilder(4).apply {
                fun add(instruction: String) = addInstruction(instruction.toInstruction())
                addLabel("next")
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 3, getLabel("exit")))
                add("invoke-static {}, Lfixture/Icons;->map()Lfixture/Icon;")
                add("move-result-object v1")
                addInstruction(BuilderInstruction21t(Opcode.IF_NEZ, 1, getLabel("join")))
                add("sget-object v1, Lfixture/Icons;->fallback:Lfixture/Icon;")
                addLabel("join")
                if (clobber) add("const/4 v1, 0x0") else add("nop")
                add("move-object v0, v1")
                add("invoke-static {v0}, Lfixture/Renderer;->render(Lfixture/Icon;)V")
                addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("next")))
                addLabel("exit")
                add("return-void")
            }.methodImplementation
            return ImmutableMethod("Lfixture/Rows;", "render",
                listOf(ImmutableMethodParameter("Z", emptySet(), null)), "V",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, emptySet(), emptySet(), body)
        }
        // Tracing from the fallback alone reaches the join again through the next pass's result.
        assertFalse(candidate(false).provesValueFromInstructionOnSourcePaths(4, 1, 7, 0))
        assertTrue(candidate(false).provesValueFromInstructions(listOf(2, 4), 1, 7, 0))
        assertFalse(candidate(true).provesValueFromInstructions(listOf(2, 4), 1, 7, 0))
    }

    @Test
    fun `media button content accepts auxiliary parameters but requires icon and text semantics`() {
        val composer = "Landroidx/compose/runtime/Composer;"
        val modifier = "Landroidx/compose/ui/Modifier;"
        fun candidate(extraParameters: List<String>, text: Boolean = true, defaultTint: Boolean = false): Method {
            val parameters = listOf(composer, "I") + extraParameters
            val implementation = MethodImplementationBuilder(16 + parameters.size).apply {
                addInstruction("const/16 v8, ${if (defaultTint) "0x8" else "0x0"}".toInstruction())
                addInstruction(("invoke-static/range {v0 .. v8}, Lfixture/Icon;->render(" +
                    "Lcom/x/icons/b;Ljava/lang/String;${modifier}JZ${composer}II)V").toInstruction())
                if (text) addInstruction(("invoke-static {v0, v1, v2, v3}, " +
                    "Landroidx/compose/material3/Fixture;->text(Ljava/lang/String;${modifier}J)V").toInstruction())
                addInstruction("return-void".toInstruction())
            }.methodImplementation
            return ImmutableMethod("Lfixture/Button;", "render",
                parameters.map { ImmutableMethodParameter(it, emptySet(), null) }, "V",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, emptySet(), emptySet(), implementation)
        }
        assertTrue(candidate(emptyList()).isMediaViewerButtonContent())
        assertTrue(candidate(listOf(modifier, "Lkotlin/jvm/functions/Function0;", "Ljava/lang/String;", "Z"))
            .isMediaViewerButtonContent())
        assertFalse(candidate(emptyList(), text = false).isMediaViewerButtonContent())
        assertFalse(candidate(listOf("Ljava/lang/String;"), defaultTint = true).isMediaViewerButtonContent())
    }

    @Test
    fun `mention fields follow values appended by the semantic toString formatter`() {
        val owner = "Lfixture/Mention;"
        val formatterOwner = "Lfixture/Formatter;"
        fun method(
            type: String,
            name: String,
            parameters: List<String>,
            returnType: String,
            registers: Int,
            static: Boolean = false,
            body: MethodImplementationBuilder.() -> Unit,
        ) = ImmutableMethod(
            type,
            name,
            parameters.map { ImmutableMethodParameter(it, emptySet(), null) },
            returnType,
            AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0),
            emptySet(),
            emptySet(),
            MethodImplementationBuilder(registers).apply(body).methodImplementation,
        )
        fun MethodImplementationBuilder.add(instruction: String) = addInstruction(instruction.toInstruction())

        fun toStringMethod(shape: String = "direct") = method(owner, "toString", emptyList(), "Ljava/lang/String;", 6) {
            add("new-instance v0, Ljava/lang/StringBuilder;")
            add("const-string v1, \"MentionEntity(userId=\"")
            add("invoke-direct {v0, v1}, Ljava/lang/StringBuilder;-><init>(Ljava/lang/String;)V")
            add("iget-object v1, v5, $owner->userId:Ljava/lang/Object;")
            add("invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/Object;)Ljava/lang/StringBuilder;")
            add("const-string v1, \", startIdx=\"")
            add("invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;")
            add("iget v1, v5, $owner->start:I")
            add("invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(I)Ljava/lang/StringBuilder;")
            add("const-string v1, \", endIdx=\"")
            add("invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;")
            add("const-string v1, \", screenName=\"")
            add("const-string v2, \")\"")
            if (shape == "alias") {
                add("iget v3, v5, $owner->end:I")
                add("move v2, v3")
                add("move v3, v2")
                add("const-string v2, \" )\"")
            } else {
                add("iget v3, v5, $owner->end:I")
            }
            if (shape == "overwritten") add("const/4 v3, 0x0")
            if (shape == "arithmeticOverwrite") add("add-int/lit8 v3, v3, 0x1")
            add("iget-object v4, v5, $owner->screenName:Ljava/lang/String;")
            // Label and value are deliberately not adjacent helper parameters.
            add("invoke-static {v3, v1, v2, v4, v0}, $formatterOwner->write(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/StringBuilder;)Ljava/lang/String;")
            add("move-result-object v4")
            add("return-object v4")
        }
        val formatter = method(
            formatterOwner,
            "write",
            listOf("I", "Ljava/lang/String;", "Ljava/lang/String;", "Ljava/lang/String;", "Ljava/lang/StringBuilder;"),
            "Ljava/lang/String;",
            5,
            static = true,
        ) {
            add("invoke-virtual {v4, v0}, Ljava/lang/StringBuilder;->append(I)Ljava/lang/StringBuilder;")
            add("invoke-virtual {v4, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;")
            add("invoke-virtual {v4, v3}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;")
            add("invoke-virtual {v4, v2}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;")
            add("invoke-virtual {v4}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;")
            add("move-result-object v0")
            add("return-object v0")
        }
        val formatterClass = ImmutableClassDef(
            formatterOwner,
            AccessFlags.PUBLIC.value,
            "Ljava/lang/Object;",
            emptyList(),
            null,
            emptySet(),
            emptyList(),
            listOf(formatter),
        )

        assertEquals(
            "$owner->end:I",
            toStringMethod().fieldForToStringLabelThroughAppendHelper(", endIdx=") { type ->
                formatterClass.takeIf { it.type == type }
            }?.toString(),
        )
        assertEquals(
            "$owner->screenName:Ljava/lang/String;",
            toStringMethod().fieldForToStringLabelThroughAppendHelper(", screenName=") { type ->
                formatterClass.takeIf { it.type == type }
            }?.toString(),
        )
        assertEquals("$owner->end:I", toStringMethod("alias")
            .fieldForToStringLabelThroughAppendHelper(", endIdx=") { formatterClass }?.toString())
        assertFailsWith<PatchException> {
            toStringMethod("overwritten").fieldForToStringLabelThroughAppendHelper(", endIdx=") { formatterClass }
        }
        assertFailsWith<PatchException> {
            toStringMethod("arithmeticOverwrite").fieldForToStringLabelThroughAppendHelper(", endIdx=") { formatterClass }
        }
    }

    @Test
    fun `theme palette default constructor requires proven forwarding of customized color slots`() {
        val primary = "Lfixture/Palette;-><init>(Z${"J".repeat(17)})V"
        val valid = defaultPaletteConstructorFixture()
        assertEquals(null, valid.defaultPaletteConstructorRejection(primary))
        val misrouted = defaultPaletteConstructorFixture(misrouteToken = 13)
        assertTrue(misrouted.defaultPaletteConstructorRejection(primary).orEmpty().isNotEmpty())
        assertEquals(null, defaultPaletteConstructorFixture(shape = "redundant")
            .defaultPaletteConstructorRejection(primary))
        for (shape in listOf("bypass", "clobber", "narrowClobber")) {
            assertTrue(defaultPaletteConstructorFixture(shape = shape)
                .defaultPaletteConstructorRejection(primary) != null, shape)
        }
    }

    private fun defaultPaletteConstructorFixture(misrouteToken: Int? = null, shape: String = "direct"): ImmutableMethod {
        val palette = "Lfixture/Palette;"
        val primary = "$palette-><init>(Z${"J".repeat(17)})V"
        val implementation = MethodImplementationBuilder(72).apply {
            fun add(instruction: String) = addInstruction(instruction.toInstruction())
            add("const/high16 v0, 0x10000")
            add("and-int v0, v71, v0")
            addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 0, getLabel("default")))
            add("move-wide/from16 v33, v53")
            addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("forwarded")))
            addLabel("default")
            add("move-wide/from16 v33, v69")
            addLabel("forwarded")
            add("move-wide/from16 v35, v63")
            add("move-object/from16 v1, v37")
            add("move/from16 v2, v38")
            if (shape == "bypass") {
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 0, getLabel("delegate")))
            }
            (0..14).forEach { token ->
                val source = if (token == misrouteToken) 39 + (token - 1) * 2 else 39 + token * 2
                add("move-wide/from16 v${3 + token * 2}, v$source")
            }
            if (shape == "redundant") add("move-wide/from16 v29, v65")
            if (shape == "clobber") add("const-wide/16 v29, 0x0")
            if (shape == "narrowClobber") add("const/16 v30, 0x0")
            addLabel("delegate")
            add("invoke-direct/range {v1 .. v36}, $primary")
            add("return-void")
        }.methodImplementation
        val parameters = listOf("Z") + List(16) { "J" } + "I"
        return ImmutableMethod(
            palette,
            "<init>",
            parameters.map { ImmutableMethodParameter(it, emptySet(), null) },
            "V",
            AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
            emptySet(),
            emptySet(),
            implementation,
        )
    }

    @Test
    fun `download capabilities require direct premium or the captured coroutine policy before mutation`() {
        val premium = ImmutableMethodReference("Lcom/x/subscriptions/Fixture;", "premium", emptyList(), "Z")
        val offline = ImmutableMethodReference("Lcom/x/subscriptions/Fixture;", "offline", emptyList(), "Z")
        listOf("direct", "relocated", "unrelatedTry", "dispatchPolicy", "defaultArm").forEach { shape ->
            val (handler, classes) = downloadCapabilityFixture(shape)
            val before = handler.instructions.map { it.opcode }
            val expected = if (shape == "direct") 2 else 1
            assertEquals(expected,
                resolveVideoDownloadSubscriptionResults(handler, premium, offline, classes::get).size)
            assertEquals(before, handler.instructions.map { it.opcode })
        }
        // A valid quota policy elsewhere must not stand in for the captured handler's call path.
        listOf("disconnected", "unknown", "missingResult", "wideCapture", "wrongDispatch", "selectedTry").forEach { failure ->
            val (handler, classes) = downloadCapabilityFixture(failure)
            val before = handler.instructions.map { it.opcode }
            val error = assertFailsWith<PatchException>(failure) {
                resolveVideoDownloadSubscriptionResults(handler, premium, offline, classes::get)
            }
            if (failure == "selectedTry") assertTrue(error.message.orEmpty().contains("selected coroutine path overlaps exception region"))
            assertEquals(before, handler.instructions.map { it.opcode })
        }
    }

    @Test
    fun `media downloadability survives an inlined getter but requires the constructor write`() {
        // 12.50 R8 inlined MediaContentImage.isDownloadable(); callers read the field directly.
        val owner = "Lcom/x/models/Image;"
        fun method(name: String, parameters: List<String>, returnType: String, registers: Int, vararg body: String) =
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, emptySet(), null) }, returnType,
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, emptySet(), emptySet(),
                MethodImplementationBuilder(registers).apply { body.forEach { addInstruction(it.toInstruction()) } }
                    .methodImplementation,
            )
        val toString = method("toString", emptyList(), "Ljava/lang/String;", 3,
            "new-instance v0, Ljava/lang/StringBuilder;",
            "const-string v1, \"MediaContentImage(mediaId=\"",
            "invoke-direct {v0, v1}, Ljava/lang/StringBuilder;-><init>(Ljava/lang/String;)V",
            "const-string v1, \", isDownloadable=\"",
            "invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;",
            "iget-boolean v1, v2, $owner->g:Z",
            "invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(Z)Ljava/lang/StringBuilder;",
            "invoke-virtual {v0}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;",
            "move-result-object v0",
            "return-object v0",
        )
        fun getter(name: String) = method(name, emptyList(), "Z", 2, "iget-boolean v0, v1, $owner->g:Z", "return v0")
        val constructor = method("<init>", listOf("Z"), "V", 2, "iput-boolean v1, v0, $owner->g:Z", "return-void")
        val emptyConstructor = method("<init>", emptyList(), "V", 1, "return-void")
        fun model(vararg methods: Method) = ImmutableClassDef(
            owner, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, emptySet(),
            listOf(ImmutableField(owner, "g", "Z", AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, emptySet(), emptySet())),
            listOf(toString, constructor) + methods,
        )
        fun resolve(classDef: ImmutableClassDef) = resolveMediaDownloadability(classDef, toString) { null }

        val inlined = resolve(model())
        assertEquals("g", inlined.field.name)
        assertNull(inlined.getter)
        assertEquals(1, inlined.constructorWriteCount)
        assertEquals("h", resolve(model(getter("h"))).getter?.name)
        assertEquals("isDownloadable", resolve(model(getter("h"), getter("isDownloadable"))).getter?.name)
        assertFailsWith<PatchException> { resolve(model(getter("h"), getter("i"))) }
        assertFailsWith<PatchException> {
            resolveMediaDownloadability(
                ImmutableClassDef(owner, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, emptySet(),
                    listOf(ImmutableField(owner, "g", "Z", AccessFlags.PUBLIC.value, null, emptySet(), emptySet())),
                    listOf(toString, emptyConstructor)),
                toString,
            ) { null }
        }
    }

    @Test
    fun `downloadable constructor hook also covers the serialization constructor branch`() {
        // The hook once kept the label on the write, so `if-nez mask, :present` skipped it.
        val field = ImmutableFieldReference("Lcom/x/models/Image;", "g", "Z")
        val builder = MethodImplementationBuilder(3)
        val present = builder.getLabel("present")
        val end = builder.getLabel("end")
        builder.addInstruction(BuilderInstruction21t(Opcode.IF_NEZ, 2, present))
        builder.addInstruction("const/4 v0, 0x1".toInstruction())
        builder.addInstruction("iput-boolean v0, v1, $field".toInstruction())
        builder.addInstruction(BuilderInstruction10t(Opcode.GOTO, end))
        builder.addLabel("present")
        builder.addInstruction("iput-boolean v2, v1, $field".toInstruction())
        builder.addLabel("end")
        builder.addInstruction("return-void".toInstruction())
        val constructor = MutableMethod(
            ImmutableMethod("Lcom/x/models/Image;", "<init>", listOf(ImmutableMethodParameter("Z", emptySet(), null)),
                "V", AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value, emptySet(), emptySet(),
                builder.methodImplementation),
        )

        assertEquals(2, constructor.forceBooleanFieldWrites(field))
        val instructions = constructor.instructions
        val branch = instructions[0] as BuilderOffsetInstruction
        val target = branch.target.location.index
        assertEquals(Opcode.CONST_4, instructions[target].opcode)
        assertEquals(2, (instructions[target] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.IPUT_BOOLEAN, instructions[target + 1].opcode)
    }

    @Test
    fun `timeline tabs renderer accepts auxiliary tab models but requires its tabs composable`() {
        // 12.50 inserted Lcom/x/ui/common/tabs/d0; between the flags and the action callback.
        val pages = "Lcom/arkivanov/decompose/router/pages/a;"
        val pager = "Landroidx/compose/foundation/pager/k0;"
        val f0 = "Lkotlin/jvm/functions/Function0;"
        val f1 = "Lkotlin/jvm/functions/Function1;"
        val modifier = "Landroidx/compose/ui/Modifier;"
        val composer = "Landroidx/compose/runtime/Composer;"
        val style = "Lcom/x/ui/common/tabs/d0;"
        fun renderer(parameters: List<String>, tabsCall: String?): Method {
            val implementation = MethodImplementationBuilder(40).apply {
                if (tabsCall != null) addInstruction("invoke-static/range {v0 .. v1}, $tabsCall".toInstruction())
                addInstruction("return-void".toInstruction())
            }.methodImplementation
            return ImmutableMethod("Lcom/x/home/tabbed/a;", "k",
                parameters.map { ImmutableMethodParameter(it, emptySet(), null) }, "V",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, emptySet(), emptySet(), implementation)
        }
        val stripCall = "Lcom/x/ui/common/tabs/a;->c(${f1}${modifier}${composer}II)V"
        val pagerCall = "Lcom/x/ui/common/tabs/a;->g(${style}${pager}${composer}III)V"
        val staticShape = listOf(pages, f1, f1, "Z", "Z", "Z", f0, modifier, composer, "I")
        val legacyPager = listOf(pages, pager, f1, f1, "Z", "Z", "Z", f0, modifier, composer, "I")
        val styledPager = listOf(pages, pager, f1, f1, "Z", "Z", "Z", style, f0, modifier, composer, "I")

        assertEquals(TimelineTabsVariant.STATIC, renderer(staticShape, stripCall).timelineTabsVariant())
        assertEquals(TimelineTabsVariant.PAGER, renderer(legacyPager, pagerCall).timelineTabsVariant())
        assertEquals(TimelineTabsVariant.PAGER, renderer(styledPager, pagerCall).timelineTabsVariant())
        // Hosts that only forward to the renderer, and pager strips that ignore the pager state.
        assertNull(renderer(styledPager, null).timelineTabsVariant())
        assertNull(renderer(styledPager, stripCall).timelineTabsVariant())
        assertNull(renderer(listOf(pages, f1, "Z", f0, modifier, composer, "I"), stripCall).timelineTabsVariant())
    }

    @Test
    fun `timeline offline coverage follows both captured event arms when direct gates relocate`() {
        val premium = ImmutableMethodReference("Lcom/x/subscriptions/Fixture;", "premium", emptyList(), "Z")
        val offline = ImmutableMethodReference("Lcom/x/subscriptions/Fixture;", "offline", emptyList(), "Z")
        listOf("direct", "relocated", "secondDisconnected", "secondOtherSelector").forEach { shape ->
            val (handler, classes) = timelineDownloadCapabilityFixture(shape)
            val before = handler.instructions.map { it.opcode }
            if (shape in listOf("direct", "relocated")) {
                val expected = if (shape == "direct") 3 else 1
                assertEquals(expected,
                    resolveTimelineDownloadSubscriptionResults(handler, premium, offline, classes::get).size)
            } else {
                val error = assertFailsWith<PatchException>(shape) {
                    resolveTimelineDownloadSubscriptionResults(handler, premium, offline, classes::get)
                }
                // The first arm is valid in every fixture. Failure must concern the uncovered
                // sibling or its actual dispatch, not merely a missing shared marker/checker.
                assertTrue(error.message.orEmpty().contains(
                    // An absent key now selects the switch's default arm; it must still fail
                    // because that arm never clones the coroutine with the wrong selector.
                    if (shape == "secondDisconnected") "timeline offline coroutine" else "selected clone",
                ), error.message)
            }
            assertEquals(before, handler.instructions.map { it.opcode }, shape)
        }
    }

    private fun timelineDownloadCapabilityFixture(shape: String): Pair<MutableMethod, Map<String, ImmutableClassDef>> {
        // Reuse the real captured-handler -> adapter -> premium/Allowed graph, including its
        // selector-preserving create/invoke/suspend methods. Only the event callback is new.
        val (_, classes) = downloadCapabilityFixture("relocated")
        val implementation = MethodImplementationBuilder(12)
        val callback = "Lfixture/TimelineCallback;"
        val host = "Lfixture/DownloadHandler;"
        val coroutine = "Lfixture/DownloadCoroutine;"
        fun add(instruction: String) = implementation.downloadInstruction(instruction)
        add("iget-object v1, v10, $callback->host:$host")
        add("iget-object v0, v1, $host->subscriptions:Lcom/x/subscriptions/Fixture;")
        add("invoke-virtual {v0}, Lcom/x/subscriptions/Fixture;->premium()Z")
        add("move-result v2")
        fun saveArm(second: Boolean) {
            if (shape == "direct") {
                add("invoke-virtual {v0}, Lcom/x/subscriptions/Fixture;->offline()Z")
                add("move-result v2")
            } else {
                add("new-instance v3, $coroutine")
                add("move-object v4, v1")
                if (second && shape == "secondDisconnected") add("const/4 v4, 0x0")
                add("const/4 v5, 0x0")
                add("const/4 v6, ${if (second && shape == "secondOtherSelector") "0x6" else "0x7"}")
                add("invoke-direct {v3, v4, v5, v6}, $coroutine-><init>(Ljava/lang/Object;Lkotlin/coroutines/Continuation;B)V")
                add("invoke-static {v3}, Lkotlinx/coroutines/Fixture;->launch(Lkotlin/jvm/functions/Function2;)V")
            }
            implementation.addInstruction(BuilderInstruction10t(Opcode.GOTO, implementation.getLabel("done")))
        }
        add("instance-of v2, v11, Lfixture/SaveFirst;")
        add("const-string v8, \"download_video_to_offline\"")
        implementation.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 2, implementation.getLabel("second")))
        saveArm(second = false)
        implementation.addLabel("second")
        add("instance-of v2, v11, Lfixture/SaveSecond;")
        implementation.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 2, implementation.getLabel("removal")))
        saveArm(second = true)
        implementation.addLabel("removal")
        add("instance-of v2, v11, Lfixture/Remove;")
        implementation.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 2, implementation.getLabel("done")))
        add("const-string v8, \"remove_video_from_offline\"")
        implementation.addLabel("done")
        add("const/4 v0, 0x0")
        add("return-object v0")
        return MutableMethod(ImmutableMethod(
            callback, "invoke", listOf(ImmutableMethodParameter("Ljava/lang/Object;", emptySet(), null)),
            "Ljava/lang/Object;", AccessFlags.PUBLIC.value, emptySet(), emptySet(), implementation.methodImplementation,
        )) to classes
    }

    private fun MethodImplementationBuilder.downloadInstruction(instruction: String) =
        addInstruction(instruction.toInstruction())

    private fun downloadCapabilityFixture(shape: String): Pair<MutableMethod, Map<String, ImmutableClassDef>> {
        fun method(owner: String, name: String, parameters: List<String>, returnType: String, registers: Int,
                   body: MethodImplementationBuilder.() -> Unit): ImmutableMethod = ImmutableMethod(
            owner, name, parameters.map { ImmutableMethodParameter(it, emptySet(), null) }, returnType,
            AccessFlags.PUBLIC.value or if (name == "<init>") AccessFlags.CONSTRUCTOR.value else 0,
            emptySet(), emptySet(), MethodImplementationBuilder(registers).apply(body).methodImplementation,
        )
        fun MethodImplementationBuilder.dispatch(register: Int, exceptionScope: String? = null, body: MethodImplementationBuilder.() -> Unit) {
            addInstruction(BuilderInstruction31t(Opcode.PACKED_SWITCH, register, getLabel("payload")))
            if (shape == "defaultArm") {
                // R8 folded the selected case into the switch's fall-through default arm (12.41):
                // the payload lists no key for the selector, the body follows the switch directly.
                body()
                addLabel("selected")
                downloadInstruction("return-object v0")
                addLabel("payload")
                addInstruction(BuilderPackedSwitchPayload(99, listOf(getLabel("selected"))))
                return
            }
            if (exceptionScope == "unrelated") {
                addLabel("tryStart")
                downloadInstruction("invoke-static {}, Lfixture/Unrelated;->mayThrow()V")
                addLabel("tryEnd")
            }
            downloadInstruction("return-object v0")
            addLabel("selected")
            if (exceptionScope == "selected") addLabel("tryStart")
            body()
            if (exceptionScope == "selected") addLabel("tryEnd")
            if (exceptionScope != null) {
                addLabel("catch")
                downloadInstruction("move-exception v0")
                downloadInstruction("return-object v0")
                addCatch("Ljava/lang/Exception;", getLabel("tryStart"), getLabel("tryEnd"), getLabel("catch"))
            }
            addLabel("payload")
            addInstruction(BuilderPackedSwitchPayload(7, listOf(getLabel("selected"))))
        }
        val coroutine = "Lfixture/DownloadCoroutine;"
        val handlerType = "Lfixture/DownloadHandler;"
        val quota = "Lfixture/Quota;"
        val adapter = "Lfixture/OfflineAdapter;"
        val permission = "Lfixture/Permission;"
        val constructorDescriptor = "$coroutine-><init>(Ljava/lang/Object;Lkotlin/coroutines/Continuation;B)V"
        val createDescriptor = "$coroutine->create(Ljava/lang/Object;Lkotlin/coroutines/Continuation;)Lkotlin/coroutines/Continuation;"
        val suspendDescriptor = "$coroutine->invokeSuspend(Ljava/lang/Object;)Ljava/lang/Object;"
        val handler = MutableMethod(method(handlerType, "event", listOf("Ljava/lang/Object;"), "V", 12) {
            downloadInstruction("iget-object v0, v10, $handlerType->subscriptions:Lcom/x/subscriptions/Fixture;")
            val gates = listOf("premium", "offline").filter { gate ->
                gate != "offline" || shape == "direct"
            }
            gates.forEach { gate ->
                downloadInstruction("invoke-virtual {v0}, Lcom/x/subscriptions/Fixture;->$gate()Z")
                if (shape != "missingResult" || gate != "premium") downloadInstruction("move-result v2")
            }
            if (shape == "unknown") {
                downloadInstruction("invoke-virtual {v0}, Lcom/x/subscriptions/Fixture;->unrelated()Z")
                downloadInstruction("move-result v2")
            }
            downloadInstruction("const-string v0, \"download_video_to_offline\"")
            downloadInstruction("new-instance v3, $coroutine")
            downloadInstruction("move-object v4, v10")
            // v4 is the upper half of this write; a scalar reaching-origin proof must kill it.
            if (shape == "wideCapture") downloadInstruction("const-wide/16 v3, 0x0")
            downloadInstruction("const/4 v5, 0x0")
            downloadInstruction("const/4 v6, ${if (shape == "wrongDispatch") "0x6" else "0x7"}")
            downloadInstruction("invoke-direct {v3, v4, v5, v6}, $constructorDescriptor")
            downloadInstruction("invoke-static {v3}, Lkotlinx/coroutines/Fixture;->launch(Lkotlin/jvm/functions/Function2;)V")
            downloadInstruction("const-string v0, \"download_video\"")
            downloadInstruction("return-void")
        })
        val constructor = method(coroutine, "<init>", listOf("Ljava/lang/Object;", "Lkotlin/coroutines/Continuation;", "B"), "V", 4) {
            downloadInstruction("iput-byte v3, v0, $coroutine->selector:B")
            downloadInstruction("iput-object v1, v0, $coroutine->handler:Ljava/lang/Object;")
            downloadInstruction("const/4 v1, 0x2")
            downloadInstruction("invoke-direct {v0, v1, v2}, Lkotlin/coroutines/jvm/internal/SuspendLambda;-><init>(ILkotlin/coroutines/Continuation;)V")
            downloadInstruction("return-void")
        }
        val create = method(coroutine, "create", listOf("Ljava/lang/Object;", "Lkotlin/coroutines/Continuation;"), "Lkotlin/coroutines/Continuation;", 8) {
            downloadInstruction("iget-byte v0, v5, $coroutine->selector:B")
            dispatch(0) {
                downloadInstruction("new-instance v0, $coroutine")
                downloadInstruction("iget-object v1, v5, $coroutine->handler:Ljava/lang/Object;")
                downloadInstruction("move-object v2, v7")
                downloadInstruction("const/4 v3, 0x7")
                downloadInstruction("invoke-direct {v0, v1, v2, v3}, $constructorDescriptor")
                downloadInstruction("return-object v0")
            }
        }
        val invoke = method(coroutine, "invoke", listOf("Ljava/lang/Object;", "Ljava/lang/Object;"), "Ljava/lang/Object;", 5) {
            downloadInstruction("iget-byte v0, v2, $coroutine->selector:B")
            dispatch(0) {
                downloadInstruction("invoke-virtual {v2, v3, v4}, $createDescriptor")
                downloadInstruction("move-result-object v0")
                downloadInstruction("invoke-virtual {v0, v3}, $suspendDescriptor")
                downloadInstruction("move-result-object v0")
                downloadInstruction("return-object v0")
            }
        }
        val suspendMethod = method(
            coroutine,
            "invokeSuspend",
            listOf("Ljava/lang/Object;"),
            "Ljava/lang/Object;",
            if (shape == "dispatchPolicy") 5 else 3,
        ) {
            downloadInstruction(
                "iget-byte v0, ${if (shape == "dispatchPolicy") "v3" else "v1"}, $coroutine->selector:B",
            )
            val exceptionScope = when (shape) {
                "unrelatedTry" -> "unrelated"
                "selectedTry" -> "selected"
                else -> null
            }
            dispatch(0, exceptionScope) {
                if (shape == "dispatchPolicy") {
                    downloadInstruction("iget-object v0, v3, $coroutine->handler:Ljava/lang/Object;")
                    downloadInstruction("check-cast v0, $handlerType")
                    downloadInstruction("iget-object v1, v0, $handlerType->policy:$adapter")
                    downloadInstruction("const-string v2, \"post-key\"")
                    downloadInstruction("invoke-virtual {v1, v2, v3}, $adapter->policy(Ljava/lang/String;Lkotlin/coroutines/jvm/internal/ContinuationImpl;)Ljava/lang/Enum;")
                    downloadInstruction("move-result-object v0")
                } else {
                    downloadInstruction("invoke-direct {v1, v2}, $coroutine->step(Ljava/lang/Object;)Ljava/lang/Object;")
                    downloadInstruction("move-result-object v0")
                }
                downloadInstruction("return-object v0")
            }
        }
        val step = method(coroutine, "step", listOf("Ljava/lang/Object;"), "Ljava/lang/Object;", 6) {
            downloadInstruction("iget-object v0, v4, $coroutine->handler:Ljava/lang/Object;")
            downloadInstruction("check-cast v0, $handlerType")
            downloadInstruction("iget-object v1, v0, $handlerType->policy:$adapter")
            downloadInstruction("const-string v2, \"post-key\"")
            downloadInstruction("invoke-virtual {v1, v2, v4}, $adapter->policy(Ljava/lang/String;Lkotlin/coroutines/jvm/internal/ContinuationImpl;)Ljava/lang/Enum;")
            downloadInstruction("move-result-object v0")
            downloadInstruction("return-object v0")
        }
        val policy = method(adapter, "policy", listOf("Ljava/lang/String;", "Lkotlin/coroutines/jvm/internal/ContinuationImpl;"), "Ljava/lang/Enum;", 5) {
            if (shape != "disconnected") {
                downloadInstruction("iget-object v0, v2, $adapter->quota:$quota")
                downloadInstruction("const/4 v1, 0x0")
                downloadInstruction("invoke-virtual {v0, v1}, $quota->check(I)$permission")
                downloadInstruction("move-result-object v0")
            } else downloadInstruction("const/4 v0, 0x0")
            downloadInstruction("return-object v0")
        }
        val check = method(quota, "check", listOf("I"), permission, 4) {
            downloadInstruction("iget-object v0, v2, $quota->subscriptions:Lcom/x/subscriptions/Fixture;")
            downloadInstruction("invoke-virtual {v0}, Lcom/x/subscriptions/Fixture;->offline()Z")
            downloadInstruction("move-result v0")
            addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 0, getLabel("free")))
            downloadInstruction("sget-object v0, $permission->Allowed:$permission")
            downloadInstruction("return-object v0")
            addLabel("free")
            downloadInstruction("const-string v0, \"android_x_lite_offline_free_saves_enabled\"")
            downloadInstruction("const-string v1, \"android_x_lite_offline_free_saves_limit\"")
            downloadInstruction("sget-object v0, $permission->PremiumOnly:$permission")
            downloadInstruction("return-object v0")
        }
        fun owner(type: String, superclass: String, methods: List<Method>) = ImmutableClassDef(
            type, AccessFlags.PUBLIC.value, superclass, emptyList(), null, emptySet(), emptyList(), methods,
        )
        val classes = listOf(
            owner(coroutine, "Lkotlin/coroutines/jvm/internal/SuspendLambda;", listOf(constructor, create, invoke, suspendMethod, step)),
            owner(adapter, "Ljava/lang/Object;", listOf(policy)), owner(quota, "Ljava/lang/Object;", listOf(check)),
        ).associateBy { it.type }
        return handler to classes
    }

    @Test
    fun `inline sizing resolver marks the native getter result and rejects invalid producers`() {
        val (renderer, classes) = inlineSizingFixture()
        val consumer = renderer.instructions.indexOfFirst { it.opcode == Opcode.INVOKE_STATIC }
        // Real no-F renderer path: the native sizing getter produces the float passed downstream.
        assertEquals(consumer to 7, resolveInlineIconSizeHook(renderer, classes::get))
        val (legacy, legacyClasses) = inlineSizingFixture("directFloat")
        assertEquals(0 to 15, resolveInlineIconSizeHook(legacy, legacyClasses::get))
        listOf("getterOverwrite", "entryOverwrite", "sizingOverwrite", "missingResult", "duplicateCall").forEach { failure ->
            val (source, fixtureClasses) = inlineSizingFixture(failure)
            assertFailsWith<PatchException>(failure) {
                resolveInlineIconSizeHook(source, fixtureClasses::get)
            }
        }
    }

    private fun inlineSizingFixture(failure: String? = null): Pair<MutableMethod, Map<String, ImmutableClassDef>> {
        val sizing = "Lfixture/ActionSizing;"
        val auxiliary = "Lfixture/AuxiliarySizing;"
        fun method(owner: String, name: String, parameters: List<String>, result: String, registers: Int,
                   static: Boolean = false, body: MethodImplementationBuilder.() -> Unit) = ImmutableMethod(
            owner, name, parameters.map { ImmutableMethodParameter(it, emptySet(), null) }, result,
            AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0), emptySet(), emptySet(),
            MethodImplementationBuilder(registers).apply(body).methodImplementation,
        )
        fun MethodImplementationBuilder.add(instruction: String) = addInstruction(instruction.toInstruction())
        fun sizingClass(owner: String, semantic: Boolean): ImmutableClassDef {
            val getter = method(owner, "read", emptyList(), "F", 1) {
                if (semantic && failure == "getterOverwrite") add("const/4 v0, 0x0")
                add("iget v0, v0, $owner->size:F")
                add("return v0")
            }
            val description = method(owner, "toString", emptyList(), "Ljava/lang/String;", 2) {
                if (semantic) {
                    add("const-string v0, \"InlineActionSizing(counterFontSize=\"")
                    add("const-string v0, \", iconSize=\"")
                } else {
                    add("const-string v0, \"UnrelatedSizing(size=\"")
                }
                add("return-object v0")
            }
            return ImmutableClassDef(
                owner, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", emptyList(), null, emptySet(),
                listOf(ImmutableField(owner, "size", "F", AccessFlags.PUBLIC.value, null, emptySet(), emptySet())),
                listOf(getter, description),
            )
        }
        val renderer = method(
            "Lfixture/EntryRenderer;", "render",
            listOf("Lfixture/Entry;", "J", auxiliary, if (failure == "directFloat") "F" else sizing),
            "V", 16, static = true,
        ) {
            add("move-object v1, v11")
            if (failure == "entryOverwrite") add("const/16 v11, 0x0")
            if (failure == "sizingOverwrite") add("const/16 v15, 0x0")
            if (failure != "directFloat") {
                add("invoke-virtual/range {v15 .. v15}, $sizing->read()F")
                add(if (failure == "missingResult") "nop" else "move-result v7")
                if (failure == "duplicateCall") {
                    add("invoke-virtual {v15}, $sizing->read()F")
                    add("move-result v7")
                }
            }
            val nativeSize = if (failure == "directFloat") 15 else 7
            add("invoke-static {v$nativeSize}, Lfixture/NativeIcon;->render(F)V")
            add("return-void")
        }
        return MutableMethod(renderer) to mapOf(sizing to sizingClass(sizing, true), auxiliary to sizingClass(auxiliary, false))
    }

    @Test
    fun `palette cache keeps the factory argument when the Lazy constructor gains an auxiliary value`() {
        val lazyType = "Lfixture/Lazy;"
        val factoryType = "Lkotlin/jvm/functions/Function0;"
        for (hasAuxiliary in listOf(false, true)) {
            for (interveningCopy in listOf(false, true)) {
                val code = MethodImplementationBuilder(4).apply {
                    addInstruction("new-instance v0, Lfixture/Factory;".toInstruction())
                    addInstruction("invoke-direct {v0}, Lfixture/Factory;-><init>()V".toInstruction())
                    addInstruction("new-instance v1, $lazyType".toInstruction())
                    val constructor = if (hasAuxiliary) {
                        "invoke-direct {v1, v0, v2}, $lazyType-><init>(${factoryType}Ljava/util/concurrent/ConcurrentHashMap;)V"
                    } else {
                        "invoke-direct {v1, v0}, $lazyType-><init>($factoryType)V"
                    }
                    addInstruction(constructor.toInstruction())
                    // An intervening copy and an unrelated constant must not break the store's provenance.
                    if (interveningCopy) {
                        addInstruction("move-object v2, v1".toInstruction())
                        addInstruction("const/4 v3, 0x0".toInstruction())
                    }
                    addInstruction("sput-object v${if (interveningCopy) 2 else 1}, Lfixture/Theme;->standard:$lazyType".toInstruction())
                    addInstruction("return-void".toInstruction())
                }
                val initializer = MutableMethod(ImmutableMethod(
                    "Lfixture/Theme;", "<clinit>", emptyList(), "V", AccessFlags.STATIC.value,
                    emptySet(), emptySet(), code.methodImplementation,
                ))
                val storeIndex = initializer.instructions.indexOfFirst { it.opcode == Opcode.SPUT_OBJECT }
                val storeRegister = if (interveningCopy) 2 else 1
                assertTrue(
                    initializer.factoryResultFeedsStore(0, 1, storeIndex, storeRegister, 0, lazyType),
                    "hasAuxiliary=$hasAuxiliary interveningCopy=$interveningCopy",
                )
                assertFalse(initializer.factoryResultFeedsStore(0, 1, storeIndex, storeRegister, 0, "Lfixture/Other;"))
            }
        }
    }

    @Test
    fun `like tint follows a merged active flag across an unrelated instruction`() {
        for (hasInterveningRead in listOf(false, true)) {
            val code = MethodImplementationBuilder(9).apply {
                addInstruction("sget-object v1, Lfixture/Action;->Unfavorite:Lfixture/Action;".toInstruction())
                addInstruction(BuilderInstruction22t(Opcode.IF_NE, 0, 1, getLabel("inactive")))
                addInstruction("const/4 v2, 0x1".toInstruction())
                addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("join")))
                addLabel("inactive")
                addInstruction("const/4 v2, 0x0".toInstruction())
                addLabel("join")
                if (hasInterveningRead) {
                    addInstruction("iget-object v6, v0, Lfixture/Action;->modifier:Landroidx/compose/ui/Modifier;".toInstruction())
                }
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 2, getLabel("normal")))
                addInstruction("sget-wide v3, Lfixture/Colors;->active:J".toInstruction())
                addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("render")))
                addLabel("normal")
                addInstruction("const-wide/16 v3, 0x0".toInstruction())
                addLabel("render")
                addInstruction(
                    "invoke-static {v5, v6, v3, v4}, Lcom/fixture/Icons;->render(Ljava/lang/String;Landroidx/compose/ui/Modifier;J)V"
                        .toInstruction(),
                )
                addInstruction("return-void".toInstruction())
            }
            val method = MutableMethod(ImmutableMethod(
                "Lfixture/Like;", "render", emptyList(), "V", AccessFlags.STATIC.value,
                emptySet(), emptySet(), code.methodImplementation,
            ))
            assertEquals("active", method.injectActivatedLikeTint(0).field?.name)
        }

        // 12.52+ R8 folds the active like tint field into a const-wide literal.
        val literalValue = -0x0006e78000000000L
        val literalCode = MethodImplementationBuilder(9).apply {
            addInstruction("sget-object v1, Lfixture/Action;->Unfavorite:Lfixture/Action;".toInstruction())
            addInstruction(BuilderInstruction22t(Opcode.IF_NE, 0, 1, getLabel("inactive")))
            addInstruction("const/4 v2, 0x1".toInstruction())
            addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("join")))
            addLabel("inactive")
            addInstruction("const/4 v2, 0x0".toInstruction())
            addLabel("join")
            addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 2, getLabel("normal")))
            addInstruction("const-wide v3, -0x6e78000000000L".toInstruction())
            addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("render")))
            addLabel("normal")
            addInstruction("const-wide/16 v3, 0x0".toInstruction())
            addLabel("render")
            addInstruction(
                "invoke-static {v5, v6, v3, v4}, Lcom/fixture/Icons;->render(Ljava/lang/String;Landroidx/compose/ui/Modifier;J)V"
                    .toInstruction(),
            )
            addInstruction("return-void".toInstruction())
        }
        val literalMethod = MutableMethod(ImmutableMethod(
            "Lfixture/Like;", "renderLiteral", emptyList(), "V", AccessFlags.STATIC.value,
            emptySet(), emptySet(), literalCode.methodImplementation,
        ))
        val literalTint = literalMethod.injectActivatedLikeTint(0)
        assertNull(literalTint.field)
        assertEquals(literalValue, literalTint.literal)
    }

    @Test
    fun `12_52 theme accent lookup and folded dark background resolver fail closed`() {
        val paletteInterface = "Lfixture/Palette;"
        val lookupCode = MethodImplementationBuilder(5).apply {
            addInstruction("const-string v0, \"blue0\"".toInstruction())
            addInstruction("invoke-virtual {v4, v0}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z".toInstruction())
            addInstruction("move-result v1".toInstruction())
            addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 1, getLabel("next")))
            addInstruction("invoke-interface {v3}, $paletteInterface->getBlue0()J".toInstruction())
            addInstruction("move-result-wide v1".toInstruction())
            addInstruction("return-wide v1".toInstruction())
            addLabel("next")
            // Unchecked string followed by a return must not leak into a later palette call.
            addInstruction("const-string v0, \"blue1100\"".toInstruction())
            addInstruction("return-wide v1".toInstruction())
            addInstruction("invoke-interface {v3}, $paletteInterface->leaked()J".toInstruction())
            addInstruction("return-wide v1".toInstruction())
        }
        val lookupMethod = ImmutableMethod(
            "Lfixture/Lookup;", "byName",
            listOf(ImmutableMethodParameter("Ljava/lang/String;", emptySet(), null)),
            "J", AccessFlags.STATIC.value, emptySet(), emptySet(), lookupCode.methodImplementation,
        )
        assertEquals(mapOf("blue0" to setOf("getBlue0")), lookupMethod.collectNamedAccentGetters(paletteInterface))

        val schemeType = "Lfixture/Scheme;"
        val storingCtor = ImmutableMethod(
            schemeType, "<init>",
            listOf("Z", "J").map { ImmutableMethodParameter(it, emptySet(), null) },
            "V", AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value, emptySet(), emptySet(), null,
        )
        fun buildFoldedOverload(forwardColor: Boolean): MutableMethod {
            val code = MethodImplementationBuilder(8).apply {
                // p0=v6 (this), p1=v7 (mask)
                addInstruction("move/from16 v0, v7".toInstruction())
                addInstruction("and-int/lit8 v1, v0, 0x2".toInstruction())
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 1, getLabel("explicitDark")))
                addInstruction("const/4 v4, 0x1".toInstruction())
                addInstruction("const-wide v2, -0x100000000L".toInstruction())
                addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("merge")))
                addLabel("explicitDark")
                addInstruction("const-wide v2, -0xfcfcfd00000000L".toInstruction())
                addLabel("merge")
                addInstruction("move-object/from16 v0, v6".toInstruction())
                addInstruction("const/4 v1, 0x0".toInstruction())
                if (!forwardColor) {
                    addInstruction("const-wide/16 v2, 0x0".toInstruction())
                }
                addInstruction("invoke-direct/range {v0 .. v3}, $schemeType-><init>(ZJ)V".toInstruction())
                addInstruction("return-void".toInstruction())
            }
            return MutableMethod(ImmutableMethod(
                schemeType, "<init>",
                listOf(ImmutableMethodParameter("I", emptySet(), null)),
                "V", AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
                emptySet(), emptySet(), code.methodImplementation,
            ))
        }
        val folded = buildFoldedOverload(forwardColor = true).resolveFoldedDarkBackgroundSite(storingCtor, colorIndex = 1)
        assertEquals(6, folded?.literalIndex)
        assertEquals(2, folded?.colorRegister)
        assertNull(buildFoldedOverload(forwardColor = false).resolveFoldedDarkBackgroundSite(storingCtor, colorIndex = 1))
    }

    @Test
    fun `tab slot tints require two palette fields rather than repeated reads of one capture`() {
        for (secondary in listOf("primary", "secondary")) {
            val implementation = MethodImplementationBuilder(8).apply {
                addInstruction("iget-wide v0, v7, Lfixture/Palette;->primary:J".toInstruction())
                addInstruction("iget-wide v2, v7, Lfixture/Palette;->$secondary:J".toInstruction())
                addInstruction(
                    "invoke-static {v6, v0, v1, v2, v3}, Lcom/x/ui/common/tabs/Fixture;->render(Ljava/lang/String;JJ)V"
                        .toInstruction(),
                )
                addInstruction("return-void".toInstruction())
            }
            val slot = ImmutableMethod(
                "Lcom/x/ui/common/tabs/Fixture;", "slot", emptyList(), "V", AccessFlags.STATIC.value,
                emptySet(), emptySet(), implementation.methodImplementation,
            )
            assertEquals(secondary != "primary", isTabSlotColors(slot, "Lfixture/Horizon;"))
        }
    }

    @Test
    fun `Spaces bar StateFlow update resolver selects items flow write and ignores compareAndSet flow`() {
        val owner = "Lfixture/SpacesProvider;"
        val flowImpl = "Lkotlinx/coroutines/flow/StateFlowImpl;"
        fun buildProviderMethod(extraItemsWrite: Boolean, omitItemsWrite: Boolean): Method {
            val impl =
                MethodImplementationBuilder(4).apply {
                    addInstruction("iget-object v1, v3, $owner->g:$flowImpl".toInstruction())
                    addInstruction("invoke-virtual {v1}, $flowImpl->getValue()Ljava/lang/Object;".toInstruction())
                    addInstruction("move-result-object v2".toInstruction())
                    addInstruction("invoke-virtual {v1, v2, v2}, $flowImpl->k(Ljava/lang/Object;Ljava/lang/Object;)Z".toInstruction())
                    if (!omitItemsWrite) {
                        addInstruction("iget-object v0, v3, $owner->f:$flowImpl".toInstruction())
                        addInstruction("const/4 v2, 0x0".toInstruction())
                        addInstruction("invoke-virtual {v0, v2}, $flowImpl->l(Ljava/lang/Object;)V".toInstruction())
                    }
                    if (extraItemsWrite) {
                        addInstruction("iget-object v0, v3, $owner->h:$flowImpl".toInstruction())
                        addInstruction("const/4 v2, 0x0".toInstruction())
                        addInstruction("invoke-virtual {v0, v2}, $flowImpl->l(Ljava/lang/Object;)V".toInstruction())
                    }
                    addInstruction("const/4 v0, 0x0".toInstruction())
                    addInstruction("return-object v0".toInstruction())
                }.methodImplementation
            return ImmutableMethod(
                owner,
                "refresh",
                listOf("Z", "Lkotlin/coroutines/jvm/internal/ContinuationImpl;").map {
                    ImmutableMethodParameter(it, emptySet(), null)
                },
                "Ljava/lang/Object;",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                emptySet(),
                emptySet(),
                impl,
            )
        }

        val resolved = resolveSpacesBarItemsStateFlowUpdate(buildProviderMethod(extraItemsWrite = false, omitItemsWrite = false))
        assertEquals("f", resolved.field.name)
        assertEquals("l", resolved.setValueMethod.name)
        assertFalse(resolved.isInterfaceCall)

        assertFailsWith<PatchException> {
            resolveSpacesBarItemsStateFlowUpdate(buildProviderMethod(extraItemsWrite = true, omitItemsWrite = false))
        }
        assertFailsWith<PatchException> {
            resolveSpacesBarItemsStateFlowUpdate(buildProviderMethod(extraItemsWrite = false, omitItemsWrite = true))
        }
    }

    @Test
    fun `media inline-composer factory gate resolves composer field null-check skipping slot string`() {
        val owner = "Lcom/x/media/Fixture;"
        val composerFactory = "Lcom/x/composer/minimal/Factory;"
        fun buildInstructions(skipPastSlotString: Boolean) =
            MethodImplementationBuilder(10).apply {
                addInstruction("const/4 v1, 0x0".toInstruction())
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 1, getLabel("early")))
                addInstruction("iget-object v4, v0, $owner->e:$composerFactory".toInstruction())
                addInstruction(
                    BuilderInstruction21t(
                        Opcode.IF_EQZ,
                        4,
                        getLabel(if (skipPastSlotString) "skip" else "early"),
                    ),
                )
                if (!skipPastSlotString) {
                    addLabel("early")
                }
                addInstruction("const-string v9, \"inline-composer-slot\"".toInstruction())
                if (skipPastSlotString) {
                    addLabel("early")
                    addLabel("skip")
                }
                addInstruction("return-void".toInstruction())
            }.methodImplementation.instructions.toList()

        assertEquals(
            MediaInlineComposerFactoryGate(ifEqzIndex = 3, factoryRegister = 4),
            resolveMediaInlineComposerFactoryGate(owner, buildInstructions(skipPastSlotString = true)),
        )
        assertFailsWith<PatchException> {
            resolveMediaInlineComposerFactoryGate(owner, buildInstructions(skipPastSlotString = false))
        }

        // 12.52+ two-check slot skip: accepts proven-zero skipped write (v13) and rejects unproven writes.
        fun buildSlotSkip(unprovenWrite: Boolean) =
            MethodImplementationBuilder(16).apply {
                addInstruction(BuilderInstruction21t(Opcode.IF_NEZ, 13, getLabel("slot")))
                if (unprovenWrite) {
                    addInstruction("iget-object v7, v0, $owner->h:Ljava/lang/Object;".toInstruction())
                }
                addInstruction("invoke-interface {v10}, Lkotlin/Lazy;->getValue()Ljava/lang/Object;".toInstruction())
                addInstruction("move-result-object v13".toInstruction())
                addInstruction(BuilderInstruction21t(Opcode.IF_NEZ, 13, getLabel("slot")))
                addInstruction("const/4 v0, 0x0".toInstruction())
                addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("after")))
                addLabel("slot")
                addInstruction("const-string v9, \"inline-composer-slot\"".toInstruction())
                addLabel("after")
                addInstruction("return-void".toInstruction())
            }.methodImplementation.instructions.toList()

        assertEquals(
            MediaInlineComposerSlotSkip(firstBranchIndex = 0, skipIndex = 4, skippedWrites = listOf(13)),
            resolveMediaInlineComposerSlotSkip(buildSlotSkip(unprovenWrite = false)),
        )
        assertFailsWith<PatchException> {
            resolveMediaInlineComposerSlotSkip(buildSlotSkip(unprovenWrite = true))
        }
    }

    @Test
    fun `inline layout discovery and kind hook follow receiver churn and reject unproven staging`() {
        val field = ImmutableFieldReference("Lfixture/Entry;", "action", "Lfixture/Action;")
        val decoy = inlineKindLayoutFixture(3, unrelatedField = true)
        val fieldReadOnly = inlineKindLayoutFixture(2, readsKind = false)
        fun resolve(vararg methods: Method): Method =
            resolveInlineActionKindLayoutMethod(methods.toList(), field) { it == "Lfixture/Kind;" }
        listOf(2, 3).forEach { arity ->
            val source = inlineKindLayoutFixture(arity)
            val resolved = resolve(decoy, fieldReadOnly, source)
            val instructions = resolved.instructions.toList()
            val constructor = instructions.indices.single { index ->
                isInlineActionKindModelConstructor(instructions[index]) { it == "Lfixture/Kind;" }
            }
            // Exercises the same semantic selection and render proof used before production emission.
            assertEquals(instructions.lastIndex - 1, resolveInlineActionKindRenderCall(resolved, constructor, 2, "Lfixture/Entry;"))
        }
        assertFailsWith<PatchException> { resolve(decoy, fieldReadOnly) }
        assertFailsWith<PatchException> {
            resolve(inlineKindLayoutFixture(2), inlineKindLayoutFixture(3))
        }
        listOf("overwrite", "wideOverwrite", "incoming", "outgoing").forEach { failure ->
            val source = resolve(inlineKindLayoutFixture(3, failure))
            val instructions = source.instructions.toList()
            val constructor = instructions.indices.single { index ->
                isInlineActionKindModelConstructor(instructions[index]) { it == "Lfixture/Kind;" }
            }
            assertFailsWith<PatchException>(failure) {
                resolveInlineActionKindRenderCall(source, constructor, 2, "Lfixture/Entry;")
            }
        }
    }

    private fun inlineKindLayoutFixture(
        arity: Int,
        failure: String? = null,
        unrelatedField: Boolean = false,
        readsKind: Boolean = true,
    ): Method {
        val implementation = MethodImplementationBuilder(24)
        fun add(instruction: String) = implementation.addInstruction(instruction.toInstruction())
        add("check-cast v2, Lfixture/Entry;")
        val fieldName = if (unrelatedField) "unrelated" else "action"
        add("iget-object v9, v2, Lfixture/Entry;->$fieldName:Lfixture/Action;")
        if (failure == "incoming") {
            implementation.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 9, implementation.getLabel("render")))
        }
        if (readsKind) {
            add("new-instance v14, Lfixture/ParentData;")
            add("invoke-direct {v14, v11, v4, v12}, Lfixture/ParentData;-><init>(ZZLfixture/Kind;)V")
        }
        if (arity == 3) {
            // Actual 12.37 staging: preserve the old v1, copy entry, then overwrite entry's register.
            add("move-object v12, v1")
            add("move-object v1, v2")
            add("move-object v2, v13")
        }
        if (failure == "outgoing") {
            implementation.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 9, implementation.getLabel("exit")))
        }
        if (failure == "overwrite") add("const/4 v1, 0x0")
        if (failure == "wideOverwrite") add("const-wide/16 v0, 0x0")
        implementation.addLabel("render")
        val renderRegister = if (arity == 3) 1 else 2
        add("invoke-static {v$renderRegister}, Lfixture/Renderer;->render(Lfixture/Entry;)V")
        implementation.addLabel("exit")
        add("return-object v0")
        return ImmutableMethod(
            "Lcom/x/inlineactionbar/Fixture;", "invoke",
            List(arity) { ImmutableMethodParameter("Ljava/lang/Object;", emptySet(), null) },
            "Ljava/lang/Object;", AccessFlags.PUBLIC.value, emptySet(), emptySet(),
            implementation.methodImplementation,
        )
    }

    @Test
    fun `drawer item icon dispatch stops at the first native return`() {
        val icon = "Lcom/x/icons/Fixture;"
        val first = "Lfixture/First;"
        val second = "Lfixture/Second;"
        val code = MethodImplementationBuilder(3).apply {
            fun add(instruction: String) = addInstruction(instruction.toInstruction())
            add("instance-of v0, v2, $first")
            addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 0, getLabel("next")))
            add("sget-object v1, Lfixture/Icons;->first:$icon")
            add("return-object v1")
            addLabel("next")
            add("instance-of v0, v2, $second")
            addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 0, getLabel("unknown")))
            add("sget-object v1, Lfixture/Icons;->second:$icon")
            add("return-object v1")
            addLabel("unknown")
            add("const/4 v1, 0x0")
            add("return-object v1")
        }
        val method = ImmutableMethod(
            "Lfixture/Drawer;", "icon", listOf(ImmutableMethodParameter("Lfixture/Item;", emptySet(), null)),
            icon, AccessFlags.STATIC.value, emptySet(), emptySet(), code.methodImplementation,
        )
        val fields = parseItemBranches(method).mapValues { (_, branch) ->
            branch.filterIsInstance<ReferenceInstruction>().map { (it.reference as FieldReference).name }
        }
        assertEquals(mapOf(first to listOf("first"), second to listOf("second")), fields)
    }

    @Test
    fun `drawer item model resolves singleton and instance branches titles icons and row calls end to end`() {
        val owner = drawerItemOwner(clobberTitleAfterMapper = false)
        val model = resolveDrawerItemModel(listOf(owner), DRAWER_PROFILE_ID)
        assertTrue(model != null)
        fun method(name: String) = owner.methods.single { it.name == name }.toSmaliDescriptor()
        assertEquals(DRAWER_OWNER, model.ownerClass)
        assertEquals(method("item"), model.itemRenderer.toSmaliDescriptor())
        assertEquals(0, model.itemParameterIndex)
        assertEquals(2, model.clickParameterIndex)
        assertEquals(DRAWER_PROFILE, model.branchesWithTitle(DRAWER_PROFILE_ID).single().itemType)
        assertEquals(DRAWER_NESTED, model.branchesWithNestedTitle(DRAWER_NESTED_ID).single().itemType)
        assertEquals(
            "Lcom/x/icons/Icons;->profile:Lcom/x/icons/Icons;",
            model.uniqueIconFieldForTitle(DRAWER_PROFILE_ID, "profile").toString(),
        )
        assertEquals(listOf(method("row")), model.titledRenderers.map { it.toSmaliDescriptor() })
        val anchor = model.anchorRowCalls.single()
        assertEquals(method("anchors"), anchor.method.toSmaliDescriptor())
        assertEquals(0, anchor.rendererCallOrdinal)
        assertEquals(method("row"), anchor.renderer.toSmaliDescriptor())
    }

    @Test
    fun `window registers rewritten before any read are dead after the anchor`() {
        fun method(vararg body: String): MutableMethod = MutableMethod(
            ImmutableMethod(
                DRAWER_OWNER, "anchor", emptyList(), "V", AccessFlags.STATIC.value, emptySet(), emptySet(),
                MethodImplementationBuilder(24).apply {
                    body.forEach { addInstruction(it.toInstruction()) }
                }.methodImplementation,
            ),
        )
        // Index 0 is the anchor call; index 1 is the insertion point. v8 is rewritten by move/from16 first.
        method(
            "invoke-static {v8}, $DRAWER_OWNER->a(Ljava/lang/String;)V",
            "move-object/from16 v8, v20",
            "invoke-static {v8}, $DRAWER_OWNER->b(Ljava/lang/String;)V",
            "return-void",
        ).requireRegistersDeadAt(1, listOf(8), "test")
        // A read of v9 before any write keeps it live at the insertion point.
        assertFailsWith<PatchException> {
            method(
                "invoke-static {v9}, $DRAWER_OWNER->a(Ljava/lang/String;)V",
                "invoke-static {v9}, $DRAWER_OWNER->b(Ljava/lang/String;)V",
                "return-void",
            ).requireRegistersDeadAt(1, listOf(9), "test")
        }
    }

    @Test
    fun `drawer item title clobbered before the titled renderer is rejected`() {
        assertFailsWith<PatchException> {
            resolveDrawerItemModel(listOf(drawerItemOwner(clobberTitleAfterMapper = true)), DRAWER_PROFILE_ID)
        }
    }

    @Test
    fun `drawer item model fails closed when an icon-mapper list loses its anchor proof`() {
        val error =
            assertFailsWith<PatchException> {
                resolveDrawerItemModel(
                    listOf(drawerItemOwner(clobberTitleAfterMapper = false, includeUnanchoredFooter = true)),
                    DRAWER_PROFILE_ID,
                )
            }
        assertTrue(error.message.orEmpty().contains("without a proven anchor row"))
    }

    private fun drawerItemOwner(
        clobberTitleAfterMapper: Boolean,
        includeUnanchoredFooter: Boolean = false,
    ): ImmutableClassDef {
        val clobber = if (clobberTitleAfterMapper) "const/4 v1, 0x0" else "nop"
        val methods = listOf(
            drawerItemMethod("title", listOf(DRAWER_ITEM, "Z", DRAWER_COMPOSER), "Ljava/lang/String;", 6) {
                drawerSmali("sget-object v0, $DRAWER_PROFILE->INSTANCE:$DRAWER_PROFILE")
                drawerSmali("invoke-static {v3, v0}, Lkotlin/jvm/internal/Intrinsics;->areEqual(Ljava/lang/Object;Ljava/lang/Object;)Z")
                drawerSmali("move-result v1")
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 1, getLabel("nested")))
                drawerSmali("const v2, 0x7f140001")
                drawerSmali("return-object v2")
                addLabel("nested")
                drawerSmali("instance-of v1, v3, $DRAWER_NESTED")
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 1, getLabel("unknown")))
                drawerSmali("invoke-static {v5}, $DRAWER_OWNER->nested($DRAWER_COMPOSER)Ljava/lang/String;")
                drawerSmali("move-result-object v2")
                drawerSmali("return-object v2")
                addLabel("unknown")
                drawerSmali("const/4 v2, 0x0")
                drawerSmali("return-object v2")
            },
            drawerItemMethod("nested", listOf(DRAWER_COMPOSER), "Ljava/lang/String;", 2) {
                drawerSmali("const v0, 0x7f140002")
                drawerSmali("return-object v0")
            },
            drawerItemMethod("icon", listOf(DRAWER_ITEM), DRAWER_ICONS, 3) {
                drawerSmali("sget-object v0, $DRAWER_PROFILE->INSTANCE:$DRAWER_PROFILE")
                drawerSmali("invoke-static {v2, v0}, Lkotlin/jvm/internal/Intrinsics;->areEqual(Ljava/lang/Object;Ljava/lang/Object;)Z")
                drawerSmali("move-result v1")
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 1, getLabel("none")))
                drawerSmali("sget-object v0, $DRAWER_ICONS->profile:$DRAWER_ICONS")
                drawerSmali("return-object v0")
                addLabel("none")
                drawerSmali("const/4 v0, 0x0")
                drawerSmali("return-object v0")
            },
            drawerItemMethod("list", listOf(DRAWER_ITEM, FUNCTION0_FIXTURE, DRAWER_COMPOSER), "V", 5) {
                drawerSmali("const/4 v0, 0x0")
                drawerSmali("invoke-static {v2, v0, v4}, $DRAWER_OWNER->title($DRAWER_ITEM" + "Z$DRAWER_COMPOSER)Ljava/lang/String;")
                drawerSmali("move-result-object v1")
                drawerSmali(clobber)
                // A conditional between the mapper result and the titled renderer must not hide the callee.
                addInstruction(BuilderInstruction21t(Opcode.IF_NEZ, 0, getLabel("skip")))
                drawerSmali(
                    "invoke-static {v2, v1, v3}, $DRAWER_OWNER->item($DRAWER_ITEM" +
                        "Ljava/lang/String;$FUNCTION0_FIXTURE)V",
                )
                addLabel("skip")
                drawerSmali("return-void")
            },
            drawerItemMethod("item", listOf(DRAWER_ITEM, "Ljava/lang/String;", FUNCTION0_FIXTURE), "V", 5) {
                drawerSmali("invoke-static {v2}, $DRAWER_OWNER->icon($DRAWER_ITEM)$DRAWER_ICONS")
                drawerSmali("move-result-object v0")
                drawerSmali("const/4 v1, 0x0")
                drawerSmali(
                    "invoke-static {v3, v0, v4, v1}, $DRAWER_OWNER->row(Ljava/lang/String;$DRAWER_ICONS" +
                        "$FUNCTION0_FIXTURE$DRAWER_COMPOSER)V",
                )
                drawerSmali("return-void")
            },
            drawerItemMethod("row", listOf("Ljava/lang/String;", DRAWER_ICONS, FUNCTION0_FIXTURE, DRAWER_COMPOSER), "V", 4) {
                drawerSmali("return-void")
            },
            drawerItemMethod("anchors", listOf(DRAWER_ITEM, FUNCTION0_FIXTURE, DRAWER_COMPOSER), "V", 8) {
                drawerSmali("invoke-static {v5}, $DRAWER_OWNER->icon($DRAWER_ITEM)$DRAWER_ICONS")
                drawerSmali("move-result-object v2")
                drawerSmali("const/4 v1, 0x0")
                drawerSmali("move-object v3, v6")
                drawerSmali("move-object v4, v7")
                drawerSmali(
                    "invoke-static/range {v1 .. v4}, $DRAWER_OWNER->row(Ljava/lang/String;$DRAWER_ICONS" +
                        "$FUNCTION0_FIXTURE$DRAWER_COMPOSER)V",
                )
                drawerSmali("return-void")
            },
        )
        val allMethods =
            if (!includeUnanchoredFooter) {
                methods
            } else {
                methods +
                    drawerItemMethod("footer", listOf(DRAWER_ITEM, FUNCTION0_FIXTURE, DRAWER_COMPOSER), "V", 8) {
                        drawerSmali("invoke-static {v5}, $DRAWER_OWNER->icon($DRAWER_ITEM)$DRAWER_ICONS")
                        drawerSmali("move-result-object v2")
                        drawerSmali("const/4 v1, 0x0")
                        drawerSmali("const/4 v2, 0x0")
                        drawerSmali("move-object v3, v6")
                        drawerSmali("move-object v4, v7")
                        drawerSmali(
                            "invoke-static/range {v1 .. v4}, $DRAWER_OWNER->row(Ljava/lang/String;$DRAWER_ICONS" +
                                "$FUNCTION0_FIXTURE$DRAWER_COMPOSER)V",
                        )
                        drawerSmali("return-void")
                    }
            }
        return ImmutableClassDef(
            DRAWER_OWNER, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", emptyList(), null, emptySet(),
            emptyList(), allMethods,
        )
    }

    private fun drawerItemMethod(
        name: String,
        parameters: List<String> = emptyList(),
        returnType: String = "V",
        registerCount: Int = 1,
        body: MethodImplementationBuilder.() -> Unit = {},
    ): Method {
        val code = MethodImplementationBuilder(registerCount).apply(body)
        return ImmutableMethod(
            DRAWER_OWNER, name, parameters.map { ImmutableMethodParameter(it, emptySet(), null) },
            returnType, AccessFlags.STATIC.value, emptySet(), emptySet(), code.methodImplementation,
        )
    }

    private fun MethodImplementationBuilder.drawerSmali(instruction: String) =
        addInstruction(instruction.toInstruction())

    @Test
    fun `For You refresh resolves the live page index through both native lookup shapes`() {
        val event = "Lfixture/Event;"
        fun tabHandler(safeLookup: Boolean, overwriteIndex: Boolean, interleaved: Boolean = false): Method {
            val code = MethodImplementationBuilder(7).apply {
                fun add(instruction: String) = addInstruction(instruction.toInstruction())
                add("iget-object v0, v6, Lfixture/Home;->state:Lfixture/State;")
                add("invoke-virtual {v0}, Lfixture/State;->get()Ljava/lang/Object;")
                add("move-result-object v1")
                add("check-cast v1, Lfixture/Pages;")
                add("iget-object v1, v1, Lfixture/Pages;->list:Ljava/util/List;")
                add("invoke-virtual {v0}, Lfixture/State;->get()Ljava/lang/Object;")
                add("move-result-object v2")
                add("check-cast v2, Lfixture/Pages;")
                add("iget v2, v2, Lfixture/Pages;->selected:I")
                if (overwriteIndex) add("const/4 v2, 0x0")
                if (safeLookup) {
                    add("invoke-static {v1, v2}, Lkotlin/collections/CollectionsKt;->getOrNull(Ljava/util/List;I)Ljava/lang/Object;")
                } else {
                    add("invoke-interface {v1, v2}, Ljava/util/List;->get(I)Ljava/lang/Object;")
                }
                add("move-result-object v1")
                add("check-cast v1, Lfixture/Child;")
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 1, getLabel("done")))
                add("invoke-virtual {v1}, Lfixture/Child;->component()Ljava/lang/Object;")
                add("move-result-object v1")
                add("instance-of v2, v1, Lfixture/ForYou;")
                // Interleaved copies and constants keep the same page object; only the flow proves the cast.
                if (interleaved) add("const/4 v4, 0x0")
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 2, getLabel("done")))
                if (interleaved) add("move-object v3, v1")
                val castRegister = if (interleaved) 3 else 1
                add("check-cast v$castRegister, Lfixture/ForYou;")
                add("iget-object v1, v$castRegister, Lfixture/ForYou;->controller:Lfixture/Controller;")
                add("sget-object v2, Lfixture/Refresh;->INSTANCE:Lfixture/Refresh;")
                add("invoke-interface {v1, v2}, Lfixture/Controller;->dispatch($event)V")
                addLabel("done")
                add("return-void")
            }
            return ImmutableMethod(
                "Lfixture/Home;", "refresh", emptyList(), "V", AccessFlags.PUBLIC.value,
                emptySet(), emptySet(), code.methodImplementation,
            )
        }
        for (safeLookup in listOf(false, true)) {
            for (interleaved in listOf(false, true)) {
                val bridge = tabHandler(safeLookup, false, interleaved)
                    .resolveProvenForYouCurrentPageRefreshBridges(setOf(event)).single()
                assertEquals("selected", bridge.pagesIndexField.name)
                assertEquals("dispatch", bridge.refreshDispatch.name)
                assertTrue(
                    tabHandler(safeLookup, true, interleaved)
                        .resolveProvenForYouCurrentPageRefreshBridges(setOf(event)).isEmpty(),
                )
            }
        }
    }

    @Test
    fun `delegated post options preserve the lookup action and only replace the native icon`() {
        val action = "Lfixture/Action;"
        val row = "Lfixture/Row;"
        val icon = "Lcom/x/icons/Fixture;"
        val map = ImmutableFieldReference("Lfixture/State;", "labels", "Ljava/util/Map;")
        val string = "Ljava/lang/String;"
        val item = "Lcom/x/ui/common/sheets/Fixture;"
        fun method(owner: String, parameters: List<String>, registers: Int, code: MethodImplementationBuilder.() -> Unit) =
            ImmutableMethod(
                owner, "render", parameters.map { ImmutableMethodParameter(it, emptySet(), null) },
                "V", AccessFlags.STATIC.value, emptySet(), emptySet(),
                MethodImplementationBuilder(registers).apply(code).methodImplementation,
            )
        val renderer = method("Lfixture/Menu;", listOf(action, map.definingClass), 6) {
            addInstruction("move-object v1, v4".toInstruction())
            addInstruction("iget-object v0, v5, $map".toInstruction())
            addInstruction("invoke-interface {v0, v1}, Ljava/util/Map;->get(Ljava/lang/Object;)Ljava/lang/Object;".toInstruction())
            addInstruction("move-result-object v0".toInstruction())
            addInstruction("check-cast v0, $string".toInstruction())
            addInstruction("move-object v2, v1".toInstruction())
            addInstruction("invoke-static {v2, v0}, $row->render($action$string)V".toInstruction())
            addInstruction("return-void".toInstruction())
        }
        val lookup = postOptionsFeedbackLookups(renderer, map) { it == "Ljava/util/Map;" }.single()
        assertEquals(row, resolvePostOptionsRowDelegate(renderer, lookup, action).definingClass)

        val rowMethod = method(row, listOf(action, string), 6) {
            val constructor = "$item-><init>(Ljava/lang/Object;$icon$string)V"
            addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 4, getLabel("icon")))
            addInstruction("new-instance v0, $item".toInstruction())
            addInstruction("const/4 v1, 0x0".toInstruction())
            addInstruction("invoke-direct {v0, v4, v1, v5}, $constructor".toInstruction())
            addInstruction("return-void".toInstruction())
            addLabel("icon")
            addInstruction("new-instance v0, $item".toInstruction())
            addInstruction("sget-object v2, Lfixture/Icons;->native:$icon".toInstruction())
            addInstruction("move-object v1, v2".toInstruction())
            addInstruction("invoke-direct {v0, v4, v1, v5}, $constructor".toInstruction())
            addInstruction("return-void".toInstruction())
        }
        val consumer = resolvePostOptionsRowIconConsumer(rowMethod)
        assertEquals(8, consumer.index)
        assertEquals(1, consumer.iconRegister)
        assertEquals(4, consumer.actionRegister)
    }

    @Test
    fun `post options feedback lookup accepts virtual concrete maps without confusing receiver or result`() {
        listOf("Ljava/util/Map;", "Ljava/util/LinkedHashMap;").forEach { mapType ->
            val field = ImmutableFieldReference("Lfixture/State;", "feedback", mapType)
            listOf("valid", "wrongReceiver", "missingResult").forEach { shape ->
                val code = MethodImplementationBuilder(6)
                code.addInstruction("iget-object v0, v4, Lfixture/State;->feedback:$mapType".toInstruction())
                val invoke = if (mapType == "Ljava/util/Map;") "invoke-interface" else "invoke-virtual"
                val receiver = if (shape == "wrongReceiver") 3 else 0
                code.addInstruction("$invoke {v$receiver, v5}, $mapType->get(Ljava/lang/Object;)Ljava/lang/Object;".toInstruction())
                code.addInstruction((if (shape == "missingResult") "const/4 v2, 0x0" else "move-result-object v2").toInstruction())
                code.addInstruction("return-object v2".toInstruction())
                val method = ImmutableMethod("Lfixture/Renderer;", "render",
                    listOf(ImmutableMethodParameter("Ljava/lang/Object;", emptySet(), null)), "Ljava/lang/Object;",
                    AccessFlags.PUBLIC.value, emptySet(), emptySet(), code.methodImplementation)
                val lookups = postOptionsFeedbackLookups(method, field) { it in setOf("Ljava/util/Map;", "Ljava/util/LinkedHashMap;") }
                assertEquals(if (shape == "valid") listOf(5 to 2) else emptyList(),
                    lookups.map { it.actionRegister to it.labelRegister })
            }
        }
        val abstractMethod = ImmutableMethod(
            "Lfixture/Renderer;",
            "renderAbstract",
            listOf(ImmutableMethodParameter("Ljava/lang/Object;", emptySet(), null)),
            "Ljava/lang/Object;",
            AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value,
            emptySet(),
            emptySet(),
            null,
        )
        assertEquals(
            emptyList<Any>(),
            postOptionsFeedbackLookups(
                abstractMethod,
                ImmutableFieldReference("Lfixture/State;", "feedback", "Ljava/util/Map;"),
            ) { true },
        )
    }

    @Test
    fun `post options constructor follows the semantic field input across auxiliary type and parameter churn`() {
        val optionsField = ImmutableFieldReference("Lfixture/State;", "options", "Ljava/util/List;")
        listOf("Ljava/util/Map;", "Ljava/util/LinkedHashMap;").forEach { auxiliaryType ->
            assertEquals(4, postOptionsParameterOffset(postOptionsConstructorFixture(auxiliaryType), optionsField))
        }
        assertEquals(4, postOptionsParameterOffset(
            postOptionsConstructorFixture("Ljava/util/LinkedHashMap;", filterOptions = true), optionsField,
        ))
        listOf(
            postOptionsConstructorFixture("Ljava/util/LinkedHashMap;", overwriteOptions = true),
            postOptionsConstructorFixture("Ljava/util/Map;", conditionalStore = true),
            postOptionsConstructorFixture("Ljava/util/Map;", filterOptions = true, unrelatedFilter = true),
        ).forEach { constructor ->
            assertFailsWith<PatchException> { postOptionsParameterOffset(constructor, optionsField) }
        }
    }

    private fun postOptionsConstructorFixture(
        auxiliaryType: String,
        overwriteOptions: Boolean = false,
        conditionalStore: Boolean = false,
        filterOptions: Boolean = false,
        unrelatedFilter: Boolean = false,
    ): Method {
        val implementation = MethodImplementationBuilder(16)
        fun add(instruction: String) = implementation.addInstruction(instruction.toInstruction())
        add("invoke-direct {v10}, Ljava/lang/Object;-><init>()V")
        add("move-object v0, v10")
        add("move-object v1, v14")
        // A second List field and parameter must not select the wrong list input.
        add("iput-object v15, v0, Lfixture/State;->unrelated:Ljava/util/List;")
        if (conditionalStore) {
            implementation.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 13, implementation.getLabel("store")))
        }
        if (overwriteOptions) add("const/4 v1, 0x0")
        if (filterOptions) {
            val filterOwner = if (unrelatedFilter) "Lfixture/Unrelated;" else
                app.crimera.patches.newx.utils.Constants.POST_OPTIONS_FILTER_DESCRIPTOR
            add("invoke-static {v1, v2}, $filterOwner->filter(Ljava/util/List;Ljava/util/Set;)Ljava/util/List;")
            add("move-result-object v1")
        }
        implementation.addLabel("store")
        add("iput-object v1, v0, Lfixture/State;->options:Ljava/util/List;")
        add("return-void")
        return ImmutableMethod(
            "Lfixture/State;", "<init>",
            listOf("J", auxiliaryType, "Ljava/util/List;", "Ljava/util/List;")
                .map { ImmutableMethodParameter(it, emptySet(), null) },
            "V", AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
            emptySet(), emptySet(), implementation.methodImplementation,
        )
    }

    @Test
    fun `settings model discovery follows the title through list builders and ignores unrelated rows`() {
        val titleClass = ImmutableClassDef(
            "Lfixture/ResourceText;", AccessFlags.PUBLIC.value, "Lfixture/Text;", emptyList(), null, emptySet(),
            listOf(ImmutableField("Lfixture/ResourceText;", "resource", "I", AccessFlags.PUBLIC.value, null, emptySet(), emptySet())),
            emptyList(),
        )
        listOf("Ljava/lang/Object;", "Ljava/util/List;").forEach { returnType ->
            val target = resolveSettingsRowModelTargetInMethod(settingsModelBuilderFixture(returnType), 1) { titleClass }
            assertEquals("Lfixture/Row;", target?.method?.definingClass)
            assertEquals("Lfixture/RepackagedBuilder;", target?.builderMethod?.definingClass)
            assertEquals(10, target?.rowRegister)
        }
        assertEquals(null, resolveSettingsRowModelTargetInMethod(settingsModelBuilderFixture("Ljava/util/List;", overwriteTitle = true), 1) { titleClass })
    }

    private fun settingsModelBuilderFixture(returnType: String, overwriteTitle: Boolean = false): Method {
        val implementation = MethodImplementationBuilder(24)
        fun add(instruction: String) = implementation.addInstruction(instruction.toInstruction())
        add("new-instance v0, Lfixture/ResourceText;")
        add("const v1, 0x12345678")
        repeat(5) { add("nop") }
        add("invoke-direct {v0, v1}, Lfixture/ResourceText;-><init>(I)V")
        add("move-object/from16 v11, v0")
        if (overwriteTitle) add("const/16 v11, 0x0")
        val parameters = "Lfixture/Text;Lfixture/Text;Lcom/x/icons/Fixture;Lfixture/Auxiliary;ZLkotlin/jvm/functions/Function0;Lfixture/Destination;Lfixture/Menu;I"
        add("new-instance v10, Lfixture/Row;")
        add("invoke-direct/range {v10 .. v19}, Lfixture/Row;-><init>($parameters)V")
        // An unrelated row after the anchor must not become another constructor candidate.
        add("const/16 v11, 0x0")
        add("new-instance v10, Lfixture/UnrelatedRow;")
        add("invoke-direct/range {v10 .. v19}, Lfixture/UnrelatedRow;-><init>($parameters)V")
        add("const/4 v0, 0x0")
        add("return-object v0")
        return ImmutableMethod(
            "Lfixture/RepackagedBuilder;", "build", emptyList(), returnType, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            emptySet<ImmutableAnnotation>(), emptySet<HiddenApiRestriction>(), implementation.methodImplementation,
        )
    }

    @Test
    fun `resume validator follows the list index and matcher when the helper is inlined`() {
        listOf(false, true).forEach { inlined ->
            val (source, classes) = resumeValidatorFixture(inlined)
            val validation = resolveResumePositionValidation(source, "Lfixture/Resume;", classes::get)!!
            assertEquals("itemIndex", validation.itemIndexField.name)
            assertEquals("matches", validation.matcher.name)
        }
        listOf("index", "item").forEach { overwrite ->
            val (source, classes) = resumeValidatorFixture(true, overwrite)
            assertFailsWith<PatchException> {
                resolveResumePositionValidation(source, "Lfixture/Resume;", classes::get)
            }
        }
    }

    private fun resumeValidatorFixture(
        inlined: Boolean,
        overwrite: String? = null,
    ): Pair<Method, Map<String, ImmutableClassDef>> {
        fun validatorBody(implementation: MethodImplementationBuilder, listRegister: Int, returnObject: Boolean) {
            fun add(instruction: String) = implementation.addInstruction(instruction.toInstruction())
            add("iget v0, v6, Lfixture/Resume;->rowIndex:I")
            add("iget v0, v6, Lfixture/Resume;->itemIndex:I")
            if (overwrite == "index") add("const/4 v0, 0x0")
            add("invoke-static {v$listRegister, v0}, Lkotlin/collections/CollectionsKt;->getOrNull(Ljava/util/List;I)Ljava/lang/Object;")
            add("move-result-object v2")
            add("check-cast v2, Lfixture/Item;")
            if (overwrite == "item") add("const/4 v2, 0x0")
            add("iget-object v3, v6, Lfixture/Resume;->entryId:Ljava/lang/String;")
            add("iget-wide v4, v6, Lfixture/Resume;->sortIndex:J")
            add("invoke-static {v2, v3, v4, v5}, Lfixture/Matcher;->matches(Lfixture/Item;Ljava/lang/String;J)Z")
            add("move-result v0")
            if (returnObject) add("const/4 v0, 0x0")
            add(if (returnObject) "return-object v0" else "return v0")
        }
        val helperCode = MethodImplementationBuilder(8)
        validatorBody(helperCode, 7, false)
        val helper = ImmutableMethod(
            "Lfixture/Validator;", "validate",
            listOf("Lfixture/Resume;", "Ljava/util/List;").map { ImmutableMethodParameter(it, emptySet(), null) },
            "Z", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, emptySet(), emptySet(), helperCode.methodImplementation,
        )
        val sourceCode = MethodImplementationBuilder(8)
        sourceCode.addInstruction("iget-object v6, v7, Lfixture/Owner;->resume:Lfixture/Resume;".toInstruction())
        sourceCode.addInstruction("iget-object v1, v7, Lfixture/Owner;->items:Ljava/util/List;".toInstruction())
        if (inlined) validatorBody(sourceCode, 1, true) else {
            sourceCode.addInstruction("invoke-static {v6, v1}, Lfixture/Validator;->validate(Lfixture/Resume;Ljava/util/List;)Z".toInstruction())
            sourceCode.addInstruction("move-result v0".toInstruction())
            sourceCode.addInstruction("const/4 v0, 0x0".toInstruction())
            sourceCode.addInstruction("return-object v0".toInstruction())
        }
        val source = ImmutableMethod(
            "Lfixture/Owner;", "postLoad", emptyList(), "Lfixture/Holder;", AccessFlags.PUBLIC.value,
            emptySet(), emptySet(), sourceCode.methodImplementation,
        )
        val helperClass = ImmutableClassDef(
            "Lfixture/Validator;", AccessFlags.PUBLIC.value, "Ljava/lang/Object;", emptyList(), null,
            emptySet(), emptyList(), listOf(helper),
        )
        return source to mapOf(helperClass.type to helperClass)
    }

    @Test
    fun `inline resume factory preserves self-read inputs and rejects escaping branches`() {
        val wideInvokeInput = MethodImplementationBuilder(3).apply {
            addInstruction("invoke-static {v0, v1}, Lfixture/Time;->consume(J)V".toInstruction())
            addInstruction("const/4 v2, 0x0".toInstruction())
            addInstruction("return-object v2".toInstruction())
        }.methodImplementation.instructions.toList()
        assertEquals(setOf(1), wideInvokeInput.first().wideReadHighRegisters())
        assertEquals(setOf(0), resumeFactoryInputs(wideInvokeInput))

        fun extract(source: Method) = resolveInlineResumePositionFactory(
            source,
            listOf("Ljava/util/List;", "Ljava/util/ArrayList;", "Lfixture/Holder;", "Lkotlin/time/Instant;"),
            "Lfixture/Resume;",
            ImmutableFieldReference("Lfixture/Owner;", "items", "Ljava/util/List;"),
            2,
            isListType = { it == "Ljava/util/List;" || it == "Ljava/util/ArrayList;" },
        ).method
        val extracted = extract(inlineResumeFactoryFixture(escape = false))
        val extractedListRows = extract(inlineResumeFactoryFixture(escape = false, rowsType = "Ljava/util/List;"))
        assertEquals("Ljava/util/List;", extractedListRows.parameterTypes[1].toString())
        val nonzeroSeed = extract(inlineResumeFactoryFixture(escape = false, seed = 1))
        assertTrue(nonzeroSeed.instructions.any {
            it.opcode == Opcode.CONST_4 &&
                (it as? com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction)?.registerA == 3 &&
                (it as? com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction)?.narrowLiteral == 1
        })
        val wideOverlapSpill = extract(inlineResumeFactoryFixture(escape = false, wideOverlapSpill = true))
        assertTrue(wideOverlapSpill.instructions.any { it.opcode == Opcode.NOP })
        val constantWideOverlap = extract(
            inlineResumeFactoryFixture(escape = false, constantWideOverlapInput = true),
        )
        assertTrue(constantWideOverlap.instructions.any {
            it.opcode == Opcode.MOVE_OBJECT && it.registersUsed == listOf(5, 14)
        })
        assertTrue(constantWideOverlap.instructions.any {
            it.opcode in setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST) &&
                (it as? com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction)?.registerA == 14 &&
                (it as? com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction)?.narrowLiteral == 0
        })
        val code = extracted.instructions.toList()
        assertEquals(Opcode.RETURN_OBJECT, code.last().opcode)
        assertTrue(code.any { it.opcode == Opcode.INVOKE_DIRECT_RANGE })
        // Repeated register operands must not erase an input: iget v2,v2 consumes the holder.
        assertEquals(Opcode.MOVE_OBJECT, code[2].opcode)
        val offsets = code.runningFold(0) { offset, instruction -> offset + instruction.codeUnits }
        val branchIndex = code.indexOfFirst { it.opcode == Opcode.IF_EQZ }
        val branch = code[branchIndex] as com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
        assertEquals(offsets[code.lastIndex], offsets[branchIndex] + branch.codeOffset)
        listOf(
            inlineResumeFactoryFixture(escape = true),
            inlineResumeFactoryFixture(escape = false, bypassSeed = true),
        ).forEach { source ->
            assertFailsWith<PatchException> {
                resolveInlineResumePositionFactory(
                    source,
                    listOf("Ljava/util/List;", "Ljava/util/ArrayList;", "Lfixture/Holder;", "Lkotlin/time/Instant;"),
                    "Lfixture/Resume;",
                    ImmutableFieldReference("Lfixture/Owner;", "items", "Ljava/util/List;"),
                    2,
                    isListType = { it == "Ljava/util/List;" || it == "Ljava/util/ArrayList;" },
                )
            }
        }
    }

    private fun inlineResumeFactoryFixture(
        escape: Boolean,
        seed: Int = 0,
        bypassSeed: Boolean = false,
        wideOverlapSpill: Boolean = false,
        constantWideOverlapInput: Boolean = false,
        rowsType: String = "Ljava/util/ArrayList;",
    ): Method {
        val implementation = MethodImplementationBuilder(15)
        fun add(instruction: String) = implementation.addInstruction(instruction.toInstruction())
        add("iget-object v0, v14, Lfixture/Owner;->items:Ljava/util/List;")
        add("iget-object v1, v14, Lfixture/Owner;->rows:$rowsType")
        add("iget-object v2, v14, Lfixture/Owner;->holder:Lfixture/Holder;")
        add("const/4 v3, 0x1")
        if (bypassSeed) implementation.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 14, implementation.getLabel("seeded")))
        add("const/4 v3, $seed")
        implementation.addLabel("seeded")
        add("const/4 v4, 0x0")
        add("iget-object v5, v14, Lfixture/Owner;->clock:Lfixture/Clock;")
        if (constantWideOverlapInput) add("const/4 v14, 0x0")
        add("invoke-interface {v5}, Lfixture/Clock;->now()Lkotlin/time/Instant;")
        add("move-result-object v12")
        if (constantWideOverlapInput) {
            add("move-object v5, v14")
            add("const-wide/16 v13, 0x0")
        }
        if (wideOverlapSpill) {
            add("move-object/from16 v5, v7")
            add("const-wide/16 v6, 0x0")
            add("move-object/from16 v7, v5")
        }
        add("move/from16 v11, v3")
        add("move v11, v3")
        implementation.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 3, implementation.getLabel(if (escape) "outside" else "end")))
        add("iget v2, v2, Lfixture/Holder;->index:I")
        add("invoke-interface {v0}, Ljava/util/List;->size()I")
        val sizeInvoke = if (rowsType == "Ljava/util/ArrayList;") "invoke-virtual" else "invoke-interface"
        add("$sizeInvoke {v1}, $rowsType->size()I")
        add("const-string v6, \"entry\"")
        add("const-wide/16 v7, 0x0")
        add("const/4 v9, 0x0")
        add("const/4 v10, 0x1")
        add("const/4 v11, 0x0")
        add("new-instance v5, Lfixture/Resume;")
        add("invoke-direct/range {v5 .. v12}, Lfixture/Resume;-><init>(Ljava/lang/String;JIIILkotlin/time/Instant;)V")
        add("move-object v4, v5")
        implementation.addLabel("end")
        add("nop")
        implementation.addLabel("outside")
        add("return-void")
        return ImmutableMethod(
            "Lfixture/Owner;", "save",
            listOf("Lfixture/Holder;", "Lfixture/Owner;").map { ImmutableMethodParameter(it, emptySet(), null) },
            "V", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            emptySet<ImmutableAnnotation>(), emptySet<HiddenApiRestriction>(), implementation.methodImplementation,
        )
    }

    @Test
    fun `post divider discovery survives merged callers and rejects unguarded drawing`() {
        // Both 12.35 prod and 12.36 beta have this same helper; only their synthetic callers moved.
        assertTrue(dividerContentFixture(guarded = true).isPostDividerContentHelper())
        assertEquals(5, dividerContentFixture(guarded = true).resolvePostDividerVisibilityParameterIndex())
        assertFalse(dividerContentFixture(guarded = false).isPostDividerContentHelper())
        assertFalse(dividerContentFixture(guarded = true, overwriteVisibility = true).isPostDividerContentHelper())

        // 12.52+ adds a second boolean (drawWithModifier) checked with if-nez before HorizontalDivider;
        // the resolver must still match and select the showDivider parameter (index 5).
        val twoBoolHelper = dividerContentFixture(guarded = true, extraDrawModeFlag = true)
        assertTrue(twoBoolHelper.isPostDividerContentHelper())
        assertEquals(5, twoBoolHelper.resolvePostDividerVisibilityParameterIndex())
        // Two if-eqz boolean guards are ambiguous and must be rejected.
        assertFalse(dividerContentFixture(guarded = true, extraDrawModeFlag = true, secondFlagAlsoIfEqz = true).isPostDividerContentHelper())
    }

    private fun dividerContentFixture(
        guarded: Boolean,
        overwriteVisibility: Boolean = false,
        extraDrawModeFlag: Boolean = false,
        secondFlagAlsoIfEqz: Boolean = false,
    ): Method {
        val registerCount = if (extraDrawModeFlag) 16 else 15
        val contentReg = if (extraDrawModeFlag) 12 else 12
        val composerReg = if (extraDrawModeFlag) 11 else 11
        val visibleReg = 14
        val drawModeReg = 15
        val implementation = MethodImplementationBuilder(registerCount)
        implementation.addInstruction(
            "invoke-virtual {v$contentReg, v$composerReg, v0}, Landroidx/compose/runtime/internal/Fixture;->invoke(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;".toInstruction(),
        )
        if (overwriteVisibility) implementation.addInstruction("const/4 v$visibleReg, 0x0".toInstruction())
        if (guarded) {
            implementation.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, visibleReg, implementation.getLabel("afterDivider")))
        }
        if (extraDrawModeFlag) {
            val opcode = if (secondFlagAlsoIfEqz) Opcode.IF_EQZ else Opcode.IF_NEZ
            implementation.addInstruction(BuilderInstruction21t(opcode, drawModeReg, implementation.getLabel("afterDivider")))
        }
        implementation.addInstruction(
            "invoke-static/range {v0 .. v6}, Landroidx/compose/material3/Fixture;->draw(FIIJLandroidx/compose/runtime/Composer;Landroidx/compose/ui/Modifier;)V".toInstruction(),
        )
        implementation.addLabel("afterDivider")
        implementation.addInstruction("return-void".toInstruction())
        val params = buildList {
            add("I")
            add("I")
            add("Landroidx/compose/runtime/Composer;")
            add("Landroidx/compose/runtime/internal/Fixture;")
            add("Landroidx/compose/ui/Modifier;")
            add("Z")
            if (extraDrawModeFlag) add("Z")
        }
        return ImmutableMethod(
            "Lfixture/MovedContentDivider;", "render",
            params.map { ImmutableMethodParameter(it, emptySet(), null) },
            "V", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            emptySet<ImmutableAnnotation>(), emptySet<HiddenApiRestriction>(), implementation.methodImplementation,
        )
    }

    @Test
    fun `captured inline-action resolver follows the captured entry through field reads`() {
        val entryType = "Lfixture/InlineEntry;"
        val actionType = "Lfixture/ActionType;"
        val models = ResolvedNewXInlineActionModels(
            entryType,
            ImmutableFieldReference(entryType, "actionType", actionType),
            ImmutableFieldReference(entryType, "enabled", "Z"),
            actionType,
        )
        val (owner, renderer) = capturedInlineActionRendererFixture(entryBaseRegister = 4, extraGuardTypeRead = true)
        val (decoyOwner, decoyRenderer) = capturedInlineActionRendererFixture(entryBaseRegister = 8, extraGuardTypeRead = true)

        assertTrue(renderer.isCapturedInlineActionEntryRenderer(owner, models))
        assertFalse(decoyRenderer.isCapturedInlineActionEntryRenderer(decoyOwner, models))
    }

    private fun capturedInlineActionRendererFixture(
        entryBaseRegister: Int,
        extraGuardTypeRead: Boolean = false,
    ): Pair<ImmutableClassDef, Method> {
        val ownerType = "Lfixture/CapturedActionRenderer;"
        val entryType = "Lfixture/InlineEntry;"
        val actionType = "Lfixture/ActionType;"
        val implementation = MethodImplementationBuilder(10).apply {
            addInstruction("iget-object v5, v$entryBaseRegister, $ownerType->entry:$entryType".toInstruction())
            if (extraGuardTypeRead) {
                addInstruction("iget-object v8, v5, $entryType->actionType:$actionType".toInstruction())
                addInstruction("sget-object v9, $actionType->twitterShare:$actionType".toInstruction())
                addInstruction(BuilderInstruction22t(Opcode.IF_NE, 8, 9, getLabel("guarded")))
                addInstruction("nop".toInstruction())
                addLabel("guarded")
            }
            addInstruction("iget-object v6, v5, $entryType->actionType:$actionType".toInstruction())
            addInstruction("iget-boolean v7, v5, $entryType->enabled:Z".toInstruction())
            addInstruction("invoke-static {v6}, Lfixture/ActionRenderer;->render($actionType)V".toInstruction())
            addInstruction("const/4 v0, 0x0".toInstruction())
            addInstruction("return-object v0".toInstruction())
        }.methodImplementation
        val renderer = ImmutableMethod(
            ownerType,
            "invoke",
            List(5) { ImmutableMethodParameter("Ljava/lang/Object;", emptySet(), null) },
            "Ljava/lang/Object;",
            AccessFlags.PUBLIC.value,
            emptySet(),
            emptySet(),
            implementation,
        )
        val owner = ImmutableClassDef(
            ownerType,
            AccessFlags.PUBLIC.value,
            "Ljava/lang/Object;",
            listOf("Lkotlin/jvm/functions/Function5;"),
            null,
            emptySet(),
            listOf(ImmutableField(ownerType, "entry", entryType, AccessFlags.PRIVATE.value, null, emptySet(), emptySet())),
            listOf(renderer),
        )
        return owner to renderer
    }

    @Test
    fun `raw candidate selection is rejected`() {
        val findings = lint("val selected = candidates.first()")

        assertEquals(listOf(ResolverLinter.Rule.RAW_FIRST), findings.map { it.rule })
    }

    @Test
    fun `guarded single on filtered object types is reported`() {
        val findings =
            lint(
                """
                fun hasObjectAndIntParameterShape(parameterTypes: List<CharSequence>, objectType: String? = null): Boolean {
                    val descriptors = parameterTypes.map(CharSequence::toString)
                    val objectTypes = descriptors.filter { it.startsWith("L") }
                    return descriptors.size == 2 &&
                        objectTypes.size == 1 &&
                        (objectType == null || objectTypes.single() == objectType) &&
                        descriptors.count { it == "I" } == 1
                }
                """.trimIndent(),
            )

        assertEquals(listOf(ResolverLinter.Rule.RAW_SINGLE), findings.map { it.rule })
    }

    @Test
    fun `raw find and last are rejected`() {
        val findings =
            lint(
                """
                val selected = methods.find { it.name == "target" }
                val other = fields.last()
                """.trimIndent(),
            )

        assertEquals(
            setOf(
                ResolverLinter.Rule.RAW_FIND,
                ResolverLinter.Rule.RAW_LAST,
            ),
            findings.map { it.rule }.toSet(),
        )
    }

    @Test
    fun `explicit cardinality guard permits raw first`() {
        val findings =
            lint(
                """
                if (candidates.size != 1) throw IllegalStateException()
                val selected = candidates.first()
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `explicit cardinality guard permits indexed access with nullable failure`() {
        val findings =
            lint(
                """
                fun resolve(candidates: List<String>): String? {
                    if (candidates.size != 1) return null
                    return candidates[0]
                }
                fun isTarget(candidates: List<String>): Boolean {
                    if (candidates.size != 1) return false
                    return candidates[0].isNotEmpty()
                }
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `unguarded indexed candidate access is rejected`() {
        val findings = lint("val selected = candidates[0]")

        assertEquals(listOf(ResolverLinter.Rule.RAW_INDEX), findings.map { it.rule })
    }

    @Test
    fun `parameter type indexed access is not a resolver candidate`() {
        val findings = lint("val parameterType = parameterTypes[0]")

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `at most one proof does not permit required candidate selection`() {
        val findings =
            lint(
                """
                if (candidates.size > 1) throw IllegalStateException()
                val first = candidates.first()
                val last = candidates.last()
                val found = candidates.find { it.isTarget }
                val single = candidates.single()
                """.trimIndent(),
            )

        assertEquals(
            setOf(
                ResolverLinter.Rule.RAW_FIRST,
                ResolverLinter.Rule.RAW_LAST,
                ResolverLinter.Rule.RAW_FIND,
                ResolverLinter.Rule.RAW_SINGLE,
            ),
            findings.map { it.rule }.toSet(),
        )
    }

    @Test
    fun `singleOrNull safe call is rejected as nullable fallthrough`() {
        val findings = lint("candidates.singleOrNull()?.patch()")

        assertEquals(listOf(ResolverLinter.Rule.NULLABLE_SINGLE), findings.map { it.rule })
    }

    @Test
    fun `singleOrNull with throwing fallback is accepted`() {
        val findings =
            lint(
                "val selected = candidates.singleOrNull() ?: throw IllegalStateException()",
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `nullable selection followed by a returning null branch is rejected`() {
        val findings =
            lint(
                """
                val selected = candidates.singleOrNull()
                if (selected == null) return
                selected.patch()
                """.trimIndent(),
            )

        assertEquals(listOf(ResolverLinter.Rule.NULLABLE_SINGLE), findings.map { it.rule })
    }

    @Test
    fun `nullable first and last are rejected when they fall through`() {
        val findings =
            lint(
                """
                val first = matches.firstOrNull()?.patch()
                val last = matches.lastOrNull() ?: return
                """.trimIndent(),
            )

        assertEquals(
            setOf(
                ResolverLinter.Rule.NULLABLE_FIRST,
                ResolverLinter.Rule.NULLABLE_LAST,
            ),
            findings.map { it.rule }.toSet(),
        )
    }

    @Test
    fun `at most one guard permits optional singleOrNull`() {
        val findings =
            lint(
                """
                if (matches.size > 1) throw IllegalStateException()
                matches.singleOrNull()?.patch()
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `shared cardinality helpers prove subsequent selections`() {
        val findings =
            lint(
                """
                requireExactlyOne("required candidate", candidates)
                val selected = candidates.first()
                requireAtMostOne("optional candidate", matches)
                val optional = matches.singleOrNull()?.patch()
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `mapNotNull candidate dropping is reported at the map`() {
        val findings =
            lint(
                """
                val candidates = methods.mapNotNull { method ->
                    if (method.name == "target") method else return@mapNotNull null
                }
                candidates.singleOrNull()?.patch()
                """.trimIndent(),
            )

        assertTrue(findings.any { it.rule == ResolverLinter.Rule.MAP_NOT_NULL }, findings.toString())
        assertTrue(findings.size == 2, "actual=$findings")
        assertEquals(1, findings.first { it.rule == ResolverLinter.Rule.MAP_NOT_NULL }.line)
    }

    @Test
    fun `implicit mapNotNull filtering is also reported`() {
        val findings =
            lint(
                """
                val selected = methods.mapNotNull { it.takeIf { method -> method.isTarget } }.first()
                """.trimIndent(),
            )

        assertTrue(findings.any { it.rule == ResolverLinter.Rule.MAP_NOT_NULL }, findings.toString())
    }

    @Test
    fun `mapNotNull with exact guard is accepted`() {
        val findings =
            lint(
                """
                val candidates = instructions.mapNotNull { instruction ->
                    instruction.takeIf { it.isTarget } ?: return@mapNotNull null
                }
                if (candidates.size != 1) throw IllegalStateException()
                candidates.single()
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `instruction order scans are allowed`() {
        val findings =
            lint(
                """
                val firstInstruction = method.instructions.first()
                val lastInstruction = match.instructionMatches.last()
                val register = instruction.registersUsed.firstOrNull()
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `bounded lookup over instruction candidates is allowed`() {
        val findings =
            lint(
                """
                val pageLookupCandidates = instructions.withIndex().filter { it.value.isLookup }
                val previous = pageLookupCandidates.lastOrNull { candidateIndex < index }
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `comments and strings are ignored`() {
        val findings =
            lint(
                """
                // val selected = candidates.first()
                val documentation = "methods.last() and candidates.find { true }"
                /* candidates.singleOrNull()?.patch() */
                val selected = instructions.first()
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `directive-looking text in a string does not suppress findings`() {
        val findings =
            lint(
                """
                val documentation = "newx-resolver-lint: allow raw-first"
                val selected = candidates.first()
                """.trimIndent(),
            )

        assertEquals(listOf(ResolverLinter.Rule.RAW_FIRST), findings.map { it.rule })
    }

    @Test
    fun `line directives can document an exceptional order choice`() {
        val findings =
            lint(
                """
                // newx-resolver-lint: allow raw-first because bytecode order is the contract
                val selected = candidates.first()
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `typed hook without an explicit branch policy is reported`() {
        // Regression for the 12.29.0-alpha.04 inline-download-button abort: the fail-closed guard
        // stayed silent on 12.28.0-prod.01, so the omission only surfaced on the newer APK.
        val findings =
            lint(
                """
                method.insertHook(
                    index = 0,
                ) {
                    returnVoid()
                }
                """.trimIndent(),
            )

        assertEquals(
            listOf(ResolverLinter.Rule.TYPED_HOOK_POLICY),
            findings.map { it.rule },
        )
        assertEquals(1, findings.single().line)
    }

    @Test
    fun `typed hook with an explicit branch policy is accepted`() {
        val findings =
            lint(
                """
                method.insertHook(index = 0, relocateBranchTargets = false) {
                    returnVoid()
                }
                method.insertHook(
                    index = 1,
                    relocateBranchTargets = true,
                ) {
                    returnVoid()
                }
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `typed hook policy finding can be suppressed with a directive`() {
        val findings =
            lint(
                """
                // newx-resolver-lint: allow typed-hook-policy because the guard is exercised here
                method.insertHook(0) {
                    returnVoid()
                }
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `typed hook declaration and mentions are not call sites`() {
        val findings =
            lint(
                """
                // insertHook(0) without the policy is a call, not this comment.
                val documentation = "insertHook(index = 0)"
                internal fun MutableMethod.insertHook(
                    index: Int,
                    block: Block.() -> Unit,
                ): Insertion = error("fixture")
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `typed hook policy is matched inside a nested argument list`() {
        val findings =
            lint(
                """
                method.insertHook(index = helper.resolve(0, 1)) {
                    returnVoid()
                }
                """.trimIndent(),
            )

        assertEquals(
            listOf(ResolverLinter.Rule.TYPED_HOOK_POLICY),
            findings.map { it.rule },
        )
    }

    @Test
    fun `rigid fingerprint parameter list is reported`() {
        val findings =
            lint(
                """
                Fingerprint(
                    parameters = listOf(
                        "Lcom/x/urt/items/post/j5;",
                        "Landroidx/compose/foundation/layout/b3;",
                        "Lcom/x/urt/items/post/p5;",
                        "Landroidx/compose/ui/Modifier;",
                        "Landroidx/compose/runtime/Composer;",
                        "I",
                    ),
                )
                """.trimIndent(),
            )

        assertEquals(listOf(ResolverLinter.Rule.RIGID_SIGNATURE), findings.map { it.rule })
        assertTrue(!ResolverLinter.Rule.RIGID_SIGNATURE.advisory)
    }

    @Test
    fun `short parameter list without compose descriptors is not rigid`() {
        val findings =
            lint(
                """val fingerprint = Fingerprint(parameters = listOf("Z", navigationType, tabType))""",
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `fingerprint documentation example is not a rigid finding`() {
        val findings =
            lint(
                """
                // parameters = listOf("Landroidx/compose/ui/Modifier;", "I", "I", "I")
                val doc = "parameters = listOf(\"L\", \"L\", \"L\", \"L\")"
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `exact interface descriptor equality is reported`() {
        val findings = lint("""if (method.returnType == "Ljava/util/Set;") return candidate""")

        assertEquals(
            listOf(ResolverLinter.Rule.EXACT_INTERFACE_TYPE),
            findings.map { it.rule },
        )
        assertTrue(!ResolverLinter.Rule.EXACT_INTERFACE_TYPE.advisory)
    }

    @Test
    fun `assignability checks are not exact-interface findings`() {
        val findings =
            lint(
                """
                val setLike = descriptor == SET_DESCRIPTOR ||
                    classDef.interfaces.any { it.toString() == SET_DESCRIPTOR }
                classDef.methods.filter { method -> method.returnType.toString() != OBJECT_DESCRIPTOR }
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `single-hop register containment is reported`() {
        val findings = lint("val feeds = instruction.registersUsed.contains(prefetchRegister)")

        assertEquals(
            listOf(ResolverLinter.Rule.SINGLE_HOP_REGISTER),
            findings.map { it.rule },
        )
        assertTrue(!ResolverLinter.Rule.SINGLE_HOP_REGISTER.advisory)
    }

    @Test
    fun `literal register containment is not a single-hop finding`() {
        val findings = lint("val usesFirst = instruction.registersUsed.contains(0)")

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `propagated register sets are not single-hop findings`() {
        val findings =
            lint(
                """
                val feeds = instruction.registersUsed.any { register -> register in seededRegisters }
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `anchor finding can be suppressed`() {
        val findings =
            lint(
                """
                // newx-resolver-lint: allow rigid-signature because this fingerprint pins the ABI on purpose
                val fingerprint = Fingerprint(parameters = listOf("L", "L", "L", "L"))
                """.trimIndent(),
            )

        assertTrue(findings.isEmpty(), findings.toString())
    }

    @Test
    fun `existing cardinality rules remain gating`() {
        assertTrue(!ResolverLinter.Rule.RAW_FIRST.advisory)
        assertTrue(!ResolverLinter.Rule.TYPED_HOOK_POLICY.advisory)
    }

    @Test
    fun `lintDirectory is deterministic and only scans Kotlin files`() {
        val root = Files.createTempDirectory("newx-resolver-linter")
        try {
            root.resolve("z/Later.kt").apply {
                parent.createDirectories()
                writeText("val selected = candidates.last()")
            }
            root.resolve("a/Earlier.kt").apply {
                parent.createDirectories()
                writeText("val selected = candidates.first()")
            }
            root.resolve("Ignored.java").writeText("val selected = candidates.first()")

            val firstRun = ResolverLinter.lintDirectory(root)
            val secondRun = ResolverLinter.lintDirectory(root)

            assertEquals(firstRun, secondRun)
            assertEquals(
                listOf("a/Earlier.kt", "z/Later.kt"),
                firstRun.map { it.path },
            )
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `lintDirectory rejects a source root without Kotlin files`() {
        val root = Files.createTempDirectory("newx-resolver-linter-empty")
        try {
            val exception =
                assertFailsWith<IllegalArgumentException> {
                    ResolverLinter.lintDirectory(root)
                }

            assertTrue(exception.message.orEmpty().contains("No Kotlin resolver sources"))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `module divider selection accepts non-foundation inline adapter and scopes discriminator`() {
        val instructions = moduleDividerBuilderFixture()

        val selected =
            instructions.timelineModuleDividerItemIndices { adapterType, discriminator ->
                dividerAdapterCaseBlock(adapterType, discriminator)
            }

        assertEquals(listOf(8), selected)
    }

    @Test
    fun `module divider selection follows reordered Compose wrapper and byte discriminator`() {
        val instructions = listOf(
            "new-instance v1, Lfixture/DividerAdapter;".toInstruction(),
            "const/16 v2, 0x7".toInstruction(),
            "invoke-direct {v1, v3, v2}, Lfixture/DividerAdapter;-><init>(Ljava/lang/Object;B)V".toInstruction(),
            "new-instance v4, Landroidx/compose/runtime/internal/g;".toInstruction(),
            "const/4 v5, 0x1".toInstruction(),
            "invoke-direct {v4, v5, v6, v1}, Landroidx/compose/runtime/internal/g;-><init>(IZLjava/lang/Object;)V".toInstruction(),
            "const/4 v7, 0x3".toInstruction(),
            "const/4 v0, 0x0".toInstruction(),
            "invoke-static {v8, v0, v4, v7}, Landroidx/compose/foundation/lazy/k;->u(Landroidx/compose/foundation/lazy/k;Ljava/lang/Object;Lkotlin/jvm/functions/Function3;I)V".toInstruction(),
        )

        val selected = instructions.timelineModuleDividerItemIndices(::dividerAdapterCaseBlock)

        assertEquals(listOf(8), selected)
    }

    @Test
    fun `module divider selection rejects hoisted and non-divider lambda items`() {
        val instructions = moduleDividerBuilderFixture()

        val selected =
            instructions.timelineModuleDividerItemIndices { _, _ ->
                listOf("return-void".toInstruction())
            }

        assertTrue(selected.isEmpty(), selected.toString())
    }

    @Test
    fun `module divider selection follows null key through object moves`() {
        val instructions =
            listOf(
                // 12.29 lowers the null reference key to a zero constant that reaches the lazy call
                // through move-object aliases, so the direct-const window alone misses the divider.
                "const/4 v0, 0x0".toInstruction(),
                "move-object v1, v0".toInstruction(),
                "new-instance v2, Lfixture/DividerAdapter;".toInstruction(),
                "const/16 v3, 0x7".toInstruction(),
                "invoke-direct {v2, v4, v3}, Lfixture/DividerAdapter;-><init>(Ljava/lang/Object;I)V".toInstruction(),
                "new-instance v5, Landroidx/compose/runtime/internal/f;".toInstruction(),
                "const v6, 0x1".toInstruction(),
                "invoke-direct {v5, v2, v7, v6}, Landroidx/compose/runtime/internal/f;-><init>(Ljava/lang/Object;ZI)V".toInstruction(),
                "const/4 v8, 0x3".toInstruction(),
                "move-object v9, v1".toInstruction(),
                "invoke-static {v10, v9, v5, v8}, Landroidx/compose/foundation/lazy/k;->u(Landroidx/compose/foundation/lazy/k;Ljava/lang/Object;Lkotlin/jvm/functions/Function3;I)V".toInstruction(),
            )

        val selected =
            instructions.timelineModuleDividerItemIndices { adapterType, discriminator ->
                dividerAdapterCaseBlock(adapterType, discriminator)
            }

        assertEquals(listOf(10), selected)

        // 12.52+ Compose adds an explicit String key before Object contentType (5-parameter shape).
        val fiveParamInstructions =
            listOf(
                "const/4 v0, 0x0".toInstruction(),
                "new-instance v2, Lfixture/DividerAdapter;".toInstruction(),
                "const/16 v3, 0x7".toInstruction(),
                "invoke-direct {v2, v4, v3}, Lfixture/DividerAdapter;-><init>(Ljava/lang/Object;I)V".toInstruction(),
                "new-instance v5, Landroidx/compose/runtime/internal/g;".toInstruction(),
                "const v6, 0x1".toInstruction(),
                "const/4 v7, 0x1".toInstruction(),
                "invoke-direct {v5, v6, v7, v2}, Landroidx/compose/runtime/internal/g;-><init>(IZLjava/lang/Object;)V".toInstruction(),
                "invoke-static {v10, v0, v11, v5, v7}, Landroidx/compose/foundation/lazy/d0;->c(Landroidx/compose/foundation/lazy/d0;Ljava/lang/String;Ljava/lang/Object;Lkotlin/jvm/functions/Function3;I)V".toInstruction(),
            )
        assertEquals(
            listOf(8),
            fiveParamInstructions.timelineModuleDividerItemIndices(::dividerAdapterCaseBlock),
        )
    }

    @Test
    fun `reply facepile list read must trace to a parameter`() {
        // 12.30.0-prod.01 `Lcom/bumptech/glide/h;->a(...)`: the renderer aliases the post model
        // parameter (v4) into v1 before reading its avatar list off the model.
        val aliasedParameter =
            listOf(
                "move-object v1, v4".toInstruction(),
                "iget-object v0, v1, Lfixture/PostState;->a:Ljava/util/ArrayList;".toInstruction(),
            )
        assertTrue(
            aliasedParameter.readsArrayListFromParameter(
                readIndex = 1,
                firstParameterRegister = 4,
                registerCount = 6,
            ),
        )

        // A direct read off the parameter register is the same contract.
        val directParameter =
            listOf(
                "iget-object v0, v4, Lfixture/PostState;->a:Ljava/util/ArrayList;".toInstruction(),
            )
        assertTrue(
            directParameter.readsArrayListFromParameter(
                readIndex = 0,
                firstParameterRegister = 4,
                registerCount = 6,
            ),
        )

        // 12.30.0-prod.01's `Lcom/x/mlb/game/ui/stats/a;->r(...)` false positive: v1 once aliased a
        // parameter, but an unrelated iterator result overwrites it before the local model read.
        val overwrittenAlias =
            listOf(
                "move-object v1, v4".toInstruction(),
                "invoke-interface {v2}, Lfixture/Replies;->iterator()Ljava/util/Iterator;".toInstruction(),
                "move-result-object v1".toInstruction(),
                "iget-object v3, v1, Lfixture/MlbModel;->a:Ljava/util/ArrayList;".toInstruction(),
            )
        assertFalse(
            overwrittenAlias.readsArrayListFromParameter(
                readIndex = 3,
                firstParameterRegister = 4,
                registerCount = 6,
            ),
        )
    }

    @Test
    fun `toString field resolver handles direct appends and R8-outlined StringBuilder helpers`() {
        val stateType = "Lcom/x/urt/items/post/FocalPostState;"
        val helperOwner = "Lads_mobile_sdk/d4;"
        val helperMethod =
            ImmutableMethod(
                helperOwner,
                "z",
                listOf("Ljava/lang/String;", "Ljava/lang/String;", "Ljava/lang/StringBuilder;", "Z", "Z").map {
                    ImmutableMethodParameter(it, emptySet(), null)
                },
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
                emptySet(),
                emptySet(),
                MethodImplementationBuilder(5).apply {
                    addInstruction("invoke-virtual {v2, v3}, Ljava/lang/StringBuilder;->append(Z)Ljava/lang/StringBuilder;".toInstruction())
                    addInstruction("invoke-virtual {v2, v0}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;".toInstruction())
                    addInstruction("invoke-virtual {v2, v4}, Ljava/lang/StringBuilder;->append(Z)Ljava/lang/StringBuilder;".toInstruction())
                    addInstruction("invoke-virtual {v2, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;".toInstruction())
                    addInstruction("return-void".toInstruction())
                }.methodImplementation,
            )

        val toStringMethod =
            ImmutableMethod(
                stateType,
                "toString",
                emptyList(),
                "Ljava/lang/String;",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                emptySet(),
                emptySet(),
                MethodImplementationBuilder(6).apply {
                    addInstruction("new-instance v0, Ljava/lang/StringBuilder;".toInstruction())
                    addInstruction("const-string v1, \"FocalPostState(timelinePostState=\"".toInstruction())
                    addInstruction("invoke-direct {v0, v1}, Ljava/lang/StringBuilder;-><init>(Ljava/lang/String;)V".toInstruction())
                    addInstruction("const-string v1, \", followButtonState=\"".toInstruction())
                    addInstruction("invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;".toInstruction())
                    addInstruction("iget-object v1, v5, $stateType->g:Lcom/x/models/FollowState;".toInstruction())
                    addInstruction("invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/Object;)Ljava/lang/StringBuilder;".toInstruction())
                    addInstruction("const-string v1, \", showMessageButton=\"".toInstruction())
                    addInstruction("const-string v2, \")\"".toInstruction())
                    addInstruction("iget-boolean v3, v5, $stateType->o:Z".toInstruction())
                    addInstruction("iget-boolean v4, v5, $stateType->p:Z".toInstruction())
                    addInstruction(
                        ("invoke-static {v1, v2, v0, v3, v4}, $helperOwner->z(" +
                            "Ljava/lang/String;Ljava/lang/String;Ljava/lang/StringBuilder;ZZ)V").toInstruction(),
                    )
                    addInstruction("invoke-virtual {v0}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;".toInstruction())
                    addInstruction("move-result-object v0".toInstruction())
                    addInstruction("return-object v0".toInstruction())
                }.methodImplementation,
            )

        val resolve: (MethodReference) -> Method? = { ref ->
            if (ref.definingClass == helperOwner && ref.name == "z") helperMethod else null
        }

        val followField = resolveToStringFieldFollowingLabel(toStringMethod, ", followButtonState=", resolve)
        assertEquals("g", followField.name)
        assertEquals("Lcom/x/models/FollowState;", followField.type)

        val messageField = resolveToStringFieldFollowingLabel(toStringMethod, ", showMessageButton=", resolve)
        assertEquals("p", messageField.name)
        assertEquals("Z", messageField.type)

        assertFailsWith<PatchException> {
            resolveToStringFieldFollowingLabel(toStringMethod, ", missingField=", resolve)
        }
    }

    @Test
    fun `media tab sub-tab seed ignores the Boolean FALSE post-sorting seed`() {
        val instructions =
            listOf(
                (
                    "invoke-static {v1}, Lkotlinx/coroutines/flow/z;->c(" +
                        "Ljava/lang/Object;)Lkotlinx/coroutines/flow/w2;"
                ).toInstruction(),
                "sget-object v2, Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;".toInstruction(),
                (
                    "invoke-static {v2}, Lkotlinx/coroutines/flow/z;->c(" +
                        "Ljava/lang/Object;)Lkotlinx/coroutines/flow/w2;"
                ).toInstruction(),
            )

        assertEquals(
            listOf(0),
            instructions.indices.filter { index -> isInitialSubTabSeed(instructions, index) },
        )
    }

    @Test
    fun `media tab pending sub-tab store matches only the tab-type field write`() {
        val tabType = "Lcom/x/profile/s;"
        val pendingStore =
            "iput-object v6, v4, Lcom/x/profile/timeline/d;->r:Lcom/x/profile/s;".toInstruction()
        val sortingSeedStore =
            "iput-object v6, v4, Lcom/x/profile/timeline/d;->s:Lkotlinx/coroutines/flow/w2;"
                .toInstruction()
        val tabListStore =
            "iput-object v5, v4, Lcom/x/profile/timeline/d;->a:Ljava/util/List;".toInstruction()

        assertEquals(
            listOf(true, false, false),
            listOf(pendingStore, sortingSeedStore, tabListStore).map { instruction ->
                isPendingSubTabStore(instruction, tabType)
            },
        )
    }

    @Test
    fun `inline-action kind model constructor is the three-parameter enum model`() {
        val kindConstructor =
            "invoke-direct {v3, v12, v4, v13}, Lcom/x/inlineactionbar/d1;-><init>(ZZLcom/x/inlineactionbar/f1;)V"
                .toInstruction()
        val layoutConstructor =
            "invoke-direct {v3, v4, v5, v4, v15}, Landroidx/compose/foundation/layout/b3;-><init>(FFFF)V"
                .toInstruction()
        val objectConstructor =
            "invoke-direct {v3, v12, v4, v13}, Lcom/x/inlineactionbar/d1;-><init>(ZZLjava/lang/Object;)V"
                .toInstruction()

        fun isKindEnum(descriptor: String) = descriptor == "Lcom/x/inlineactionbar/f1;"

        assertEquals(
            listOf(true, false, false),
            listOf(kindConstructor, layoutConstructor, objectConstructor).map { instruction ->
                isInlineActionKindModelConstructor(instruction, ::isKindEnum)
            },
        )
    }

    @Test
    fun `note post text field resolver survives outlined formatter order`() {
        fun constString(register: Int, value: String) =
            ("""const-string v$register, "$value""" + '"').toInstruction()

        val bodyToString =
            ImmutableMethod(
                "Lfixture/NotePostBody;",
                "toString",
                emptyList<ImmutableMethodParameter>(),
                "Ljava/lang/String;",
                AccessFlags.PUBLIC.value,
                emptySet<ImmutableAnnotation>(),
                emptySet<HiddenApiRestriction>(),
                MethodImplementationBuilder(5).apply {
                    addInstruction("new-instance v0, Ljava/lang/StringBuilder;".toInstruction())
                    addInstruction(constString(1, "NotePost(postEntityList="))
                    addInstruction(
                        "invoke-direct {v0, v1}, Ljava/lang/StringBuilder;-><init>(Ljava/lang/String;)V"
                            .toInstruction(),
                    )
                    addInstruction(
                        "iget-object v1, p0, Lfixture/NotePostBody;->postEntityList:Lfixture/PostEntityList;"
                            .toInstruction(),
                    )
                    addInstruction(
                        "invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/Object;)Ljava/lang/StringBuilder;"
                            .toInstruction(),
                    )
                    addInstruction(constString(1, ", richTextEntity="))
                    addInstruction(
                        "invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;"
                            .toInstruction(),
                    )
                    addInstruction(
                        "iget-object v1, p0, Lfixture/NotePostBody;->richTextEntity:Ljava/util/List;"
                            .toInstruction(),
                    )
                    addInstruction(
                        "invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/Object;)Ljava/lang/StringBuilder;"
                            .toInstruction(),
                    )
                    // R8 emits the text label before the inline-media label, but delays reading
                    // the String field until it invokes the formatter helper.
                    addInstruction(constString(1, ", text="))
                    addInstruction(
                        "invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;"
                            .toInstruction(),
                    )
                    addInstruction(constString(1, ", inlineMedia="))
                    addInstruction(constString(2, ")"))
                    addInstruction(
                        "iget-object v3, p0, Lfixture/NotePostBody;->text:Ljava/lang/String;"
                            .toInstruction(),
                    )
                    addInstruction(
                        "iget-object p0, p0, Lfixture/NotePostBody;->inlineMedia:Ljava/util/List;"
                            .toInstruction(),
                    )
                    addInstruction(
                        (
                            "invoke-static {v3, v1, v2, v0, p0}, " +
                            "Lfixture/NotePostFormatter;->format(" +
                            "Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;" +
                            "Ljava/lang/StringBuilder;Ljava/util/List;)Ljava/lang/String;"
                        ).toInstruction(),
                    )
                    addInstruction("move-result-object p0".toInstruction())
                    addInstruction("return-object p0".toInstruction())
                }.methodImplementation,
            )

        val expected =
            ImmutableFieldReference(
                "Lfixture/NotePostBody;",
                "text",
                "Ljava/lang/String;",
            )
        assertEquals(expected.toString(), bodyToString.resolveNotePostBodyTextField().toString())
    }

    private fun moduleDividerBuilderFixture(): List<Instruction> =
        listOf(
            // Divider item: a non-foundation adapter discriminator whose case block draws a divider.
            "new-instance v1, Lfixture/DividerAdapter;".toInstruction(),
            "const/16 v2, 0x7".toInstruction(),
            "invoke-direct {v1, v3, v2}, Lfixture/DividerAdapter;-><init>(Ljava/lang/Object;I)V".toInstruction(),
            "new-instance v4, Landroidx/compose/runtime/internal/f;".toInstruction(),
            "const v5, 0x1".toInstruction(),
            "invoke-direct {v4, v1, v6, v5}, Landroidx/compose/runtime/internal/f;-><init>(Ljava/lang/Object;ZI)V".toInstruction(),
            "const/4 v7, 0x3".toInstruction(),
            "const/4 v0, 0x0".toInstruction(),
            "invoke-static {v8, v0, v4, v7}, Landroidx/compose/foundation/lazy/k;->u(Landroidx/compose/foundation/lazy/k;Ljava/lang/Object;Lkotlin/jvm/functions/Function3;I)V".toInstruction(),
            // Sibling item: same adapter, different discriminator that does not draw a divider.
            "new-instance v11, Lfixture/DividerAdapter;".toInstruction(),
            "const/16 v12, 0x3".toInstruction(),
            "invoke-direct {v11, v13, v12}, Lfixture/DividerAdapter;-><init>(Ljava/lang/Object;I)V".toInstruction(),
            "new-instance v14, Landroidx/compose/runtime/internal/f;".toInstruction(),
            "const v5, 0x2".toInstruction(),
            "invoke-direct {v14, v11, v6, v5}, Landroidx/compose/runtime/internal/f;-><init>(Ljava/lang/Object;ZI)V".toInstruction(),
            "const/4 v15, 0x3".toInstruction(),
            "const/4 v10, 0x0".toInstruction(),
            "invoke-static {v8, v10, v14, v15}, Landroidx/compose/foundation/lazy/k;->u(Landroidx/compose/foundation/lazy/k;Ljava/lang/Object;Lkotlin/jvm/functions/Function3;I)V".toInstruction(),
            // Zero-key item with a hoisted static lambda that overwrites a stale wrapper register.
            "const/4 v1, 0x0".toInstruction(),
            "sget-object v4, Lfixture/Holder;->hoisted:Landroidx/compose/runtime/internal/f;".toInstruction(),
            "const/4 v3, 0x3".toInstruction(),
            "invoke-static {v8, v1, v4, v3}, Landroidx/compose/foundation/lazy/k;->u(Landroidx/compose/foundation/lazy/k;Ljava/lang/Object;Lkotlin/jvm/functions/Function3;I)V".toInstruction(),
        )

    private fun dividerAdapterCaseBlock(
        adapterType: String,
        discriminator: Int,
    ): List<Instruction>? =
        when {
            adapterType != "Lfixture/DividerAdapter;" -> null
            discriminator == 0x7 ->
                listOf(
                    (
                        "invoke-static/range {v0 .. v6}, Landroidx/compose/material3/x;->f(" +
                            "FIIJLandroidx/compose/runtime/Composer;Landroidx/compose/ui/Modifier;)V"
                    ).toInstruction(),
                )
            else -> listOf("return-void".toInstruction())
        }

    private val replyEnum = "Lfixture/RankingMode;"
    private val tabHorizon = "Lcom/x/ui/horizon/Palette;"
    private val xdsColors = "Lcom/x/ui/xds/XdsColors;"
    private val backgroundMethod =
        "Landroidx/compose/foundation/BackgroundKt;->background(Landroidx/compose/ui/Modifier;JLandroidx/compose/ui/graphics/Shape;)Landroidx/compose/ui/Modifier;"

    @Test
    fun `reply sorting selection resolves the validated cast-to-store tuple through every positive form`() {
        for (shape in listOf("adjacent", "entryMove", "multiHop", "returningOverwrite", "unrelatedStore", "postCastMove", "tryUnrelated", "typed")) {
            val method = replySelectionFixture(shape)
            val instructions = method.implementation!!.instructions.toList()
            val site = resolveReplySortingSelectionSite(method, replyEnum, method.defaultUrtIndex())
            assertEquals(
                instructions.subList(0, method.defaultUrtIndex()).indexOfLast { it.opcode == Opcode.IPUT_OBJECT },
                site.storeIndex,
                "$shape must select the store on the defaultUrt path, not an earlier returning arm",
            )
            if (shape == "typed") {
                assertEquals(null, site.castIndex, shape)
            } else {
                val cast = instructions[requireNotNull(site.castIndex)] as ReferenceInstruction
                assertEquals(Opcode.CHECK_CAST, cast.opcode, shape)
                assertEquals(replyEnum, (cast.reference as TypeReference).type, shape)
            }
            assertEquals(Opcode.IPUT_OBJECT, instructions[site.storeIndex].opcode, shape)
            assertEquals(site.register, (instructions[site.storeIndex] as TwoRegisterInstruction).registerA, shape)
            assertTrue(site.storeIndex < method.defaultUrtIndex(), shape)
        }
    }

    @Test
    fun `reply sorting selection rejects wrong enum, reaching clobber, missing store, and ambiguous tuples`() {
        for (shape in listOf("wrongEnum", "clobber", "noStore", "twoTuples", "onlyUnrelatedStore", "tryClobber")) {
            val method = replySelectionFixture(shape)
            assertFailsWith<PatchException>(shape) {
                resolveReplySortingSelectionSite(method, replyEnum, method.defaultUrtIndex())
            }
        }
    }

    @Test
    fun `reply sorting hook remembers the validated enum immediately before its store and keeps incoming branches on it`() {
        val method = MutableMethod(replySelectionFixture("adjacent"))
        val site = resolveReplySortingSelectionSite(method, replyEnum, method.defaultUrtIndex())

        method.installReplySortingSelectionHook(site)

        val code = method.instructions.toList()
        val store = code.indexOfFirst { it.opcode == Opcode.IPUT_OBJECT }
        assertEquals(site.storeIndex + 1, store, "the original store must shift past the inserted call")
        val remember = code[store - 1]
        assertEquals(Opcode.INVOKE_STATIC, remember.opcode)
        val reference = (remember as ReferenceInstruction).reference as MethodReference
        assertEquals("remember", reference.name)
        assertEquals(listOf("Ljava/lang/Object;"), reference.parameterTypes.map(CharSequence::toString))
        assertEquals(listOf(site.register), remember.registersUsed)
        assertEquals(site.register, (code[store] as TwoRegisterInstruction).registerA)
        val branch = code.first { it.opcode == Opcode.IF_EQZ } as BuilderOffsetInstruction
        assertEquals(store - 1, branch.target.location.index, "the incoming branch must run remember before the store")
    }

    private val flowStateFactory = "Lkotlinx/coroutines/flow/a3;->c(Ljava/lang/Object;)Lkotlinx/coroutines/flow/z2;"

    /**
     * PostDetail constructor shaped like 12.45.1: the InstanceKeeper StateFlow seed (index 0) and the
     * unconditional prefetch request seed (index 3) share one method. With [clobberOnOnePath] the
     * request copy is overwritten on the alternate branch before the request.
     */
    private fun replyRankingConstructorFixture(clobberOnOnePath: Boolean = false): ImmutableMethod {
        val implementation = MethodImplementationBuilder(6).apply {
            fun add(instruction: String) = addInstruction(instruction.toInstruction())
            add("sget-object v0, $replyEnum->Relevance:$replyEnum")
            add("invoke-static {v0}, $flowStateFactory")
            add("move-result-object v1")
            add("sget-object v2, $replyEnum->Relevance:$replyEnum")
            add("new-instance v4, Lfixture/PrefetchRequest;")
            if (clobberOnOnePath) {
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 1, getLabel("alternate")))
                add("move-object v3, v2")
                addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("join")))
                addLabel("alternate")
                add("const/4 v3, 0x0")
                addLabel("join")
            } else {
                add("move-object v3, v2")
            }
            add("invoke-direct {v4, v3}, Lfixture/PrefetchRequest;-><init>($replyEnum)V")
            add("return-void")
        }
        return ImmutableMethod(
            "Lcom/x/postdetail/r;", "<init>",
            listOf(ImmutableMethodParameter("Lfixture/Param;", emptySet(), null)),
            "V", AccessFlags.PUBLIC.value, emptySet(), emptySet(), implementation.methodImplementation,
        )
    }

    private val requestEnumSeed: (MethodReference, Int) -> Boolean =
        { reference, parameter -> reference.parameterTypes[parameter].toString() == replyEnum }

    @Test
    fun `reply ranking seeds in one constructor are told apart by their data flow`() {
        val method = replyRankingConstructorFixture()

        // The StateFlow seed reaches the flow factory; the request seed reaches the enum argument.
        assertEquals(listOf(ReplySortingSeed(0, 0)), method.enumSeeds(replyEnum, ::isStateFlowFactoryArgument))
        assertEquals(listOf(ReplySortingSeed(3, 2)), method.enumSeeds(replyEnum, requestEnumSeed))
    }

    @Test
    fun `a request seed copy overwritten on one branch is not proven to reach the request`() {
        val method = replyRankingConstructorFixture(clobberOnOnePath = true)

        assertEquals(emptyList(), method.enumSeeds(replyEnum, requestEnumSeed))
        // The StateFlow seed does not pass through the clobbered copy and stays proven.
        assertEquals(listOf(ReplySortingSeed(0, 0)), method.enumSeeds(replyEnum, ::isStateFlowFactoryArgument))
    }

    @Test
    fun `constructor seeds receive the default when inserted in descending index order`() {
        val method = MutableMethod(replyRankingConstructorFixture())
        val stateSeed = method.enumSeeds(replyEnum, ::isStateFlowFactoryArgument).single()
        val requestSeed = method.enumSeeds(replyEnum, requestEnumSeed).single()

        // The patch applies later seeds first, so the earlier seed's index stays valid.
        listOf(stateSeed, requestSeed).sortedByDescending { it.index }.forEach { seed ->
            method.insertReplySortingDefault(seed.index, seed.register, replyEnum)
        }

        val code = method.instructions.toList()
        // Both seeds are still Relevance reads, each now followed by its own default hook.
        val seeds = code.withIndex().filter { (_, instruction) ->
            instruction.opcode == Opcode.SGET_OBJECT &&
                ((instruction as ReferenceInstruction).reference as FieldReference).name == "Relevance"
        }
        assertEquals(2, seeds.size)
        seeds.forEach { (index, _) -> assertEquals(Opcode.CONST_CLASS, code[index + 1].opcode) }
        assertEquals(
            2,
            code.count { instruction ->
                ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.name == "getEnumDefault"
            },
        )
    }

    private fun mapperFixture(vararg parameters: String): ImmutableMethod {
        val implementation = MethodImplementationBuilder(parameters.size.coerceAtLeast(1)).apply {
            addInstruction("return-object v0".toInstruction())
        }
        return ImmutableMethod(
            "Lfixture/Drawer;", "title",
            parameters.map { ImmutableMethodParameter(it, emptySet(), null) },
            "Ljava/lang/String;", AccessFlags.STATIC.value, emptySet(), emptySet(), implementation.methodImplementation,
        )
    }

    @Test
    fun `drawer title mapper shape requires a leading item and one Composer but not a fixed arity`() {
        val composer = "Landroidx/compose/runtime/Composer;"
        assertTrue(mapperFixture("Lfixture/Item;", "Z", composer).isItemTitleMapperShape())
        assertTrue(mapperFixture("Lfixture/Item;", "I", composer, "I").isItemTitleMapperShape())
        assertTrue(mapperFixture("Lfixture/Item;", composer).isItemTitleMapperShape())
        assertFalse(mapperFixture("I", composer).isItemTitleMapperShape(), "leading parameter must be an object")
        assertFalse(mapperFixture("Lfixture/Item;", "Z").isItemTitleMapperShape(), "a Composer is required")
    }

    @Test
    fun `drawer item dispatch follows a moved copy of the item parameter`() {
        val icon = "Lcom/x/icons/Fixture;"
        val first = "Lfixture/First;"
        val code = MethodImplementationBuilder(4).apply {
            fun add(instruction: String) = addInstruction(instruction.toInstruction())
            // The item is the only parameter, so it sits in v3; the test is made through a copy.
            add("move-object v0, v3")
            add("instance-of v1, v0, $first")
            addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 1, getLabel("unknown")))
            add("sget-object v2, Lfixture/Icons;->first:$icon")
            add("return-object v2")
            addLabel("unknown")
            add("const/4 v2, 0x0")
            add("return-object v2")
        }
        val method = ImmutableMethod(
            "Lfixture/Drawer;", "icon", listOf(ImmutableMethodParameter("Lfixture/Item;", emptySet(), null)),
            icon, AccessFlags.STATIC.value, emptySet(), emptySet(), code.methodImplementation,
        )
        val fields = parseItemBranches(method).mapValues { (_, branch) ->
            branch.filterIsInstance<ReferenceInstruction>().map { (it.reference as FieldReference).name }
        }
        assertEquals(mapOf(first to listOf("first")), fields)
    }

    @Test
    fun `drawer singleton dispatch follows a moved copy of the item parameter`() {
        val icon = "Lcom/x/icons/Fixture;"
        val singleton = "Lfixture/Singleton;"
        val code = MethodImplementationBuilder(5).apply {
            fun add(instruction: String) = addInstruction(instruction.toInstruction())
            add("move-object v0, v4")
            add("sget-object v1, $singleton->INSTANCE:$singleton")
            add("invoke-static {v0, v1}, Lkotlin/jvm/internal/Intrinsics;->areEqual(Ljava/lang/Object;Ljava/lang/Object;)Z")
            add("move-result v2")
            addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 2, getLabel("unknown")))
            add("sget-object v3, Lfixture/Icons;->singleton:$icon")
            add("return-object v3")
            addLabel("unknown")
            add("const/4 v3, 0x0")
            add("return-object v3")
        }
        val method = ImmutableMethod(
            "Lfixture/Drawer;", "icon", listOf(ImmutableMethodParameter("Lfixture/Item;", emptySet(), null)),
            icon, AccessFlags.STATIC.value, emptySet(), emptySet(), code.methodImplementation,
        )
        val fields = parseItemBranches(method).mapValues { (_, branch) ->
            branch.filterIsInstance<ReferenceInstruction>().map { (it.reference as FieldReference).name }
        }
        assertEquals(mapOf(singleton to listOf("singleton")), fields)
    }

    private fun Method.defaultUrtIndex(): Int = implementation!!.instructions.indexOfFirst { instruction ->
        ((instruction as? ReferenceInstruction)?.reference as? StringReference)?.string == "defaultUrtTimelineComponent"
    }

    private fun replySelectionFixture(shape: String): ImmutableMethod {
        val registers = 240
        val parameter = registers - 1
        val holder = "Lfixture/ReplyHolder;"
        val implementation = MethodImplementationBuilder(registers).apply {
            fun add(instruction: String) = addInstruction(instruction.toInstruction())
            fun endSelection() {
                add("const-string v6, \"defaultUrtTimelineComponent\"")
                add("return-void")
            }
            // Copies the receiver into a low register and branches on a field read, so both arms are reachable.
            fun unknownBranch(label: String) {
                add("move-object/from16 v7, v238")
                add("iget-boolean v5, v7, Lfixture/ReplySortingCallback;->inlined:Z")
                addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 5, getLabel(label)))
            }
            // Unrelated arm 0 casts and stores the enum before the anchor, then returns; the selected
            // fallthrough arm may or may not store it. Numeric order alone must not select arm 0.
            fun unrelatedArmLayout(selectedStore: Boolean) {
                add("move-object/from16 v0, v$parameter")
                add("move-object/from16 v7, v238")
                add("iget-byte v2, v7, Lfixture/ReplySortingCallback;->selector:B")
                addInstruction(BuilderInstruction31t(Opcode.PACKED_SWITCH, 2, getLabel("payload")))
                addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("selected")))
                addLabel("unrelated0")
                add("check-cast v0, $replyEnum")
                add("iput-object v0, v1, $holder->value:Ljava/lang/Object;")
                add("return-void")
                addLabel("selected")
                if (selectedStore) {
                    add("check-cast v0, $replyEnum")
                    add("iput-object v0, v1, $holder->value:Ljava/lang/Object;")
                }
                add("const-string v6, \"defaultUrtTimelineComponent\"")
                add("return-void")
                addLabel("unrelated1")
                add("return-void")
                addLabel("payload")
                addInstruction(BuilderPackedSwitchPayload(0, listOf(getLabel("unrelated0"), getLabel("unrelated1"))))
            }
            add("new-instance v1, $holder")
            when (shape) {
                "unrelatedStore" -> unrelatedArmLayout(selectedStore = true)
                "onlyUnrelatedStore" -> unrelatedArmLayout(selectedStore = false)
                "adjacent" -> {
                    add("move-object/from16 v3, v$parameter")
                    add("check-cast v3, $replyEnum")
                    unknownBranch("store")
                    add("nop")
                    addLabel("store")
                    add("iput-object v3, v1, $holder->value:Ljava/lang/Object;")
                    endSelection()
                }
                "typed" -> {
                    add("move-object/from16 v3, v$parameter")
                    add("iput-object v3, v1, $holder->value:Ljava/lang/Object;")
                    endSelection()
                }
                "entryMove" -> {
                    add("move-object/from16 v0, v$parameter")
                    add("move-object/from16 v7, v238")
                    add("iget-byte v2, v7, Lfixture/ReplySortingCallback;->selector:B")
                    addInstruction(BuilderInstruction31t(Opcode.PACKED_SWITCH, 2, getLabel("payload")))
                    add("check-cast v0, $replyEnum")
                    add("iput-object v0, v1, $holder->value:Ljava/lang/Object;")
                    endSelection()
                    addLabel("unrelated0")
                    add("const/4 v0, 0x0")
                    add("return-void")
                    addLabel("unrelated1")
                    add("const/4 v0, 0x1")
                    add("return-void")
                    addLabel("payload")
                    addInstruction(BuilderPackedSwitchPayload(0, listOf(getLabel("unrelated0"), getLabel("unrelated1"))))
                }
                "multiHop" -> {
                    add("move-object/16 v236, v$parameter")
                    add("move-object/from16 v200, v236")
                    add("move-object/from16 v3, v200")
                    add("check-cast v3, $replyEnum")
                    add("iput-object v3, v1, $holder->value:Ljava/lang/Object;")
                    endSelection()
                }
                "returningOverwrite" -> {
                    add("move-object/from16 v3, v$parameter")
                    add("check-cast v3, $replyEnum")
                    unknownBranch("overwrite")
                    add("iput-object v3, v1, $holder->value:Ljava/lang/Object;")
                    endSelection()
                    addLabel("overwrite")
                    add("const/4 v3, 0x0")
                    add("return-void")
                }
                "postCastMove" -> {
                    add("move-object/16 v200, v$parameter")
                    add("check-cast v200, $replyEnum")
                    add("move-object/from16 v3, v200")
                    add("iput-object v3, v1, $holder->value:Ljava/lang/Object;")
                    endSelection()
                }
                "tryUnrelated", "tryClobber" -> {
                    // An unrelated call may throw into a handler that rejoins the store; only the clobbering handler breaks the alias.
                    add("move-object/from16 v3, v$parameter")
                    add("check-cast v3, $replyEnum")
                    addLabel("tryStart")
                    add("invoke-static {}, Lfixture/ReplyUnrelated;->ping()V")
                    addLabel("tryEnd")
                    addLabel("store")
                    add("iput-object v3, v1, $holder->value:Ljava/lang/Object;")
                    endSelection()
                    addLabel("catch")
                    if (shape == "tryClobber") add("const/4 v3, 0x0")
                    addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("store")))
                    addCatch("Ljava/lang/Throwable;", getLabel("tryStart"), getLabel("tryEnd"), getLabel("catch"))
                }
                "wrongEnum" -> {
                    add("move-object/from16 v3, v$parameter")
                    add("check-cast v3, Lfixture/OtherMode;")
                    add("iput-object v3, v1, $holder->value:Ljava/lang/Object;")
                    endSelection()
                }
                "clobber" -> {
                    add("move-object/from16 v3, v$parameter")
                    add("check-cast v3, $replyEnum")
                    unknownBranch("store")
                    add("const/4 v3, 0x0")
                    addLabel("store")
                    add("iput-object v3, v1, $holder->value:Ljava/lang/Object;")
                    endSelection()
                }
                "noStore" -> {
                    add("move-object/from16 v3, v$parameter")
                    add("check-cast v3, $replyEnum")
                    endSelection()
                }
                "twoTuples" -> {
                    add("move-object/from16 v3, v$parameter")
                    add("check-cast v3, $replyEnum")
                    add("iput-object v3, v1, $holder->value:Ljava/lang/Object;")
                    add("check-cast v3, $replyEnum")
                    add("iput-object v3, v1, $holder->value:Ljava/lang/Object;")
                    endSelection()
                }
                else -> error("unknown reply selection shape $shape")
            }
        }
        return ImmutableMethod(
            "Lfixture/ReplySortingCallback;", "invoke",
            listOf(ImmutableMethodParameter(if (shape == "typed") replyEnum else "Ljava/lang/Object;", emptySet(), null)), "V",
            AccessFlags.PUBLIC.value, emptySet(), emptySet(), implementation.methodImplementation,
        )
    }

    @Test
    fun `tab indicator tint follows the registry callback into the selected lambda arm across moved owners and selectors`() {
        for ((lambdaType, selector) in listOf("Lfixture/tabs/LambdaA;" to 0x2a, "Lfixture/chrome/LambdaB;" to 7)) {
            for (shape in listOf("plain", "moved", "range")) {
                val (slot, classes) = tabIndicatorFixture(lambdaType, selector, shape)
                val description = "$lambdaType $shape"
                val site = resolveTabIndicatorTintSite(slot, tabHorizon, classes::get)
                val invoke = classes.getValue(lambdaType).methods.single { it.name == "invoke" }
                val instructions = invoke.implementation!!.instructions.toList()
                assertEquals(invoke, site.method, description)
                assertEquals(Opcode.SGET_WIDE, instructions[site.loadIndex].opcode, description)
                assertTrue(
                    (instructions[site.loadIndex] as ReferenceInstruction).reference.toString().endsWith("$xdsColors->brand:J"),
                    description,
                )
                assertEquals((instructions[site.loadIndex] as OneRegisterInstruction).registerA, site.colorRegister, description)
                assertEquals(Opcode.INVOKE_STATIC, instructions[site.callIndex].opcode, description)
                assertEquals(
                    "background",
                    ((instructions[site.callIndex] as ReferenceInstruction).reference as MethodReference).name,
                    description,
                )
                assertTrue(site.callIndex > site.loadIndex, description)
            }
        }
    }

    @Test
    fun `tab indicator tint rejects disconnected overwritten and ambiguous callback paths`() {
        for (variant in listOf(
            "disconnected", "overwritten", "wrongSelector", "clobbered", "brandWrongCase", "ambiguous",
            "mutableSelector", "statelessSwitch", "mutableCallback", "overwrittenSelector", "skippedSelector",
            "catchClobber", "tryConstructor", "crossCaseCatch",
        )) {
            val (slot, classes) = tabIndicatorFixture("Lfixture/tabs/LambdaA;", 0x2a, "plain", variant)
            assertFailsWith<PatchException>(variant) {
                resolveTabIndicatorTintSite(slot, tabHorizon, classes::get)
            }
        }
    }

    /**
     * Slot -> registry `<clinit>` -> Compose wrapper -> selector-driven lambda. [shape] moves the
     * callback through copies or a range call and places a distant wide load. [variant] breaks one
     * link of the chain for the negative cases.
     */
    private fun tabIndicatorFixture(
        lambdaType: String,
        selector: Int,
        shape: String,
        variant: String = "ok",
    ): Pair<Method, Map<String, ImmutableClassDef>> {
        val registry = "Lfixture/tabs/TabIndicatorRegistry;"
        val wrapper = "Landroidx/compose/runtime/internal/ComposableLambdaImpl;"
        val composer = "Landroidx/compose/runtime/Composer;"
        val modifier = "Landroidx/compose/ui/Modifier;"
        val objectType = "Ljava/lang/Object;"
        val animation =
            "Landroidx/compose/animation/AnimatedVisibilityKt;->AnimatedVisibility(ZLkotlin/jvm/functions/Function3;$composer$modifier" +
                "I)V"
        val written = if (variant == "disconnected") "offstage" else "indicator"
        val field = "$registry->indicator:$objectType"
        val publicStatic = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value

        fun method(
            owner: String,
            name: String,
            parameters: List<String>,
            returnType: String,
            registers: Int,
            static: Boolean,
            body: MethodImplementationBuilder.() -> Unit,
        ) = ImmutableMethod(
            owner, name, parameters.map { ImmutableMethodParameter(it, emptySet(), null) }, returnType,
            AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0) or
                (if (name == "<init>" || name == "<clinit>") AccessFlags.CONSTRUCTOR.value else 0),
            emptySet(), emptySet(), MethodImplementationBuilder(registers).apply(body).methodImplementation,
        )
        fun MethodImplementationBuilder.add(instruction: String) = addInstruction(instruction.toInstruction())

        val slot = method(
            "Lfixture/tabs/TabSlots;", "slot", listOf("Z", composer, modifier, "I"), "V", 9, true,
        ) {
            when (shape) {
                "range" -> {
                    add("move v4, v0")
                    add("sget-object v5, $field")
                    add("move-object v6, v1")
                    add("move-object v7, v2")
                    add("move v8, v3")
                    add("invoke-static/range {v4 .. v8}, $animation")
                }
                "moved" -> {
                    add("sget-object v5, $field")
                    add("move-object v6, v5")
                    add("move-object v4, v6")
                    add("invoke-static {v0, v4, v1, v2, v3}, $animation")
                }
                else -> {
                    add("sget-object v4, $field")
                    add("invoke-static {v0, v4, v1, v2, v3}, $animation")
                }
            }
            add("return-void")
        }

        val clinit = method(registry, "<clinit>", emptyList(), "V", 6, true) {
            add("new-instance v0, $lambdaType")
            if (variant == "statelessSwitch") {
                add("invoke-direct {v0}, $lambdaType-><init>()V")
            } else {
                add("const/16 v1, ${if (variant == "wrongSelector") selector + 5 else selector}")
                add("invoke-direct {v0, v1}, $lambdaType-><init>(B)V")
            }
            add("new-instance v2, $wrapper")
            add("const/4 v3, 0x0")
            add("const/4 v4, 0x1")
            add("invoke-direct {v2, v3, v4, v0}, $wrapper-><init>(IZLjava/lang/Object;)V")
            add("sput-object v2, $registry->$written:$objectType")
            if (variant == "overwritten") {
                add("const/4 v5, 0x0")
                add("sput-object v5, $registry->$written:$objectType")
            }
            add("return-void")
        }

        val standardInvoke = method(
            lambdaType, "invoke", listOf(objectType, objectType, objectType), objectType, 16, false,
        ) {
            add("const/4 v8, 0x0")
            add("iget-byte v0, v12, $lambdaType->selector:B")
            addInstruction(BuilderInstruction31t(Opcode.PACKED_SWITCH, 0, getLabel("payload")))
            add("const/4 v1, 0x0")
            add("return-object v1")
            val selectedRead =
                if (variant == "brandWrongCase") "$tabHorizon->surface:J" else "$xdsColors->brand:J"
            val otherRead = when (variant) {
                "brandWrongCase" -> "$xdsColors->brand:J"
                "statelessSwitch" -> "$tabHorizon->surface:J"
                else -> "$xdsColors->other:J"
            }
            addLabel("selected")
            add("check-cast v13, $modifier")
            add("sget-wide v2, $selectedRead")
            if (variant == "clobbered") add("const-wide/16 v2, 0x0")
            if (shape == "moved") {
                repeat(3) { add("nop") }
                add("move-wide/from16 v10, v2")
            }
            val (low, high) = if (shape == "moved") 10 to 11 else 2 to 3
            add("invoke-static {v13, v$low, v$high, v8}, $backgroundMethod")
            add("move-result-object v13")
            if (variant == "ambiguous") {
                add("sget-wide v2, $selectedRead")
                add("invoke-static {v13, v2, v3, v8}, $backgroundMethod")
                add("move-result-object v13")
            }
            add("return-object v13")
            addLabel("other")
            add("check-cast v13, $modifier")
            add("sget-wide v2, $otherRead")
            add("invoke-static {v13, v2, v3, v8}, $backgroundMethod")
            add("move-result-object v13")
            add("return-object v13")
            addLabel("payload")
            val firstKey = if (variant == "statelessSwitch") 1 else selector
            addInstruction(BuilderPackedSwitchPayload(firstKey, listOf(getLabel("selected"), getLabel("other"))))
        }

        val wrapperClass = ImmutableClassDef(
            wrapper, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", emptyList(), null, emptySet(), emptyList(),
            listOf(method(wrapper, "<init>", listOf("I", "Z", objectType), "V", 4, false) { add("return-void") }),
        )
        // Catch variants keep the same arms: the selected call sits in a try whose handler either preserves or clobbers
        // the color register before rejoining the call, and the other arm carries an unrelated try.
        val invoke = if (variant.startsWith("catch") || variant == "crossCaseCatch") {
            method(lambdaType, "invoke", listOf(objectType, objectType, objectType), objectType, 16, false) {
                add("const/4 v8, 0x0")
                add("iget-byte v0, v12, $lambdaType->selector:B")
                addInstruction(BuilderInstruction31t(Opcode.PACKED_SWITCH, 0, getLabel("payload")))
                add("const/4 v1, 0x0")
                add("return-object v1")
                addLabel("selected")
                add("check-cast v13, $modifier")
                add("sget-wide v2, $xdsColors->brand:J")
                addLabel("call")
                addLabel("tryStart")
                add("invoke-static {v13, v2, v3, v8}, $backgroundMethod")
                addLabel("tryEnd")
                add("move-result-object v13")
                add("return-object v13")
                addLabel("catch")
                if (variant == "catchClobber") add("const-wide/16 v2, 0x0")
                addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("call")))
                addLabel("other")
                add("check-cast v13, $modifier")
                add("sget-wide v2, $xdsColors->other:J")
                addLabel("otherStart")
                add("invoke-static {v13, v2, v3, v8}, $backgroundMethod")
                addLabel("otherEnd")
                add("move-result-object v13")
                add("return-object v13")
                addLabel("otherCatch")
                if (variant == "crossCaseCatch") {
                    // The other case's handler enters the selected case's color call, sharing its scope.
                    addInstruction(BuilderInstruction10t(Opcode.GOTO, getLabel("call")))
                } else {
                    add("const/4 v1, 0x0")
                    add("return-object v1")
                }
                addLabel("payload")
                addInstruction(BuilderPackedSwitchPayload(selector, listOf(getLabel("selected"), getLabel("other"))))
                addCatch("Ljava/lang/Throwable;", getLabel("tryStart"), getLabel("tryEnd"), getLabel("catch"))
                addCatch("Ljava/lang/Throwable;", getLabel("otherStart"), getLabel("otherEnd"), getLabel("otherCatch"))
            }
        } else {
            standardInvoke
        }
        // The synthetic selector is written only by its constructor, so it is final unless a variant says otherwise.
        val selectorAccess =
            AccessFlags.PRIVATE.value or (if (variant == "mutableSelector") 0 else AccessFlags.FINAL.value)
        val constructor = if (variant == "statelessSwitch") {
            method(lambdaType, "<init>", emptyList(), "V", 2, false) {
                add("const/4 v0, 0x0")
                add("iput-byte v0, v1, $lambdaType->selector:B")
                add("return-void")
            }
        } else if (variant == "tryConstructor") {
            // The only selector write sits in a try, so its dominance over the normal return is not proven.
            method(lambdaType, "<init>", listOf("B"), "V", 3, false) {
                addLabel("tryStart")
                add("iput-byte v2, v1, $lambdaType->selector:B")
                addLabel("tryEnd")
                add("return-void")
                addLabel("catch")
                add("return-void")
                addCatch("Ljava/lang/Throwable;", getLabel("tryStart"), getLabel("tryEnd"), getLabel("catch"))
            }
        } else {
            method(lambdaType, "<init>", listOf("B"), "V", 3, false) {
                // A nonzero selector returns before the only write, leaving the final field at its default 0.
                if (variant == "skippedSelector") {
                    addInstruction(BuilderInstruction21t(Opcode.IF_NEZ, 2, getLabel("return")))
                }
                add("iput-byte v2, v1, $lambdaType->selector:B")
                if (variant == "overwrittenSelector") {
                    // A second constructor write leaves the final field at 0 on every instance.
                    add("const/4 v0, 0x0")
                    add("iput-byte v0, v1, $lambdaType->selector:B")
                }
                if (variant == "skippedSelector") addLabel("return")
                add("return-void")
            }
        }
        val lambdaClass = ImmutableClassDef(
            lambdaType, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;",
            listOf("Lkotlin/jvm/functions/Function3;"), null, emptySet(),
            listOf(ImmutableField(lambdaType, "selector", "B", selectorAccess, null, emptySet(), emptySet())),
            listOf(constructor, invoke),
        )
        // The callback cache is a static singleton written once by <clinit>, so it is final unless a variant says otherwise.
        val callbackAccess =
            publicStatic or (if (variant == "mutableCallback") 0 else AccessFlags.FINAL.value)
        val registryClass = ImmutableClassDef(
            registry, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", emptyList(), null, emptySet(),
            listOf(
                ImmutableField(registry, "indicator", objectType, callbackAccess, null, emptySet(), emptySet()),
                ImmutableField(registry, "offstage", objectType, callbackAccess, null, emptySet(), emptySet()),
            ),
            listOf(clinit),
        )
        return slot to mapOf(registry to registryClass, wrapper to wrapperClass, lambdaType to lambdaClass)
    }

    @Test
    fun `tab indicator tint survives an unrelated try and a catch that preserves the color alias`() {
        val lambdaType = "Lfixture/tabs/LambdaA;"
        val (slot, classes) = tabIndicatorFixture(lambdaType, 0x2a, "plain", "catchPreserves")
        val site = resolveTabIndicatorTintSite(slot, tabHorizon, classes::get)
        val invoke = classes.getValue(lambdaType).methods.single { it.name == "invoke" }
        val instructions = invoke.implementation!!.instructions.toList()
        fun reference(index: Int) = (instructions[index] as? ReferenceInstruction)?.reference?.toString().orEmpty()
        assertEquals(
            instructions.indexOfFirst { it.opcode == Opcode.SGET_WIDE && reference(instructions.indexOf(it)).endsWith("$xdsColors->brand:J") },
            site.loadIndex,
        )
        assertEquals(
            instructions.indexOfFirst { instruction ->
                instruction.opcode == Opcode.INVOKE_STATIC &&
                    ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.name == "background"
            },
            site.callIndex,
        )
    }

    @Test
    fun `wide source proof checks both words and rejects unrelated or overwritten sources on both proof paths`() {
        fun wide(vararg lines: String): Method = ImmutableMethod(
            "Lfixture/WideProof;", "probe", emptyList(), "J",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, emptySet(), emptySet(),
            MethodImplementationBuilder(8).apply {
                lines.forEach { addInstruction(it.toInstruction()) }
            }.methodImplementation,
        )

        val intact = wide("const-wide v4, 0x1", "return-wide v4")
        assertTrue(intact.provesValueFromInstruction(0, 4, 1, 4))
        assertTrue(intact.provesValueFromInstruction(0, 5, 1, 5), "high word of a wide constant must be proven")
        assertTrue(intact.provesValueFromInstructionOnSourcePaths(0, 4, 1, 4))
        assertTrue(intact.provesValueFromInstructionOnSourcePaths(0, 5, 1, 5))
        assertFalse(intact.provesValueFromInstruction(0, 6, 1, 4), "requested source register must be the destination")
        assertFalse(intact.provesValueFromInstructionOnSourcePaths(0, 6, 1, 4))

        val overwritten = wide("const-wide v4, 0x1", "const/4 v5, 0x0", "return-wide v4")
        assertTrue(overwritten.provesValueFromInstruction(0, 4, 2, 4), "surviving low word stays proven")
        assertFalse(overwritten.provesValueFromInstruction(0, 5, 2, 5), "clobbered high word must not be proven")
        assertFalse(overwritten.provesValueFromInstructionOnSourcePaths(0, 5, 2, 5))

        val fieldLoad = wide("iget-wide v4, v0, Lfixture/WideHolder;->value:J", "return-wide v4")
        assertTrue(fieldLoad.provesValueFromInstruction(0, 4, 1, 4))
        assertTrue(fieldLoad.provesValueFromInstruction(0, 5, 1, 5))
    }

    @Test
    fun `settings row append resolvers map reordered slots, reject required null params, and disambiguate sections`() {
        val titleBase = "Lcom/x/models/TitleBase;"
        val navTargetInterface = "Lcom/x/settings/common/NavTarget;"
        val legacyTargetInterface = "Lcom/x/settings/legacy/common/NavTarget;"
        val rowType = "Lcom/x/settings/common/RowModel;"
        val iconType = "Lcom/x/icons/Icon;"
        val dialogType = "Lcom/x/settings/common/Dialog;"

        // Reordered parameters: target at 0, icon at 1, title at 2, subtitle at 3, click at 4, dialog at 5.
        val fullParams =
            listOf(
                navTargetInterface,
                iconType,
                titleBase,
                titleBase,
                FUNCTION0_FIXTURE,
                dialogType,
            ).map { ImmutableMethodParameter(it, emptySet(), null) }
        val maskParams = fullParams + ImmutableMethodParameter("I", emptySet(), null)

        val toStringMethod =
            ImmutableMethod(
                rowType,
                "toString",
                emptyList(),
                "Ljava/lang/String;",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                emptySet(),
                emptySet(),
                MethodImplementationBuilder(4).apply {
                    addInstruction("new-instance v0, Ljava/lang/StringBuilder;".toInstruction())
                    addInstruction("invoke-direct {v0}, Ljava/lang/StringBuilder;-><init>()V".toInstruction())
                    listOf(
                        "SettingsListItem(title=" to "fTitle:$titleBase",
                        ", icon=" to "fIcon:$iconType",
                        ", onClick=" to "fClick:$FUNCTION0_FIXTURE",
                        ", navigationTarget=" to "fTarget:$navTargetInterface",
                    ).forEach { (label, fieldSpec) ->
                        addInstruction("const-string v1, \"$label\"".toInstruction())
                        addInstruction("invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;".toInstruction())
                        addInstruction("iget-object v1, v3, $rowType->$fieldSpec".toInstruction())
                        addInstruction("invoke-virtual {v0, v1}, Ljava/lang/StringBuilder;->append(Ljava/lang/Object;)Ljava/lang/StringBuilder;".toInstruction())
                    }
                    addInstruction("invoke-virtual {v0}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;".toInstruction())
                    addInstruction("move-result-object v0".toInstruction())
                    addInstruction("return-object v0".toInstruction())
                }.methodImplementation,
            )

        fun rowInitMethod(requireDialogNonNull: Boolean): Method =
            ImmutableMethod(
                rowType,
                "<init>",
                fullParams,
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
                emptySet(),
                emptySet(),
                // registers = 8: v0 local, v1 = p0 (this), v2..v7 = params 0..5.
                MethodImplementationBuilder(8).apply {
                    addInstruction("invoke-virtual {v4}, Ljava/lang/Object;->getClass()Ljava/lang/Class;".toInstruction())
                    if (requireDialogNonNull) {
                        addInstruction("invoke-virtual {v7}, Ljava/lang/Object;->getClass()Ljava/lang/Class;".toInstruction())
                    }
                    addInstruction("invoke-direct {v1}, Ljava/lang/Object;-><init>()V".toInstruction())
                    addInstruction("iput-object v2, v1, $rowType->fTarget:$navTargetInterface".toInstruction())
                    addInstruction("iput-object v3, v1, $rowType->fIcon:$iconType".toInstruction())
                    addInstruction("iput-object v4, v1, $rowType->fTitle:$titleBase".toInstruction())
                    addInstruction("iput-object v5, v1, $rowType->fSubtitle:$titleBase".toInstruction())
                    addInstruction("iput-object v6, v1, $rowType->fClick:$FUNCTION0_FIXTURE".toInstruction())
                    addInstruction("iput-object v7, v1, $rowType->fDialog:$dialogType".toInstruction())
                    addInstruction("return-void".toInstruction())
                }.methodImplementation,
            )

        val maskInitMethod =
            ImmutableMethod(
                rowType,
                "<init>",
                maskParams,
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
                emptySet(),
                emptySet(),
                MethodImplementationBuilder(10).apply { addInstruction("return-void".toInstruction()) }.methodImplementation,
            )

        fun rowClassDef(requireDialogNonNull: Boolean) =
            ImmutableClassDef(
                rowType,
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                "Ljava/lang/Object;",
                emptyList(),
                null,
                emptySet(),
                emptyList(),
                listOf(toStringMethod, rowInitMethod(requireDialogNonNull), maskInitMethod),
            )

        val fullCtor = resolveRowModelFullConstructor(rowClassDef(requireDialogNonNull = false), titleBase)
        assertEquals(2, fullCtor.titleParameterIndex)
        assertEquals(1, fullCtor.iconParameterIndex)
        assertEquals(4, fullCtor.clickParameterIndex)
        assertEquals(0, fullCtor.targetParameterIndex)
        assertEquals(navTargetInterface, fullCtor.targetInterfaceType)

        assertFailsWith<PatchException> {
            resolveRowModelFullConstructor(rowClassDef(requireDialogNonNull = true), titleBase)
        }

        val redesignedIntentType = "Lcom/x/settings/common/NavigateToIntent;"
        val legacyIntentType = "Lcom/x/settings/legacy/common/NavigateToIntent;"
        val intentClasses =
            mapOf(
                redesignedIntentType to
                    ImmutableClassDef(
                        redesignedIntentType,
                        AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                        "Ljava/lang/Object;",
                        listOf(navTargetInterface),
                        null,
                        emptySet(),
                        emptyList(),
                        listOf(
                            ImmutableMethod(
                                redesignedIntentType,
                                "<init>",
                                listOf(ImmutableMethodParameter("Landroid/content/Intent;", emptySet(), null)),
                                "V",
                                AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
                                emptySet(),
                                emptySet(),
                                MethodImplementationBuilder(2).apply { addInstruction("return-void".toInstruction()) }.methodImplementation,
                            ),
                        ),
                    ),
                legacyIntentType to
                    ImmutableClassDef(
                        legacyIntentType,
                        AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                        "Ljava/lang/Object;",
                        listOf(legacyTargetInterface),
                        null,
                        emptySet(),
                        emptyList(),
                        emptyList(),
                    ),
            )
        fun navToString(owner: String): Method =
            ImmutableMethod(
                owner,
                "toString",
                emptyList(),
                "Ljava/lang/String;",
                AccessFlags.PUBLIC.value,
                emptySet(),
                emptySet(),
                MethodImplementationBuilder(2).apply {
                    addInstruction("const-string v0, \"NavigateToIntent(intent=\"" .toInstruction())
                    addInstruction("return-object v0".toInstruction())
                }.methodImplementation,
            )
        val resolvedIntentCtor =
            resolveNavigateToIntentConstructor(
                toStringMethods = listOf(navToString(legacyIntentType), navToString(redesignedIntentType)),
                targetInterfaceType = navTargetInterface,
                classDefinition = intentClasses::get,
            )
        assertEquals(redesignedIntentType, resolvedIntentCtor.definingClass)

        val sectionType = "Lcom/x/settings/common/SettingsListSection;"
        val builderMethod =
            ImmutableMethod(
                "Lcom/x/settings/RootBuilder;",
                "build",
                emptyList(),
                "Ljava/util/List;",
                AccessFlags.PUBLIC.value,
                emptySet(),
                emptySet(),
                MethodImplementationBuilder(8).apply {
                    // 0: unrelated section before row
                    addInstruction("const/4 v3, 0x0".toInstruction())
                    addInstruction(
                        "invoke-direct {v1, v5, v5, v3, v2}, $sectionType-><init>($titleBase${titleBase}Ljava/util/List;I)V"
                            .toInstruction(),
                    )
                    // 2: Additional resources row constructed in v4
                    addInstruction("new-instance v4, $rowType".toInstruction())
                    addInstruction("invoke-direct {v4}, $rowType-><init>()V".toInstruction())
                    // 4..9: second section receives row via filled-new-array -> listOfNotNull
                    addInstruction("move-object v0, v4".toInstruction())
                    addInstruction("filled-new-array {v0}, [$rowType".toInstruction())
                    addInstruction("move-result-object v0".toInstruction())
                    addInstruction("invoke-static {v0}, Lkotlin/collections/CollectionsKt;->listOfNotNull([Ljava/lang/Object;)Ljava/util/List;".toInstruction())
                    addInstruction("move-result-object v0".toInstruction())
                    addInstruction(
                        "invoke-direct {v1, v5, v5, v0, v2}, $sectionType-><init>($titleBase${titleBase}Ljava/util/List;I)V"
                            .toInstruction(),
                    )
                    // 10..11: third unrelated section without row
                    addInstruction("const/4 v6, 0x0".toInstruction())
                    addInstruction(
                        "invoke-direct {v1, v5, v5, v6, v2}, $sectionType-><init>($titleBase${titleBase}Ljava/util/List;I)V"
                            .toInstruction(),
                    )
                    addInstruction("return-object v1".toInstruction())
                }.methodImplementation,
            )
        val hookSite =
            resolveSettingsSectionListHookSite(
                builderMethod = builderMethod,
                sectionTypes = setOf(sectionType),
                rowConstructorIndex = 3,
                rowRegister = 4,
            )
        assertEquals(9, hookSite.sectionInitIndex)
        assertEquals(0, hookSite.listRegister)
        assertFailsWith<PatchException> {
            resolveSettingsSectionListHookSite(
                builderMethod = builderMethod,
                sectionTypes = setOf(sectionType),
                rowConstructorIndex = 3,
                rowRegister = 7, // register never added to any section
            )
        }
    }

    @Test
    fun `nav bar renderer matcher and register resolution handle wide Color J parameter`() {
        val tabDataType = "Lcom/x/main/api/landing/n1;"
        val renderer =
            ImmutableMethodReference(
                "Lcom/x/main/m0;",
                "h",
                listOf(
                    "Lcom/x/icons/b;",
                    "Ljava/lang/String;",
                    tabDataType,
                    "J",
                    "Landroidx/compose/runtime/Composer;",
                    "I",
                ),
                "V",
            )
        assertTrue(renderer.isNavBarItemRenderer(tabDataType))
        assertFalse(
            ImmutableMethodReference(
                "Lcom/x/main/m0;",
                "bad",
                listOf("Lcom/x/icons/b;", "Ljava/lang/String;", tabDataType, "Landroidx/compose/runtime/Composer;"),
                "V",
            ).isNavBarItemRenderer(tabDataType),
        )

        val rangeCall =
            "invoke-static/range {v3 .. v9}, Lcom/x/main/m0;->h(Lcom/x/icons/b;Ljava/lang/String;${tabDataType}JLandroidx/compose/runtime/Composer;I)V"
                .toInstruction()
        val slots = resolveNavBarRendererCallRegisters(renderer, rangeCall, tabDataType)
        assertEquals("Lcom/x/icons/b;", slots.iconType)
        assertEquals(3, slots.iconRegister)
        assertEquals(4, slots.labelRegister)
        assertEquals(5, slots.tabDataValueRegister)

        // Wide parameter before String shifts downstream register slots by 2.
        val wideFirstRenderer =
            ImmutableMethodReference(
                "Lcom/x/main/m0;",
                "h2",
                listOf("Lcom/x/icons/b;", "J", "Ljava/lang/String;", tabDataType, "Landroidx/compose/runtime/Composer;", "I"),
                "V",
            )
        val wideFirstCall =
            "invoke-static/range {v2 .. v8}, Lcom/x/main/m0;->h2(Lcom/x/icons/b;JLjava/lang/String;${tabDataType}Landroidx/compose/runtime/Composer;I)V"
                .toInstruction()
        val wideFirstSlots = resolveNavBarRendererCallRegisters(wideFirstRenderer, wideFirstCall, tabDataType)
        assertEquals(2, wideFirstSlots.iconRegister)
        assertEquals(5, wideFirstSlots.labelRegister)
        assertEquals(6, wideFirstSlots.tabDataValueRegister)

        assertFailsWith<PatchException> {
            resolveNavBarRendererCallRegisters(
                renderer,
                "invoke-static {v0, v1, v2}, Lcom/x/main/m0;->h(Lcom/x/icons/b;Ljava/lang/String;${tabDataType}JLandroidx/compose/runtime/Composer;I)V"
                    .toInstruction(),
                tabDataType,
            )
        }
    }

    @Test
    fun `disable blur resolves outlined toString field and wide-parameter constructor slot`() {
        val styleClassType = "Ldev/chrisbanes/haze/blur/g0;"
        val toStringMethod =
            ImmutableMethod(
                styleClassType,
                "toString",
                emptyList(),
                "Ljava/lang/String;",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                emptySet(),
                emptySet(),
                MethodImplementationBuilder(4).apply {
                    addInstruction("const-string v0, \"ResolvedHazeBlurStyle(blurEnabled=\"" .toInstruction())
                    addInstruction("iget-boolean v1, v3, $styleClassType->a:Z".toInstruction())
                    addInstruction(
                        "invoke-static {v0, v1}, Lads_mobile_sdk/c9;->v(Ljava/lang/String;Z)Ljava/lang/StringBuilder;"
                            .toInstruction(),
                    )
                    addInstruction("move-result-object v2".toInstruction())
                    addInstruction("const-string v0, \", blurRadius=\"" .toInstruction())
                    addInstruction("return-object v0".toInstruction())
                }.methodImplementation,
            )
        val field = resolveBlurEnabledField(toStringMethod)
        assertEquals("$styleClassType->a:Z", field.toString())

        val styleClass =
            ImmutableClassDef(
                styleClassType,
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                "Ljava/lang/Object;",
                emptyList(),
                null,
                emptySet(),
                emptyList(),
                listOf(
                    ImmutableMethod(
                        styleClassType,
                        "<init>",
                        listOf(
                            ImmutableMethodParameter("J", emptySet(), null),
                            ImmutableMethodParameter("Z", emptySet(), null),
                            ImmutableMethodParameter("F", emptySet(), null),
                        ),
                        "V",
                        AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
                        emptySet(),
                        emptySet(),
                        MethodImplementationBuilder(5).apply {
                            // p0=v0, p1..p2=v1..v2 (J), p3=v3 (Z), p4=v4 (F)
                            addInstruction("invoke-direct {v0}, Ljava/lang/Object;-><init>()V".toInstruction())
                            addInstruction("iput-boolean v3, v0, $styleClassType->a:Z".toInstruction())
                            addInstruction("return-void".toInstruction())
                        }.methodImplementation,
                    ),
                ),
            )
        val (ctor, paramIdx) = resolveHazeBlurEnabledConstructor(styleClass, field)
        assertEquals("<init>", ctor.name)
        assertEquals(1, paramIdx)
    }

    @Test
    fun `bookmark long-press resolver hooks right after DidLongClick check-cast before register clobber`() {
        val presenterType = "Lcom/x/inlineactionbar/k1;"
        val longClickType = "Lcom/x/inlineactionbar/l0;"
        val entryType = "Lcom/x/models/n4;"
        val actionEnumType = "Lcom/x/models/y5;"
        val handlerWithAliasedPresenter =
            ImmutableMethod(
                presenterType,
                "d",
                listOf(
                    ImmutableMethodParameter(presenterType, emptySet(), null),
                    ImmutableMethodParameter("Ljava/lang/Object;", emptySet(), null),
                ),
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
                emptySet(),
                emptySet(),
                MethodImplementationBuilder(6).apply {
                    // p0 = v4 (presenter), p1 = v5 (event)
                    addInstruction("move-object v1, v4".toInstruction())
                    addInstruction("const/4 v4, 0x0".toInstruction()) // overwrite p0 before check-cast
                    addInstruction("move-object v0, v5".toInstruction())
                    addInstruction("check-cast v0, $longClickType".toInstruction())
                    // Inlined entry unpacking clobbers v0 with isEnabled boolean
                    addInstruction("iget-object v2, v0, $longClickType->a:$entryType".toInstruction())
                    addInstruction("iget-object v3, v2, $entryType->a:$actionEnumType".toInstruction())
                    addInstruction("iget-boolean v0, v2, $entryType->c:Z".toInstruction())
                    addInstruction("return-void".toInstruction())
                }.methodImplementation,
            )
        val aliasedSite = resolveInlineActionLongClickHookSite(handlerWithAliasedPresenter, longClickType)
        assertEquals(4, aliasedSite.hookIndex)
        assertEquals(0, aliasedSite.castRegister)
        assertEquals(1, aliasedSite.presenterRegister)

        val handlerWithDirectP0 =
            ImmutableMethod(
                presenterType,
                "dDirect",
                listOf(
                    ImmutableMethodParameter(presenterType, emptySet(), null),
                    ImmutableMethodParameter("Ljava/lang/Object;", emptySet(), null),
                ),
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
                emptySet(),
                emptySet(),
                MethodImplementationBuilder(4).apply {
                    // p0 = v2, p1 = v3
                    addInstruction("move-object v0, v3".toInstruction())
                    addInstruction("check-cast v0, $longClickType".toInstruction())
                    addInstruction("return-void".toInstruction())
                }.methodImplementation,
            )
        val directSite = resolveInlineActionLongClickHookSite(handlerWithDirectP0, longClickType)
        assertEquals(2, directSite.hookIndex)
        assertEquals(0, directSite.castRegister)
        assertEquals(2, directSite.presenterRegister)

        assertFailsWith<PatchException> {
            resolveInlineActionLongClickHookSite(handlerWithDirectP0, "Lcom/x/inlineactionbar/Missing;")
        }
        val ambiguousHandler =
            ImmutableMethod(
                presenterType,
                "dAmbiguous",
                listOf(
                    ImmutableMethodParameter(presenterType, emptySet(), null),
                    ImmutableMethodParameter("Ljava/lang/Object;", emptySet(), null),
                ),
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
                emptySet(),
                emptySet(),
                MethodImplementationBuilder(4).apply {
                    addInstruction("move-object v0, v3".toInstruction())
                    addInstruction("check-cast v0, $longClickType".toInstruction())
                    addInstruction("check-cast v0, $longClickType".toInstruction())
                    addInstruction("return-void".toInstruction())
                }.methodImplementation,
            )
        assertFailsWith<PatchException> {
            resolveInlineActionLongClickHookSite(ambiguousHandler, longClickType)
        }
    }

    @Test
    fun `gallery item-click consumer resolver matches outlined concrete-event helpers and fails closed on unmatched dispatchers`() {
        val eventInterfaceType = "Lcom/x/urt/m3;"
        val eventConcreteType = "Lcom/x/urt/p2;"
        val itemType = "Lcom/x/models/timelines/items/p0;"
        val itemField = "$eventConcreteType->a:$itemType"
        val navType = "Lcom/x/navigation/pq;"
        val eventInterfaces = setOf(eventInterfaceType)

        fun dispatcherImpl() =
            MethodImplementationBuilder(2).apply {
                addInstruction("check-cast v1, $eventConcreteType".toInstruction())
                addInstruction("return-void".toInstruction())
            }.methodImplementation

        val postDetailOwner = "Lcom/x/postdetail/t;"
        val postDetailDispatch =
            ImmutableMethod(
                postDetailOwner,
                "d0",
                listOf(ImmutableMethodParameter(eventInterfaceType, emptySet(), null)),
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                emptySet(),
                emptySet(),
                dispatcherImpl(),
            )
        val postDetailClass =
            ImmutableClassDef(
                postDetailOwner,
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                "Ljava/lang/Object;",
                emptyList(),
                null,
                emptySet(),
                listOf(ImmutableField(postDetailOwner, "c", navType, AccessFlags.PUBLIC.value, null, emptySet(), emptySet())),
                listOf(postDetailDispatch),
            )

        // Deliberately placed outside com/x/urt/ to verify resolution does not depend on package names.
        val timelineOwner = "Lcom/x/repackaged/s0;"
        val timelineDispatch =
            ImmutableMethod(
                timelineOwner,
                "k",
                listOf(ImmutableMethodParameter(eventInterfaceType, emptySet(), null)),
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                emptySet(),
                emptySet(),
                dispatcherImpl(),
            )
        val timelineOutlined =
            ImmutableMethod(
                timelineOwner,
                "f0",
                listOf(ImmutableMethodParameter(eventConcreteType, emptySet(), null)),
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                emptySet(),
                emptySet(),
                null,
            )
        val timelineObjectNoise =
            ImmutableMethod(
                timelineOwner,
                "ignore",
                listOf(ImmutableMethodParameter("Ljava/lang/Object;", emptySet(), null)),
                "V",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                emptySet(),
                emptySet(),
                null,
            )
        val timelineClass =
            ImmutableClassDef(
                timelineOwner,
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                "Ljava/lang/Object;",
                emptyList(),
                null,
                emptySet(),
                listOf(ImmutableField(timelineOwner, "b", navType, AccessFlags.PUBLIC.value, null, emptySet(), emptySet())),
                listOf(timelineDispatch, timelineOutlined, timelineObjectNoise),
            )

        val requiredOwners = resolveRequiredItemEventDispatcherOwners(
            classDefs = listOf(postDetailClass, timelineClass),
            itemEventType = eventConcreteType,
            eventInterfaces = eventInterfaces,
            navigationOwner = navType,
        )
        assertEquals(setOf(postDetailOwner, timelineOwner), requiredOwners)

        val matched = resolveItemClickConsumerTargets(
            candidates = listOf(
                postDetailClass to postDetailDispatch,
                timelineClass to timelineOutlined,
                timelineClass to timelineObjectNoise,
            ),
            itemEventType = eventConcreteType,
            itemEventField = itemField,
            eventInterfaces = eventInterfaces,
            navigationOwner = navType,
            requiredDispatcherOwners = requiredOwners,
        )
        assertEquals(
            listOf("$postDetailOwner->d0", "$timelineOwner->f0"),
            matched.map { "${it.ownerType}->${it.methodName}" },
        )

        // Missing any CHECK_CAST dispatcher owner must fail closed instead of silently shipping a partial hook.
        assertFailsWith<PatchException> {
            resolveItemClickConsumerTargets(
                candidates = listOf(postDetailClass to postDetailDispatch),
                itemEventType = eventConcreteType,
                itemEventField = itemField,
                eventInterfaces = eventInterfaces,
                navigationOwner = navType,
                requiredDispatcherOwners = requiredOwners,
            )
        }
    }

    @Test
    fun `native text selection menu resolves the context-menu flag as a toolbar read and MainActivity write tuple`() {
        // Repackaged flags holder outside Landroidx/compose/foundation/: identity comes from linkage.
        val flagType = "Lo/a;"
        val flag = "$flagType->c:Z"
        val unrelated = "Lother/pkg/Unrelated;->enabled:Z"
        val mainActivityType = "Lcom/x/android/main/MainActivity;"

        fun toolbarMethod(vararg reads: Pair<String, Boolean>): Method {
            val builder = MethodImplementationBuilder(4)
            val end = builder.getLabel("end")
            reads.forEach { (field, gatesBranch) ->
                builder.addInstruction("sget-boolean v0, $field".toInstruction())
                builder.addInstruction("const/4 v1, 0x0".toInstruction())
                if (gatesBranch) builder.addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 0, end))
            }
            builder.addInstruction("const-string v2, \"toolbarCopy\"".toInstruction())
            builder.addLabel("end")
            builder.addInstruction("return-void".toInstruction())
            return ImmutableMethod(
                "Landroidx/compose/foundation/text/selection/p1;", "w", emptyList(), "V",
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, emptySet(), emptySet(),
                builder.methodImplementation,
            )
        }

        fun onCreateMethod(vararg writes: String): Method =
            ImmutableMethod(
                mainActivityType, "onCreate",
                listOf(ImmutableMethodParameter("Landroid/os/Bundle;", emptySet(), null)), "V",
                AccessFlags.PUBLIC.value, emptySet(), emptySet(),
                MethodImplementationBuilder(5).apply {
                    addInstruction("const/4 v3, 0x0".toInstruction())
                    writes.forEach { addInstruction("sput-boolean v3, $it".toInstruction()) }
                    addInstruction("return-void".toInstruction())
                }.methodImplementation,
            )

        // An extra branch-gating toolbar read that MainActivity never writes drops out of the tuple,
        // as does a MainActivity write the toolbar never reads.
        val toolbar = toolbarMethod(unrelated to true, flag to true)
        val resolved = resolveNewContextMenuFlagOverride(toolbar, onCreateMethod(flag, "$flagType->d:Z"))
        assertEquals(flag, resolved.flagField.toString())
        assertEquals(1, resolved.writeIndex)

        // Zero tuples: no matching write, or the shared field is read without gating a branch.
        assertFailsWith<PatchException> {
            resolveNewContextMenuFlagOverride(toolbar, onCreateMethod("$flagType->d:Z"))
        }
        assertFailsWith<PatchException> {
            resolveNewContextMenuFlagOverride(toolbarMethod(flag to false), onCreateMethod(flag))
        }
        // More than one tuple: two shared fields, or a duplicated write of the flag.
        assertFailsWith<PatchException> {
            resolveNewContextMenuFlagOverride(toolbar, onCreateMethod(flag, unrelated))
        }
        assertFailsWith<PatchException> {
            resolveNewContextMenuFlagOverride(toolbar, onCreateMethod(flag, flag))
        }

        val actionModeCallbackType = "Landroidx/compose/foundation/text/contextmenu/internal/l;"
        val onCreateActionMode =
            ImmutableMethod(
                actionModeCallbackType,
                "onCreateActionMode",
                listOf(
                    ImmutableMethodParameter("Landroid/view/ActionMode;", emptySet(), null),
                    ImmutableMethodParameter("Landroid/view/Menu;", emptySet(), null),
                ),
                "Z",
                AccessFlags.PUBLIC.value,
                emptySet(),
                emptySet(),
                MethodImplementationBuilder(3).apply {
                    addInstruction("invoke-interface {v2}, Landroid/view/Menu;->size()I".toInstruction())
                    addInstruction("move-result v0".toInstruction())
                    addInstruction("return v0".toInstruction())
                }.methodImplementation,
            )
        assertEquals(0, resolveMenuSizeCallIndex(onCreateActionMode))

        val onPrepareActionMode =
            ImmutableMethod(
                actionModeCallbackType,
                "onPrepareActionMode",
                listOf(
                    ImmutableMethodParameter("Landroid/view/ActionMode;", emptySet(), null),
                    ImmutableMethodParameter("Landroid/view/Menu;", emptySet(), null),
                ),
                "Z",
                AccessFlags.PUBLIC.value,
                emptySet(),
                emptySet(),
                MethodImplementationBuilder(3).apply {
                    addInstruction("const/4 v0, 0x1".toInstruction())
                    addInstruction("return v0".toInstruction())
                }.methodImplementation,
            )
        assertEquals(1, resolveBooleanReturnIndex(onPrepareActionMode))
    }

    @Test
    fun `native text selection ProcessText builder adapts semantic parameter registers to invoke-static`() {
        val builderType = "Landroidx/compose/foundation/text/contextmenu/builder/a;"
        val context = "Landroid/content/Context;"
        val text = "Ljava/lang/CharSequence;"
        val recordSelection =
            "Lapp/morphe/extension/newx/misc/NativeTextSelectionMenu;->recordSelection(" +
                "Landroid/content/Context;ZLjava/lang/CharSequence;J)Z"

        fun processTextBuilder(
            parameters: List<String>,
            locals: Int = 14,
            static: Boolean = true,
        ): MutableMethod {
            val words = parameters.sumOf { if (it == "J" || it == "D") 2L else 1L }.toInt() + if (static) 0 else 1
            return MutableMethod(
                ImmutableMethod(
                    "Landroidx/compose/foundation/text/contextmenu/a;",
                    "a",
                    parameters.map { ImmutableMethodParameter(it, emptySet(), null) },
                    "V",
                    if (static) AccessFlags.PUBLIC.value or AccessFlags.STATIC.value else AccessFlags.PUBLIC.value,
                    emptySet(),
                    emptySet(),
                    MethodImplementationBuilder(locals + words).apply {
                        addInstruction("return-void".toInstruction())
                    }.methodImplementation,
                ),
            )
        }

        fun assertRecordSelectionCall(method: MutableMethod, index: Int, expectedRegisters: List<Int>) {
            val call = method.instructions[index]
            assertEquals(recordSelection, (call as ReferenceInstruction).reference.toString())
            assertEquals(expectedRegisters, call.registersUsed)
            assertEquals(Opcode.MOVE_RESULT, method.instructions[index + 1].opcode)
            assertEquals(Opcode.IF_EQZ, method.instructions[index + 2].opcode)
            assertEquals(Opcode.RETURN_VOID, method.instructions[index + 3].opcode)
        }

        fun assertMoves(method: MutableMethod, expected: List<Pair<Opcode, Pair<Int, Int>>>) {
            expected.forEachIndexed { index, (opcodes, registers) ->
                val move = method.instructions[index] as TwoRegisterInstruction
                assertEquals(opcodes, move.opcode)
                assertEquals(registers, move.registerA to move.registerB)
            }
        }

        // 12.48.1-12.50.0 shape: static a(builder, Context, Z, CharSequence, J) with p0 = v14. The
        // semantic run v15..v19 is contiguous, so the call stays a direct invoke-static/range.
        val standard = processTextBuilder(listOf(builderType, context, "Z", text, "J"))
        assertEquals(listOf(15, 16, 17, 18, 19), resolveProcessTextParameterRegisters(standard).invokeArguments)
        assertEquals(standard, patchComposeProcessTextBuilder(standard))
        assertEquals(Opcode.INVOKE_STATIC_RANGE, standard.instructions[0].opcode)
        assertRecordSelectionCall(standard, 0, listOf(15, 16, 17, 18, 19))

        // A leading wide auxiliary and reordered semantic parameters shift slots; still 4-bit encodable.
        // this = v2, D = v3..v4, Context = v5, builder = v6, CharSequence = v7, Z = v8, J = v9..v10, I = v11.
        val shifted =
            processTextBuilder(listOf("D", context, builderType, text, "Z", "J", "I"), locals = 2, static = false)
        assertEquals(listOf(5, 8, 7, 9, 10), resolveProcessTextParameterRegisters(shifted).invokeArguments)
        assertEquals(shifted, patchComposeProcessTextBuilder(shifted))
        assertEquals(Opcode.INVOKE_STATIC, shifted.instructions[0].opcode)
        assertRecordSelectionCall(shifted, 0, listOf(5, 8, 7, 9, 10))

        // Auxiliaries inserted between the semantic parameters with locals = 14 scatter them above v15:
        // builder = v14, Context = v15, I = v16, Z = v17, D = v18..v19, CharSequence = v20, J = v21..v22.
        // The hook copies them into the entry-dead v0..v4 instead of failing.
        val scattered = processTextBuilder(listOf(builderType, context, "I", "Z", "D", text, "J"))
        assertEquals(listOf(15, 17, 20, 21, 22), resolveProcessTextParameterRegisters(scattered).invokeArguments)
        assertFalse(canInvokeStaticDirectly(listOf(15, 17, 20, 21, 22)))
        assertEquals(scattered, patchComposeProcessTextBuilder(scattered))
        assertMoves(
            scattered,
            listOf(
                Opcode.MOVE_OBJECT to (0 to 15),
                Opcode.MOVE_FROM16 to (1 to 17),
                Opcode.MOVE_OBJECT_FROM16 to (2 to 20),
                Opcode.MOVE_WIDE_FROM16 to (3 to 21),
            ),
        )
        assertEquals(Opcode.INVOKE_STATIC, scattered.instructions[4].opcode)
        assertRecordSelectionCall(scattered, 4, listOf(0, 1, 2, 3, 4))
        // Not handled: if-eqz falls back to the untouched original body.
        assertEquals(9, scattered.instructions.size)
        assertEquals(8, (scattered.instructions[6] as BuilderOffsetInstruction).target.location.index)

        // Fewer than five locals: the method is widened so v0..v4 never alias parameters. Originally
        // Context = v2, D x7 = v3..v16, Z = v17, CharSequence = v18, J = v19..v20; +3 registers.
        val cramped = processTextBuilder(listOf(context) + List(7) { "D" } + listOf("Z", text, "J"), locals = 2)
        val widened = patchComposeProcessTextBuilder(cramped)
        assertTrue(widened !== cramped)
        assertEquals(cramped.implementation!!.registerCount + 3, widened.implementation!!.registerCount)
        assertMoves(
            widened,
            listOf(
                Opcode.MOVE_OBJECT to (0 to 5),
                Opcode.MOVE_FROM16 to (1 to 20),
                Opcode.MOVE_OBJECT_FROM16 to (2 to 21),
                Opcode.MOVE_WIDE_FROM16 to (3 to 22),
            ),
        )
        assertRecordSelectionCall(widened, 4, listOf(0, 1, 2, 3, 4))

        // Missing or duplicated semantic parameters fail closed before any bytecode is emitted.
        assertFailsWith<PatchException> {
            patchComposeProcessTextBuilder(processTextBuilder(listOf(builderType, context, "Z", text)))
        }
        assertFailsWith<PatchException> {
            patchComposeProcessTextBuilder(
                processTextBuilder(listOf(builderType, context, "Z", "I", "Z", text, "J")),
            )
        }
    }

    @Test
    fun `gallery viewer save resolver isolates the launched coroutine case and follows its extracted helper`() {
        // inline: 12.48/12.50 arm in invokeSuspend; folded: R8 moved the case to the switch default;
        // extracted: 12.49 private helper; interface: accessor owner is an interface.
        for (variant in listOf("inline", "folded", "extracted", "interface")) {
            val (host, classes) = galleryViewerFixture(variant)
            val site = resolveGalleryViewerSaveSite(
                host, galleryWatermarked, galleryNative, galleryFlag, galleryPost, classes::get,
            )
            val code = site.method.implementation!!.instructions.toList()
            assertEquals(if (variant == "extracted") "save" else "invokeSuspend", site.method.name, variant)
            assertEquals(galleryFlag, ((code[site.hookIndex] as ReferenceInstruction).reference as StringReference).string, variant)
            assertEquals(10, site.urlRegister, variant)
            assertEquals(11, site.mimeRegister, variant)
            assertEquals(1, site.viewModelRegister, variant)
            assertEquals("state", site.postContainerField.name, variant)
            assertEquals("post", site.postAccessor.name, variant)
            assertEquals(variant == "interface", site.postAccessorIsInterface, variant)
        }
    }

    @Test
    fun `gallery viewer save resolver rejects other cases, shared helpers, unguarded URLs and unproven post reads`() {
        // wrongSelector selects the decoy case, which dispatches without the watermark gate.
        val reasons = mapOf(
            "wrongSelector" to "dispatches without the $galleryFlag gate",
            "sharedHelper" to "is shared outside its case",
            "noGuard" to "download branch guarding the URL",
            "viewModelClobbered" to "contextual-post read feeding the watermarked dispatch",
            "postUnrelated" to "contextual-post read feeding the watermarked dispatch",
        )
        for ((variant, reason) in reasons) {
            val (host, classes) = galleryViewerFixture(variant)
            val failure = assertFailsWith<PatchException>(variant) {
                resolveGalleryViewerSaveSite(host, galleryWatermarked, galleryNative, galleryFlag, galleryPost, classes::get)
            }
            assertTrue(failure.message!!.contains(reason), "$variant: ${failure.message}")
        }
    }

    private val galleryFlag = "subscriptions_watermarked_video_download_enabled"
    private val galleryPost = "Lfixture/models/ContextualPost;"
    private val galleryWatermarked = ImmutableMethodReference(
        "Lfixture/download/Manager;", "dispatch",
        listOf("Ljava/lang/String;", "Ljava/lang/String;", "Lfixture/download/Payload;", "Lfixture/download/Callback;"), "V",
    )
    private val galleryNative = ImmutableMethodReference(
        "Lfixture/network/Net;", "download", listOf("Ljava/lang/String;", "Ljava/lang/String;"), "V",
    )

    private fun galleryViewerFixture(variant: String): Pair<Method, Map<String, ImmutableClassDef>> {
        val merged = "Lfixture/coroutines/Merged;"
        val offline = "Lfixture/coroutines/Offline;"
        val viewModel = "Lfixture/viewer/ViewModel;"
        val state = "Lfixture/viewer/State;"
        val suspendLambda = "Lkotlin/coroutines/jvm/internal/SuspendLambda;"
        val objectType = "Ljava/lang/Object;"
        val continuation = "Lkotlin/coroutines/Continuation;"
        val selector = 2
        fun MethodImplementationBuilder.add(instruction: String) = addInstruction(instruction.toInstruction())
        fun method(
            owner: String, name: String, parameters: List<String>, returnType: String, registers: Int,
            flags: Int = AccessFlags.PUBLIC.value, body: MethodImplementationBuilder.() -> Unit,
        ) = ImmutableMethod(
            owner, name, parameters.map { ImmutableMethodParameter(it, emptySet(), null) }, returnType, flags,
            emptySet(), emptySet(), MethodImplementationBuilder(registers).apply(body).methodImplementation,
        )
        fun field(owner: String, name: String, type: String, final: Boolean = false) = ImmutableField(
            owner, name, type, AccessFlags.PUBLIC.value or (if (final) AccessFlags.FINAL.value else 0), null, emptySet(), emptySet(),
        )

        // Registers: p0 = v14, p1 = v15; v6 holds Unit from the method entry.
        fun MethodImplementationBuilder.saveArm() {
            add("iget-object v1, v14, $merged->v:$objectType")
            add("check-cast v1, $viewModel")
            add("iget-object v2, v1, $viewModel->downloader:Lfixture/download/Manager;")
            add("const/4 v4, 0x0")
            add("invoke-static {v15}, Lfixture/media/Urls;->url(Ljava/lang/Object;)Ljava/lang/String;")
            add("move-result-object v10")
            add("invoke-static {v10}, Lfixture/media/Urls;->mime(Ljava/lang/String;)Ljava/lang/String;")
            add("move-result-object v11")
            if (variant != "noGuard") {
                addInstruction(BuilderInstruction21t(Opcode.IF_NEZ, 10, getLabel("download")))
                add("return-object v6")
            }
            addLabel("download")
            add("const-string v3, \"$galleryFlag\"")
            add("invoke-static {v3}, Lfixture/Flags;->get(Ljava/lang/String;)Z")
            add("move-result v3")
            addInstruction(BuilderInstruction21t(Opcode.IF_EQZ, 3, getLabel("native")))
            if (variant == "viewModelClobbered") add("iget-object v1, v14, $merged->w:$objectType")
            add("iget-object v0, v1, $viewModel->state:$state")
            val invoke = if (variant == "interface") "invoke-interface" else "invoke-virtual"
            add("$invoke {v0}, $state->post()$galleryPost")
            add("move-result-object v0")
            if (variant == "postUnrelated") {
                add("invoke-static {v0}, Lfixture/Log;->post($galleryPost)V")
                add("invoke-static {v2}, Lfixture/download/Payloads;->empty(Lfixture/download/Manager;)Lfixture/download/Payload;")
            } else {
                add("invoke-static {v2, v0}, Lfixture/download/Payloads;->of(Lfixture/download/Manager;$galleryPost)Lfixture/download/Payload;")
            }
            add("move-result-object v0")
            add("invoke-virtual {v2, v10, v11, v0, v4}, $galleryWatermarked")
            add("return-object v6")
            addLabel("native")
            add("invoke-static {v10, v11}, $galleryNative")
            add("return-object v6")
        }
        fun MethodImplementationBuilder.decoyArm() {
            add("const-string v10, \"https://decoy\"")
            add("invoke-static {v10, v10}, $galleryNative")
            if (variant == "sharedHelper") add("invoke-direct {v14, v15}, $merged->save(Ljava/lang/Object;)Ljava/lang/Object;")
            add("return-object v6")
        }
        fun MethodImplementationBuilder.selectedArm() {
            if (variant == "extracted" || variant == "sharedHelper") {
                add("invoke-direct {v14, v15}, $merged->save(Ljava/lang/Object;)Ljava/lang/Object;")
                add("move-result-object v0")
                add("return-object v0")
            } else {
                saveArm()
            }
        }

        val invokeSuspend = method(merged, "invokeSuspend", listOf(objectType), objectType, 16, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value) {
            add("sget-object v6, Lkotlin/Unit;->a:Lkotlin/Unit;")
            add("iget-byte v9, v14, $merged->t:B")
            addInstruction(BuilderInstruction31t(Opcode.PACKED_SWITCH, 9, getLabel("payload")))
            if (variant == "folded") selectedArm() else add("return-object v6")
            addLabel("decoy")
            decoyArm()
            addLabel("selected")
            if (variant == "folded") add("return-object v6") else selectedArm()
            addLabel("payload")
            // folded: the payload ends before the selector, so the fall-through arm is the save case.
            val firstKey = if (variant == "folded") selector - 2 else selector - 1
            addInstruction(BuilderPackedSwitchPayload(firstKey, listOf(getLabel("decoy"), getLabel("selected"))))
        }
        val helper = method(merged, "save", listOf(objectType), objectType, 16, AccessFlags.PRIVATE.value or AccessFlags.FINAL.value) {
            add("sget-object v6, Lkotlin/Unit;->a:Lkotlin/Unit;")
            saveArm()
        }
        val mergedInit = method(
            merged, "<init>", listOf(objectType, objectType, continuation, "B"), "V", 5,
            AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
        ) {
            add("iput-byte v4, v0, $merged->t:B")
            add("iput-object v1, v0, $merged->v:$objectType")
            add("iput-object v2, v0, $merged->w:$objectType")
            add("return-void")
        }
        val mergedClass = ImmutableClassDef(
            merged, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, suspendLambda, null, null, emptySet(),
            listOf(field(merged, "t", "B", final = true), field(merged, "v", objectType), field(merged, "w", objectType, final = true)),
            listOfNotNull(mergedInit, invokeSuspend, helper.takeIf { variant == "extracted" || variant == "sharedHelper" }),
        )

        val offlineInit = method(
            offline, "<init>", listOf(objectType, objectType, objectType, continuation, "B"), "V", 6,
            AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
        ) {
            add("iput-byte v5, v0, $offline->t:B")
            add("return-void")
        }
        val offlineInvoke = method(offline, "invokeSuspend", listOf(objectType), objectType, 4) {
            add("sget-object v0, Lkotlin/Unit;->a:Lkotlin/Unit;")
            add("iget-byte v1, v2, $offline->t:B")
            addInstruction(BuilderInstruction31t(Opcode.PACKED_SWITCH, 1, getLabel("payload")))
            add("return-object v0")
            addLabel("offline")
            add("invoke-static {v3}, Lfixture/Offline;->save(Ljava/lang/Object;)V")
            add("return-object v0")
            addLabel("payload")
            addInstruction(BuilderPackedSwitchPayload(0x11, listOf(getLabel("offline"))))
        }
        val offlineClass = ImmutableClassDef(
            offline, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, suspendLambda, null, null, emptySet(),
            listOf(field(offline, "t", "B", final = true)), listOf(offlineInit, offlineInvoke),
        )
        val stateClass = ImmutableClassDef(
            state,
            if (variant == "interface") AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value
            else AccessFlags.PUBLIC.value,
            objectType, null, null, emptySet(), emptyList(), emptyList(),
        )

        val host = method("Lfixture/viewer/Host;", "save", listOf("Lfixture/Media;"), "V", 8) {
            add("new-instance v0, $offline")
            add("move-object v1, v6")
            add("move-object v2, v7")
            add("move-object v3, v7")
            add("const/4 v4, 0x0")
            add("const/16 v5, 0x11")
            add("invoke-direct/range {v0 .. v5}, $offline-><init>($objectType$objectType$objectType${continuation}B)V")
            add("const/4 v3, 0x0")
            add("new-instance v0, $merged")
            add("const/4 v4, ${if (variant == "wrongSelector") selector - 1 else selector}")
            add("invoke-direct {v0, v6, v7, v3, v4}, $merged-><init>($objectType$objectType${continuation}B)V")
            add("return-void")
        }
        return host to listOf(mergedClass, offlineClass, stateClass).associateBy { it.type }
    }

    private fun lint(source: String): List<ResolverLinter.Finding> =
        ResolverLinter.lintSource("Fixture.kt", source)
}
