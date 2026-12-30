package app.morphe.extension.newx.misc;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.zip.GZIPInputStream;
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
import java.lang.reflect.Method;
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
    static final String DEFAULT_RELAY_URL = "https://x-relay-withheld.mr-ahmad-96.workers.dev";
    static final String DEFAULT_FALLBACK_URL = "https://api.fxtwitter.com";

    private static final int MAX_JSON_BYTES = 4 * 1024 * 1024;
    private static final int FALLBACK_TIMEOUT_MS = 6000;
    private static final int CACHE_LIMIT = 256;
    private static final long WITHHELD_SPACE_WINDOW_MS = 15L * 60L * 1000L;
    private static final long CONFIRMED_EMPTY_POST_TTL_MS = 10L * 60L * 1000L;
    private static final int MAX_CONFIRMED_EMPTY_POSTS = 256;
    private static final Map<String, Long> CONFIRMED_EMPTY_POSTS =
            Collections.synchronizedMap(new LinkedHashMap<String, Long>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
                    return size() > MAX_CONFIRMED_EMPTY_POSTS;
                }
            });
    private static final long RELAY_RETRY_BACKOFF_MS = 15L * 1000L;
    private static final int RELAY_FAILURE_THRESHOLD = 3;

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
    private static volatile int consecutiveRelayFailures;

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

    static String defaultRelayUrl() {
        return DEFAULT_RELAY_URL;
    }

    static boolean defaultSelectiveRelay() {
        return true;
    }

    static String getRelayUrl() {
        ensureSettingsLoaded();
        String fallback = safeTrim(defaultRelayUrl());
        if (!SettingsRegistry.isLoaded()) return fallback;
        return safeTrim(SettingsRegistry.getStringOrDefault(SETTING_RELAY_URL, fallback));
    }

    static boolean isSelectiveRelayEnabled() {
        ensureSettingsLoaded();
        if (!SettingsRegistry.isLoaded()) return defaultSelectiveRelay();
        return SettingsRegistry.getBooleanOrDefault(SETTING_SELECTIVE_RELAY, defaultSelectiveRelay());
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
        boolean isApiHost = isXApiHost(host);
        boolean isMediaHost = "video.twimg.com".equals(host);
        if (!isApiHost && !isMediaHost) {
            return url.openConnection();
        }
        boolean isSpaceMedia = isSpaceMediaHostOrPath(host, path);

        ProxyConfig config = parseProxyConfig(getProxyUrl());
        Proxy proxy = config != null
                ? new Proxy(config.type, InetSocketAddress.createUnresolved(config.host, config.port))
                : null;
        String relayUrl = isRelayUsable() ? getRelayUrl() : "";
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
                    boolean eagerRelay = (!isSelectiveRelayEnabled() && isSpaceMedia)
                            || (isSpaceMedia && isWithinWithheldSpaceWindow());
                    if (eagerRelay) {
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
                    } else if (isSelectiveRelayEnabled()) {
                        URLConnection directConn = proxy != null ? url.openConnection(proxy) : url.openConnection();
                        if (directConn instanceof HttpURLConnection) {
                            return new SelectiveMediaHttpURLConnection(
                                    (HttpURLConnection) directConn,
                                    url,
                                    relayedUrl,
                                    targetHost,
                                    proxy,
                                    isSpaceMedia
                            );
                        }
                        return directConn;
                    }
                }
            }
        }
        return proxy != null ? url.openConnection(proxy) : url.openConnection();
    }

    private static class RelayedHttpURLConnection extends HttpURLConnection {
        protected HttpURLConnection delegate;
        protected final URL originalUrl;

        RelayedHttpURLConnection(HttpURLConnection delegate, URL originalUrl) {
            super(originalUrl);
            this.delegate = delegate;
            this.originalUrl = originalUrl;
        }

        protected void ensureReadyForResponse() {}

        @Override public URL getURL() { return originalUrl; }
        @Override public void connect() throws IOException { delegate.connect(); }
        @Override public void disconnect() { delegate.disconnect(); }
        @Override public boolean usingProxy() { return delegate.usingProxy(); }
        @Override public InputStream getInputStream() throws IOException { ensureReadyForResponse(); return delegate.getInputStream(); }
        @Override public InputStream getErrorStream() { ensureReadyForResponse(); return delegate.getErrorStream(); }
        @Override public OutputStream getOutputStream() throws IOException { return delegate.getOutputStream(); }
        @Override public int getResponseCode() throws IOException { ensureReadyForResponse(); return delegate.getResponseCode(); }
        @Override public String getResponseMessage() throws IOException { ensureReadyForResponse(); return delegate.getResponseMessage(); }
        @Override public void setRequestMethod(String method) throws ProtocolException { delegate.setRequestMethod(method); }
        @Override public String getRequestMethod() { return delegate.getRequestMethod(); }
        @Override public void setRequestProperty(String key, String value) { delegate.setRequestProperty(key, value); }
        @Override public void addRequestProperty(String key, String value) { delegate.addRequestProperty(key, value); }
        @Override public String getRequestProperty(String key) { return delegate.getRequestProperty(key); }
        @Override public Map<String, List<String>> getRequestProperties() { return delegate.getRequestProperties(); }
        @Override public String getHeaderField(String name) { ensureReadyForResponse(); return delegate.getHeaderField(name); }
        @Override public String getHeaderField(int n) { ensureReadyForResponse(); return delegate.getHeaderField(n); }
        @Override public String getHeaderFieldKey(int n) { ensureReadyForResponse(); return delegate.getHeaderFieldKey(n); }
        @Override public Map<String, List<String>> getHeaderFields() { ensureReadyForResponse(); return delegate.getHeaderFields(); }
        @Override public int getHeaderFieldInt(String name, int Default) { ensureReadyForResponse(); return delegate.getHeaderFieldInt(name, Default); }
        @Override public long getHeaderFieldLong(String name, long Default) { ensureReadyForResponse(); return delegate.getHeaderFieldLong(name, Default); }
        @Override public long getHeaderFieldDate(String name, long Default) { ensureReadyForResponse(); return delegate.getHeaderFieldDate(name, Default); }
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
        @Override public String getContentType() { ensureReadyForResponse(); return delegate.getContentType(); }
        @Override public String getContentEncoding() { ensureReadyForResponse(); return delegate.getContentEncoding(); }
        @Override public int getContentLength() { ensureReadyForResponse(); return delegate.getContentLength(); }
        @Override public long getContentLengthLong() { ensureReadyForResponse(); return delegate.getContentLengthLong(); }
        @Override public Permission getPermission() throws IOException { return delegate.getPermission(); }
        @Override public void setAllowUserInteraction(boolean allowuserinteraction) { delegate.setAllowUserInteraction(allowuserinteraction); }
        @Override public boolean getAllowUserInteraction() { return delegate.getAllowUserInteraction(); }
        @Override public void setIfModifiedSince(long ifmodifiedsince) { delegate.setIfModifiedSince(ifmodifiedsince); }
        @Override public long getIfModifiedSince() { return delegate.getIfModifiedSince(); }
        @Override public long getExpiration() { return delegate.getExpiration(); }
        @Override public long getDate() { return delegate.getDate(); }
        @Override public long getLastModified() { return delegate.getLastModified(); }
    }

    private static final class SelectiveMediaHttpURLConnection extends RelayedHttpURLConnection {
        private final URL relayedUrl;
        private final String targetHost;
        @Nullable private final Proxy proxy;
        private final boolean spaceMedia;
        private final LinkedHashMap<String, List<String>> requestProperties = new LinkedHashMap<>();
        private String method = "GET";
        private int connectTimeout = -1;
        private int readTimeout = -1;
        @Nullable private Boolean followRedirects;
        @Nullable private Boolean useCachesOverride;
        @Nullable private Boolean doInputOverride;
        private boolean outputUsed = false;
        private boolean failoverChecked = false;
        private boolean usingRelay = false;

        SelectiveMediaHttpURLConnection(
                HttpURLConnection directDelegate,
                URL originalUrl,
                URL relayedUrl,
                String targetHost,
                @Nullable Proxy proxy,
                boolean spaceMedia
        ) {
            super(directDelegate, originalUrl);
            this.relayedUrl = relayedUrl;
            this.targetHost = targetHost;
            this.proxy = proxy;
            this.spaceMedia = spaceMedia;
        }

        @Override
        protected void ensureReadyForResponse() {
            if (failoverChecked) {
                return;
            }
            failoverChecked = true;
            if (outputUsed || ("POST".equalsIgnoreCase(method) && getDoOutput()) || !isRelayUsable()) {
                return;
            }
            try {
                int code = delegate.getResponseCode();
                if (!shouldReplayBlockedMediaHttp(targetHost.toLowerCase(Locale.US), originalUrl.getPath(), code, spaceMedia)) {
                    return;
                }
                HttpURLConnection relayedConn = null;
                try {
                    URLConnection conn = proxy != null ? relayedUrl.openConnection(proxy) : relayedUrl.openConnection();
                    if (!(conn instanceof HttpURLConnection)) {
                        return;
                    }
                    relayedConn = (HttpURLConnection) conn;
                    relayedConn.setRequestMethod(method);
                    if (connectTimeout >= 0) relayedConn.setConnectTimeout(connectTimeout);
                    if (readTimeout >= 0) relayedConn.setReadTimeout(readTimeout);
                    if (followRedirects != null) relayedConn.setInstanceFollowRedirects(followRedirects);
                    if (useCachesOverride != null) relayedConn.setUseCaches(useCachesOverride);
                    if (doInputOverride != null) relayedConn.setDoInput(doInputOverride);
                    if (ifModifiedSince > 0L) relayedConn.setIfModifiedSince(ifModifiedSince);
                    for (Map.Entry<String, List<String>> entry : requestProperties.entrySet()) {
                        for (String val : entry.getValue()) {
                            relayedConn.addRequestProperty(entry.getKey(), val);
                        }
                    }
                    relayedConn.setRequestProperty("X-Relay-Target-Host", targetHost);
                    int relayCode = relayedConn.getResponseCode();
                    if (relayCode >= 500) {
                        markRelayFailure();
                        relayedConn.disconnect();
                        return;
                    }
                    if (relayCode < 400) {
                        delegate.disconnect();
                        delegate = relayedConn;
                        usingRelay = true;
                        lastMediaTargetHost = targetHost;
                        if (spaceMedia) {
                            markWithheldSpaceActive();
                        }
                    } else {
                        relayedConn.disconnect();
                    }
                } catch (IOException | RuntimeException ignored) {
                    markRelayFailure();
                    if (relayedConn != null) {
                        relayedConn.disconnect();
                    }
                }
            } catch (IOException ignored) {
            }
        }

        @Override public URL getURL() { return usingRelay ? originalUrl : delegate.getURL(); }
        @Override public void connect() throws IOException { delegate.connect(); ensureReadyForResponse(); }
        @Override public OutputStream getOutputStream() throws IOException { outputUsed = true; return delegate.getOutputStream(); }
        @Override public void setRequestMethod(String m) throws ProtocolException { this.method = m; delegate.setRequestMethod(m); }
        @Override public void setRequestProperty(String key, String value) {
            if (key != null && value != null) {
                List<String> list = new ArrayList<>(1);
                list.add(value);
                requestProperties.put(key, list);
            }
            delegate.setRequestProperty(key, value);
        }
        @Override public void addRequestProperty(String key, String value) {
            if (key != null && value != null) {
                requestProperties.computeIfAbsent(key, k -> new ArrayList<>(1)).add(value);
            }
            delegate.addRequestProperty(key, value);
        }
        @Override public void setConnectTimeout(int timeout) { this.connectTimeout = timeout; delegate.setConnectTimeout(timeout); }
        @Override public void setReadTimeout(int timeout) { this.readTimeout = timeout; delegate.setReadTimeout(timeout); }
        @Override public void setInstanceFollowRedirects(boolean follow) { this.followRedirects = follow; delegate.setInstanceFollowRedirects(follow); }
        @Override public void setDoInput(boolean doinput) { this.doInputOverride = doinput; delegate.setDoInput(doinput); }
        @Override public void setUseCaches(boolean usecaches) { this.useCachesOverride = usecaches; delegate.setUseCaches(usecaches); }
        @Override public void setIfModifiedSince(long ifmodifiedsince) { super.setIfModifiedSince(ifmodifiedsince); delegate.setIfModifiedSince(ifmodifiedsince); }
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
            if (isWebSocketUpgrade(request, origUrl) || isStreamingRequest(request, origUrl)) {
                return chain.proceed(request);
            }
            boolean apiHost = isXApiHost(host);
            boolean blockedMediaHost = !apiHost && "video.twimg.com".equals(host);
            if (!apiHost && !blockedMediaHost) {
                return chain.proceed(request);
            }

            if (apiHost && (isGraphQlPath(path) || isRestApiJsonPath(path))) {
                request = normalizeAcceptEncodingForInspection(request);
            }

            HttpUrl relayBase = parseValidRelayBase(host);
            if (isSelectiveRelayEnabled() || blockedMediaHost) {
                if (isTelemetryOrRoutinePath(path)) {
                    return chain.proceed(request);
                }
                if (apiHost && relayBase != null && isReplayable(request)
                        && shouldPreRelay(request, host, path, origUrl)) {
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
                        && shouldReplayBlockedMediaHttp(host, path, directResp.code(), isSpaceMediaHostOrPath(host, path))
                        && isReplayable(request)) {
                    Response relayedResp = tryRelay(chain, request, relayBase);
                    if (relayedResp != null && relayedResp.isSuccessful()) {
                        if (isSpaceMediaHostOrPath(host, path)) {
                            markWithheldSpaceActive();
                        }
                        directResp.close();
                        return relayedResp;
                    }
                    if (relayedResp != null) {
                        relayedResp.close();
                    }
                }
                if (!apiHost) {
                    return directResp;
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
        if (relayBase == null || System.currentTimeMillis() < relayRetryAfterMs || isChainCallCanceled(chain)) {
            return null;
        }
        try {
            Response relayed = chain.proceed(toRelayedRequest(request, relayBase));
            if (relayed.code() >= 500) {
                relayed.close();
                markRelayFailure();
                return null;
            }
            markRelaySuccess();
            return relayed;
        } catch (IOException ioe) {
            if (!isChainCallCanceled(chain) && !isCanceledException(ioe)) {
                markRelayFailure();
            }
            return null;
        }
    }

    private static boolean isChainCallCanceled(@Nullable Interceptor.Chain chain) {
        if (chain == null) {
            return false;
        }
        try {
            Object call = chain.getClass().getMethod("call").invoke(chain);
            if (call != null) {
                Object canceled = call.getClass().getMethod("isCanceled").invoke(call);
                return Boolean.TRUE.equals(canceled);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean isCanceledException(@Nullable IOException ioe) {
        if (ioe == null) {
            return false;
        }
        String msg = ioe.getMessage();
        return msg != null && msg.toLowerCase(Locale.US).contains("canceled");
    }

    private static void markRelaySuccess() {
        consecutiveRelayFailures = 0;
        relayRetryAfterMs = 0L;
    }

    private static synchronized void markRelayFailure() {
        consecutiveRelayFailures++;
        if (consecutiveRelayFailures >= RELAY_FAILURE_THRESHOLD) {
            relayRetryAfterMs = System.currentTimeMillis() + RELAY_RETRY_BACKOFF_MS;
            consecutiveRelayFailures = 0;
        }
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

    private static Request normalizeAcceptEncodingForInspection(Request request) {
        String acceptEncoding = request.header("Accept-Encoding");
        if (acceptEncoding == null || acceptEncoding.isEmpty()) {
            return request;
        }
        String lower = acceptEncoding.toLowerCase(Locale.US);
        // If an R8-obfuscated Brotli/compression interceptor ran before BypassInterceptor and
        // added Accept-Encoding: br/deflate/zstd, remove the header so OkHttp's BridgeInterceptor
        // transparently negotiates gzip and strips Content-Encoding before BypassInterceptor reads it.
        if (lower.contains("br") || lower.contains("zstd") || lower.contains("deflate")) {
            return request.newBuilder()
                    .removeHeader("Accept-Encoding")
                    .build();
        }
        return request;
    }

    private static boolean shouldPreRelay(Request request, String host, String path, HttpUrl url) {
        if ((host.endsWith(".pscp.tv") || host.endsWith(".periscope.tv")
                || path.startsWith("/1.1/live_video_stream/status/")
                || path.startsWith("/1.1/broadcasts/"))
                && isWithinWithheldSpaceWindow()) {
            return true;
        }
        JSONObject bodyJson = extractGraphQlPostBody(request, path);
        JSONObject bodyVars = bodyJson != null ? bodyJson.optJSONObject("variables") : null;
        String bodyOpName = bodyJson != null ? bodyJson.optString("operationName", "") : null;
        String opName = extractGraphQlOperationName(
                path,
                url.queryParameter("operationName"),
                firstNonEmptyHeader(request, "X-APOLLO-OPERATION-NAME", "X-GraphQL-Operation-Name"),
                bodyOpName
        );
        if (isPreRelayTimelineOperation(path, opName)) {
            return true;
        }
        for (String key : extractLookupKeys(url, bodyVars)) {
            if (WITHHELD_KEYS.containsKey(key)) {
                if (isAudioSpacePath(path)) {
                    markWithheldSpaceActive();
                }
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static String firstNonEmptyHeader(Request request, String... names) {
        for (String name : names) {
            String value = request.header(name);
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return null;
    }

    private static Response maybePatchGraphQlResponse(HttpUrl origUrl, Response response) throws IOException {
        if (!isPatchableGraphQlResponse(origUrl, response)) {
            return response;
        }
        String rawJson;
        try {
            rawJson = readPeekedBodyUtf8(response, MAX_JSON_BYTES);
        } catch (IOException | RuntimeException ignored) {
            return response;
        }
        String outputJson = rewriteGraphQlJson(
                rawJson,
                extractVar(origUrl, "rest_id", "postId", "focalTweetId", "tweetId", "tweet_id"),
                extractStringVar(origUrl, "screen_name", "screenName"),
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
            rawJson = readPeekedBodyUtf8(directResp, MAX_JSON_BYTES);
        } catch (IOException | RuntimeException ignored) {
            return directResp;
        }

        String path = origUrl.encodedPath();
        JSONObject bodyJson = extractGraphQlPostBody(request, path);
        JSONObject bodyVars = bodyJson != null ? bodyJson.optJSONObject("variables") : null;
        String bodyOpName = bodyJson != null ? bodyJson.optString("operationName", "") : null;
        String opName = extractGraphQlOperationName(
                path,
                origUrl.queryParameter("operationName"),
                firstNonEmptyHeader(request, "X-APOLLO-OPERATION-NAME", "X-GraphQL-Operation-Name"),
                bodyOpName
        );

        boolean activeSignal = hasActiveWithheldSignal(rawJson, path);
        boolean emptyProfileTimeline = !activeSignal
                && relayBase != null
                && isReplayable(request)
                && shouldReplayEmptyUserTimeline(path, opName, origUrl, bodyVars, rawJson);

        if (!activeSignal && !emptyProfileTimeline) {
            return directResp;
        }
        if (activeSignal) {
            recordWithheldUrlKeys(origUrl, bodyVars, path);
            recordWithheldResponseKeys(rawJson);
        }

        if (relayBase != null && isReplayable(request)) {
            Response relayedResp = tryRelay(chain, request, relayBase);
            if (relayedResp != null && relayedResp.isSuccessful()) {
                if (emptyProfileTimeline) {
                    try {
                        String relayedJson = readPeekedBodyUtf8(relayedResp, MAX_JSON_BYTES);
                        if (hasTimelinePostContent(relayedJson) || hasActiveWithheldSignal(relayedJson, path)) {
                            recordWithheldUrlKeys(origUrl, bodyVars, path);
                            recordWithheldResponseKeys(relayedJson);
                        } else if (isSinglePostLookupOperation(path, opName)) {
                            String postId = extractVarFromBodyOrUrl(origUrl, bodyVars, "rest_id", "postId", "post_id", "tweetId", "tweet_id");
                            markConfirmedEmptyPost(postId);
                        }
                    } catch (IOException | RuntimeException ignored) {
                    }
                }
                directResp.close();
                return maybePatchGraphQlResponse(origUrl, relayedResp);
            }
            if (relayedResp != null) {
                relayedResp.close();
            }
        }
        if (emptyProfileTimeline) {
            return directResp;
        }

        String contentEncoding = directResp.header("Content-Encoding");
        String fullJson = readResponseBodyUtf8(body, contentEncoding);
        MediaType contentType = body.contentType();
        directResp.close();
        String outputJson = rewriteGraphQlJson(
                fullJson,
                extractVar(origUrl, "rest_id", "postId", "focalTweetId", "tweetId", "tweet_id"),
                extractStringVar(origUrl, "screen_name", "screenName"),
                DEFAULT_FETCHER
        );
        return directResp.newBuilder()
                .body(ResponseBody.create(outputJson, contentType))
                .removeHeader("Content-Length")
                .removeHeader("Content-Encoding")
                .build();
    }

    static boolean isGraphQlPath(String path) {
        return path != null && ("/graphql".equals(path) || path.contains("/graphql/"));
    }

    static boolean isRestApiJsonPath(@Nullable String path) {
        return path != null
                && (path.startsWith("/1.1/") || path.startsWith("/2/"))
                && !isTelemetryOrRoutinePath(path);
    }

    static boolean isJsonContentSubtype(String subtype) {
        if (subtype == null) {
            return false;
        }
        String normalized = subtype.toLowerCase(Locale.US);
        return "json".equals(normalized) || normalized.endsWith("+json");
    }

    static boolean isSupportedContentEncoding(@Nullable String contentEncoding) {
        if (contentEncoding == null || contentEncoding.trim().isEmpty()) {
            return true;
        }
        String normalized = contentEncoding.trim().toLowerCase(Locale.US);
        return "identity".equals(normalized) || "gzip".equals(normalized);
    }

    private static boolean isPatchableGraphQlResponse(HttpUrl url, Response response) {
        String host = url.host().toLowerCase(Locale.US);
        String path = url.encodedPath();
        if ((!"api.x.com".equals(host) && !"api.twitter.com".equals(host)
                && !"x.com".equals(host) && !"twitter.com".equals(host))
                || (!isGraphQlPath(path) && !isRestApiJsonPath(path))
                || !response.isSuccessful()) {
            return false;
        }
        ResponseBody body = response.body();
        if (body == null) {
            return false;
        }
        if (!isSupportedContentEncoding(response.header("Content-Encoding"))) {
            return false;
        }
        MediaType contentType = body.contentType();
        if (contentType == null || !isJsonContentSubtype(contentType.subtype())) {
            return false;
        }
        long length = body.contentLength();
        return length < 0 || length <= MAX_JSON_BYTES;
    }

    private static String readPeekedBodyUtf8(Response response, int maxBytes) throws IOException {
        ResponseBody peeked = response.peekBody(maxBytes);
        return readResponseBodyUtf8(peeked, response.header("Content-Encoding"));
    }

    private static String readResponseBodyUtf8(ResponseBody body, @Nullable String contentEncoding) throws IOException {
        if (contentEncoding != null && "gzip".equalsIgnoreCase(contentEncoding.trim())) {
            return gunzipUtf8(body.bytes());
        }
        return body.string();
    }

    static String gunzipUtf8(byte[] compressed) throws IOException {
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            return readStreamUtf8(gzip);
        }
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
            String restId = firstDigitId(
                    obj.optString("rest_id", ""),
                    obj.optString("tweet_id", ""),
                    obj.optString("post_id", ""),
                    obj.optString("id_str", ""),
                    extractEntryTweetId(obj.optString("entryId", ""))
            );
            String nextTweetId = restId != null ? restId : contextTweetId;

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
            } else if ("User".equals(typeName)) {
                if (patchWithheldUserObject(obj, contextScreenName, fetcher)) {
                    changed = true;
                }
            }
            if (!"User".equals(typeName) && patchRestWithheldFields(obj)) {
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

        boolean needsProfileFallback = isWithheldNotice(currentBio)
                || (currentBio.isEmpty() && (hasWithheldScope || hasPolicyWithheld));
        JSONObject fxUser = (needsProfileFallback && !screenName.isEmpty())
                ? fetchFallbackUser(screenName, fetcher)
                : null;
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
        return lower.contains("withheld") || lower.contains("legal demand") || lower.contains("country-withheld");
    }

    private static String extractEntryTweetId(String entryId) {
        if (entryId == null || entryId.isEmpty()) {
            return "";
        }
        String candidate = null;
        if (entryId.startsWith("tweet-")) {
            candidate = entryId.substring("tweet-".length());
        } else if (entryId.startsWith("post-")) {
            candidate = entryId.substring("post-".length());
        }
        return isDigits(candidate) ? candidate : "";
    }

    @Nullable
    private static String firstDigitId(String... values) {
        for (String v : values) {
            if (isDigits(v)) {
                return v;
            }
        }
        return null;
    }

    private static boolean patchRestWithheldFields(JSONObject obj) {
        boolean modified = false;
        try {
            JSONArray withheldCountries = obj.optJSONArray("withheld_in_countries");
            if (withheldCountries != null && withheldCountries.length() > 0) {
                obj.put("withheld_in_countries", new JSONArray());
                modified = true;
            }
            if (!obj.optString("withheld_scope", "").isEmpty()) {
                obj.remove("withheld_scope");
                modified = true;
            }
            if (obj.optBoolean("is_withheld_for_profile_policy", false)) {
                obj.put("is_withheld_for_profile_policy", false);
                modified = true;
            }
            if (modified) {
                recordWithheldObjectKeys(obj);
            }
        } catch (Throwable ignored) {
        }
        return modified;
    }

    @Nullable
    private static String extractVar(HttpUrl url, String... keys) {
        try {
            String varsStr = url.queryParameter("variables");
            if (varsStr != null && !varsStr.isEmpty()) {
                JSONObject vars = new JSONObject(varsStr);
                for (String key : keys) {
                    String val = vars.optString(key, "");
                    if (isDigits(val)) return val;
                }
            }
        } catch (Throwable ignored) {
        }
        for (String key : keys) {
            String qp = url.queryParameter(key);
            if (isDigits(qp)) return qp;
        }
        return null;
    }

    @Nullable
    private static String extractStringVar(HttpUrl url, String... keys) {
        try {
            String varsStr = url.queryParameter("variables");
            if (varsStr != null && !varsStr.isEmpty()) {
                JSONObject vars = new JSONObject(varsStr);
                for (String key : keys) {
                    if (!vars.isNull(key)) {
                        String val = vars.optString(key, "");
                        if (!val.isEmpty() && !"null".equalsIgnoreCase(val)) return val;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        for (String key : keys) {
            String qp = url.queryParameter(key);
            if (qp != null && !qp.isEmpty()) return qp;
        }
        return null;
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
        if (path == null || path.isEmpty()) {
            return false;
        }
        if (path.endsWith("/HomeTimeline")
                || path.endsWith("/HomeLatestTimeline")
                || path.endsWith("/HomeTimelineQuery")
                || path.endsWith("/HomeLatestTimelineQuery")
                || path.startsWith("/2/timeline/home")) {
            return true;
        }
        String op = extractGraphQlOperationName(path, null, null);
        return isHomeTimelineOperationName(op);
    }

    @Nullable
    private static JSONObject extractGraphQlPostBody(Request request, @Nullable String path) {
        if (!"POST".equalsIgnoreCase(request.method()) || !isGraphQlPath(path)) {
            return null;
        }
        RequestBody body = request.body();
        if (body == null || body.isOneShot()) {
            return null;
        }
        try {
            Class<?> bufferClass = Class.forName("okio.Buffer");
            Object buffer = bufferClass.getDeclaredConstructor().newInstance();
            Class<?> sinkClass = Class.forName("okio.BufferedSink");
            Method writeTo = RequestBody.class.getMethod("writeTo", sinkClass);
            writeTo.invoke(body, buffer);
            Method sizeMethod = bufferClass.getMethod("size");
            Object sizeObj = sizeMethod.invoke(buffer);
            if (sizeObj instanceof Long && ((Long) sizeObj) > 256L * 1024L) {
                return null;
            }
            Method readUtf8 = bufferClass.getMethod("readUtf8");
            Object textObj = readUtf8.invoke(buffer);
            if (textObj instanceof String) {
                String trimmed = ((String) textObj).trim();
                if (trimmed.startsWith("{")) {
                    return new JSONObject(trimmed);
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Nullable
    static String extractGraphQlOperationName(
            @Nullable String path,
            @Nullable String queryOpName,
            @Nullable String headerOpName
    ) {
        return extractGraphQlOperationName(path, queryOpName, headerOpName, null);
    }

    @Nullable
    static String extractGraphQlOperationName(
            @Nullable String path,
            @Nullable String queryOpName,
            @Nullable String headerOpName,
            @Nullable String bodyOpName
    ) {
        String candidate = safeTrim(headerOpName);
        if (!candidate.isEmpty()) {
            return candidate;
        }
        candidate = safeTrim(queryOpName);
        if (!candidate.isEmpty()) {
            return candidate;
        }
        candidate = safeTrim(bodyOpName);
        if (!candidate.isEmpty()) {
            return candidate;
        }
        if (path == null || path.isEmpty()) {
            return null;
        }
        int gqlIdx = path.indexOf("/graphql/");
        if (gqlIdx >= 0) {
            int lastSlash = path.lastIndexOf('/');
            if (lastSlash >= gqlIdx + "/graphql/".length() && lastSlash + 1 < path.length()) {
                return path.substring(lastSlash + 1);
            }
        }
        return null;
    }

    private static String normalizeOperationName(@Nullable String opName) {
        if (opName == null) {
            return "";
        }
        String s = opName.trim();
        if (s.startsWith("Get") && s.length() > 3) {
            s = s.substring(3);
        }
        if (s.length() > 2
                && s.charAt(s.length() - 2) == 'V'
                && Character.isDigit(s.charAt(s.length() - 1))) {
            s = s.substring(0, s.length() - 2);
        }
        if (s.endsWith("Query") && s.length() > 5) {
            s = s.substring(0, s.length() - 5);
        }
        return s;
    }

    private static boolean isHomeTimelineOperationName(@Nullable String opName) {
        String normalized = normalizeOperationName(opName);
        return "HomeTimeline".equals(normalized)
                || "HomeLatestTimeline".equals(normalized)
                || "HomeTimelineLatest".equals(normalized)
                || "HomeTimelineSubscriptions".equals(normalized)
                || "FollowingTimeline".equals(normalized)
                || "RankedFollowingTimeline".equals(normalized)
                || "ForYouTimeline".equals(normalized);
    }

    /**
     * Multi-author feed timelines where X's backend silently omits posts from country-withheld
     * accounts before building the response (no tombstone or withheld marker is emitted), so
     * direct-first inspection cannot detect omission and the feed request must pre-relay.
     */
    static boolean isPreRelayTimelineOperation(@Nullable String path, @Nullable String opName) {
        if (isHomeTimelinePath(path) || isHomeTimelineOperationName(opName)) {
            return true;
        }
        if (path != null && (path.startsWith("/2/search/adaptive")
                || path.equals("/1.1/help/settings.json")
                || path.equals("/1.1/account/settings.json")
                || path.endsWith("/HomeTimelineFilters")
                || path.endsWith("/TimelineByIdQuery")
                || path.endsWith("/TimelineById")
                || path.endsWith("/ListLatestTweetsTimeline")
                || path.endsWith("/ListTweetsTimeline")
                || path.endsWith("/ListsTimelineQuery")
                || path.endsWith("/ListsTimeline")
                || path.endsWith("/SearchTimelineQuery")
                || path.endsWith("/SearchTimeline")
                || path.endsWith("/GetUsersAvatarsByIds"))) {
            return true;
        }
        String effectiveOp = opName != null ? opName : extractGraphQlOperationName(path, null, null, null);
        String normalized = normalizeOperationName(effectiveOp);
        return "HomeTimelineFilters".equals(normalized)
                || "TimelineById".equals(normalized)
                || "ListLatestTweetsTimeline".equals(normalized)
                || "ListTweetsTimeline".equals(normalized)
                || "ListsTimeline".equals(normalized)
                || "ListTimeline".equals(normalized)
                || "SearchTimeline".equals(normalized)
                || "UsersAvatarsByIds".equals(normalized);
    }

    static boolean isUserProfileTimelineOperation(@Nullable String path, @Nullable String opName) {
        String effectiveOp = opName != null ? opName : extractGraphQlOperationName(path, null, null, null);
        String normalized = normalizeOperationName(effectiveOp);
        if (normalized.isEmpty() || "UserProfileLiveTimelineEntryIds".equals(normalized)) {
            return false;
        }
        return "UserTweets".equals(normalized)
                || "UserTweetsAndReplies".equals(normalized)
                || "UserMedia".equals(normalized)
                || "UserMediaTimeline".equals(normalized)
                || "UserHighlightsTweets".equals(normalized)
                || "UserLikes".equals(normalized)
                || "UserPosts".equals(normalized)
                || "UserPostsAndReplies".equals(normalized)
                || "ProfilePosts".equals(normalized)
                || "ProfileTweets".equals(normalized)
                || "UserArticlesTweets".equals(normalized)
                || (normalized.startsWith("UserProfile") && normalized.contains("Timeline"))
                || (normalized.startsWith("ProfileUser") && normalized.contains("Timeline"))
                || (normalized.startsWith("User") && (normalized.contains("Tweets") || normalized.contains("Posts") || normalized.contains("Media")));
    }

    static boolean hasTimelinePostContent(@Nullable String rawJson) {
        if (rawJson == null || rawJson.isEmpty()) {
            return false;
        }
        return rawJson.contains("\"tweet_results\"")
                || rawJson.contains("\"post_results\"")
                || rawJson.contains("\"__typename\":\"Tweet\"")
                || rawJson.contains("\"__typename\":\"TweetWithVisibilityResults\"")
                || rawJson.contains("\"__typename\":\"TimelineTweet\"")
                || rawJson.contains("\"__typename\":\"Post\"")
                || rawJson.contains("\"__typename\":\"TimelinePost\"")
                || rawJson.contains("\"full_text\":");
    }

    static boolean isSinglePostLookupOperation(@Nullable String path, @Nullable String opName) {
        String effectiveOp = opName != null ? opName : extractGraphQlOperationName(path, null, null, null);
        String normalized = normalizeOperationName(effectiveOp);
        return "PostById".equals(normalized)
                || "TweetResultByRestId".equals(normalized)
                || "TweetByRestId".equals(normalized);
    }

    static boolean isConfirmedEmptyPost(@Nullable String postId) {
        if (postId == null || postId.isEmpty()) {
            return false;
        }
        Long expiresAt = CONFIRMED_EMPTY_POSTS.get(postId);
        if (expiresAt == null) {
            return false;
        }
        if (System.currentTimeMillis() > expiresAt) {
            CONFIRMED_EMPTY_POSTS.remove(postId);
            return false;
        }
        return true;
    }

    static void markConfirmedEmptyPost(@Nullable String postId) {
        if (postId != null && !postId.isEmpty()) {
            CONFIRMED_EMPTY_POSTS.put(postId, System.currentTimeMillis() + CONFIRMED_EMPTY_POST_TTL_MS);
        }
    }

    static void clearConfirmedEmptyPostsForTests() {
        CONFIRMED_EMPTY_POSTS.clear();
    }

    static boolean shouldReplayEmptyUserTimeline(
            @Nullable String path,
            @Nullable String opName,
            @Nullable HttpUrl url,
            @Nullable JSONObject bodyVars,
            @Nullable String rawJson
    ) {
        if (isUserProfileTimelineOperation(path, opName)) {
            if (hasCursorVar(url, bodyVars)) {
                return false;
            }
            return !hasTimelinePostContent(rawJson);
        }
        if (isSinglePostLookupOperation(path, opName) && !hasTimelinePostContent(rawJson)) {
            String postId = extractVarFromBodyOrUrl(url, bodyVars, "rest_id", "postId", "post_id", "tweetId", "tweet_id");
            return postId == null || !isConfirmedEmptyPost(postId);
        }
        return false;
    }

    private static boolean hasCursorVar(@Nullable HttpUrl url, @Nullable JSONObject bodyVars) {
        if (bodyVars != null && !bodyVars.isNull("cursor")) {
            String c = bodyVars.optString("cursor", "").trim();
            if (!c.isEmpty() && !"null".equalsIgnoreCase(c)) {
                return true;
            }
        }
        if (url != null) {
            String c = extractStringVar(url, "cursor");
            return c != null && !c.trim().isEmpty() && !"null".equalsIgnoreCase(c.trim());
        }
        return false;
    }

    static boolean isAudioSpacePath(@Nullable String path) {
        return path != null && (path.contains("Audiospace")
                || path.contains("AudioSpace")
                || path.contains("SpacesTab")
                || path.contains("Broadcast")
                || path.startsWith("/1.1/live_video_stream/")
                || path.startsWith("/1.1/broadcasts/"));
    }

    static boolean isSpaceMediaHostOrPath(String host, @Nullable String path) {
        return host.endsWith(".pscp.tv")
                || host.endsWith(".periscope.tv")
                || isAudioSpacePath(path)
                || ("video.twimg.com".equals(host)
                        && path != null
                        && (path.contains("broadcast") || path.contains("periscope") || path.contains("audiospace")));
    }

    static boolean shouldReplayBlockedSpaceHttp(String host, @Nullable String path, int code) {
        return shouldReplayBlockedMediaHttp(host, path, code, isSpaceMediaHostOrPath(host, path));
    }

    static boolean shouldReplayBlockedMediaHttp(String host, @Nullable String path, int code, boolean spaceMedia) {
        if (code == 404 && path != null && (path.startsWith("/1.1/live_video_stream/")
                || path.startsWith("/1.1/broadcasts/")
                || (spaceMedia && path.endsWith(".m3u8")))) {
            return true;
        }
        if (code != 403 && code != 405 && code != 451) {
            return false;
        }
        return spaceMedia || "video.twimg.com".equals(host);
    }

    private static void markWithheldSpaceActive() {
        withheldSpaceUntilMs = System.currentTimeMillis() + WITHHELD_SPACE_WINDOW_MS;
    }

    private static boolean isWithinWithheldSpaceWindow() {
        return System.currentTimeMillis() <= withheldSpaceUntilMs;
    }

    static List<String> extractLookupKeys(@Nullable HttpUrl url, @Nullable JSONObject bodyVars) {
        List<String> keys = new ArrayList<>(8);
        String restId = extractVarFromBodyOrUrl(
                url,
                bodyVars,
                "rest_id", "userId", "user_id", "postId", "post_id",
                "focalPostId", "focalTweetId", "focal_tweet_id", "tweetId", "tweet_id"
        );
        if (restId != null) {
            keys.add("id:" + restId);
        }
        extractIdArrayFromBodyOrUrl(keys, url, bodyVars, "rest_ids", "user_ids", "userIds", "postIds", "tweetIds", "ids");
        String screenName = extractStringFromBodyOrUrl(url, bodyVars, "screen_name", "screenName");
        if (screenName != null) {
            String normalized = normalizeHandle(screenName);
            if (normalized != null) {
                keys.add("sn:" + normalized);
            }
        }
        String spaceId = extractStringFromBodyOrUrl(url, bodyVars, "audio_space_id", "audioSpaceId", "broadcast_id", "broadcastId");
        if (spaceId == null && url != null && isAudioSpacePath(url.encodedPath())) {
            spaceId = extractStringFromBodyOrUrl(url, bodyVars, "id");
        }
        if (spaceId != null) {
            keys.add("sp:" + spaceId);
        }
        String searchQuery = extractStringFromBodyOrUrl(url, bodyVars, "rawQuery", "query", "q");
        if (searchQuery != null) {
            String normalized = normalizeHandle(searchQuery);
            if (normalized != null && WITHHELD_KEYS.containsKey("sn:" + normalized)) {
                keys.add("sn:" + normalized);
            }
        }
        return keys;
    }

    @Nullable
    private static String extractVarFromBodyOrUrl(@Nullable HttpUrl url, @Nullable JSONObject bodyVars, String... keys) {
        if (url != null) {
            String fromUrl = extractVar(url, keys);
            if (fromUrl != null) {
                return fromUrl;
            }
        }
        if (bodyVars != null) {
            for (String key : keys) {
                if (!bodyVars.isNull(key)) {
                    String val = bodyVars.optString(key, "");
                    if (isDigits(val)) {
                        return val;
                    }
                }
            }
        }
        return null;
    }

    private static void extractIdArrayFromBodyOrUrl(
            List<String> outKeys,
            @Nullable HttpUrl url,
            @Nullable JSONObject bodyVars,
            String... arrayKeys
    ) {
        JSONObject urlVars = null;
        if (url != null) {
            try {
                String varsStr = url.queryParameter("variables");
                if (varsStr != null && !varsStr.isEmpty()) {
                    urlVars = new JSONObject(varsStr);
                }
            } catch (Throwable ignored) {
            }
        }
        for (String key : arrayKeys) {
            JSONArray arr = bodyVars != null ? bodyVars.optJSONArray(key) : null;
            if (arr == null && urlVars != null) {
                arr = urlVars.optJSONArray(key);
            }
            if (arr == null) {
                continue;
            }
            int limit = Math.min(arr.length(), 50);
            for (int i = 0; i < limit; i++) {
                if (arr.isNull(i)) {
                    continue;
                }
                String val = arr.optString(i, "").trim();
                if (isDigits(val)) {
                    String tagged = "id:" + val;
                    if (!outKeys.contains(tagged)) {
                        outKeys.add(tagged);
                    }
                }
            }
        }
    }

    @Nullable
    private static String extractStringFromBodyOrUrl(@Nullable HttpUrl url, @Nullable JSONObject bodyVars, String... keys) {
        String fromUrl = url != null ? extractStringVar(url, keys) : null;
        if (fromUrl != null) {
            return fromUrl;
        }
        if (bodyVars != null) {
            for (String key : keys) {
                if (!bodyVars.isNull(key)) {
                    String val = bodyVars.optString(key, "");
                    if (!val.isEmpty() && !"null".equalsIgnoreCase(val)) {
                        return val;
                    }
                }
            }
        }
        return null;
    }

    @Nullable
    static String normalizeHandle(@Nullable String raw) {
        String s = safeTrim(raw);
        if (s.startsWith("@")) {
            s = s.substring(1).trim();
        }
        if (s.isEmpty() || s.length() > 30) {
            return null;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
            if (!ok) {
                return null;
            }
        }
        return s.toLowerCase(Locale.US);
    }

    private static void recordWithheldUrlKeys(HttpUrl url, @Nullable JSONObject bodyVars, @Nullable String path) {
        long now = System.currentTimeMillis();
        for (String key : extractLookupKeys(url, bodyVars)) {
            WITHHELD_KEYS.put(key, now);
        }
        if (isAudioSpacePath(path)) {
            markWithheldSpaceActive();
        }
    }

    static void recordWithheldResponseKeys(@Nullable String rawJson) {
        if (rawJson == null || rawJson.isEmpty()) {
            return;
        }
        try {
            Object parsed = rawJson.trim().startsWith("[")
                    ? new JSONArray(rawJson)
                    : new JSONObject(rawJson);
            collectWithheldKeysFromNode(parsed);
        } catch (Throwable ignored) {
        }
    }

    private static void collectWithheldKeysFromNode(Object node) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            JSONObject legacy = obj.optJSONObject("legacy");
            boolean withheldHere = isWithheldFlaggedObject(obj)
                    || (legacy != null && isWithheldFlaggedObject(legacy));
            if (withheldHere) {
                recordWithheldObjectKeys(obj);
                if (legacy != null) {
                    recordWithheldObjectKeys(legacy);
                }
            }
            JSONArray names = obj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String key = names.optString(i, null);
                    if (key == null) continue;
                    Object child = obj.opt(key);
                    if (child != null) {
                        collectWithheldKeysFromNode(child);
                    }
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                Object child = arr.opt(i);
                if (child != null) {
                    collectWithheldKeysFromNode(child);
                }
            }
        }
    }

    private static boolean isWithheldFlaggedObject(JSONObject obj) {
        JSONArray countries = obj.optJSONArray("withheld_in_countries");
        if (countries != null && countries.length() > 0) {
            return true;
        }
        if (!obj.optString("withheld_scope", "").isEmpty()) {
            return true;
        }
        return obj.optBoolean("is_withheld_for_profile_policy", false);
    }

    private static void recordWithheldObjectKeys(JSONObject obj) {
        long now = System.currentTimeMillis();
        String restId = firstDigitId(
                obj.optString("rest_id", ""),
                obj.optString("user_id_str", ""),
                obj.optString("id_str", "")
        );
        if (restId != null) {
            WITHHELD_KEYS.put("id:" + restId, now);
        }
        String screenName = obj.optString("screen_name", "");
        if (screenName.isEmpty()) {
            JSONObject core = obj.optJSONObject("core");
            if (core != null) {
                screenName = core.optString("screen_name", "");
            }
        }
        if (screenName.isEmpty()) {
            JSONObject legacy = obj.optJSONObject("legacy");
            if (legacy != null) {
                screenName = legacy.optString("screen_name", "");
            }
        }
        String normalized = normalizeHandle(screenName);
        if (normalized != null) {
            WITHHELD_KEYS.put("sn:" + normalized, now);
        }
    }

    static boolean hasWithheldKey(String key) {
        return WITHHELD_KEYS.containsKey(key);
    }

    static void clearWithheldKeysForTests() {
        WITHHELD_KEYS.clear();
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
        boolean mentionsNotice = mentionsWithheld
                || lower.contains("legal demand")
                || lower.contains("country-withheld");
        if ((rawJson.contains("TweetTombstone") || rawJson.contains("TweetUnavailable")) && mentionsNotice) {
            return true;
        }
        if (rawJson.contains("\"UserUnavailable\"") && (mentionsNotice || isAudioSpacePath(path))) {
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
