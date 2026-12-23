/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import android.app.Activity;
import android.view.View;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

import app.morphe.extension.crimera.settings.SettingsUi;
import app.morphe.extension.crimera.ui.ButtonView;
import app.morphe.extension.crimera.ui.DialogView;
import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.newx.utils.NewXUtils;
import app.morphe.extension.shared.StringRef;
import app.morphe.extension.shared.Utils;

/** Entry points that the patch calls from X's in-app browser. */
public final class InAppBrowserAdblock {
    /** Browsers in the order they were opened; links opened from a post inside a browser stack up. */
    private static final List<Browser> BROWSERS = new ArrayList<>();

    private static final class Browser {
        final WeakReference<WebView> webView;
        final AdblockWebViewClient client;

        Browser(WebView webView, AdblockWebViewClient client) {
            this.webView = new WeakReference<>(webView);
            this.client = client;
        }
    }

    private InAppBrowserAdblock() {
    }

    /** Injection point: replaces the browser's own {@code webView.setWebViewClient(client)}. */
    public static void setWebViewClient(WebView webView, WebViewClient client) {
        try {
            AdblockWebViewClient filtering = new AdblockWebViewClient(client);
            webView.setWebViewClient(filtering);
            synchronized (BROWSERS) {
                BROWSERS.removeIf(browser -> {
                    WebView other = browser.webView.get();
                    // X pools its web views, so the same one comes back for another link.
                    return other == null || other == webView;
                });
                BROWSERS.add(new Browser(webView, filtering));
            }
            if (AdblockSettings.shared().isEnabled()) FilterUpdater.shared().prepare();
        } catch (Exception exception) {
            NewXLogger.printException(() -> "Failed to filter the in-app browser", exception);
            webView.setWebViewClient(client);
        }
    }

    /** Injection point: title of the added row in the browser's menu. */
    public static String getMenuTitle() {
        Browser browser = visibleBrowser();
        String url = browser == null ? null : urlOf(browser);
        AdblockSettings settings = AdblockSettings.shared();
        boolean active = settings.isEnabled() && !(url != null && settings.isSiteAllowed(Hosts.hostOf(url)));
        return StringRef.str(active ? "piko_newx_adblock_menu_on" : "piko_newx_adblock_menu_off");
    }

    /**
     * Injection point: click handler of the added row.
     *
     * @param originalClick the handler of the row it was added after. It closes the menu and then
     *                      sends that row's event, so a copy with another event receiver closes
     *                      the menu for this row.
     */
    public static Function0<?> getMenuClickHandler(Function0<?> originalClick) {
        return new Function0<Object>() {
            @Override
            public Object invoke() {
                closeMenu(originalClick);
                showDialog();
                // Compose expects Unit but ignores the value.
                return null;
            }
        };
    }

    // region menu

    private static void closeMenu(Function0<?> originalClick) {
        try {
            Function0<?> closeOnly = withEventReceiver(originalClick, new Function1<Object, Object>() {
                @Override
                public Object invoke(Object event) {
                    return null;
                }
            });
            if (closeOnly != null) closeOnly.invoke();
        } catch (Exception exception) {
            // The menu stays open behind the dialog, which is only untidy.
            NewXLogger.printInfo(() -> "Could not close the in-app browser menu", exception);
        }
    }

    /**
     * Copies a compiler-generated lambda with its captured {@code Function1} replaced. Returns null
     * when the captured values cannot be matched to a constructor by type.
     */
    @Nullable
    static Function0<?> withEventReceiver(Function0<?> lambda, Function1<?, ?> receiver)
            throws ReflectiveOperationException {
        List<Field> captured = new ArrayList<>();
        for (Field field : lambda.getClass().getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())) captured.add(field);
        }
        for (Constructor<?> constructor : lambda.getClass().getDeclaredConstructors()) {
            Class<?>[] types = constructor.getParameterTypes();
            if (types.length != captured.size()) continue;
            Object[] arguments = new Object[types.length];
            List<Field> remaining = new ArrayList<>(captured);
            boolean replaced = false;
            for (int index = 0; index < types.length; index++) {
                Field match = takeOnlyFieldOfType(remaining, types[index]);
                if (match == null) break;
                match.setAccessible(true);
                boolean isReceiver = match.getType() == Function1.class;
                arguments[index] = isReceiver ? receiver : match.get(lambda);
                replaced |= isReceiver;
            }
            if (!remaining.isEmpty() || !replaced) continue;
            constructor.setAccessible(true);
            return (Function0<?>) constructor.newInstance(arguments);
        }
        return null;
    }

    @Nullable
    private static Field takeOnlyFieldOfType(List<Field> fields, Class<?> type) {
        Field match = null;
        for (Iterator<Field> iterator = fields.iterator(); iterator.hasNext(); ) {
            Field field = iterator.next();
            if (field.getType() != type) continue;
            // Two captures of one type cannot be told apart.
            if (match != null) return null;
            match = field;
        }
        if (match != null) fields.remove(match);
        return match;
    }

    // endregion

    // region dialog

    private static void showDialog() {
        try {
            Browser browser = visibleBrowser();
            Activity activity = NewXUtils.findUsableActivity(Utils.getContext());
            if (browser == null || activity == null) {
                Utils.showToastShort(StringRef.str("piko_newx_adblock_dialog_failed"));
                return;
            }
            showDialog(activity, browser);
        } catch (Exception exception) {
            NewXLogger.printException(() -> "Failed to show the ad blocking dialog", exception);
        }
    }

    private static void showDialog(Activity activity, Browser browser) {
        AdblockSettings settings = AdblockSettings.shared();
        String url = urlOf(browser);
        String host = url == null ? "" : Hosts.hostOf(url);
        String site = url == null ? null : AdblockSettings.siteOf(url);
        boolean wasEnabled = settings.isEnabled();
        boolean wasAllowed = settings.isSiteAllowed(host);

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        SettingsUi.SwitchRow siteSwitch = site == null ? null : SettingsUi.switchRow(
                activity,
                StringRef.str("piko_newx_adblock_dialog_site"),
                site,
                !wasAllowed
        );
        SettingsUi.SwitchRow globalSwitch = SettingsUi.switchRow(
                activity,
                StringRef.str("piko_newx_adblock_dialog_all_sites"),
                null,
                wasEnabled
        );
        globalSwitch.setOnCheckedChangeListener(enabled -> {
            settings.setEnabled(enabled);
            if (enabled) FilterUpdater.shared().prepare();
            if (siteSwitch != null) setUsable(siteSwitch, enabled);
        });
        body.addView(globalSwitch, new LinearLayout.LayoutParams(-1, -2));
        if (siteSwitch != null) {
            siteSwitch.setOnCheckedChangeListener(enabled -> settings.setSiteAllowed(host, !enabled));
            setUsable(siteSwitch, wasEnabled);
            body.addView(siteSwitch, new LinearLayout.LayoutParams(-1, -2));
        }

        DialogView dialog = new DialogView(activity)
                .setTitle(StringRef.str("piko_newx_adblock_title"))
                .setSubtitle(statusText(browser, wasEnabled && !wasAllowed))
                .setScrollableBodyView(body);
        ButtonView done = new ButtonView(
                activity,
                ButtonView.ButtonStyle.TEXT,
                StringRef.str("piko_newx_adblock_dialog_done")
        );
        done.setOnClickListener(ignored -> dialog.dismiss());
        dialog.addButton(done);
        dialog.getDialog().setCanceledOnTouchOutside(true);
        dialog.getDialog().setOnDismissListener(ignored -> {
            boolean wasActive = wasEnabled && !wasAllowed;
            boolean isActive = settings.isEnabled() && !settings.isSiteAllowed(host);
            WebView webView = browser.webView.get();
            if (wasActive != isActive && webView != null) webView.reload();
        });
        dialog.show();
    }

    private static CharSequence statusText(Browser browser, boolean active) {
        if (!active) return null;
        if (FilterUpdater.shared().engineOrNull() == null || FilterUpdater.shared().isUpdating()) {
            return StringRef.str("piko_newx_adblock_dialog_preparing");
        }
        return String.format(StringRef.str("piko_newx_adblock_dialog_blocked"), browser.client.blockedRequests());
    }

    private static void setUsable(View view, boolean usable) {
        view.setEnabled(usable);
        view.setAlpha(usable ? 1f : 0.45f);
    }

    // endregion

    @Nullable
    private static String urlOf(Browser browser) {
        WebView webView = browser.webView.get();
        return webView == null ? null : webView.getUrl();
    }

    @Nullable
    private static Browser visibleBrowser() {
        synchronized (BROWSERS) {
            for (int index = BROWSERS.size() - 1; index >= 0; index--) {
                Browser browser = BROWSERS.get(index);
                WebView webView = browser.webView.get();
                if (webView != null && webView.isAttachedToWindow() && webView.isShown()) return browser;
            }
        }
        return null;
    }
}
