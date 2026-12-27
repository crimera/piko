package app.crimera.patches.newx.misc.postoptions

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.models.resolvedNewXInlineActionModels
import app.crimera.patches.newx.models.newXInlineActionModelResolutionPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.MultiChoiceSettingDefinition
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.injectRead
import app.crimera.patches.newx.settings.newXMultiChoice
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.POST_OPTIONS_FILTER_DESCRIPTOR
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.util.cloneMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val POST_OPTIONS_FILTER_METHOD =
    "$POST_OPTIONS_FILTER_DESCRIPTOR->filter(Ljava/util/List;Ljava/util/Set;)Ljava/util/List;"

private data class PostOptionSpec(
    val id: String,
    val titleResource: String,
    val enumNames: List<String>,
)

// Every hidden ID must resolve to a real PostActionType entry. Aliased entries are
// listed so renames fail closed at patch time instead of silently keeping the row.
private val POST_OPTION_SPECS = listOf(
    PostOptionSpec("CopyLinkToTweet", "piko_newx_post_option_copy_link", listOf("CopyLinkToTweet")),
    PostOptionSpec("ShareViaDM", "piko_newx_post_option_share_via_dm", listOf("ShareViaDM")),
    PostOptionSpec("Share", "piko_newx_post_option_share", listOf("Share", "TwitterShare", "PromotedShareVia")),
    PostOptionSpec("AddToBookmarks", "piko_newx_post_option_bookmark", listOf("AddToBookmarks", "RemoveFromBookmarks")),
    PostOptionSpec("Follow", "piko_newx_post_option_follow", listOf("Follow", "Unfollow")),
    PostOptionSpec("Mute", "piko_newx_post_option_mute", listOf("Mute", "Unmute")),
    PostOptionSpec("Block", "piko_newx_post_option_block", listOf("Block", "Unblock")),
    PostOptionSpec("Report", "piko_newx_post_option_report", listOf("Report", "ReportDsa")),
    PostOptionSpec("IDontLikeThisTweet", "piko_newx_post_option_not_interested", listOf("IDontLikeThisTweet", "SeeFewer", "NotRelevant", "NotCredible", "NotAboutTopic")),
    PostOptionSpec("MuteConversation", "piko_newx_post_option_mute_conversation", listOf("MuteConversation", "UnmuteConversation")),
    PostOptionSpec("Pin", "piko_newx_post_option_pin", listOf("Pin", "Unpin", "PinReply", "UnpinReply")),
    PostOptionSpec("Delete", "piko_newx_post_option_delete", listOf("Delete")),
    PostOptionSpec("Edit", "piko_newx_post_option_edit", listOf("Edit", "EditUnavailable", "EditWithTwitterBlue")),
    PostOptionSpec("Quote", "piko_newx_post_option_quote", listOf("Quote")),
    PostOptionSpec("Retweet", "piko_newx_post_option_repost", listOf("Retweet", "UndoRetweet")),
    PostOptionSpec("Favorite", "piko_newx_post_option_like", listOf("Favorite", "Unfavorite")),
    PostOptionSpec("Dislike", "piko_newx_post_option_dislike", listOf("Dislike", "UndoDislike")),
    PostOptionSpec("ViewPostInteractions", "piko_newx_post_option_view_interactions", listOf("ViewPostInteractions")),
    PostOptionSpec("ViewModeratedTweets", "piko_newx_post_option_view_hidden_replies", listOf("ViewModeratedTweets")),
    PostOptionSpec("ViewTweetAnalytics", "piko_newx_post_option_view_analytics", listOf("ViewTweetAnalytics")),
    PostOptionSpec("ChangeConversationControl", "piko_newx_post_option_change_reply_permission", listOf("ChangeConversationControl")),
    PostOptionSpec("AddRemoveFromList", "piko_newx_post_option_add_to_list", listOf("AddRemoveFromList")),
    PostOptionSpec("RequestCommunityNote", "piko_newx_post_option_community_note", listOf("RequestCommunityNote", "ContributeToBirdwatch")),
    PostOptionSpec("BoostPost", "piko_newx_post_option_boost", listOf("BoostPost", "BoostPostAgain")),
    PostOptionSpec("ToggleHighlight", "piko_newx_post_option_highlight", listOf("ToggleHighlight", "AddHighlight", "RemoveHighlight")),
)

private val HIDDEN_ID_TO_ENUM_NAMES = POST_OPTION_SPECS.associate { it.id to it.enumNames }

@Suppress("unused")
val customizeNewXPostOptionsPatch =
    patch(
        name = "NewX: Customize post menu items",
        description = "Lets you hide selected items from the NewX post menu.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(newXInlineActionModelResolutionPatch)

        val hiddenItems =
            newXMultiChoice(
                id = "newx.content.hidden_post_options",
                category = Categories.POST_ACTIONS_MEDIA,
                strings = settingStrings("piko_newx_post_options_title", summary = "piko_newx_post_options_summary"),
                order = 150,
                defaultValue = emptySet(),
                options = POST_OPTION_SPECS.map { choice(it.id, it.titleResource) },
            )

        execute {
            validateHiddenEnums()
            injectPostOptionsFilter(hiddenItems)
        }
    }

private fun validateHiddenEnums() {
    val postActionType = resolvedNewXInlineActionModels().postActionTypeDescriptor
    val actionClass = classDefByOrNull(postActionType)
        ?: throw PatchException("NewX post action type class was not found: $postActionType")
    val entries = actionClass.fields
        .filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.type == postActionType }
        .map { it.name }
        .toSet()
    val missing = HIDDEN_ID_TO_ENUM_NAMES.values.flatten().filter { it !in entries }
    if (missing.isNotEmpty()) {
        throw PatchException("Missing NewX post-menu actions: ${missing.joinToString()}")
    }
}

private fun injectPostOptionsFilter(hiddenItems: MultiChoiceSettingDefinition) {
    val state = resolvePostOptionsStateConstructor()
    val constructorMatch = state.match
    val stateType = constructorMatch.originalClassDef.type

    val mutableClass = mutableClassDefBy(stateType)
    val method = constructorMatch.method.cloneMutable(additionalRegisters = 2)
    mutableClass.methods.remove(constructorMatch.method)
    mutableClass.methods.add(method)
    val listStoreIndex = postOptionsListStoreIndex(method, state.optionsField)
    // Never assume p-names map to constructor params: cloning and earlier injections
    // can shuffle params into moves, so derive the options register from the store itself.
    val optionsRegister = method.postOptionsListValueRegister(listStoreIndex)
    if (optionsRegister !in 0..15) {
        throw PatchException(
            "NewX post-options list register is not 4-bit: v$optionsRegister",
        )
    }
    val read = try {
        hiddenItems.injectRead(
            method = method,
            index = listStoreIndex,
            excludedRegisters = listOf(optionsRegister),
            registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
        )
    } catch (exception: RuntimeException) {
        throw PatchException(
            "Failed to inject the NewX hidden post-menu setting read: " +
                exception.message,
        )
    }

    method.insertHook(
        index = read.nextIndex,
        // The old plain insertion left incoming labels on the original instruction.
        relocateBranchTargets = false,
    ) {
        // The list register is four-bit checked above and the setting register is four-bit by
        // constraint, so this stays `invoke-static` in format 35c, exactly like the smali it replaces.
        invokeStatic(
            methodReference(POST_OPTIONS_FILTER_METHOD),
            optionsRegister,
            read.register,
        )
        moveResult(optionsRegister, LIST_DESCRIPTOR)
    }
}

private fun MutableMethod.postOptionsListValueRegister(storeIndex: Int): Int {
    val store = instructions.getOrNull(storeIndex)
        ?: throw PatchException("NewX post-options list store has no instruction at $storeIndex")
    if (store.opcode != Opcode.IPUT_OBJECT) {
        throw PatchException("NewX post-options list store is not an iput-object: $store")
    }
    return (store as? TwoRegisterInstruction)?.registerA
        ?: throw PatchException("NewX post-options list store has no value register: $store")
}
