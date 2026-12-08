package app.morphe.extension.newx.misc;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.ProtocolException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.Permission;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.morphe.extension.crimera.settings.SettingsHost;
import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;
import okhttp3.CertificatePinner;
import okhttp3.Credentials;
import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okhttp3.Route;

/**
 * Runtime network and GraphQL helpers for bypassing country-withheld post and profile restrictions
 * in NewX without requiring a system-wide VPN.
 *
 * <p>Supports three complementary mechanisms controlled via NewX Piko settings:
 * <ol>
 *   <li>Optional serverless HTTPS API relay for {@code api.x.com} / {@code x.com} requests.</li>
 *   <li>Optional per-app {@code SOCKS5} / {@code HTTP} proxy scoped to X API domains.</li>
 *   <li>Zero-config fallback resolution for withheld {@code TweetTombstone}/{@code TweetUnavailable}
 *       notices and withheld user profiles, plus stripping client-side {@code withheld_scope} and
 *       {@code withheld_in_countries} metadata.</li>
 * </ol>
 */
@SuppressWarnings("unused")
public final class WithheldBypass {
    static final String SETTING_ENABLED = "newx.content.withheld_bypass.enabled";
    static final String SETTING_RELAY_URL = "newx.content.withheld_bypass.relay_url";
    static final String SETTING_SELECTIVE_RELAY = "newx.content.withheld_bypass.selective_relay";
    static final String SETTING_PROXY_URL = "newx.content.withheld_bypass.proxy_url";
    static final String SETTING_FALLBACK_URL = "newx.content.withheld_bypass.fallback_url";
    static final String DEFAULT_FALLBACK_URL = "https://api.fxtwitter.com";

    private static final int MAX_JSON_BYTES = 4 * 1024 * 1024;
    private static final int FALLBACK_TIMEOUT_MS = 6000;
    private static final int CACHE_LIMIT = 256;
    private static final long WITHHELD_SPACE_WINDOW_MS = 15L * 60L * 1000L;
    private static final long RELAY_RETRY_BACKOFF_MS = 60L * 1000L;

    private static final Map<String, Long> WITHHELD_KEYS = Collections.synchronizedMap(
            new LinkedHashMap<String, Long>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
                    return size() > CACHE_LIMIT;
                }
            }
    );

    private static final Map<String, String> TWEET_CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > CACHE_LIMIT;
                }
            }
    );

    private static final Map<String, JSONObject> USER_CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, JSONObject>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, JSONObject> eldest) {
                    return size() > CACHE_LIMIT;
                }
            }
    );

    private static volatile boolean socksAuthInstalled;
    @Nullable
    private static volatile String lastMediaTargetHost;
    private static volatile long withheldSpaceUntilMs;
    private static volatile long relayRetryAfterMs;

    private WithheldBypass() {
    }

    static final class ProxyConfig {
        final Proxy.Type type;
        final String host;
        final int port;
        final String username;
        final String password;

        ProxyConfig(Proxy.Type type, String host, int port, String username, String password) {
            this.type = type;
            this.host = host;
            this.port = port;
            this.username = username;
            this.password = password;
        }
    }

    interface FallbackFetcher {
        @Nullable
        String fetchJson(String path);
    }

    private static final FallbackFetcher DEFAULT_FETCHER = WithheldBypass::fetchFallbackJson;

    private static void ensureSettingsLoaded() {
        if (SettingsRegistry.isLoaded() || SettingsHost.current() == null) return;
        try {
            SettingsRegistry.load();
        } catch (Throwable ignored) {
            // Pre-host or unit test calls fall back to defaults cleanly.
        }
    }

    public static boolean isEnabled() {
        ensureSettingsLoaded();
        if (!SettingsRegistry.isLoaded()) return true;
        return SettingsRegistry.getBooleanOrDefault(SETTING_ENABLED, true);
    }

    static String getRelayUrl() {
        ensureSettingsLoaded();
        if (!SettingsRegistry.isLoaded()) return "";
        return safeTrim(SettingsRegistry.getStringOrDefault(SETTING_RELAY_URL, ""));
    }

    static boolean isSelectiveRelayEnabled() {
        ensureSettingsLoaded();
        if (!SettingsRegistry.isLoaded()) return true;
        return SettingsRegistry.getBooleanOrDefault(SETTING_SELECTIVE_RELAY, true);
    }

    static String getProxyUrl() {
        ensureSettingsLoaded();
        if (!SettingsRegistry.isLoaded()) return "";
        return safeTrim(SettingsRegistry.getStringOrDefault(SETTING_PROXY_URL, ""));
    }

    static String getFallbackBaseUrl() {
        ensureSettingsLoaded();
        if (!SettingsRegistry.isLoaded()) return DEFAULT_FALLBACK_URL;
        return safeTrim(SettingsRegistry.getStringOrDefault(SETTING_FALLBACK_URL, DEFAULT_FALLBACK_URL));
    }

    public static boolean isValidHttpUrl(@Nullable String raw) {
        String trimmed = safeTrim(raw);
        if (trimmed.isEmpty()) return true;
        if (containsWhitespace(trimmed)) return false;
        try {
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.US);
            if (!"https".equals(scheme) && !"http".equals(scheme)) return false;
            String host = uri.getHost();
            if (host == null || host.isEmpty()) return false;
            int port = uri.getPort();
            return port == -1 || (port >= 1 && port <= 65535);
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    public static boolean isValidProxyUrl(@Nullable String raw) {
        String trimmed = safeTrim(raw);
        if (trimmed.isEmpty()) return true;
        return parseProxyConfig(trimmed) != null;
    }

    @Nullable
    static ProxyConfig parseProxyConfig(@Nullable String raw) {
        String trimmed = safeTrim(raw);
        if (trimmed.isEmpty() || containsWhitespace(trimmed)) return null;
        try {
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.US);
            Proxy.Type type;
            if ("socks5".equals(scheme) || "socks".equals(scheme)) {
                type = Proxy.Type.SOCKS;
            } else if ("http".equals(scheme)) {
                type = Proxy.Type.HTTP;
            } else {
                return null;
            }

            String host = uri.getHost();
            int port = uri.getPort();
            if (host == null || host.isEmpty() || port < 1 || port > 65535) {
                return null;
            }

            String username = "";
            String password = "";
            String userInfo = uri.getRawUserInfo();
            if (userInfo != null && !userInfo.isEmpty()) {
                int colon = userInfo.indexOf(':');
                if (colon >= 0) {
                    username = urlDecodeUtf8(userInfo.substring(0, colon));
                    password = urlDecodeUtf8(userInfo.substring(colon + 1));
                } else {
                    username = urlDecodeUtf8(userInfo);
                }
            }
            return new ProxyConfig(type, host, port, username, password);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Hooked into {@code OkHttpClient.Builder.build()}.
     */
    public static void configureBuilder(@Nullable OkHttpClient.Builder builder) {
        if (builder == null || !isEnabled()) {
            return;
        }

        try {
            configureProxy(builder);
        } catch (Throwable throwable) {
            NewXLogger.printException(() -> "Failed to configure NewX withheld bypass proxy", throwable);
        }

        try {
            String relayUrl = getRelayUrl();
            if (!relayUrl.isEmpty() && HttpUrl.parse(relayUrl) != null) {
                builder.certificatePinner(CertificatePinner.DEFAULT);
            }
            // Keep BypassInterceptor last so X's OAuth/signing interceptors sign for api.x.com first.
            ensureSingleInterceptor(builder, BypassInterceptor.INSTANCE, true);
        } catch (Throwable throwable) {
            NewXLogger.printException(() -> "Failed to configure NewX withheld bypass interceptor", throwable);
        }
    }

    /**
     * Hooked into Media3 {@code DefaultHttpDataSource} URL opening so Spaces/Periscope HLS
     * playlists and audio segments respect the configured proxy or API relay.
     */
    @Nullable
    public static URLConnection openMediaConnection(@Nullable URL url) throws IOException {
        if (url == null) {
            return null;
        }
        if (!isEnabled()) {
            return url.openConnection();
        }
        String rawHost = url.getHost();
        if (rawHost == null || rawHost.isEmpty()) {
            return url.openConnection();
        }
        String host = rawHost.toLowerCase(Locale.US);
        String path = url.getPath() != null ? url.getPath() : "";
        boolean isSpaceHost = isXApiHost(host);
        boolean isTwimgLive = "video.twimg.com".equals(host)
                && (path.contains("broadcast") || path.contains("periscope") || path.contains("audiospace"));
        if (!isSpaceHost && !isTwimgLive) {
            return url.openConnection();
        }

        ProxyConfig config = parseProxyConfig(getProxyUrl());
        Proxy proxy = config != null
                ? new Proxy(config.type, InetSocketAddress.createUnresolved(config.host, config.port))
                : null;
        boolean shouldUseRelay = (!isSelectiveRelayEnabled() || isWithinWithheldSpaceWindow())
                && isRelayUsable();
        String relayUrl = shouldUseRelay ? getRelayUrl() : "";
        if (!relayUrl.isEmpty()) {
            HttpUrl relayBase = HttpUrl.parse(relayUrl);
            if (relayBase != null) {
                String relayHostLower = relayBase.host().toLowerCase(Locale.US);
                String targetHost = host.equals(relayHostLower) ? lastMediaTargetHost : rawHost;
                if (targetHost != null && !targetHost.isEmpty()) {
                    lastMediaTargetHost = targetHost;
                    int port = relayBase.port();
                    URL relayedUrl = new URL(
                            relayBase.scheme(),
                            relayBase.host(),
                            (port == 443 && "https".equalsIgnoreCase(relayBase.scheme()))
                                    || (port == 80 && "http".equalsIgnoreCase(relayBase.scheme())) ? -1 : port,
                            url.getFile()
                    );
                    try {
                        URLConnection conn = proxy != null ? relayedUrl.openConnection(proxy) : relayedUrl.openConnection();
                        conn.setRequestProperty("X-Relay-Target-Host", targetHost);
                        if (conn instanceof HttpURLConnection) {
                            return new RelayedHttpURLConnection((HttpURLConnection) conn, url);
                        }
                        return conn;
                    } catch (IOException | RuntimeException ignored) {
                        markRelayFailure();
                    }
                }
            }
        }
        return proxy != null ? url.openConnection(proxy) : url.openConnection();
    }

    private static final class RelayedHttpURLConnection extends HttpURLConnection {
        private final HttpURLConnection delegate;
        private final URL originalUrl;

        RelayedHttpURLConnection(HttpURLConnection delegate, URL originalUrl) {
            super(originalUrl);
            this.delegate = delegate;
            this.originalUrl = originalUrl;
        }

        @Override public URL getURL() { return originalUrl; }
        @Override public void connect() throws IOException { delegate.connect(); }
        @Override public void disconnect() { delegate.disconnect(); }
        @Override public boolean usingProxy() { return delegate.usingProxy(); }
        @Override public InputStream getInputStream() throws IOException { return delegate.getInputStream(); }
        @Override public InputStream getErrorStream() { return delegate.getErrorStream(); }
        @Override public OutputStream getOutputStream() throws IOException { return delegate.getOutputStream(); }
        @Override public int getResponseCode() throws IOException { return delegate.getResponseCode(); }
        @Override public String getResponseMessage() throws IOException { return delegate.getResponseMessage(); }
        @Override public void setRequestMethod(String method) throws ProtocolException { delegate.setRequestMethod(method); }
        @Override public String getRequestMethod() { return delegate.getRequestMethod(); }
        @Override public void setRequestProperty(String key, String value) { delegate.setRequestProperty(key, value); }
        @Override public void addRequestProperty(String key, String value) { delegate.addRequestProperty(key, value); }
        @Override public String getRequestProperty(String key) { return delegate.getRequestProperty(key); }
        @Override public Map<String, List<String>> getRequestProperties() { return delegate.getRequestProperties(); }
        @Override public String getHeaderField(String name) { return delegate.getHeaderField(name); }
        @Override public String getHeaderField(int n) { return delegate.getHeaderField(n); }
        @Override public String getHeaderFieldKey(int n) { return delegate.getHeaderFieldKey(n); }
        @Override public Map<String, List<String>> getHeaderFields() { return delegate.getHeaderFields(); }
        @Override public int getHeaderFieldInt(String name, int Default) { return delegate.getHeaderFieldInt(name, Default); }
        @Override public long getHeaderFieldLong(String name, long Default) { return delegate.getHeaderFieldLong(name, Default); }
        @Override public long getHeaderFieldDate(String name, long Default) { return delegate.getHeaderFieldDate(name, Default); }
        @Override public void setConnectTimeout(int timeout) { delegate.setConnectTimeout(timeout); }
        @Override public int getConnectTimeout() { return delegate.getConnectTimeout(); }
        @Override public void setReadTimeout(int timeout) { delegate.setReadTimeout(timeout); }
        @Override public int getReadTimeout() { return delegate.getReadTimeout(); }
        @Override public void setInstanceFollowRedirects(boolean followRedirects) { delegate.setInstanceFollowRedirects(followRedirects); }
        @Override public boolean getInstanceFollowRedirects() { return delegate.getInstanceFollowRedirects(); }
        @Override public void setDoInput(boolean doinput) { delegate.setDoInput(doinput); }
        @Override public boolean getDoInput() { return delegate.getDoInput(); }
        @Override public void setDoOutput(boolean dooutput) { delegate.setDoOutput(dooutput); }
        @Override public boolean getDoOutput() { return delegate.getDoOutput(); }
        @Override public void setFixedLengthStreamingMode(int contentLength) { delegate.setFixedLengthStreamingMode(contentLength); }
        @Override public void setFixedLengthStreamingMode(long contentLength) { delegate.setFixedLengthStreamingMode(contentLength); }
        @Override public void setChunkedStreamingMode(int chunklen) { delegate.setChunkedStreamingMode(chunklen); }
        @Override public void setUseCaches(boolean usecaches) { delegate.setUseCaches(usecaches); }
        @Override public boolean getUseCaches() { return delegate.getUseCaches(); }
        @Override public void setDefaultUseCaches(boolean defaultusecaches) { delegate.setDefaultUseCaches(defaultusecaches); }
        @Override public boolean getDefaultUseCaches() { return delegate.getDefaultUseCaches(); }
        @Override public String getContentType() { return delegate.getContentType(); }
        @Override public String getContentEncoding() { return delegate.getContentEncoding(); }
        @Override public int getContentLength() { return delegate.getContentLength(); }
        @Override public long getContentLengthLong() { return delegate.getContentLengthLong(); }
        @Override public Permission getPermission() throws IOException { return delegate.getPermission(); }
        @Override public void setAllowUserInteraction(boolean allowuserinteraction) { delegate.setAllowUserInteraction(allowuserinteraction); }
        @Override public boolean getAllowUserInteraction() { return delegate.getAllowUserInteraction(); }
        @Override public void setIfModifiedSince(long ifmodifiedsince) { delegate.setIfModifiedSince(ifmodifiedsince); }
        @Override public long getIfModifiedSince() { return delegate.getIfModifiedSince(); }
        @Override public long getExpiration() { return delegate.getExpiration(); }
        @Override public long getDate() { return delegate.getDate(); }
        @Override public long getLastModified() { return delegate.getLastModified(); }
    }

    /**
     * Filters {@code withheld_scope} before constructing X's withheld fragment model.
     */
    @Nullable
    public static String filterWithheldScope(@Nullable String scope) {
        return isEnabled() ? null : scope;
    }

    /**
     * Filters {@code withheld_in_countries} before constructing X's withheld fragment or user model.
     */
    @Nullable
    public static List<String> filterWithheldCountries(@Nullable List<String> countries) {
        return isEnabled() ? Collections.emptyList() : countries;
    }

    private static void ensureSingleInterceptor(
            OkHttpClient.Builder builder,
            Interceptor target,
            boolean moveToEnd
    ) {
        List<Interceptor> interceptors = builder.interceptors();
        if (moveToEnd) {
            Iterator<Interceptor> iterator = interceptors.iterator();
            while (iterator.hasNext()) {
                if (iterator.next().getClass() == target.getClass()) {
                    iterator.remove();
                }
            }
            // Place BypassInterceptor after X's OAuth signing interceptors and immediately before
            // OkHttp CompressionInterceptor/BrotliInterceptor so direct & relayed responses are
            // decompressed (Content-Encoding stripped) before BypassInterceptor inspects them.
            int insertAt = interceptors.size();
            for (int i = 0; i < interceptors.size(); i++) {
                String name = interceptors.get(i).getClass().getName();
                if (name.contains("BrotliInterceptor") || name.contains("CompressionInterceptor")) {
                    insertAt = i;
                    break;
                }
            }
            interceptors.add(insertAt, target);
            return;
        }

        for (Interceptor existing : interceptors) {
            if (existing.getClass() == target.getClass()) {
                return;
            }
        }
        builder.addInterceptor(target);
    }

    private static void configureProxy(OkHttpClient.Builder builder) {
        ProxyConfig config = parseProxyConfig(getProxyUrl());
        if (config == null) {
            return;
        }

        // Unresolved address delegates DNS resolution to the proxy endpoint.
        final Proxy proxy = new Proxy(
                config.type,
                InetSocketAddress.createUnresolved(config.host, config.port)
        );
        builder.proxySelector(new XApiProxySelector(proxy, config.host));

        if (!config.username.isEmpty()) {
            if (config.type == Proxy.Type.HTTP) {
                final String user = config.username;
                final String pass = config.password;
                builder.proxyAuthenticator(new okhttp3.Authenticator() {
                    @Override
                    public Request authenticate(Route route, Response response) {
                        if (response.request().header("Proxy-Authorization") != null) {
                            return null;
                        }
                        String credential = Credentials.basic(user, pass, StandardCharsets.UTF_8);
                        return response.request().newBuilder()
                                .header("Proxy-Authorization", credential)
                                .build();
                    }
                });
            } else {
                installSocksAuthenticator(config.username, config.password);
            }
        }
    }

    private static synchronized void installSocksAuthenticator(final String user, final String pass) {
        if (socksAuthInstalled) {
            return;
        }
        java.net.Authenticator.setDefault(new java.net.Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                if (getRequestorType() == RequestorType.PROXY) {
                    return new PasswordAuthentication(user, pass.toCharArray());
                }
                return super.getPasswordAuthentication();
            }
        });
        socksAuthInstalled = true;
    }

    private static final class XApiProxySelector extends ProxySelector {
        private final List<Proxy> proxyList;
        private final List<Proxy> noProxyList = Collections.singletonList(Proxy.NO_PROXY);
        private final String proxyHostLower;

        XApiProxySelector(Proxy proxy, String proxyHost) {
            this.proxyList = Collections.singletonList(proxy);
            this.proxyHostLower = proxyHost.toLowerCase(Locale.US);
        }

        @Override
        public List<Proxy> select(URI uri) {
            if (!isEnabled() || uri == null || uri.getHost() == null) {
                return noProxyList;
            }
            String host = uri.getHost().toLowerCase(Locale.US);
            if (host.equals(proxyHostLower)
                    || host.equals("localhost")
                    || host.equals("127.0.0.1")
                    || host.equals("::1")) {
                return noProxyList;
            }
            if (isXApiHost(host)) {
                return proxyList;
            }
            return noProxyList;
        }

        @Override
        public void connectFailed(URI uri, SocketAddress sa, IOException ioe) {
            // Best-effort per-app proxy selector; let OkHttp surface connection failures normally.
        }
    }

    private static final class BypassInterceptor implements Interceptor {
        static final BypassInterceptor INSTANCE = new BypassInterceptor();

        @Override
        public Response intercept(Chain chain) throws IOException {
            Request request = chain.request();
            if (!isEnabled()) {
                return chain.proceed(request);
            }

            HttpUrl origUrl = request.url();
            String host = origUrl.host().toLowerCase(Locale.US);
            String path = origUrl.encodedPath();
            if (isWebSocketUpgrade(request, origUrl) || isStreamingRequest(request, origUrl) || !isXApiHost(host)) {
                return chain.proceed(request);
            }

            HttpUrl relayBase = parseValidRelayBase(host);
            if (isSelectiveRelayEnabled()) {
                if (isTelemetryOrRoutinePath(path)) {
                    return chain.proceed(request);
                }
                if (relayBase != null && shouldPreRelay(host, path, origUrl)) {
                    Response relayedResp = tryRelay(chain, request, relayBase);
                    if (relayedResp != null && relayedResp.isSuccessful()) {
                        return maybePatchGraphQlResponse(origUrl, relayedResp);
                    }
                    if (relayedResp != null) {
                        relayedResp.close();
                    }
                }
                Response directResp = chain.proceed(request);
                if (relayBase != null
                        && shouldReplayBlockedSpaceHttp(host, path, directResp.code())
                        && isReplayable(request)) {
                    Response relayedResp = tryRelay(chain, request, relayBase);
                    if (relayedResp != null && relayedResp.isSuccessful()) {
                        markWithheldSpaceActive();
                        directResp.close();
                        return relayedResp;
                    }
                    if (relayedResp != null) {
                        relayedResp.close();
                    }
                }
                return inspectAndMaybeReplayGraphQl(chain, request, origUrl, directResp, relayBase);
            }

            Response relayed = tryRelay(chain, request, relayBase);
            Response response = relayed != null ? relayed : chain.proceed(request);
            return maybePatchGraphQlResponse(origUrl, response);
        }
    }

    @Nullable
    private static Response tryRelay(Interceptor.Chain chain, Request request, @Nullable HttpUrl relayBase) {
        if (relayBase == null || System.currentTimeMillis() < relayRetryAfterMs) {
            return null;
        }
        try {
            Response relayed = chain.proceed(toRelayedRequest(request, relayBase));
            if (relayed.code() >= 500) {
                relayed.close();
                markRelayFailure();
                return null;
            }
            return relayed;
        } catch (IOException ioe) {
            markRelayFailure();
            return null;
        }
    }

    private static void markRelayFailure() {
        relayRetryAfterMs = System.currentTimeMillis() + RELAY_RETRY_BACKOFF_MS;
    }

    private static boolean isRelayUsable() {
        return System.currentTimeMillis() >= relayRetryAfterMs;
    }

    @Nullable
    private static HttpUrl parseValidRelayBase(String requestHostLower) {
        String relayStr = getRelayUrl();
        if (relayStr.isEmpty()) {
            return null;
        }
        HttpUrl relayBase = HttpUrl.parse(relayStr);
        if (relayBase == null || requestHostLower.equals(relayBase.host().toLowerCase(Locale.US))) {
            return null;
        }
        return relayBase;
    }

    private static Request toRelayedRequest(Request request, HttpUrl relayBase) {
        HttpUrl origUrl = request.url();
        HttpUrl relayedUrl = origUrl.newBuilder()
                .scheme(relayBase.scheme())
                .host(relayBase.host())
                .port(relayBase.port())
                .build();
        return request.newBuilder()
                .url(relayedUrl)
                .header("X-Relay-Target-Host", origUrl.host())
                .build();
    }

    private static boolean isReplayable(Request request) {
        RequestBody body = request.body();
        return body == null || !body.isOneShot();
    }

    private static boolean shouldPreRelay(String host, String path, HttpUrl url) {
        if ((host.endsWith(".pscp.tv") || host.endsWith(".periscope.tv")
                || path.startsWith("/1.1/live_video_stream/status/"))
                && isWithinWithheldSpaceWindow()) {
            return true;
        }
        for (String key : extractLookupKeys(url)) {
            if (WITHHELD_KEYS.containsKey(key)) {
                if (isAudioSpacePath(path)) {
                    markWithheldSpaceActive();
                }
                return true;
            }
        }
        return false;
    }

    private static Response maybePatchGraphQlResponse(HttpUrl origUrl, Response response) throws IOException {
        if (!isPatchableGraphQlResponse(origUrl, response)) {
            return response;
        }
        String rawJson;
        try {
            rawJson = response.peekBody(MAX_JSON_BYTES).string();
        } catch (IOException | RuntimeException ignored) {
            return response;
        }
        String outputJson = rewriteGraphQlJson(
                rawJson,
                extractVar(origUrl, "rest_id", "postId", "focalTweetId", "tweetId"),
                extractStringVar(origUrl, "screen_name"),
                DEFAULT_FETCHER
        );
        if (outputJson.equals(rawJson)) {
            return response;
        }
        ResponseBody body = response.body();
        MediaType contentType = body != null ? body.contentType() : null;
        response.close();
        return response.newBuilder()
                .body(ResponseBody.create(outputJson, contentType))
                .removeHeader("Content-Length")
                .removeHeader("Content-Encoding")
                .build();
    }

    private static Response inspectAndMaybeReplayGraphQl(
            Interceptor.Chain chain,
            Request request,
            HttpUrl origUrl,
            Response directResp,
            @Nullable HttpUrl relayBase
    ) throws IOException {
        if (!isPatchableGraphQlResponse(origUrl, directResp)) {
            return directResp;
        }
        ResponseBody body = directResp.body();
        String rawJson;
        try {
            rawJson = directResp.peekBody(MAX_JSON_BYTES).string();
        } catch (IOException | RuntimeException ignored) {
            return directResp;
        }

        String path = origUrl.encodedPath();
        if (!hasActiveWithheldSignal(rawJson, path)) {
            return directResp;
        }
        recordWithheldUrlKeys(origUrl, path);

        if (relayBase != null && !isHomeTimelinePath(path) && isReplayable(request)) {
            Response relayedResp = tryRelay(chain, request, relayBase);
            if (relayedResp != null && relayedResp.isSuccessful()) {
                directResp.close();
                return maybePatchGraphQlResponse(origUrl, relayedResp);
            }
            if (relayedResp != null) {
                relayedResp.close();
            }
        }

        String fullJson = body.string();
        MediaType contentType = body.contentType();
        directResp.close();
        String outputJson = rewriteGraphQlJson(
                fullJson,
                extractVar(origUrl, "rest_id", "postId", "focalTweetId", "tweetId"),
                extractStringVar(origUrl, "screen_name"),
                DEFAULT_FETCHER
        );
        if (outputJson.equals(fullJson)) {
            return directResp.newBuilder()
                    .body(ResponseBody.create(fullJson, contentType))
                    .build();
        }
        return directResp.newBuilder()
                .body(ResponseBody.create(outputJson, contentType))
                .removeHeader("Content-Length")
                .build();
    }

    static boolean isGraphQlPath(String path) {
        return path != null && ("/graphql".equals(path) || path.contains("/graphql/"));
    }

    static boolean isJsonContentSubtype(String subtype) {
        if (subtype == null) {
            return false;
        }
        String normalized = subtype.toLowerCase(Locale.US);
        return "json".equals(normalized) || normalized.endsWith("+json");
    }

    private static boolean isPatchableGraphQlResponse(HttpUrl url, Response response) {
        String host = url.host().toLowerCase(Locale.US);
        if ((!"api.x.com".equals(host) && !"api.twitter.com".equals(host))
                || !isGraphQlPath(url.encodedPath())
                || !response.isSuccessful()) {
            return false;
        }
        ResponseBody body = response.body();
        if (body == null) {
            return false;
        }
        String contentEncoding = response.header("Content-Encoding");
        if (contentEncoding != null && !"identity".equalsIgnoreCase(contentEncoding)) {
            return false;
        }
        MediaType contentType = body.contentType();
        if (contentType == null || !isJsonContentSubtype(contentType.subtype())) {
            return false;
        }
        long length = body.contentLength();
        return length < 0 || length <= MAX_JSON_BYTES;
    }

    static String rewriteGraphQlJson(
            String rawJson,
            @Nullable String requestTweetId,
            @Nullable String requestScreenName,
            FallbackFetcher fetcher
    ) {
        try {
            if (hasActiveWithheldSignal(rawJson, null)) {
                JSONObject root = new JSONObject(rawJson);
                if (patchNode(root, requestTweetId, requestScreenName, fetcher)) {
                    return root.toString();
                }
            }
        } catch (Throwable throwable) {
            NewXLogger.printException(() -> "Failed to rewrite GraphQL withheld response", throwable);
        }
        return rawJson;
    }

    private static boolean patchNode(
            Object node,
            @Nullable String contextTweetId,
            @Nullable String contextScreenName,
            FallbackFetcher fetcher
    ) {
        boolean changed = false;
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            String restId = obj.optString("rest_id", "");
            String nextTweetId = isDigits(restId) ? restId : contextTweetId;

            String typeName = obj.optString("__typename", "");
            if ("TweetTombstone".equals(typeName)) {
                JSONObject tombstone = obj.optJSONObject("tombstone");
                JSONObject textObj = tombstone != null ? tombstone.optJSONObject("text") : null;
                String currentText = textObj != null ? textObj.optString("text", "") : "";
                if (isWithheldNotice(currentText) && isDigits(nextTweetId)) {
                    String unblocked = fetchFallbackTweetText(nextTweetId, fetcher);
                    if (unblocked != null) {
                        try {
                            textObj.put("text", unblocked);
                            changed = true;
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } else if ("TweetUnavailable".equals(typeName)) {
                String currentMsg = obj.optString("message", "");
                if (isWithheldNotice(currentMsg) && isDigits(nextTweetId)) {
                    String unblocked = fetchFallbackTweetText(nextTweetId, fetcher);
                    if (unblocked != null) {
                        try {
                            obj.put("message", unblocked);
                            changed = true;
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } else if ("User".equals(typeName) && patchWithheldUserObject(obj, contextScreenName, fetcher)) {
                changed = true;
            }

            JSONArray names = obj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String key = names.optString(i, null);
                    if (key == null) continue;
                    Object child = obj.opt(key);
                    if (child != null && patchNode(child, nextTweetId, contextScreenName, fetcher)) {
                        changed = true;
                    }
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                Object child = arr.opt(i);
                if (child != null && patchNode(child, contextTweetId, contextScreenName, fetcher)) {
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static boolean patchWithheldUserObject(
            JSONObject userObj,
            @Nullable String contextScreenName,
            FallbackFetcher fetcher
    ) {
        JSONObject legacy = userObj.optJSONObject("legacy");
        JSONObject profileBio = userObj.optJSONObject("profile_bio");
        String currentBio = profileBio != null ? profileBio.optString("description", "") : "";

        JSONArray withheldCountries = legacy != null ? legacy.optJSONArray("withheld_in_countries") : null;
        boolean hasWithheldCountries = withheldCountries != null && withheldCountries.length() > 0;
        boolean hasWithheldScope = legacy != null && !legacy.optString("withheld_scope", "").isEmpty();
        boolean hasPolicyWithheld = userObj.optBoolean("is_withheld_for_profile_policy", false)
                || (legacy != null && legacy.optBoolean("is_withheld_for_profile_policy", false));
        if (!hasWithheldCountries && !hasWithheldScope && !hasPolicyWithheld && !isWithheldNotice(currentBio)) {
            return false;
        }

        JSONObject core = userObj.optJSONObject("core");
        String screenName = core != null ? core.optString("screen_name", "") : "";
        if (screenName.isEmpty()) {
            screenName = contextScreenName != null ? contextScreenName : "";
        }
        String userRestId = userObj.optString("rest_id", "");
        if (isDigits(userRestId)) {
            WITHHELD_KEYS.put("id:" + userRestId, System.currentTimeMillis());
        }
        if (!screenName.isEmpty()) {
            WITHHELD_KEYS.put("sn:" + screenName.toLowerCase(Locale.US), System.currentTimeMillis());
        }

        JSONObject fxUser = screenName.isEmpty() ? null : fetchFallbackUser(screenName, fetcher);
        boolean modified = false;

        if (userObj.optBoolean("is_withheld_for_profile_policy", false)) {
            try {
                userObj.put("is_withheld_for_profile_policy", false);
                modified = true;
            } catch (Throwable ignored) {
            }
        }

        if (legacy != null) {
            try {
                if (hasWithheldCountries) {
                    legacy.put("withheld_in_countries", new JSONArray());
                    modified = true;
                }
                if (hasWithheldScope) {
                    legacy.remove("withheld_scope");
                    modified = true;
                }
                if (legacy.optBoolean("is_withheld_for_profile_policy", false)) {
                    legacy.put("is_withheld_for_profile_policy", false);
                    modified = true;
                }
            } catch (Throwable ignored) {
            }
        }

        if (fxUser != null) {
            try {
                String realName = fxUser.optString("name", "");
                if (core != null && !realName.isEmpty()) {
                    core.put("name", realName);
                    modified = true;
                }

                String realDesc = fxUser.optString("description", "");
                if (profileBio != null && !realDesc.isEmpty()) {
                    profileBio.put("description", realDesc);
                    JSONObject entities = profileBio.optJSONObject("entities");
                    JSONObject descEntities = entities != null ? entities.optJSONObject("description") : null;
                    if (descEntities != null) {
                        // Clear entity span indices from the replaced notice to avoid UI substring bounds errors.
                        JSONArray entityKeys = descEntities.names();
                        if (entityKeys != null) {
                            for (int i = 0; i < entityKeys.length(); i++) {
                                String k = entityKeys.optString(i, null);
                                if (k != null && descEntities.opt(k) instanceof JSONArray) {
                                    descEntities.put(k, new JSONArray());
                                }
                            }
                        }
                    }
                    modified = true;
                }

                String avatarUrl = fxUser.optString("avatar_url", "");
                if (!avatarUrl.isEmpty()) {
                    JSONObject avatar = userObj.optJSONObject("avatar");
                    if (avatar == null) {
                        avatar = new JSONObject();
                        userObj.put("avatar", avatar);
                    }
                    avatar.put("image_url", avatarUrl);
                    modified = true;
                }

                String bannerUrl = fxUser.optString("banner_url", "");
                if (!bannerUrl.isEmpty()) {
                    JSONObject banner = userObj.optJSONObject("banner");
                    if (banner == null) {
                        banner = new JSONObject();
                        userObj.put("banner", banner);
                    }
                    banner.put("image_url", bannerUrl);
                    modified = true;
                }
            } catch (Throwable ignored) {
            }
        }
        return modified;
    }

    static boolean isWithheldNotice(@Nullable String text) {
        if (text == null || text.isEmpty()) return false;
        String lower = text.toLowerCase(Locale.US);
        return lower.contains("withheld") || lower.contains("legal demand");
    }

    @Nullable
    private static String extractVar(HttpUrl url, String... keys) {
        try {
            String varsStr = url.queryParameter("variables");
            if (varsStr == null || varsStr.isEmpty()) return null;
            JSONObject vars = new JSONObject(varsStr);
            for (String key : keys) {
                String val = vars.optString(key, "");
                if (isDigits(val)) return val;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Nullable
    private static String extractStringVar(HttpUrl url, String key) {
        try {
            String varsStr = url.queryParameter("variables");
            if (varsStr == null || varsStr.isEmpty()) return null;
            JSONObject vars = new JSONObject(varsStr);
            String val = vars.optString(key, "");
            return val.isEmpty() ? null : val;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Nullable
    private static JSONObject fetchFallbackUser(String screenName, FallbackFetcher fetcher) {
        String key = screenName.toLowerCase(Locale.US);
        JSONObject cached = USER_CACHE.get(key);
        if (cached != null) return cached;

        String jsonStr = fetcher.fetchJson("/" + screenName);
        if (jsonStr == null) return null;
        try {
            JSONObject root = new JSONObject(jsonStr);
            JSONObject user = root.optJSONObject("user");
            if (user != null) {
                USER_CACHE.put(key, user);
                return user;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Nullable
    private static String fetchFallbackTweetText(String tweetId, FallbackFetcher fetcher) {
        String cached = TWEET_CACHE.get(tweetId);
        if (cached != null) return cached;

        String jsonStr = fetcher.fetchJson("/i/status/" + tweetId);
        if (jsonStr == null) return null;
        String formatted = parseFallbackResponse(jsonStr);
        if (formatted != null) {
            TWEET_CACHE.put(tweetId, formatted);
        }
        return formatted;
    }

    @Nullable
    private static String fetchFallbackJson(String path) {
        String baseUrl = getFallbackBaseUrl();
        if (baseUrl.isEmpty()) return null;
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }

        HttpURLConnection conn = null;
        try {
            URL url = new URL(baseUrl + path);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(FALLBACK_TIMEOUT_MS);
            conn.setReadTimeout(FALLBACK_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            conn.setRequestProperty("Accept", "application/json");

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            return readStreamUtf8(conn.getInputStream());
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    @Nullable
    static String parseFallbackResponse(String jsonStr) {
        try {
            JSONObject root = new JSONObject(jsonStr);
            JSONObject tweet = root.optJSONObject("tweet");
            if (tweet != null) {
                String text = tweet.optString("text", "");
                JSONObject author = tweet.optJSONObject("author");
                String screenName = author != null ? author.optString("screen_name", "") : "";
                String name = author != null ? author.optString("name", "") : "";
                if (!text.isEmpty()) {
                    StringBuilder sb = new StringBuilder();
                    sb.append("[Unblocked]");
                    if (!screenName.isEmpty()) sb.append(" @").append(screenName);
                    if (!name.isEmpty()) sb.append(" (").append(name).append(")");
                    sb.append(":\n").append(text);

                    JSONObject media = tweet.optJSONObject("media");
                    JSONArray allMedia = media != null ? media.optJSONArray("all") : null;
                    if (allMedia != null) {
                        for (int i = 0; i < allMedia.length(); i++) {
                            JSONObject item = allMedia.optJSONObject(i);
                            String mediaUrl = item != null ? item.optString("url", "") : "";
                            if (!mediaUrl.isEmpty()) sb.append("\n").append(mediaUrl);
                        }
                    }
                    return sb.toString();
                }
            }

            String vxText = root.optString("text", "");
            if (!vxText.isEmpty()) {
                String screenName = root.optString("user_screen_name", "");
                String name = root.optString("user_name", "");
                StringBuilder sb = new StringBuilder();
                sb.append("[Unblocked]");
                if (!screenName.isEmpty()) sb.append(" @").append(screenName);
                if (!name.isEmpty()) sb.append(" (").append(name).append(")");
                sb.append(":\n").append(vxText);
                return sb.toString();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static boolean isTelemetryOrRoutinePath(@Nullable String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        return path.startsWith("/1.1/jot/")
                || path.startsWith("/2/jot/")
                || path.startsWith("/1.1/client_event")
                || path.startsWith("/2/client_event")
                || path.startsWith("/2/badge_count/")
                || path.startsWith("/fleets/")
                || path.startsWith("/1.1/traffic/")
                || path.startsWith("/1.1/guest/activate")
                || path.startsWith("/1.1/oauth")
                || path.contains("/GenerateAttestation")
                || path.endsWith("/PinnedTimelinesQuery")
                || path.endsWith("/Hashflags");
    }

    static boolean isHomeTimelinePath(@Nullable String path) {
        return path != null && (path.endsWith("/HomeTimeline") || path.endsWith("/HomeLatestTimeline"));
    }

    static boolean isAudioSpacePath(@Nullable String path) {
        return path != null && (path.contains("Audiospace") || path.contains("AudioSpace"));
    }

    static boolean shouldReplayBlockedSpaceHttp(String host, @Nullable String path, int code) {
        if (code == 404 && path != null && path.startsWith("/1.1/live_video_stream/")) {
            return true;
        }
        if (code != 403 && code != 405 && code != 451) {
            return false;
        }
        return host.endsWith(".pscp.tv")
                || host.endsWith(".periscope.tv")
                || isAudioSpacePath(path)
                || (path != null && path.startsWith("/1.1/live_video_stream/"));
    }

    private static void markWithheldSpaceActive() {
        withheldSpaceUntilMs = System.currentTimeMillis() + WITHHELD_SPACE_WINDOW_MS;
    }

    private static boolean isWithinWithheldSpaceWindow() {
        return System.currentTimeMillis() <= withheldSpaceUntilMs;
    }

    private static List<String> extractLookupKeys(HttpUrl url) {
        List<String> keys = new ArrayList<>(4);
        String restId = extractVar(url, "rest_id", "userId", "postId", "focalTweetId", "tweetId");
        if (restId != null) {
            keys.add("id:" + restId);
        }
        String screenName = extractStringVar(url, "screen_name");
        if (screenName != null) {
            keys.add("sn:" + screenName.toLowerCase(Locale.US));
        }
        String spaceId = extractStringVar(url, "audio_space_id");
        if (spaceId != null) {
            keys.add("sp:" + spaceId);
        }
        return keys;
    }

    private static void recordWithheldUrlKeys(HttpUrl url, @Nullable String path) {
        long now = System.currentTimeMillis();
        for (String key : extractLookupKeys(url)) {
            WITHHELD_KEYS.put(key, now);
        }
        if (isAudioSpacePath(path) || (path != null && path.startsWith("/1.1/live_video_stream/"))) {
            markWithheldSpaceActive();
        }
    }

    static boolean hasActiveWithheldSignal(@Nullable String rawJson, @Nullable String path) {
        if (rawJson == null || rawJson.isEmpty()) {
            return false;
        }
        if (rawJson.contains("\"is_withheld_for_profile_policy\":true")
                || hasNonEmptyJsonArrayField(rawJson, "withheld_in_countries")
                || hasNonNullJsonStringField(rawJson, "withheld_scope")) {
            return true;
        }
        String lower = rawJson.toLowerCase(Locale.US);
        boolean mentionsWithheld = lower.contains("withheld");
        if ((rawJson.contains("TweetTombstone") || rawJson.contains("TweetUnavailable")) && mentionsWithheld) {
            return true;
        }
        if (rawJson.contains("\"UserUnavailable\"") && (mentionsWithheld || isAudioSpacePath(path))) {
            return true;
        }
        return mentionsWithheld && lower.contains("withheld in ");
    }

    private static boolean hasNonEmptyJsonArrayField(String json, String fieldName) {
        String key = "\"" + fieldName + "\"";
        int idx = 0;
        while ((idx = json.indexOf(key, idx)) != -1) {
            idx += key.length();
            int colon = json.indexOf(':', idx);
            if (colon == -1) {
                break;
            }
            int p = colon + 1;
            while (p < json.length() && Character.isWhitespace(json.charAt(p))) {
                p++;
            }
            if (p < json.length() && json.charAt(p) == '[') {
                int q = p + 1;
                while (q < json.length() && Character.isWhitespace(json.charAt(q))) {
                    q++;
                }
                if (q < json.length() && json.charAt(q) != ']') {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasNonNullJsonStringField(String json, String fieldName) {
        String key = "\"" + fieldName + "\"";
        int idx = 0;
        while ((idx = json.indexOf(key, idx)) != -1) {
            idx += key.length();
            int colon = json.indexOf(':', idx);
            if (colon == -1) {
                break;
            }
            int p = colon + 1;
            while (p < json.length() && Character.isWhitespace(json.charAt(p))) {
                p++;
            }
            if (p + 1 < json.length() && json.charAt(p) == '"' && json.charAt(p + 1) != '"') {
                return true;
            }
        }
        return false;
    }

    static boolean isWebSocketUpgrade(Request request, HttpUrl url) {
        return isWebSocketEndpoint(
                url.scheme(),
                url.host(),
                url.encodedPath(),
                request.header("Upgrade"),
                request.header("Sec-WebSocket-Key")
        );
    }

    static boolean isWebSocketEndpoint(
            @Nullable String scheme,
            @Nullable String host,
            @Nullable String path,
            @Nullable String upgradeHeader,
            @Nullable String secWebSocketKey
    ) {
        if ("ws".equalsIgnoreCase(scheme) || "wss".equalsIgnoreCase(scheme)) {
            return true;
        }
        if ("websocket".equalsIgnoreCase(upgradeHeader) || secWebSocketKey != null) {
            return true;
        }
        String lowerHost = safeTrim(host).toLowerCase(Locale.US);
        String cleanPath = path != null ? path : "";
        return lowerHost.startsWith("chat-ws.")
                || lowerHost.endsWith("-ws.x.com")
                || lowerHost.endsWith("-ws.twitter.com")
                || lowerHost.startsWith("chatman")
                || "/ws".equals(cleanPath)
                || cleanPath.startsWith("/ws/");
    }

    static boolean isStreamingRequest(Request request, HttpUrl url) {
        return isStreamingEndpoint(
                request.method(),
                url.encodedPath(),
                request.header("Accept")
        );
    }

    static boolean isStreamingEndpoint(
            @Nullable String method,
            @Nullable String path,
            @Nullable String acceptHeader
    ) {
        String cleanPath = path != null ? path : "";
        if ("/live-chat".equals(cleanPath)
                || cleanPath.startsWith("/live-chat/")
                || cleanPath.startsWith("/2/live_pipeline/")
                || cleanPath.startsWith("/1.1/live_pipeline/")
                || ("GET".equalsIgnoreCase(method) && cleanPath.contains("/janus/"))) {
            return true;
        }
        if (acceptHeader != null) {
            String lower = acceptHeader.toLowerCase(Locale.US);
            return lower.contains("text/event-stream") || lower.contains("application/x-ndjson");
        }
        return false;
    }

    static boolean isXApiHost(String host) {
        return host.equals("api.x.com")
                || host.equals("api.twitter.com")
                || host.equals("x.com")
                || host.equals("twitter.com")
                || host.endsWith(".x.com")
                || host.endsWith(".twitter.com")
                || host.equals("pscp.tv")
                || host.endsWith(".pscp.tv")
                || host.equals("periscope.tv")
                || host.endsWith(".periscope.tv");
    }

    private static String readStreamUtf8(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static boolean isDigits(@Nullable String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    private static boolean containsWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) return true;
        }
        return false;
    }

    private static String urlDecodeUtf8(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8.name());
        } catch (UnsupportedEncodingException | IllegalArgumentException ignored) {
            return value;
        }
    }

    private static String safeTrim(@Nullable String s) {
        return s == null ? "" : s.trim();
    }
}
