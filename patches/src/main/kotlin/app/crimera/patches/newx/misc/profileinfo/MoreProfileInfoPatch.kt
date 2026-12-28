/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.profileinfo

import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.models.fieldForOutlinedToStringField
import app.crimera.patches.newx.models.replaceBridge
import app.crimera.patches.newx.models.requireSingle
import app.crimera.patches.newx.models.requireSingleInstanceField
import app.crimera.patches.newx.models.toStringModelFingerprint
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.settings.resolveNewXIconField
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.MORE_PROFILE_INFO_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val CHAIN_DESCRIPTOR = "Lokhttp3/Interceptor\$Chain;"

/** The profile as X loaded it. */
private val profileUserFingerprint =
    toStringModelFingerprint("ProfileUser", "id", "screenName", "publishedArticleCount")

/** One icon and text pair in the row that holds the location, the link and the join date. */
private val infoItemFingerprint =
    toStringModelFingerprint(
        "ProfileUserAdditionalInfoItem",
        "leadingIcon",
        "text",
        "trailingIcon",
        "onClickEvent",
    )

/** The event of a tap on the link of a profile. */
private val linkEventFingerprint = toStringModelFingerprint("WebsiteClicked", "url")

/** Leads to the screen of one list. */
private val listScreenFingerprint =
    Fingerprint(
        name = "toString",
        strings = listOf("ListsTimelineArgs(listId="),
    )

/** Signs the requests that X sends to its own API. */
private val authorizationInterceptorFingerprint =
    Fingerprint(
        name = "intercept",
        parameters = listOf(CHAIN_DESCRIPTOR),
        strings = listOf("AuthorizationInterceptor: Skipping non-X domain "),
    )

/** The drawable behind each getter in the extension that returns an icon. */
private val ICON_GETTERS =
    mapOf(
        "likesIcon" to "ic_vector_heart_stroke",
        "listsIcon" to "ic_vector_lists_stroke",
        "articlesIcon" to "ic_vector_article",
        "accountIdIcon" to "ic_vector_person_stroke",
    )

@Suppress("unused")
val newXMoreProfileInfoPatch =
    patch(
        name = "NewX: More information on profile",
        description = "Adds the number of likes, the followed lists, the number of articles and the account ID to " +
                "profile pages.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(newXExtensionPatch)

        newXToggle(
            id = "newx.post_actions_media.more_profile_info",
            category = Categories.POST_ACTIONS_MEDIA,
            strings =
                settingStrings(
                    "piko_newx_more_profile_info_title",
                    summary = "piko_newx_more_profile_info_summary",
                ),
            order = 170,
            defaultValue = true,
        )

        execute {
            val userMatch = profileUserFingerprint.requireSingle("ProfileUser.toString")
            val userType = userMatch.originalClassDef.type
            val itemMatch = infoItemFingerprint.requireSingle("ProfileUserAdditionalInfoItem.toString")
            val itemType = itemMatch.originalClassDef.type

            val extension = mutableClassDefBy(MORE_PROFILE_INFO_DESCRIPTOR)
            extension.implementUserGetters(userMatch.originalMethod)
            extension.implementItemFactory(itemMatch.originalMethod)

            hookInfoItems(extension, userType, itemType)
            hookLinkEvent(extension, itemMatch.originalMethod.fieldForOutlinedToStringField("onClickEvent").type)
            hookSignedRequests()
        }
    }

/** Appends the extra items to the list that the profile header is built from. */
private fun hookInfoItems(
    extension: MutableClass,
    userType: String,
    itemType: String,
) {
    val candidates =
        Fingerprint(
            // Read for the work experience row, right after the info items are put together.
            strings = listOf("x_lite_profile_work_experience_enabled"),
        ).matchAllOrNull().orEmpty().flatMap { match ->
            match.originalMethod.implementation?.instructions?.toList().orEmpty()
                .withIndex()
                .filter { (_, instruction) ->
                    (instruction.opcode == Opcode.FILLED_NEW_ARRAY || instruction.opcode == Opcode.FILLED_NEW_ARRAY_RANGE) &&
                        instruction.getReference<TypeReference>()?.type == "[$itemType"
                }.map { match to it.index }
        }
    val (match, arrayIndex) =
        requireExactlyOne("NewX profile info item array", candidates) { (match, index) ->
            "${match.originalMethod} @ $index"
        }

    val method = match.method
    val instructions = method.instructions.toList()

    // filled-new-array, move-result-object, listOfNotNull, move-result-object
    val listCall = instructions.getOrNull(arrayIndex + 2)?.getReference<MethodReference>()
    val listResult = instructions.getOrNull(arrayIndex + 3)
    if (listCall?.name != "listOfNotNull" ||
        listCall.returnType != LIST_DESCRIPTOR ||
        listResult?.opcode != Opcode.MOVE_RESULT_OBJECT
    ) {
        throw PatchException("NewX profile info items are not collected with listOfNotNull in $method")
    }
    val listRegister = (listResult as OneRegisterInstruction).registerA

    // The items are made from the profile, and the header reads it again right after them. Both
    // reads have to use the same register, or the profile could have moved in between.
    fun userRegisterAt(indices: IntProgression): Int =
        indices.firstNotNullOfOrNull { index ->
            val instruction = instructions[index]
            instruction.getReference<FieldReference>()
                ?.takeIf { it.definingClass == userType && instruction is TwoRegisterInstruction }
                ?.let { (instruction as TwoRegisterInstruction).registerB }
        } ?: throw PatchException("NewX profile is not read around its info items in $method")

    val hookIndex = arrayIndex + 4
    val userRegister = userRegisterAt(hookIndex..instructions.lastIndex)
    if (userRegisterAt(arrayIndex downTo 0) != userRegister || userRegister == listRegister) {
        throw PatchException("NewX profile register changes around its info items in $method")
    }

    method.insertHook(
        index = hookIndex,
        excludedRegisters = listOf(listRegister, userRegister),
        relocateBranchTargets = true,
    ) {
        invokeStatic(
            methodReference(
                "$MORE_PROFILE_INFO_DESCRIPTOR->append($LIST_DESCRIPTOR$OBJECT_DESCRIPTOR)$LIST_DESCRIPTOR",
            ),
            listRegister,
            userRegister,
        )
        moveResult(listRegister, LIST_DESCRIPTOR)
    }

    // The method belongs to the coroutine lambda that builds the whole header. The extension keeps
    // that lambda, so that it can build the header again once the number of likes is known.
    method.insertHook(index = 0) {
        invokeStatic(
            methodReference("$MORE_PROFILE_INFO_DESCRIPTOR->onHeaderBuild($OBJECT_DESCRIPTOR)V"),
            method.p0Register,
        )
    }
    val builderType = method.definingClass
    val invokeSuspend =
        requireExactlyOne(
            "NewX profile header builder invokeSuspend",
            classDefByOrNull(builderType)!!.methods.filter {
                it.name == "invokeSuspend" &&
                    it.returnType == OBJECT_DESCRIPTOR &&
                    AccessFlags.PUBLIC.isSet(it.accessFlags)
            },
        ) { it.toString() }
    extension.replaceBridge(
        name = "rebuildHeader",
        parameters = OBJECT_DESCRIPTOR,
        returnType = "V",
        minLocals = 1,
    ) { bridge ->
        checkCast(bridge.p0Register, builderType)
        // Only checked for a failure, which null is not.
        constInt(0, 0)
        invokeVirtual(invokeSuspend, bridge.p0Register, 0)
        returnVoid()
    }
}

/** Lets the extension handle the taps on its own items before the profile does. */
private fun hookLinkEvent(
    extension: MutableClass,
    eventType: String,
) {
    val linkEventType = linkEventFingerprint.requireSingle("WebsiteClicked.toString").originalClassDef.type
    val constructor =
        requireExactlyOne(
            "NewX profile link event constructor",
            classDefByOrNull(linkEventType)!!.methods.filter { method ->
                method.name == "<init>" && method.parameterTypes.map(CharSequence::toString) == listOf(STRING_DESCRIPTOR)
            },
        ) { it.toString() }
    extension.replaceBridge(
        name = "createLinkEvent",
        parameters = STRING_DESCRIPTOR,
        returnType = OBJECT_DESCRIPTOR,
        minLocals = 1,
    ) { bridge ->
        newInstance(0, linkEventType)
        invokeDirect(constructor, 0, bridge.p0Register)
        returnObject(0)
    }

    val handler =
        Fingerprint(
            returnType = "V",
            parameters = listOf(eventType),
            custom = { method, _ -> !AccessFlags.STATIC.isSet(method.accessFlags) && method.implementation != null },
        ).requireSingle("profile event handler").method
    extension.implementListNavigation(handler)
    handler.insertHook(index = 0) {
        val handled = scratchRegister(RegisterLimit.FOUR_BIT)
        invokeStatic(
            methodReference("$MORE_PROFILE_INFO_DESCRIPTOR->onProfileEvent($OBJECT_DESCRIPTOR$OBJECT_DESCRIPTOR)Z"),
            handler.p0Register,
            handler.p0Register + 1,
        )
        moveResult(handled, "Z")
        ifEqz(handled, Target.Original)
        returnVoid()
    }
}

/** Opens a list with the navigator that [handler], the profile's event handler, opens screens with. */
private fun MutableClass.implementListNavigation(handler: Method) {
    val profileType = handler.definingClass
    val navigate =
        requireExactlyOne(
            "NewX profile navigation call",
            handler.implementation!!.instructions
                .filter { it.opcode == Opcode.INVOKE_INTERFACE || it.opcode == Opcode.INVOKE_INTERFACE_RANGE }
                .mapNotNull { it.getReference<MethodReference>() }
                .filter {
                    it.definingClass.startsWith("Lcom/x/navigation/") &&
                        it.returnType == "V" &&
                        it.parameterTypes.size == 2 &&
                        it.parameterTypes[1].toString() == "Z"
                }.distinct(),
        ) { it.toString() }
    val navigator =
        classDefByOrNull(profileType)!!.requireSingleInstanceField(navigate.definingClass, "profile navigator")
    val listScreenType = listScreenFingerprint.requireSingle("ListsTimelineArgs.toString").originalClassDef.type
    val constructor =
        requireExactlyOne(
            "NewX list screen constructor",
            classDefByOrNull(listScreenType)!!.methods.filter { method ->
                method.name == "<init>" && method.parameterTypes.map(CharSequence::toString) == listOf("J")
            },
        ) { it.toString() }

    replaceBridge(
        name = "openList",
        parameters = "${OBJECT_DESCRIPTOR}J",
        returnType = "V",
        minLocals = 2,
    ) { bridge ->
        val profile = bridge.p0Register
        val listId = profile + 1
        checkCast(profile, profileType)
        iget(profile, profile, navigator)
        newInstance(0, listScreenType)
        invokeDirect(constructor, 0, listId, listId + 1)
        // On top of the profile, like every other screen that is opened from it.
        constInt(1, 0)
        invokeInterface(navigate, profile, 0, 1)
        returnVoid()
    }
}

/** Gives the extension the HTTP client that X makes its signed requests with. */
private fun hookSignedRequests() {
    val interceptor = authorizationInterceptorFingerprint.requireSingle("X request signing").method
    interceptor.insertHook(index = 0) {
        invokeStatic(
            methodReference("$MORE_PROFILE_INFO_DESCRIPTOR->onSignedRequest($CHAIN_DESCRIPTOR)V"),
            interceptor.p0Register + 1,
        )
    }
}

private fun MutableClass.implementUserGetters(userToString: Method) {
    val articleCount = userToString.fieldForOutlinedToStringField("publishedArticleCount")
    if (!articleCount.type.startsWith("Ljava/lang/")) {
        throw PatchException("NewX published article count is not a boxed number: $articleCount")
    }
    val screenName = userToString.fieldForOutlinedToStringField("screenName")
    listOf(
        Triple("articleCount", OBJECT_DESCRIPTOR, articleCount),
        Triple("screenName", STRING_DESCRIPTOR, screenName),
    ).forEach { (getter, returnType, field) ->
        replaceBridge(name = getter, parameters = OBJECT_DESCRIPTOR, returnType = returnType) { bridge ->
            val register = bridge.p0Register
            checkCast(register, field.definingClass)
            iget(register, register, field)
            returnObject(register)
        }
    }

    val idField = userToString.fieldForOutlinedToStringField("id")
    val idValueField =
        (classDefByOrNull(idField.type) ?: throw PatchException("NewX user identifier is not in the APK: $idField"))
            .requireSingleInstanceField("J", "user identifier value")
    replaceBridge(name = "accountId", parameters = OBJECT_DESCRIPTOR, returnType = "J", minLocals = 2) { bridge ->
        val register = bridge.p0Register
        checkCast(register, idField.definingClass)
        iget(register, register, idField)
        iget(0, register, idValueField)
        returnWide(0)
    }
}

private fun MutableClass.implementItemFactory(itemToString: Method) {
    val leadingIcon = itemToString.fieldForOutlinedToStringField("leadingIcon")
    val constructorParameters =
        listOf("leadingIcon", "text", "trailingIcon", "onClickEvent")
            .map { itemToString.fieldForOutlinedToStringField(it).type }
    val itemType = leadingIcon.definingClass
    val constructor =
        requireExactlyOne(
            "NewX profile info item constructor",
            classDefByOrNull(itemType)!!.methods.filter { method ->
                method.name == "<init>" &&
                    AccessFlags.PUBLIC.isSet(method.accessFlags) &&
                    method.parameterTypes.map(CharSequence::toString) == constructorParameters
            },
        ) { it.toString() }

    replaceBridge(
        name = "createItem",
        parameters = "$OBJECT_DESCRIPTOR$STRING_DESCRIPTOR$OBJECT_DESCRIPTOR",
        returnType = OBJECT_DESCRIPTOR,
        minLocals = 2,
    ) { bridge ->
        val icon = bridge.p0Register
        val text = icon + 1
        val clickEvent = icon + 2
        checkCast(icon, leadingIcon.type)
        checkCast(clickEvent, constructorParameters.last())
        newInstance(0, itemType)
        // No trailing icon.
        constInt(1, 0)
        invokeDirect(constructor, 0, icon, text, 1, clickEvent)
        returnObject(0)
    }

    ICON_GETTERS.forEach { (getter, drawable) ->
        val field = resolveNewXIconField(leadingIcon.type, drawable, "profile info $getter")
        replaceBridge(name = getter, parameters = "", returnType = OBJECT_DESCRIPTOR, minLocals = 1) {
            sget(0, field)
            returnObject(0)
        }
    }
}
