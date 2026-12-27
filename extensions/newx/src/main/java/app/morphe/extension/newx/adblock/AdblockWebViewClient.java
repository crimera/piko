/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Message;
import android.view.KeyEvent;
import android.webkit.ClientCertRequest;
import android.webkit.HttpAuthHandler;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SafeBrowsingResponse;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.shared.Utils;

/** Filters the requests and hides the ads of a page, and passes everything on to X's own client. */
@SuppressWarnings("deprecation")
final class AdblockWebViewClient extends WebViewClient {
    /** How long the first requests may wait for the stored lists to be compiled. */
    private static final long ENGINE_TIMEOUT_MILLIS = 3_000;
    /**
     * How long a page may wait for its scriptlets, first to be read and then to be set by the main
     * thread. Without them a site can notice the ad blocker, and only a cold start takes this long.
     */
    private static final long SCRIPTLETS_TIMEOUT_MILLIS = 10_000;
    private static final Map<String, String> STAND_IN_HEADERS = Map.of("Access-Control-Allow-Origin", "*");

    /** Adopted style sheets are exempt from the page's content security policy. */
    private static final String IS_STYLED_SCRIPT =
            "(function(){var s=document[Symbol.for('piko.adblock')];"
                    + "return !!s&&document.adoptedStyleSheets.indexOf(s)>=0})()";
    private static final String STYLE_SCRIPT_PREFIX =
            "(function(host,css){if(location.hostname!==host)return;"
                    + "var k=Symbol.for('piko.adblock'),s=document[k];"
                    + "if(!s){s=new CSSStyleSheet();s.replaceSync(css);"
                    + "Object.defineProperty(document,k,{value:s})}"
                    + "if(document.adoptedStyleSheets.indexOf(s)<0)"
                    + "document.adoptedStyleSheets=document.adoptedStyleSheets.concat([s])})(";

    private final WebViewClient delegate;
    private final AdblockSettings settings = AdblockSettings.shared();
    private final FilterUpdater updater = FilterUpdater.shared();
    private final AtomicInteger blockedRequests = new AtomicInteger();
    private final DocumentStartScripts documentStartScripts = new DocumentStartScripts();
    private volatile Page page = new Page("");

    /** The opened document, with the exceptions that filters grant it. */
    private static final class Page {
        final String url;
        final String host;
        private FilterEngine flagsEngine;
        private int flags;

        Page(String url) {
            this.url = url;
            this.host = Hosts.hostOf(url);
        }

        synchronized int flags(FilterEngine engine) {
            if (flagsEngine != engine) {
                flags = engine.pageFlags(url);
                flagsEngine = engine;
            }
            return flags;
        }
    }

    AdblockWebViewClient(@Nullable WebViewClient delegate) {
        this.delegate = delegate == null ? new WebViewClient() : delegate;
    }

    int blockedRequests() {
        return blockedRequests.get();
    }

    // region filtering

    @Override
    @Nullable
    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        try {
            Uri uri = request.getUrl();
            if (request.isForMainFrame()) {
                openPage(uri.toString());
                prepareScriptlets(view, page);
            } else if (isActive()) {
                FilterEngine.Decision decision = decide(uri.toString(), request);
                if (decision.blocks()) {
                    blockedRequests.incrementAndGet();
                    return blockedResponse(decision);
                }
            }
        } catch (RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to filter a request", exception);
        }
        return delegate.shouldInterceptRequest(view, request);
    }

    private boolean isActive() {
        return isActiveOn(page.host);
    }

    private boolean isActiveOn(String host) {
        return !host.isEmpty() && settings.isEnabled() && !settings.isSiteAllowed(host);
    }

    private FilterEngine.Decision decide(String url, WebResourceRequest request) {
        if (!url.startsWith("http")) return FilterEngine.Decision.ALLOW;
        FilterEngine engine = updater.awaitEngine(ENGINE_TIMEOUT_MILLIS);
        if (engine == null) return FilterEngine.Decision.ALLOW;
        Page current = page;
        if ((current.flags(engine) & FilterEngine.PAGE_ALLOWED) != 0) return FilterEngine.Decision.ALLOW;

        Map<String, String> headers = request.getRequestHeaders();
        // The referrer names the frame that made the request, which filters are scoped to.
        String frameHost = Hosts.hostOf(FilterRequest.header(headers, "Referer"));
        return engine.decide(new FilterRequest(
                url,
                frameHost.isEmpty() ? current.host : frameHost,
                FilterRequest.typesOf(url, headers),
                request.getMethod()
        ));
    }

    private static WebResourceResponse blockedResponse(FilterEngine.Decision decision) {
        AdblockResources.StandIn standIn = decision.standIn == null
                ? null
                : AdblockResources.shared().standIn(decision.standIn);
        return standIn == null
                ? new WebResourceResponse(
                        "text/plain", "utf-8", 403, "Blocked", Map.of(), new ByteArrayInputStream(new byte[0]))
                : new WebResourceResponse(
                        standIn.type, "utf-8", 200, "OK", STAND_IN_HEADERS, new ByteArrayInputStream(standIn.body));
    }

    /** Called before the document arrives, so that the scriptlets run ahead of the page's scripts. */
    private void prepareScriptlets(WebView view, Page opened) {
        String script = isActive() ? scriptletsOf(opened, updater.awaitScriptlets(SCRIPTLETS_TIMEOUT_MILLIS)) : null;
        CountDownLatch ready = new CountDownLatch(1);
        Utils.runOnMainThread(() -> {
            documentStartScripts.set(view, opened.host, script);
            ready.countDown();
        });
        try {
            if (!ready.await(SCRIPTLETS_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) {
                NewXLogger.printInfo(() -> "Scriptlets were not set in time");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    @Nullable
    private static String scriptletsOf(Page opened, @Nullable FilterEngine engine) {
        if (engine == null || (opened.flags(engine) & FilterEngine.PAGE_ALLOWED) != 0) return null;
        return AdblockResources.shared().script(opened.host, engine.scriptlets(opened.host));
    }

    /** Leaves nothing behind in the web view, which X uses again elsewhere. */
    void release() {
        documentStartScripts.release();
    }

    private void openPage(String url) {
        page = new Page(url);
        blockedRequests.set(0);
    }

    /**
     * For pages whose scriptlets were not set in time, and WebViews without document start scripts.
     * Does nothing in documents where they ran already.
     */
    private void runLateScriptlets(WebView view, String url) {
        try {
            if (url == null || !url.startsWith("http")) return;
            Page opened = new Page(url);
            if (!isActiveOn(opened.host)) return;
            String script = scriptletsOf(opened, updater.scriptletsOrNull());
            if (script != null) view.evaluateJavascript(script, null);
        } catch (RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to run scriptlets", exception);
        }
    }

    /** Runs on every page event because the document may not exist yet at the earlier ones. */
    private void hideAds(WebView view, String url) {
        try {
            // Redirects and restored pages never reach shouldInterceptRequest.
            if (url != null && url.startsWith("http") && !Hosts.hostOf(url).equals(page.host)) openPage(url);
            FilterEngine engine = updater.engineOrNull();
            Page current = page;
            if (engine == null || !isActive() || !view.getSettings().getJavaScriptEnabled()) return;
            view.evaluateJavascript(IS_STYLED_SCRIPT, styled -> {
                if (!"false".equals(styled) || current != page) return;
                int flags = current.flags(engine);
                if ((flags & FilterEngine.PAGE_ALLOWED) != 0) return;
                String sheet = engine.styleSheet(current.host, flags);
                if (sheet.isEmpty()) return;
                view.evaluateJavascript(
                        STYLE_SCRIPT_PREFIX + JSONObject.quote(current.host) + ',' + JSONObject.quote(sheet) + ")",
                        null
                );
            });
        } catch (RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to hide ads", exception);
        }
    }

    // endregion

    @Override
    public void onPageStarted(WebView view, String url, Bitmap favicon) {
        delegate.onPageStarted(view, url, favicon);
        runLateScriptlets(view, url);
        hideAds(view, url);
    }

    @Override
    public void onPageCommitVisible(WebView view, String url) {
        delegate.onPageCommitVisible(view, url);
        hideAds(view, url);
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        delegate.onPageFinished(view, url);
        hideAds(view, url);
    }

    // region plain forwarding

    @Override
    @Nullable
    public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
        return delegate.shouldInterceptRequest(view, url);
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        if (delegate.shouldOverrideUrlLoading(view, request)) return true;
        try {
            // Redirects are announced here and not to shouldInterceptRequest.
            String url = request.getUrl().toString();
            if (request.isForMainFrame() && url.startsWith("http")) {
                Page opened = new Page(url);
                documentStartScripts.set(
                        view,
                        opened.host,
                        isActiveOn(opened.host) ? scriptletsOf(opened, updater.scriptletsOrNull()) : null
                );
            }
        } catch (RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to prepare scriptlets", exception);
        }
        return false;
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, String url) {
        return delegate.shouldOverrideUrlLoading(view, url);
    }

    @Override
    public void onLoadResource(WebView view, String url) {
        delegate.onLoadResource(view, url);
    }

    @Override
    public void onTooManyRedirects(WebView view, Message cancel, Message proceed) {
        delegate.onTooManyRedirects(view, cancel, proceed);
    }

    @Override
    public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
        delegate.onReceivedError(view, errorCode, description, failingUrl);
    }

    @Override
    public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
        delegate.onReceivedError(view, request, error);
    }

    @Override
    public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
        delegate.onReceivedHttpError(view, request, response);
    }

    @Override
    public void onFormResubmission(WebView view, Message dontResend, Message resend) {
        delegate.onFormResubmission(view, dontResend, resend);
    }

    @Override
    public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
        delegate.doUpdateVisitedHistory(view, url, isReload);
    }

    @Override
    public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
        delegate.onReceivedSslError(view, handler, error);
    }

    @Override
    public void onReceivedClientCertRequest(WebView view, ClientCertRequest request) {
        delegate.onReceivedClientCertRequest(view, request);
    }

    @Override
    public void onReceivedHttpAuthRequest(WebView view, HttpAuthHandler handler, String host, String realm) {
        delegate.onReceivedHttpAuthRequest(view, handler, host, realm);
    }

    @Override
    public boolean shouldOverrideKeyEvent(WebView view, KeyEvent event) {
        return delegate.shouldOverrideKeyEvent(view, event);
    }

    @Override
    public void onUnhandledKeyEvent(WebView view, KeyEvent event) {
        delegate.onUnhandledKeyEvent(view, event);
    }

    @Override
    public void onScaleChanged(WebView view, float oldScale, float newScale) {
        delegate.onScaleChanged(view, oldScale, newScale);
    }

    @Override
    public void onReceivedLoginRequest(WebView view, String realm, @Nullable String account, String args) {
        delegate.onReceivedLoginRequest(view, realm, account, args);
    }

    @Override
    public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
        return delegate.onRenderProcessGone(view, detail);
    }

    @Override
    public void onSafeBrowsingHit(
            WebView view,
            WebResourceRequest request,
            int threatType,
            SafeBrowsingResponse callback
    ) {
        delegate.onSafeBrowsingHit(view, request, threatType, callback);
    }

    // endregion
}
