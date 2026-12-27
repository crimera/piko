/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.browser;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.MutableContextWrapper;
import android.content.res.Resources;
import android.os.Build;
import android.webkit.WebView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import kotlin.jvm.functions.Function0;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.shared.StringRef;
import app.morphe.extension.shared.settings.BooleanSetting;

/**
 * Dark mode for the pages of X's in-app browser.
 *
 * <p>A web view asks the theme of its context whether the app is dark. If so, pages see
 * {@code prefers-color-scheme: dark}, and pages without a dark design of their own are darkened
 * when algorithmic darkening is allowed. The browser therefore gets a context whose theme follows
 * the setting instead of X's theme.
 *
 * <p>X takes the browser's web view from a pool that other screens use too, and creates each one
 * with a {@link MutableContextWrapper}. The context is swapped there while the browser has the web
 * view, and put back before it returns to the pool.
 */
public final class InAppBrowserDarkMode {
    /** Keep in sync with the patch. */
    private static final String SETTING_ID = "newx.links.browser_dark_mode";

    /** The web views that open browsers have now. Only used on the main thread. */
    private static final Set<WebView> WEB_VIEWS = Collections.newSetFromMap(new WeakHashMap<>());

    private InAppBrowserDarkMode() {
    }

    /** Injection point: a browser got this web view from the pool, or none. */
    public static void onWebViewAcquired(@Nullable WebView webView) {
        if (webView == null) return;
        try {
            if (!(webView.getContext() instanceof MutableContextWrapper wrapper)) {
                NewXLogger.printInfo(() -> "The in-app browser's web view has an unexpected context");
                return;
            }
            if (!(wrapper.getBaseContext() instanceof BrowserContext)) {
                wrapper.setBaseContext(new BrowserContext(wrapper.getBaseContext()));
            }
            WEB_VIEWS.add(webView);
            apply(webView, isEnabled());
        } catch (Exception exception) {
            NewXLogger.printException(() -> "Failed to set the in-app browser's dark mode", exception);
        }
    }

    /** Injection point: a browser is about to return this web view to the pool. */
    public static void onWebViewReleased(WebView webView) {
        try {
            if (!WEB_VIEWS.remove(webView)) return;
            MutableContextWrapper wrapper = (MutableContextWrapper) webView.getContext();
            if (wrapper.getBaseContext() instanceof BrowserContext context) {
                wrapper.setBaseContext(context.getBaseContext());
            }
            apply(webView, false);
        } catch (Exception exception) {
            NewXLogger.printException(() -> "Failed to reset the in-app browser's dark mode", exception);
        }
    }

    /** Injection point: title of the added row in the browser's menu. */
    public static String getMenuTitle() {
        return StringRef.str(isEnabled()
                ? "piko_newx_browser_dark_mode_menu_on"
                : "piko_newx_browser_dark_mode_menu_off");
    }

    /** Injection point: click handler of the added row. */
    public static Function0<?> getMenuClickHandler(Function0<?> originalClick) {
        return InAppBrowserMenu.clickHandler(originalClick, InAppBrowserDarkMode::toggle);
    }

    private static boolean isEnabled() {
        return SettingsRegistry.getBooleanOrDefault(SETTING_ID, true);
    }

    private static void toggle() {
        try {
            if (!(SettingsRegistry.settingOrNull(SETTING_ID) instanceof BooleanSetting setting)) return;
            setting.save(!setting.get());
            for (WebView webView : new ArrayList<>(WEB_VIEWS)) apply(webView, setting.get());
        } catch (Exception exception) {
            NewXLogger.printException(() -> "Failed to switch the in-app browser's dark mode", exception);
        }
    }

    private static void apply(WebView webView, boolean darken) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            webView.getSettings().setAlgorithmicDarkeningAllowed(darken);
        }
        // Makes the web view read the theme again, so an open page changes without a reload.
        webView.dispatchConfigurationChanged(webView.getResources().getConfiguration());
    }

    private static final class BrowserContext extends ContextWrapper {
        private Resources.Theme darkTheme;
        private Resources.Theme lightTheme;

        BrowserContext(Context base) {
            super(base);
        }

        @Override
        public Resources.Theme getTheme() {
            if (isEnabled()) {
                if (darkTheme == null) darkTheme = createTheme(android.R.style.Theme_Material);
                return darkTheme;
            }
            if (lightTheme == null) lightTheme = createTheme(android.R.style.Theme_Material_Light);
            return lightTheme;
        }

        private Resources.Theme createTheme(int style) {
            Resources.Theme theme = getResources().newTheme();
            theme.applyStyle(style, true);
            return theme;
        }
    }
}
