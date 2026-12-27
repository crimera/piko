/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import android.webkit.WebView;

import androidx.annotation.Nullable;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import app.morphe.extension.newx.settings.NewXLogger;

/**
 * Scripts that a web view runs in new documents before any script of the page. The Android API has
 * no such function; this calls the one that WebView offers to the AndroidX library, whose classes
 * are renamed in X. Only used on the main thread.
 */
final class DocumentStartScripts {
    /** Enough for going back without collecting the scripts of a long session. */
    private static final int MAX_HOSTS = 8;
    private static final String GLUE = "org.chromium.support_lib_glue.SupportLibReflectionUtil";
    private static final String BOUNDARY = "org.chromium.support_lib_boundary.";
    private static final String FEATURE = "DOCUMENT_START_SCRIPT";

    private static final class Installed {
        final String script;
        final InvocationHandler handle;

        Installed(String script, InvocationHandler handle) {
            this.script = script;
            this.handle = handle;
        }
    }

    private final Map<String, Installed> byHost = new LinkedHashMap<>();
    /** Set when the web view has no such function, or belongs to another screen by now. */
    private boolean disabled;

    /** Sets the script that runs in documents of {@code host}, or removes it if null. */
    void set(WebView webView, String host, @Nullable String script) {
        Installed current = byHost.get(host);
        if (current != null && current.script.equals(script)) return;
        try {
            if (current != null) {
                byHost.remove(host);
                remove(current);
            }
            if (script == null || disabled) return;
            if (byHost.size() >= MAX_HOSTS) {
                Iterator<Installed> oldest = byHost.values().iterator();
                Installed evicted = oldest.next();
                oldest.remove();
                remove(evicted);
            }
            byHost.put(host, new Installed(script, add(webView, script)));
        } catch (ReflectiveOperationException | RuntimeException exception) {
            disabled = true;
            NewXLogger.printInfo(() -> "This WebView cannot run scripts at document start", exception);
        }
    }

    /** Removes all scripts for good, because X hands the web view to other screens. */
    void release() {
        disabled = true;
        try {
            for (Installed installed : byHost.values()) remove(installed);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            NewXLogger.printInfo(() -> "Could not remove document start scripts", exception);
        }
        byHost.clear();
    }

    private static InvocationHandler add(WebView webView, String script) throws ReflectiveOperationException {
        ClassLoader loader = WebView.getWebViewClassLoader();
        Method createFactory = Class.forName(GLUE, false, loader).getDeclaredMethod("createWebViewProviderFactory");
        createFactory.setAccessible(true);
        InvocationHandler factory = (InvocationHandler) createFactory.invoke(null);

        String[] features = (String[]) call(factory, "WebViewProviderFactoryBoundaryInterface", "getSupportedFeatures");
        if (Arrays.stream(features).noneMatch(feature -> feature.split(":")[0].equals(FEATURE))) {
            throw new UnsupportedOperationException(FEATURE);
        }
        InvocationHandler provider = (InvocationHandler) call(
                factory, "WebViewProviderFactoryBoundaryInterface", "createWebView", webView);
        return (InvocationHandler) call(
                provider,
                "WebViewProviderBoundaryInterface",
                "addDocumentStartJavaScript",
                script,
                new String[]{"*"}
        );
    }

    private static void remove(Installed installed) throws ReflectiveOperationException {
        call(installed.handle, "ScriptHandlerBoundaryInterface", "remove");
    }

    /** The handler looks the method up again by name, so any class loader's copy of it will do. */
    private static Object call(InvocationHandler target, String type, String name, Object... arguments)
            throws ReflectiveOperationException {
        Class<?> boundary = Class.forName(BOUNDARY + type, false, WebView.getWebViewClassLoader());
        for (Method method : boundary.getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != arguments.length) continue;
            try {
                return target.invoke(null, method, arguments);
            } catch (Throwable throwable) {
                throw new InvocationTargetException(throwable);
            }
        }
        throw new NoSuchMethodException(type + '.' + name);
    }
}
