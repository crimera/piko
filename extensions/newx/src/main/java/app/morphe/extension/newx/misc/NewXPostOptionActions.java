package app.morphe.extension.newx.misc;

/**
 * Existing PostActionType values used as carriers for custom NewX post-menu options.
 *
 * These are enum names from the target app, not user-facing labels. They must match the
 * action names declared by the corresponding post-option patch contribution. Update
 * compatibility when a target version removes or renames one of these carriers.
 */
public final class NewXPostOptionActions {
    public static final String BROWSE_OBJECT_ACTION = "None";
    public static final String FILTERED_REPLIES_ACTION = "ServerFeedbackAction";
    public static final String CRASH_APP_ACTION = "AppealWarning";
    public static final String TRANSLATE_ACTION = "ProtectedRetweetEdu";
    /**
     * Freed carrier: "ViewDebugDialog" was the share-image post option's carrier until
     * that patch was removed (commit 432a91d4), so it is currently unused. It must stay
     * a value that never appears in a post menu, or the menu row it belongs to would be
     * relabelled and intercepted too.
     */
    public static final String SELECTABLE_TEXT_ACTION = "ViewDebugDialog";

    private NewXPostOptionActions() {
    }
}
