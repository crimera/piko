/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.explore

import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.declaredParameterRegister
import app.crimera.patches.common.destinationRegisterOrNull
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.models.patchInstanceOfBridge
import app.crimera.patches.newx.models.replaceBridge
import app.crimera.patches.newx.models.requireSingleInstanceField
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.Groups
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXPLORE_PAGE_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.group
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.singleChoice
import app.crimera.patches.settings.toggle
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.checkCast
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction22b
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val EXPLORE_SCOPE = "Lcom/x/explore/"
/** X's tabbed page, which Explore shares with other screens. */
private const val TABBED_PAGE_SCOPE = "Lcom/x/urp/"
private const val TAB_REPOSITORY_SCOPE = "Lcom/x/repositories/urp/"
private const val TABS_BAR_SCOPE = "Lcom/x/ui/common/tabs/"
private const val PAGES_SCOPE = "Lcom/arkivanov/decompose/router/pages/"
private const val PAGER_SCOPE = "Landroidx/compose/foundation/pager/"
private const val COMPOSE_RUNTIME_SCOPE = "Landroidx/compose/runtime/"
private const val PADDING_SCOPE = "Landroidx/compose/foundation/layout/"

private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val FUNCTION1_DESCRIPTOR = "Lkotlin/jvm/functions/Function1;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"

/** Most instructions between creating a function reference and naming its target. */
private const val NEW_REFERENCE_DISTANCE = 10

private val STATIC_INVOKES = listOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)

/** The Explore component, which creates its tabbed page from a repository that loads the tabs. */
private object ExploreComponentFingerprint : Fingerprint(
    definingClass = EXPLORE_SCOPE,
    name = "<init>",
    returnType = "V",
    filters = listOf(methodCall(returnType = TABBED_PAGE_SCOPE, opcodes = STATIC_INVOKES)),
)

/**
 * Builds the pages from the loaded tabs, starting on the tab whose id is in the tabbed page. The page
 * can have other strings, so the id is the one that is read here.
 */
private class InitialPagesFingerprint(tabbedPageType: String) : Fingerprint(
    filters =
        listOf(
            fieldAccess(definingClass = tabbedPageType, type = STRING_DESCRIPTOR, opcode = Opcode.IGET_OBJECT),
            opcode(Opcode.NEW_INSTANCE),
            methodCall(
                definingClass = PAGES_SCOPE,
                name = "<init>",
                parameters = listOf(LIST_DESCRIPTOR, "I"),
                location = MatchAfterImmediately(),
            ),
        ),
)

/** The page's own tabs bar. X may move the shared bar that it draws, so match on the parameters. */
private object TabsBarFingerprint : Fingerprint(
    definingClass = TABBED_PAGE_SCOPE,
    returnType = "V",
    custom = { method, _ ->
        method.isStatic() && method.pagesParameterIndex() != null &&
            method.parameterTypes.any { it.startsWith(PAGER_SCOPE) }
    },
)

/** Draws the selected page below a fixed padding that leaves room for the tabs bar. */
private object PageContentFingerprint : Fingerprint(
    definingClass = TABBED_PAGE_SCOPE,
    returnType = "V",
    filters =
        listOf(
            fieldAccess(definingClass = TABBED_PAGE_SCOPE, type = PADDING_SCOPE, opcode = Opcode.SGET_OBJECT),
        ),
    custom = { method, _ -> method.isStatic() && method.pagesParameterIndex() != null },
)

/** The shared screen: takes the component and reads its current pages. */
private class TabbedScreenFingerprint(
    componentInterfaces: List<String>,
    pagesType: String,
) : Fingerprint(
        definingClass = TABBED_PAGE_SCOPE,
        returnType = "V",
        filters = listOf(checkCast(pagesType)),
        custom = { method, _ ->
            method.isStatic() && method.parameterTypes.firstOrNull()?.toString() in componentInterfaces
        },
    )

/** The event for a tap on Explore's search bar. */
private object OpenSearchEventFingerprint : Fingerprint(
    definingClass = EXPLORE_SCOPE,
    name = "toString",
    returnType = STRING_DESCRIPTOR,
    filters = listOf(string("OpenSearchQuery")),
)

/** The navigation bar, which refers to its click handler through a Kotlin function reference. */
private object NavigationBarFingerprint : Fingerprint(
    definingClass = "Lcom/x/main/",
    filters =
        listOf(
            opcode(Opcode.NEW_INSTANCE),
            string("onTabClicked", location = MatchAfterWithin(NEW_REFERENCE_DISTANCE)),
            string(
                "onTabClicked(Lcom/x/navigation/MainLandingArgs\$TabType;Lkotlin/jvm/functions/Function0;)V",
                location = MatchAfterWithin(NEW_REFERENCE_DISTANCE),
            ),
        ),
)

/** The function reference's call to the click handler. X merges unrelated references into one class. */
private class NavigationTabClickFingerprint(referenceType: String) : Fingerprint(
    definingClass = referenceType,
    name = "invoke",
    filters =
        listOf(
            methodCall(
                definingClass = "Lcom/x/main/",
                parameters = listOf("Lcom/x/navigation/", "Lkotlin/jvm/functions/Function0;"),
                returnType = "V",
            ),
        ),
)

/** Compose's `mutableStateOf(value)`. */
private object MutableStateFactoryFingerprint : Fingerprint(
    definingClass = COMPOSE_RUNTIME_SCOPE,
    parameters = listOf(OBJECT_DESCRIPTOR),
    returnType = COMPOSE_RUNTIME_SCOPE,
    custom = { method, _ ->
        method.isStatic() &&
            classDefByOrNull(method.returnType)?.methods?.any {
                it.name == "setValue" && it.parameterTypes.singleOrNull()?.toString() == OBJECT_DESCRIPTOR
            } == true
    },
)

private class TabsBarPaddingFingerprint(padding: FieldReference) : Fingerprint(
    definingClass = TABBED_PAGE_SCOPE,
    filters = listOf(fieldAccess(padding, Opcode.SGET_OBJECT)),
)

@Suppress("unused")
val newXCustomizeExplorePagePatch =
    patch(
        name = "NewX: Customize Explore page",
        description = "Lets you choose the tab that search (Explore) opens on, or a blank page, hide its tabs bar, " +
            "and start a search from the navigation bar.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(newXExtensionPatch)

        newXSettings {
            category(Categories.TIMELINE) {
                group(Groups.EXPLORE) {
                    singleChoice(
                        id = "newx.explore.default_tab",
                        strings =
                            settingStrings(
                                "piko_newx_explore_default_tab_title",
                                summary = "piko_newx_explore_default_tab_summary",
                            ),
                        order = 100,
                        defaultValue = "default",
                        rebootApp = true,
                        options =
                            listOf(
                                choice("default", "piko_newx_explore_default_tab_stock"),
                                choice("for_you", "piko_newx_explore_default_tab_for_you"),
                                choice("trending", "piko_newx_explore_default_tab_trending"),
                                choice("news", "piko_newx_explore_default_tab_news"),
                                choice("sports", "piko_newx_explore_default_tab_sports"),
                                choice("entertainment", "piko_newx_explore_default_tab_entertainment"),
                                choice("blank", "piko_newx_explore_default_tab_blank"),
                            ),
                    )
                    toggle(
                        id = "newx.explore.hide_tabs_bar",
                        strings =
                            settingStrings(
                                "piko_newx_explore_hide_tabs_bar_title",
                                summary = "piko_newx_explore_hide_tabs_bar_summary",
                            ),
                        order = 200,
                        defaultValue = false,
                        rebootApp = true,
                    )
                    toggle(
                        id = "newx.explore.open_search_from_navigation_bar",
                        strings =
                            settingStrings(
                                "piko_newx_explore_open_search_title",
                                summary = "piko_newx_explore_open_search_summary",
                            ),
                        order = 300,
                        defaultValue = false,
                    )
                }
            }
        }

        execute {
            val exploreComponent = matchOne("NewX Explore component", ExploreComponentFingerprint)
            val createTabbedPage = exploreComponent.instructionMatches.single()
            val createReference =
                createTabbedPage.instruction.getReference<MethodReference>()
                    ?: throw PatchException("NewX Explore tabbed page factory has no method reference")
            val createParameters = createReference.parameterTypes.map(CharSequence::toString)
            if (createParameters.any { it == "J" || it == "D" }) {
                throw PatchException("NewX Explore tabbed page factory takes a wide argument: $createReference")
            }
            val repositoryIndex =
                requireExactlyOne(
                    "NewX Explore tab repository argument",
                    createParameters.indices.filter { createParameters[it].startsWith(TAB_REPOSITORY_SCOPE) },
                )

            // Which tab opens first.
            val tabbedPage = classDefBy(createReference.returnType)
            val repositoryField =
                tabbedPage.requireSingleInstanceField(createParameters[repositoryIndex], "Explore tab repository")
            hookInitialTab(repositoryField, tabbedPage.type)

            // The tab loader can run inside the factory, so the repository has to be known before it.
            // The component itself can only be passed on once its super constructor has run.
            exploreComponent.method.requireInitializedBefore(createTabbedPage.index)
            exploreComponent.method.insertHook(createTabbedPage.index, relocateBranchTargets = true) {
                invokeStatic(
                    explorePageMethod("registerComponent($OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR)V"),
                    exploreComponent.method.p0Register,
                    createTabbedPage.instruction.registersUsed[repositoryIndex],
                )
            }

            val onEvent =
                requireExactlyOne(
                    "NewX Explore event handler",
                    mutableClassDefBy(exploreComponent.originalClassDef.type).methods.filter { method ->
                        !method.isStatic() && method.returnType == "V" &&
                            method.parameterTypes.singleOrNull()?.startsWith(TABBED_PAGE_SCOPE) == true
                    },
                )
            onEvent.insertHook(index = 0) {
                invokeStatic(
                    explorePageMethod("onExploreEvent($OBJECT_DESCRIPTOR)V"),
                    declaredParameterRegister(onEvent, 0),
                )
            }

            hookNavigationBar(exploreComponent.originalClassDef)

            // The tabs bar and the page below it.
            val tabsBar = matchOne("NewX tabbed page tabs bar", TabsBarFingerprint).method
            val content = matchOne("NewX tabbed page content", PageContentFingerprint)
            val pagesType = tabsBar.parameterTypes[tabsBar.requirePagesParameterIndex()].toString()
            val padding =
                content.instructionMatches.single().instruction.getReference<FieldReference>()
                    ?: throw PatchException("NewX tabs bar padding has no field reference")

            val componentInterfaces =
                exploreComponent.originalClassDef.interfaces.filter { it.startsWith(TABBED_PAGE_SCOPE) }
            val screen =
                matchOne("NewX tabbed page screen", TabbedScreenFingerprint(componentInterfaces, pagesType))
            hookScreen(screen.method, screen.instructionMatches.single().index)
            hookTabsBarPadding(padding, pagesType)
            hookSelectedTabClick(tabsBar)
            returnEarlyIf("hideTabsBar", tabsBar)
            returnEarlyIf("isBlank", content.method)

            val createState = matchOne("NewX Compose state factory", MutableStateFactoryFingerprint).originalMethod
            mutableClassDefBy(EXPLORE_PAGE_DESCRIPTOR).apply {
                patchStateBridges(createState)
                patchInstanceOfBridge("isExploreScreen", exploreComponent.originalClassDef.type)
                replaceBridge("zeroPadding", "", OBJECT_DESCRIPTOR, minLocals = 2) {
                    newInstance(0, padding.type)
                    constInt(1, 0)
                    invokeDirect(methodReference("${padding.type}-><init>(FFFF)V"), 0, 1, 1, 1, 1)
                    returnObject(0)
                }
            }
        }
    }

private fun hookNavigationBar(exploreComponent: ClassDef) {
    val referenceType =
        matchOne("NewX navigation bar", NavigationBarFingerprint)
            .instructionMatches.first().instruction.getReference<TypeReference>()!!.type
    val click = matchOne("NewX navigation bar click", NavigationTabClickFingerprint(referenceType))
    val clickCall = click.instructionMatches.single()
    val handler = clickCall.instruction.getReference<MethodReference>()!!
    val tabType = handler.parameterTypes[0].toString()
    val (navigation, tab) = clickCall.instruction.registersUsed

    click.method.insertHook(clickCall.index, relocateBranchTargets = true) {
        invokeStatic(
            explorePageMethod("onNavigationTabClicked($OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR)V"),
            navigation,
            tab,
        )
    }

    val navigationClass = classDefBy(handler.definingClass)
    val selectedTab =
        requireExactlyOne(
            "NewX selected navigation bar tab",
            navigationClass.methods.filter {
                !it.isStatic() && it.parameterTypes.isEmpty() && it.returnType == tabType
            },
        )

    val searchEvent = matchOne("NewX open search event", OpenSearchEventFingerprint).originalClassDef
    val searchEventInstance =
        requireExactlyOne(
            "NewX open search event instance",
            searchEvent.fields.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.type == searchEvent.type },
        )
    val searchEventTypes = searchEvent.interfaces + searchEvent.type + listOfNotNull(searchEvent.superclass)
    val eventHandler =
        requireExactlyOne(
            "NewX Explore top bar event handler",
            exploreComponent.methods.filter { method ->
                val parameter = method.parameterTypes.singleOrNull()?.toString()
                !method.isStatic() && method.returnType == "V" &&
                    parameter?.startsWith(EXPLORE_SCOPE) == true && parameter in searchEventTypes
            },
        )

    mutableClassDefBy(EXPLORE_PAGE_DESCRIPTOR).apply {
        replaceBridge("selectedTab", OBJECT_DESCRIPTOR, OBJECT_DESCRIPTOR) { bridge ->
            val register = bridge.p0Register
            checkCast(register, navigationClass.type)
            invoke(navigationClass.instanceInvoke(), selectedTab, listOf(register))
            moveResult(register, tabType)
            returnObject(register)
        }
        replaceBridge("openSearch", OBJECT_DESCRIPTOR, "V", minLocals = 1) { bridge ->
            val component = bridge.p0Register
            checkCast(component, exploreComponent.type)
            sget(0, searchEventInstance)
            invokeVirtual(eventHandler, component, 0)
            returnVoid()
        }
    }
}

/**
 * X can create the new pages in more than one place, and by then it may have reused the registers
 * with the tabbed page and its current pages. So the hook looks at those first, and only corrects
 * the selected index where the new pages are created.
 */
private fun hookInitialTab(
    repositoryField: FieldReference,
    tabbedPageType: String,
) {
    val match = matchOne("NewX tabbed page initial pages", InitialPagesFingerprint(tabbedPageType))
    val method = match.method
    val (initialTabRead, newPages) = match.instructionMatches
    val pagesType = newPages.instruction.getReference<TypeReference>()!!.type
    val tabbedPageRegister = initialTabRead.instruction.registersUsed[1]
    val instructions = method.instructions.toList()

    // The update runs on the current pages, which arrive as an untyped argument.
    fun isPagesCast(index: Int) =
        instructions[index].opcode == Opcode.CHECK_CAST &&
            instructions[index].getReference<TypeReference>()?.type == pagesType
    val currentPagesIndex =
        (0 until initialTabRead.index).lastOrNull(::isPagesCast)
            ?: throw PatchException("NewX current pages not found in $method")
    val currentPagesRegister = (instructions[currentPagesIndex] as OneRegisterInstruction).registerA

    // The tabbed page has to be in its register already when the current pages are.
    val tabbedPageWrite =
        (0 until currentPagesIndex).lastOrNull {
            instructions[it].destinationRegisterOrNull() == tabbedPageRegister
        }?.let(instructions::get)
    val writtenType =
        when (tabbedPageWrite?.opcode) {
            Opcode.CHECK_CAST -> tabbedPageWrite.getReference<TypeReference>()?.type
            Opcode.IGET_OBJECT -> tabbedPageWrite.getReference<FieldReference>()?.type
            else -> null
        }
    if (writtenType != tabbedPageType) {
        throw PatchException("NewX tabbed page is not in v$tabbedPageRegister at index $currentPagesIndex in $method")
    }
    method.requireNotWritten(tabbedPageRegister, currentPagesIndex until initialTabRead.index)

    // X merges unrelated functions into one method, so stop where another one starts on its pages.
    val end = (currentPagesIndex + 1 until instructions.size).firstOrNull(::isPagesCast) ?: instructions.size
    val newPagesIndices =
        (currentPagesIndex + 1 until end - 1).filter { index ->
            instructions[index].opcode == Opcode.NEW_INSTANCE &&
                instructions[index].getReference<TypeReference>()?.type == pagesType
        }

    newPagesIndices.asReversed().forEach { index ->
        val constructor = instructions[index + 1]
        val reference = constructor.getReference<MethodReference>()
        if (reference?.name != "<init>" || reference.parameterTypes.map(CharSequence::toString) != listOf(LIST_DESCRIPTOR, "I")) {
            throw PatchException("NewX new pages at index $index are not created from a list and an index in $method")
        }
        val (_, tabs, selected) = constructor.registersUsed
        method.insertHook(index, relocateBranchTargets = true) {
            invokeStatic(explorePageMethod("initialTab(${LIST_DESCRIPTOR}I)I"), tabs, selected)
            moveResult(selected, "I")
        }
    }

    method.insertHook(currentPagesIndex + 1, relocateBranchTargets = false) {
        val repository = scratchRegister()
        iget(repository, tabbedPageRegister, repositoryField)
        invokeStatic(
            explorePageMethod("onTabsUpdate($OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR)V"),
            repository,
            currentPagesRegister,
        )
    }
}

private fun hookScreen(
    method: MutableMethod,
    pagesCastIndex: Int,
) {
    val screen = declaredParameterRegister(method, 0)
    method.requireNotWritten(screen, 0 until pagesCastIndex)
    val pages = method.instructions[pagesCastIndex].registersUsed.single()

    method.insertHook(pagesCastIndex + 1, relocateBranchTargets = false) {
        invokeStatic(explorePageMethod("registerPages($OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR)V"), screen, pages)
    }
}

/** The room for the tabs bar is a constant instead of its measured height, so remove it separately. */
private fun hookTabsBarPadding(
    padding: FieldReference,
    pagesType: String,
) {
    TabsBarPaddingFingerprint(padding).scopedMatchAll().forEach { match ->
        val method = match.method
        val pagesParameter = method.pagesParameterIndex()
        val pagesField =
            if (pagesParameter == null) {
                match.originalClassDef.requireSingleInstanceField(pagesType, "tabbed page pages")
            } else {
                null
            }
        val reads =
            method.instructions.withIndex().filter { (_, instruction) ->
                instruction.opcode == Opcode.SGET_OBJECT &&
                    instruction.getReference<FieldReference>()?.toString() == padding.toString()
            }

        reads.asReversed().forEach { (readIndex, read) ->
            val paddingRegister = (read as OneRegisterInstruction).registerA
            val source = pagesParameter?.let { declaredParameterRegister(method, it) } ?: method.p0Register
            method.requireNotWritten(source, 0 until readIndex)

            method.insertHook(readIndex + 1, relocateBranchTargets = false) {
                val pages =
                    if (pagesField == null) {
                        source
                    } else {
                        scratchRegister().also { scratch ->
                            move(scratch, source, OBJECT_DESCRIPTOR)
                            iget(scratch, scratch, pagesField)
                        }
                    }
                invokeStatic(
                    explorePageMethod("tabsBarPadding($OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR)$OBJECT_DESCRIPTOR"),
                    pages,
                    paddingRegister,
                )
                moveResult(paddingRegister, OBJECT_DESCRIPTOR)
                checkCast(paddingRegister, padding.type)
            }
        }
    }
}

/**
 * X ignores a tap on the tab that is already selected, but on a blank page that tap has to open the
 * tab. The bar has a callback for it that Explore leaves at its default, so pass the select callback.
 */
private fun hookSelectedTabClick(tabsBar: MutableMethod) {
    val call =
        requireExactlyOne(
            "NewX tabs bar call with a pager",
            tabsBar.instructions.withIndex().filter { (_, instruction) ->
                val reference = instruction.getReference<MethodReference>()
                // The bar's class can change, but its style parameter stays in the tabs package.
                instruction.opcode in STATIC_INVOKES &&
                    reference?.parameterTypes?.any { it.startsWith(TABS_BAR_SCOPE) } == true &&
                    reference.parameterTypes.any { it.startsWith(PAGER_SCOPE) }
            },
        )
    val parameters =
        call.value.getReference<MethodReference>()!!.parameterTypes.map(CharSequence::toString)
    val callbacks = parameters.indices.filter { parameters[it] == FUNCTION1_DESCRIPTOR }
    if (callbacks.size < 2 || parameters.last() != "I") {
        throw PatchException("NewX tabs bar call has an unexpected shape: $parameters")
    }
    val (selectParameter, reselectParameter) = callbacks
    // Compose numbers the bits of the default mask, the last argument, by parameter.
    val defaultBit = 1 shl reselectParameter
    if (defaultBit > Byte.MAX_VALUE) {
        throw PatchException("NewX selected tab callback is parameter $reselectParameter: $parameters")
    }

    fun registerOf(parameter: Int) =
        call.value.registersUsed[parameters.take(parameter).sumOf { type -> if (type == "J" || type == "D") 2 else 1 }]
    val select = registerOf(selectParameter)
    val reselect = registerOf(reselectParameter)
    val defaultMask = registerOf(parameters.lastIndex)
    val pages = declaredParameterRegister(tabsBar, tabsBar.requirePagesParameterIndex())
    tabsBar.requireNotWritten(pages, 0 until call.index)

    tabsBar.insertHook(call.index, relocateBranchTargets = true) {
        invokeStatic(explorePageMethod("isBlank($OBJECT_DESCRIPTOR)Z"), pages)
        moveResult(reselect, "Z")
        ifEqz(reselect, Target.Local("stock"))
        move(reselect, select, FUNCTION1_DESCRIPTOR)
        add(BuilderInstruction22b(Opcode.AND_INT_LIT8, defaultMask, defaultMask, defaultBit.inv()))
        goto(Target.Original)
        label("stock")
        constInt(reselect, 0)
    }
}

private fun MutableClass.patchStateBridges(createState: Method) {
    val stateType = createState.returnType
    val invokeState = classDefBy(stateType).instanceInvoke()

    replaceBridge("createState", OBJECT_DESCRIPTOR, OBJECT_DESCRIPTOR) { bridge ->
        val value = bridge.p0Register
        invokeStatic(createState, value)
        moveResult(value, stateType)
        returnObject(value)
    }
    replaceBridge("readState", OBJECT_DESCRIPTOR, OBJECT_DESCRIPTOR) { bridge ->
        val state = bridge.p0Register
        checkCast(state, stateType)
        invoke(invokeState, methodReference("$stateType->getValue()$OBJECT_DESCRIPTOR"), listOf(state))
        moveResult(state, OBJECT_DESCRIPTOR)
        returnObject(state)
    }
    replaceBridge("writeState", OBJECT_DESCRIPTOR + OBJECT_DESCRIPTOR, "V") { bridge ->
        val state = bridge.p0Register
        checkCast(state, stateType)
        invoke(invokeState, methodReference("$stateType->setValue($OBJECT_DESCRIPTOR)V"), listOf(state, state + 1))
        returnVoid()
    }
}

private fun returnEarlyIf(
    condition: String,
    method: MutableMethod,
) {
    val pages = declaredParameterRegister(method, method.requirePagesParameterIndex())
    method.insertHook(index = 0, relocateBranchTargets = false) {
        val enabled = scratchRegister(RegisterLimit.BYTE)
        invokeStatic(explorePageMethod("$condition($OBJECT_DESCRIPTOR)Z"), pages)
        moveResult(enabled, "Z")
        ifEqz(enabled, Target.Original)
        returnVoid()
    }
}

private fun matchOne(
    label: String,
    fingerprint: Fingerprint,
) = requireExactlyOne(label, fingerprint.scopedMatchAll()) { it.originalMethod.toString() }

private fun explorePageMethod(signature: String) = methodReference("$EXPLORE_PAGE_DESCRIPTOR->$signature")

private fun ClassDef.instanceInvoke() =
    if (AccessFlags.INTERFACE.isSet(accessFlags)) Opcode.INVOKE_INTERFACE else Opcode.INVOKE_VIRTUAL

private fun MutableMethod.requireInitializedBefore(index: Int) {
    val superConstructor =
        instructions.indexOfFirst {
            it.opcode == Opcode.INVOKE_DIRECT &&
                it.getReference<MethodReference>()?.name == "<init>" &&
                it.registersUsed.firstOrNull() == p0Register
        }
    if (superConstructor !in 0 until index) {
        throw PatchException("NewX super constructor call not found before index $index in $this")
    }
}

private fun Method.isStatic() = AccessFlags.STATIC.isSet(accessFlags)

private fun Method.pagesParameterIndex(): Int? =
    parameterTypes.indices.singleOrNull { parameterTypes[it].startsWith(PAGES_SCOPE) }

private fun Method.requirePagesParameterIndex(): Int =
    pagesParameterIndex() ?: throw PatchException("NewX pages parameter not found in $this")

private fun Method.requireNotWritten(
    register: Int,
    range: IntRange,
) {
    val instructions = implementation?.instructions?.toList().orEmpty()
    range.firstOrNull { instructions[it].destinationRegisterOrNull() == register }?.let { index ->
        throw PatchException("NewX register v$register is reused at index $index in $this")
    }
}
