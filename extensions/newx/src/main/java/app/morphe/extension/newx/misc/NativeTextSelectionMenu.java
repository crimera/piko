/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuItem;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.crimera.settings.SettingsUi;
import app.morphe.extension.crimera.ui.ButtonView;
import app.morphe.extension.crimera.ui.DialogView;
import app.morphe.extension.newx.postfilter.CreatorFilter;
import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.shared.StringRef;
import app.morphe.extension.shared.Utils;

/**
 * Enhances Jetpack Compose's native floating {@link ActionMode} text selection menu to match
 * Android's {@code TextView} ({@code android.widget.Editor}):
 * <ul>
 *     <li>Adds the standard {@link android.R.id#shareText} ("Share") action when text is selected.</li>
 *     <li>Populates {@link Intent#ACTION_PROCESS_TEXT} items with {@link Menu#NONE}, order
 *         {@code 100 + i}, {@link MenuItem#setIntent(Intent)}, and
 *         {@link MenuItem#SHOW_AS_ACTION_IF_ROOM} so Android and OEM floating toolbars recognize
 *         them as native text-processing intents instead of plain forced actions.</li>
 *     <li>On Samsung One UI devices that expose {@code SecProcessTextManageAppsFragment}, mirrors
 *         Samsung's {@code Editor} behavior by filtering {@code PROCESS_TEXT} apps through
 *         {@code Settings.Global["process_text_manager_apps"]} and adding the overflow
 *         "Manage apps" action.</li>
 * </ul>
 */
public final class NativeTextSelectionMenu {
    private static final String NATIVE_TEXT_SELECTION_MENU =
            "newx.post_actions_media.native_text_selection_menu";
    private static final String CHECK_PROMOTION = "newx.post_actions_media.check_promotion";
    private static final String TEXT_PLAIN_MIME_TYPE = "text/plain";
    private static final int MENU_ITEM_ORDER_SHARE = 5;
    private static final int MENU_ITEM_ORDER_SAMSUNG_TRANSLATE = 16;
    private static final int MENU_ITEM_ORDER_CHECK_PROMOTION = 90;
    private static final int MENU_ITEM_ORDER_PROCESS_TEXT_START = 100;
    private static final int MENU_ITEM_ORDER_MANAGE_APPS = 1000;
    private static final String SAMSUNG_PROCESS_TEXT_MANAGER_SETTING = "process_text_manager_apps";
    private static final String SAMSUNG_INTERPRETER_PACKAGE = "com.samsung.android.app.interpreter";
    private static final String SAMSUNG_TRANSLATOR_PACKAGE = "com.sec.android.app.translator";
    private static final String GOOGLE_TRANSLATE_PACKAGE = "com.google.android.apps.translate";
    private static final String SAMSUNG_MANAGE_APPS_RESOLVE_INFO_EXTRA = "resolveInfo";
    private static final ComponentName SAMSUNG_MANAGE_APPS_COMPONENT = new ComponentName(
            "com.android.settings",
            "com.samsung.android.settings.display.SecProcessTextManageAppsFragment"
    );

    private static volatile SelectionSnapshot currentSelection;

    private NativeTextSelectionMenu() {
    }

    private static final class SelectionSnapshot {
        final WeakReference<Context> contextRef;
        final String selectedText;
        final boolean editable;

        SelectionSnapshot(Context context, String selectedText, boolean editable) {
            this.contextRef = new WeakReference<>(context);
            this.selectedText = selectedText;
            this.editable = editable;
        }
    }

    private static boolean isEnabled() {
        return SettingsRegistry.getBooleanOrDefault(NATIVE_TEXT_SELECTION_MENU, false);
    }

    /**
     * Captures the active Compose text selection from Compose's {@code ProcessText} context-menu
     * builder. Returns {@code true} when the native menu enhancement is enabled so Compose skips
     * adding its plain {@code SHOW_AS_ACTION_ALWAYS}, intent-less {@code PROCESS_TEXT} items.
     */
    public static boolean recordSelection(
            Context context,
            boolean editable,
            CharSequence text,
            long selection
    ) {
        if (!isEnabled()) {
            currentSelection = null;
            return false;
        }
        String selectedText = extractSelectedText(text, selection);
        if (context == null || selectedText == null || selectedText.isEmpty()) {
            currentSelection = null;
        } else {
            currentSelection = new SelectionSnapshot(context, selectedText, editable);
        }
        return true;
    }

    public static void clearSelection() {
        currentSelection = null;
    }

    public static void onPopulateActionModeMenu(ActionMode mode, Menu menu) {
        if (!isEnabled() || mode == null || menu == null) return;

        SelectionSnapshot snapshot = currentSelection;
        if (snapshot == null || snapshot.selectedText.isEmpty()) return;

        // Only enhance menus that have an active text selection (not empty paste-only cursors).
        if (menu.findItem(android.R.id.copy) == null) return;

        Context context = snapshot.contextRef.get();
        if (context == null) return;

        try {
            PackageManager pm = context.getPackageManager();
            boolean samsungManageApps = pm != null && isSamsungManageAppsSupported(pm);
            addShareMenuItem(context, mode, menu, snapshot.selectedText);
            if (pm != null) {
                addProcessTextMenuItems(
                        context,
                        pm,
                        mode,
                        menu,
                        snapshot.selectedText,
                        snapshot.editable,
                        samsungManageApps
                );
                if (samsungManageApps) {
                    addManageAppsMenuItem(context, pm, mode, menu);
                }
            }
            if (canCheckPromotion(snapshot)) addPromotionCheck(mode, menu);
        } catch (Exception exception) {
            NewXLogger.printException(
                    () -> "Failed to populate native text selection menu items",
                    exception
            );
        }
    }

    static String extractSelectedText(CharSequence text, long selection) {
        if (text == null || text.length() == 0) return null;
        int start = (int) (selection >>> 32);
        int end = (int) selection;
        int min = Math.min(start, end);
        int max = Math.max(start, end);
        if (min == max || min < 0 || max > text.length()) return null;
        return text.subSequence(min, max).toString();
    }

    static boolean isAllowedByProcessTextManager(String allowedApps, String activityName) {
        if (allowedApps == null) return true;
        if (activityName == null || activityName.isEmpty()) return false;
        for (String entry : allowedApps.split("#")) {
            if (activityName.equals(entry.trim())) return true;
        }
        return false;
    }

    static boolean isSamsungPriorityTranslator(String packageName) {
        if (packageName == null) return false;
        return packageName.contains(SAMSUNG_TRANSLATOR_PACKAGE)
                || packageName.contains(GOOGLE_TRANSLATE_PACKAGE);
    }

    /**
     * Builds the framework-contract {@code PROCESS_TEXT} intent. {@code editable} is the Compose
     * builder's boolean, which callers derive as {@code enabled && !readOnly}; like
     * {@code android.widget.Editor}, {@code EXTRA_PROCESS_TEXT_READONLY} is its negation.
     * Compose's own click handler in Twitter 12.48.1-12.50.0 (the {@code ProcessText} lambda
     * behind {@code androidx.compose.foundation.text.contextmenu.a.b}) passes the flag through
     * unnegated, so it reports editable fields as read-only and vice versa; this intentionally
     * does not mirror that. Results are never read back (plain {@code startActivity}), so the
     * extra only tells the target app whether offering a replacement makes sense.
     */
    static Intent createProcessTextIntent(
            String packageName,
            String activityName,
            String selectedText,
            boolean editable
    ) {
        return new Intent(Intent.ACTION_PROCESS_TEXT)
                .setType(TEXT_PLAIN_MIME_TYPE)
                .putExtra(Intent.EXTRA_PROCESS_TEXT, selectedText)
                .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, !editable)
                .setClassName(packageName, activityName);
    }

    private static void addShareMenuItem(
            Context context,
            ActionMode mode,
            Menu menu,
            String selectedText
    ) {
        if (menu.findItem(android.R.id.shareText) != null) return;

        CharSequence shareTitle = resolveSystemString(context, "share", "Share");
        MenuItem shareItem = menu.add(
                Menu.NONE,
                android.R.id.shareText,
                MENU_ITEM_ORDER_SHARE,
                shareTitle
        );
        shareItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        shareItem.setOnMenuItemClickListener(item -> {
            Intent shareIntent = new Intent(Intent.ACTION_SEND)
                    .setType(TEXT_PLAIN_MIME_TYPE)
                    .putExtra(Intent.EXTRA_TEXT, selectedText);
            startActivitySafely(context, Intent.createChooser(shareIntent, null));
            mode.finish();
            return true;
        });
    }

    private static boolean canCheckPromotion(SelectionSnapshot selection) {
        return selection != null && !selection.editable
                && SettingsRegistry.getBooleanOrDefault(CHECK_PROMOTION, false) && isEnabled();
    }

    private static void addPromotionCheck(ActionMode mode, Menu menu) {
        String title = StringRef.str("piko_newx_check_promotion_title");
        if (hasMenuItem(menu, Menu.NONE, MENU_ITEM_ORDER_CHECK_PROMOTION, title)) return;

        MenuItem check = menu.add(Menu.NONE, Menu.NONE, MENU_ITEM_ORDER_CHECK_PROMOTION, title);
        check.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        check.setOnMenuItemClickListener(item -> {
            // Compose can change the selection without recreating the action mode.
            SelectionSnapshot selection = currentSelection;
            if (!canCheckPromotion(selection)) return true;
            Utils.runOnBackgroundThread(() -> {
                String message = promotionMessage(selection.selectedText);
                Utils.runOnMainThread(() -> showPromotionResult(mode, selection, message));
            });
            return true;
        });
    }

    private static void showPromotionResult(ActionMode mode, SelectionSnapshot selection, String message) {
        // Closing the menu or changing the selection makes this result obsolete.
        if (currentSelection != selection || !canCheckPromotion(selection)) return;
        Activity activity = findActivity(selection.contextRef.get());
        if (activity == null || activity.isFinishing() || activity.isDestroyed()
                || !activity.hasWindowFocus()) return;
        mode.finish();
        DialogView dialog = new DialogView(activity)
                .setTitle(StringRef.str("piko_newx_check_promotion_title"))
                .setSubtitle(StringRef.str(message));
        ButtonView ok = SettingsUi.dialogButton(activity, StringRef.str("piko_newx_settings_ok"));
        ok.setOnClickListener(ignored -> dialog.dismiss());
        dialog.addButton(ok).show();
    }

    private static String promotionMessage(String text) {
        if (text.length() > CreatorFilter.MAX_TEXT_LENGTH) return "piko_newx_check_promotion_too_long";
        return switch (CreatorFilter.detect(text)) {
            case DISCLOSURE -> "piko_newx_check_promotion_disclosure";
            case AFFILIATE -> "piko_newx_check_promotion_affiliate";
            case OFFER -> "piko_newx_check_promotion_offer";
            case SELF_PROMOTION -> "piko_newx_check_promotion_self";
            case KEEP -> "piko_newx_check_promotion_none";
        };
    }

    private static void addManageAppsMenuItem(
            Context context,
            PackageManager pm,
            ActionMode mode,
            Menu menu
    ) {
        int manageAppsId = resolveSystemId("manage_apps");
        CharSequence manageAppsTitle = resolveSystemString(context, "manage_apps", "Manage apps");
        if (hasMenuItem(menu, manageAppsId, MENU_ITEM_ORDER_MANAGE_APPS, manageAppsTitle)) return;

        MenuItem manageItem = menu.add(
                Menu.NONE,
                manageAppsId,
                MENU_ITEM_ORDER_MANAGE_APPS,
                manageAppsTitle
        );
        // Matches Samsung's Editor$TextActionModeCallback (setShowAsAction(8)), which marks the
        // item as requiresOverflow() so FloatingToolbar always places it at the bottom of overflow.
        manageItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW);
        manageItem.setOnMenuItemClickListener(item -> {
            Intent processTextQuery = new Intent(Intent.ACTION_PROCESS_TEXT)
                    .setType(TEXT_PLAIN_MIME_TYPE);
            List<ResolveInfo> allHandlers = pm.queryIntentActivities(processTextQuery, 0);
            String resolveInfoStr = allHandlers != null ? allHandlers.toString() : "";
            Intent manageIntent = new Intent()
                    .setComponent(SAMSUNG_MANAGE_APPS_COMPONENT)
                    .putExtra(SAMSUNG_MANAGE_APPS_RESOLVE_INFO_EXTRA, resolveInfoStr);
            startActivitySafely(context, manageIntent);
            mode.finish();
            return true;
        });
    }

    private static boolean hasMenuItem(Menu menu, int id, int order, CharSequence title) {
        if (id != Menu.NONE && menu.findItem(id) != null) {
            return true;
        }
        int size = menu.size();
        for (int i = 0; i < size; i++) {
            MenuItem item = menu.getItem(i);
            if (item != null && item.getOrder() == order
                    && TextUtils.equals(title, item.getTitle())) {
                return true;
            }
        }
        return false;
    }

    private static void addProcessTextMenuItems(
            Context context,
            PackageManager pm,
            ActionMode mode,
            Menu menu,
            String selectedText,
            boolean editable,
            boolean samsungManageApps
    ) {
        if (hasProcessTextIntentItem(menu)) return;

        String allowedApps = samsungManageApps ? readManagedProcessTextApps(context) : null;
        List<ResolveInfo> supported = querySupportedProcessTextActivities(context, pm);
        for (int i = 0; i < supported.size(); i++) {
            ResolveInfo info = supported.get(i);
            ActivityInfo ai = info.activityInfo;
            if (ai == null || ai.packageName == null || ai.name == null) continue;
            if (samsungManageApps && ai.packageName.contains(SAMSUNG_INTERPRETER_PACKAGE)) {
                continue;
            }
            if (samsungManageApps && !isAllowedByProcessTextManager(allowedApps, ai.name)) {
                continue;
            }

            CharSequence label = info.loadLabel(pm);
            if (label == null || label.length() == 0) continue;

            int order = samsungManageApps && isSamsungPriorityTranslator(ai.packageName)
                    ? MENU_ITEM_ORDER_SAMSUNG_TRANSLATE
                    : MENU_ITEM_ORDER_PROCESS_TEXT_START + i;

            Intent processTextIntent = createProcessTextIntent(
                    ai.packageName,
                    ai.name,
                    selectedText,
                    editable
            );
            MenuItem item = menu.add(
                    Menu.NONE,
                    Menu.NONE,
                    order,
                    label
            );
            item.setIntent(processTextIntent);
            item.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            item.setOnMenuItemClickListener(clicked -> {
                startActivitySafely(context, processTextIntent);
                mode.finish();
                return true;
            });
        }
    }

    private static boolean isSamsungManageAppsSupported(PackageManager pm) {
        try {
            ResolveInfo resolved = pm.resolveActivity(
                    new Intent().setComponent(SAMSUNG_MANAGE_APPS_COMPONENT),
                    0
            );
            return resolved != null
                    && resolved.activityInfo != null
                    && resolved.activityInfo.exported;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String readManagedProcessTextApps(Context context) {
        try {
            return Settings.Global.getString(
                    context.getContentResolver(),
                    SAMSUNG_PROCESS_TEXT_MANAGER_SETTING
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean hasProcessTextIntentItem(Menu menu) {
        int size = menu.size();
        for (int i = 0; i < size; i++) {
            MenuItem item = menu.getItem(i);
            Intent intent = item != null ? item.getIntent() : null;
            if (intent != null && Intent.ACTION_PROCESS_TEXT.equals(intent.getAction())) {
                return true;
            }
        }
        return false;
    }

    private static List<ResolveInfo> querySupportedProcessTextActivities(
            Context context,
            PackageManager pm
    ) {
        Intent query = new Intent(Intent.ACTION_PROCESS_TEXT).setType(TEXT_PLAIN_MIME_TYPE);
        List<ResolveInfo> resolved = pm.queryIntentActivities(query, 0);
        if (resolved == null || resolved.isEmpty()) return new ArrayList<>();

        String selfPackage = context.getPackageName();
        List<ResolveInfo> supported = new ArrayList<>(resolved.size());
        for (ResolveInfo info : resolved) {
            ActivityInfo ai = info != null ? info.activityInfo : null;
            if (ai == null) continue;
            if ((selfPackage != null && selfPackage.equals(ai.packageName))
                    || (ai.exported && (ai.permission == null
                    || context.checkSelfPermission(ai.permission)
                    == PackageManager.PERMISSION_GRANTED))) {
                supported.add(info);
            }
        }
        return supported;
    }

    private static int resolveSystemId(String name) {
        try {
            return Resources.getSystem().getIdentifier(name, "id", "android");
        } catch (Exception ignored) {
            return Menu.NONE;
        }
    }

    private static CharSequence resolveSystemString(
            Context context,
            String name,
            String fallback
    ) {
        try {
            int resId = Resources.getSystem().getIdentifier(name, "string", "android");
            if (resId != 0) {
                CharSequence label = context.getText(resId);
                if (label != null && label.length() > 0) return label;
            }
        } catch (Exception ignored) {
            // Fall back to English label if the framework resource is unavailable.
        }
        return fallback;
    }

    private static void startActivitySafely(Context context, Intent intent) {
        try {
            Activity activity = findActivity(context);
            if (activity != null) {
                activity.startActivity(intent);
            } else {
                Intent taskIntent = new Intent(intent);
                taskIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(taskIntent);
            }
        } catch (ActivityNotFoundException | SecurityException exception) {
            NewXLogger.printException(
                    () -> "Failed to launch text selection action " + intent.getAction(),
                    exception
            );
        }
    }

    private static Activity findActivity(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) return (Activity) current;
            current = ((ContextWrapper) current).getBaseContext();
        }
        return null;
    }
}
