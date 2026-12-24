/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import java.util.Locale;
import java.util.Map;

/** One request of a page, in the terms filters are written in. */
final class FilterRequest {
    static final int SCRIPT = 1;
    static final int IMAGE = 1 << 1;
    static final int STYLESHEET = 1 << 2;
    static final int OBJECT = 1 << 3;
    static final int XHR = 1 << 4;
    static final int SUBDOCUMENT = 1 << 5;
    static final int PING = 1 << 6;
    static final int MEDIA = 1 << 7;
    static final int FONT = 1 << 8;
    static final int WEBSOCKET = 1 << 9;
    static final int OTHER = 1 << 10;
    static final int ALL_SUBRESOURCES = (1 << 11) - 1;

    /** What {@code Accept: *}{@code /*} can stand for when neither headers nor the path say more. */
    private static final int UNKNOWN = SCRIPT | XHR | MEDIA | FONT | PING | OBJECT | OTHER;

    final String url;
    final String lowerUrl;
    final String host;
    final int hostStart;
    final String sourceHost;
    final int types;
    final String method;
    final boolean thirdParty;
    final long[] hostHashes;
    final long[] sourceHashes;

    FilterRequest(String url, String sourceHost, int types, String method) {
        this.url = url;
        this.lowerUrl = url.toLowerCase(Locale.ROOT);
        this.host = Hosts.hostOf(url);
        this.hostStart = host.isEmpty() ? 0 : Math.max(0, lowerUrl.indexOf(host, lowerUrl.indexOf("://") + 3));
        this.sourceHost = sourceHost;
        this.types = types;
        this.method = method == null ? "get" : method.toLowerCase(Locale.ROOT);
        this.thirdParty = !Hosts.registrableDomain(host).equals(Hosts.registrableDomain(sourceHost));
        this.hostHashes = Hosts.coveringHashes(host);
        this.sourceHashes = Hosts.coveringHashes(sourceHost);
    }

    /**
     * Derives the possible resource types. WebView does not report the type of a request, so the
     * fetch metadata, the Accept header and the file extension are consulted in that order.
     */
    static int typesOf(String url, Map<String, String> headers) {
        int fromDestination = typeOfDestination(header(headers, "Sec-Fetch-Dest"));
        if (fromDestination != 0) return fromDestination;
        if (header(headers, "X-Requested-With").equalsIgnoreCase("XMLHttpRequest")) return XHR;

        String accept = header(headers, "Accept").toLowerCase(Locale.ROOT);
        if (accept.startsWith("text/html")) return SUBDOCUMENT;
        if (accept.startsWith("text/css")) return STYLESHEET;
        if (accept.startsWith("image/")) return IMAGE;
        if (!accept.isEmpty() && !accept.startsWith("*/*")) return XHR;

        int fromExtension = typeOfExtension(url);
        return fromExtension != 0 ? fromExtension : UNKNOWN;
    }

    static String header(Map<String, String> headers, String name) {
        if (headers == null) return "";
        for (Map.Entry<String, String> header : headers.entrySet()) {
            if (name.equalsIgnoreCase(header.getKey()) && header.getValue() != null) return header.getValue();
        }
        return "";
    }

    private static int typeOfDestination(String destination) {
        return switch (destination) {
            case "script", "worker", "sharedworker", "serviceworker", "audioworklet", "paintworklet" -> SCRIPT;
            case "image" -> IMAGE;
            case "style" -> STYLESHEET;
            case "font" -> FONT;
            case "audio", "video", "track" -> MEDIA;
            case "iframe", "frame", "fencedframe" -> SUBDOCUMENT;
            case "object", "embed" -> OBJECT;
            case "empty" -> XHR | PING;
            default -> 0;
        };
    }

    private static int typeOfExtension(String url) {
        int end = url.length();
        int query = url.indexOf('?');
        if (query >= 0) end = query;
        int fragment = url.indexOf('#');
        if (fragment >= 0 && fragment < end) end = fragment;
        int slash = url.lastIndexOf('/', end - 1);
        int dot = url.lastIndexOf('.', end - 1);
        if (dot <= slash) return 0;
        return switch (url.substring(dot + 1, end).toLowerCase(Locale.ROOT)) {
            case "js", "mjs" -> SCRIPT;
            case "css" -> STYLESHEET;
            case "png", "jpg", "jpeg", "gif", "webp", "avif", "svg", "ico", "bmp" -> IMAGE;
            case "woff", "woff2", "ttf", "otf", "eot" -> FONT;
            case "mp4", "webm", "m4v", "m4a", "mp3", "ogg", "aac", "wav" -> MEDIA;
            // Players fetch playlists and segments from script.
            case "json", "m3u8", "mpd", "ts", "m4s", "vast", "xml" -> XHR;
            default -> 0;
        };
    }
}
