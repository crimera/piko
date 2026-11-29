/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.dm

import app.crimera.patches.instagram.misc.settings.ModalActivityOnCreate
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.newInstance
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.util.cloneMutable
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val THREAD_KEY = "Lcom/instagram/model/direct/DirectThreadKey;"
private const val LIST = "Ljava/util/List;"
private const val EXTENSION_CLASS = "$PATCHES_DESCRIPTOR/dm/HiddenChats;"

// Builds and shows the notification of a message push; it gets the account session, a callback and the chat id.
private object MessageNotificationFingerprint : Fingerprint(
    isStatic = false,
    returnType = "V",
    parameters = listOf(
        "L", // Account session
        "Ljava/lang/Runnable;", // Callback
        "Ljava/lang/String;", // Chat id
        "Z",
        "Z"
    ),
    filters = listOf(
        string("build_notification_start"),
        string("after_notification_displayed_start"),
    ),
)

// Sets the unread count on the messages button; its class holds the account session and uses the badging plugin.
private object BadgeSetterFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("L"),
    filters =
        listOf(
            fieldAccess(definingClass = "Lcom/instagram/notifications/badging/plugin/BadgingPluginImpl;"),
            fieldAccess(definingClass = "Lcom/instagram/notifications/badging/plugin/BadgingPluginImpl;"),
        ),
    custom = { _, classDef ->
        classDef.fields.any { it.type == USER_SESSION_CLASS }
    },
)

// The badge object and its state, taken from the badge setter before the two fingerprints below are read.
private var badgeType = ""
private var stateType = ""

// Works the badge state out from a message event, with a list of its own: it makes a state and a badge from it.
private object BadgeEventFingerprint : Fingerprint(
    isStatic = false,
    returnType = "V",
    filters = listOf(
        newInstance(stateType),
        newInstance(badgeType),
    ),
    custom = { method, _ ->
        val parameters = method.parameterTypes
        parameters == listOf("Ljava/lang/String;") ||
            parameters == listOf("Ljava/lang/Long;", "Ljava/lang/String;")
    },
)

// The job that works out the badge state again and posts it to the screen.
private object BadgeJobFingerprint : Fingerprint(
    returnType = "V",
    name = "run",
    parameters = emptyList(),
    filters = listOf(
        methodCall(returnType = stateType, parameters = emptyList()),
        newInstance(badgeType),
        methodCall(name = "post"),
    ),
)

// The job that builds the rows of the inbox from its list of chats; the list is the last one before the screen.
private object RowsJobFingerprint : Fingerprint(
    returnType = "V",
    name = "run",
    parameters = emptyList(),
    filters = listOf(string("DirectThreadRowViewModelFactory.createList")),
)

// Opens the menu of a chat; the other opener of the labels (bulk actions) lives elsewhere and has no such call.
private object MenuOpenFingerprint : Fingerprint(
    classFingerprint = MenuButtonsLabelsFingerprint,
    isStatic = true,
    returnType = "V",
    custom = { method, _ ->
            method.parameters.firstOrNull()?.type == "Landroid/graphics/RectF;" &&
            method.parameters.count { it.type == "Ljava/util/List;" } == 1
    },
)

// Lists the names of the buttons; the class it belongs to also handles their press.
private object MenuButtonsLabelsFingerprint : Fingerprint(
    returnType = "[Ljava/lang/String;",
    filters = listOf(string("[DEBUG] Thread info")),
)

// The badge object holds the count and the state of the unread chats; the state is the field that is not a number or text.
private fun badgeStateType(badgeType: String): String =
    classDefBy(badgeType)
        .fields
        .first { it.type != "I" && it.type != "Ljava/lang/String;" }
        .type

@Suppress("unused")
val hiddenChatsPatch =
    patch(
        name = "Hidden chats",
        description = "Adds an option to the chat menu that moves the chat to a private inbox, opened from Piko settings.",
        default = true,
    ) {
        dependsOn(chatMenuActionPatch)
        compatibleWith(COMPATIBILITY_INSTAGRAM)

        execute {
            val extension = mutableClassDefBy(EXTENSION_CLASS)
            val settingsHost = ModalActivityOnCreate.classDef
            val sessionType = classDefBy(USER_SESSION_CLASS).superclass
            val settingsSession = settingsHost.fields.single { it.type == sessionType }
            extension.methods.single { it.name == "settingsSession" }.addInstructions(
                0,
                """
                check-cast p0, ${settingsHost.type}
                iget-object p0, p0, $settingsSession
                return-object p0
                """.trimIndent(),
            )

            RowsJobFingerprint.method.apply {
                val listCast = instructions.indexOfFirst {
                    it.opcode == Opcode.CHECK_CAST && it.getReference<TypeReference>()?.type == LIST
                }
                if (listCast < 0) throw PatchException("Inbox row list not found")
                val ownerIndex = instructions.indices.first { it > listCast && instructions[it].opcode == Opcode.IGET_OBJECT }
                val ownerField = instructions[ownerIndex].getReference<FieldReference>()!!
                val session = instructions.mapNotNull { it.getReference<FieldReference>() }
                    .distinct().single { it.type == USER_SESSION_CLASS }
                val factory = classDefBy(ownerField.type).fields.single { it.type == session.definingClass }
                val context = classDefBy(factory.type).fields.single { it.type == "Landroid/content/Context;" }
                val list = instructions[listCast].registersUsed.single()
                val owner = instructions[ownerIndex].registersUsed.first()
                val site = ownerIndex + 1
                val task = findFreeRegister(site, listOf(owner, list))
                val user = findFreeRegister(site, listOf(owner, list, task))
                val host = findFreeRegister(site, listOf(owner, list, task, user))
                addInstructions(
                    site,
                    """
                    move-object/from16 v$task, p0
                    iget-object v$user, v$owner, $factory
                    iget-object v$host, v$user, $context
                    iget-object v$user, v$user, $session
                    invoke-static {v$task, v$list, v$user, v$host}, $EXTENSION_CLASS->filterRows(Ljava/lang/Runnable;$LIST${USER_SESSION_CLASS}Landroid/content/Context;)$LIST
                    move-result-object v$list
                    """.trimIndent(),
                )
            }

            val menuSession = MenuButtonsLabelsFingerprint.classDef.fields.single { it.type == USER_SESSION_CLASS }
            MenuOpenFingerprint.method.apply {
                // The method is static; its list is replaced by one with the extra button before anything uses it.
                val list = parameters.indexOfFirst { it.type == "Ljava/util/List;" }
                val menu = parameters.indexOfFirst { it.type == MenuButtonsLabelsFingerprint.classDef.type }
                val key = parameters.indices.single { parameters[it].type == THREAD_KEY }
                // Copy the high parameter registers before reading the menu owner.
                addInstructions(
                    0,
                    """
                    move-object/from16 v0, p$list
                    move-object/from16 v1, p$menu
                    move-object/from16 v2, p$key
                    iget-object v1, v1, $menuSession
                    invoke-static {v0, v1, v2}, $EXTENSION_CLASS->menuOpening($LIST$USER_SESSION_CLASS$THREAD_KEY)$LIST
                    move-result-object v0
                    move-object/from16 p$list, v0
                    """.trimIndent(),
                )
            }

            MessageNotificationFingerprint.method.apply {
                addInstructionsWithLabels(
                    0,
                    """
                    invoke-static/range {p1 .. p3}, $EXTENSION_CLASS->shouldMuteNotification(Ljava/lang/Object;Ljava/lang/Runnable;Ljava/lang/String;)Z
                    move-result v0
                    if-eqz v0, :piko_continue
                    return-void
                    """.trimIndent(),
                    ExternalLabel("piko_continue", instructions.first()),
                )
            }

            BadgeSetterFingerprint.method.apply {
                badgeType = parameters.first().type
                stateType = badgeStateType(badgeType)
                val session = BadgeSetterFingerprint.classDef.fields.single { it.type == USER_SESSION_CLASS }
                val count = classDefBy(badgeType).fields.single { it.type == "I" }
                val first = instructions.first()
                addInstructionsWithLabels(
                    0,
                    """
                    const/4 v0, -0x1
                    if-eqz p1, :piko_count
                    iget v0, p1, $count
                    :piko_count
                    iget-object v1, p0, $session
                    invoke-static {v1, v0}, $EXTENSION_CLASS->onBadge(${USER_SESSION_CLASS}I)Z
                    move-result v0
                    if-eqz v0, :piko_badge
                    return-void
                    """.trimIndent(),
                    ExternalLabel("piko_badge", first),
                )
            }

            val builder = BadgeJobFingerprint.instructionMatches.first().methodReference
            val builderSession = classDefBy(builder.definingClass).fields.single { it.type == USER_SESSION_CLASS }
            mutableClassDefBy(builder.definingClass).methods.single { it == builder }.apply {
                val session = instructions.first { it.getReference<FieldReference>() == builderSession }.registersUsed.first()
                // Filter the store's chat list before Instagram applies its unread-count cap.
                val query = instructions.indices.single { index ->
                    val call = instructions[index].getReference<MethodReference>()
                    instructions[index].opcode == Opcode.INVOKE_VIRTUAL && call?.returnType == LIST &&
                        call.parameterTypes.size == 3 && call.parameterTypes.last() == LIST
                }
                val result = instructions[query + 1]
                if (result.opcode != Opcode.MOVE_RESULT_OBJECT) throw PatchException("Badge thread list result not found")
                val list = result.registersUsed.single()
                val argument = findFreeRegister(query + 2, listOf(list, session))
                addInstructions(
                    query + 2,
                    """
                    move-object/from16 v$argument, v$list
                    invoke-static {v$argument, v$session}, $EXTENSION_CLASS->filterThreads($LIST$USER_SESSION_CLASS)$LIST
                    move-result-object v$list
                    """.trimIndent(),
                )
            }

            BadgeEventFingerprint.method.apply {
                val cast = instructions.indexOfFirst {
                    it.opcode == Opcode.CHECK_CAST && it.getReference<TypeReference>()?.type == LIST
                }
                if (cast < 0) throw PatchException("Chat list of the badge event not found")
                val session = instructions.take(cast).last {
                    it.opcode == Opcode.IGET_OBJECT && it.getReference<FieldReference>()?.type == USER_SESSION_CLASS
                }.registersUsed.first()
                val list = instructions[cast].registersUsed.single()
                addInstructions(
                    cast + 1,
                    """
                    invoke-static {v$list, v$session}, $EXTENSION_CLASS->filterThreads($LIST$USER_SESSION_CLASS)$LIST
                    move-result-object v$list
                    """.trimIndent(),
                )

                val eventInterface = BadgeEventFingerprint.classDef.interfaces.single()
                val (dispatcher, home, notifyHome, manager, updateInbox) = Fingerprint(
                    name = "run",
                    parameters = emptyList(),
                    returnType = "V",
                    filters = listOf(
                        methodCall(opcode = Opcode.INVOKE_STATIC, parameters = listOf(USER_SESSION_CLASS)),
                        fieldAccess(opcode = Opcode.SGET_OBJECT),
                        methodCall(opcode = Opcode.INVOKE_VIRTUAL, parameters = listOf("L"), returnType = "V"),
                        methodCall(opcode = Opcode.INVOKE_VIRTUAL, parameters = emptyList(), returnType = eventInterface),
                        methodCall(definingClass = eventInterface, name = name, parameters = parameterTypes.map { it.toString() }),
                    ),
                ).instructionMatches
                val refreshStub = extension.methods.single { it.name == "refreshBadgeEvent" }
                val refresh = refreshStub.cloneMutable(additionalRegisters = 1)
                extension.methods.remove(refreshStub)
                extension.methods.add(refresh)
                refresh.addInstructions(
                    0,
                    """
                    invoke-static {p0}, ${dispatcher.methodReference}
                    move-result-object p0
                    sget-object v0, ${home.fieldReference}
                    invoke-virtual {p0, v0}, ${notifyHome.methodReference}
                    invoke-virtual {p0}, ${manager.methodReference}
                    move-result-object p0
                    const/4 v0, 0x0
                    invoke-interface {p0, v0, p1}, ${updateInbox.methodReference}
                    """.trimIndent(),
                )

                // The store and inbox use thread models. A received-message badge stores the key in a field.
                val keyField = instructions.mapNotNull { it.getReference<FieldReference>() }.distinct().single { it.type == THREAD_KEY }
                val keyGetter = classDefBy(builder.definingClass).methods.single { it == builder }.implementation!!
                    .instructions.filter { it.opcode == Opcode.INVOKE_INTERFACE }
                    .mapNotNull { it.getReference<MethodReference>() }.distinct()
                    .single { it.returnType == THREAD_KEY && it.parameterTypes.isEmpty() }
                extension.methods.single { it.name == "threadKeyOf" }.apply {
                    val temp = findFreeRegister(0, listOf(implementation!!.registerCount - 1))
                    addInstructionsWithLabels(
                        0,
                        """
                        instance-of v$temp, p0, ${keyGetter.definingClass}
                        if-eqz v$temp, :piko_entry
                        check-cast p0, ${keyGetter.definingClass}
                        invoke-interface {p0}, $keyGetter
                        move-result-object p0
                        return-object p0
                        :piko_entry
                        instance-of v$temp, p0, ${keyField.definingClass}
                        if-eqz v$temp, :piko_unknown
                        check-cast p0, ${keyField.definingClass}
                        iget-object p0, p0, $keyField
                        return-object p0
                        """.trimIndent(),
                        ExternalLabel("piko_unknown", getInstruction(0)),
                    )
                }
            }

            enableSettings("hiddenChats")
        }
    }
