/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import java.io.IOException;

import app.morphe.extension.newx.settings.NewXLogger;
import okhttp3.Call;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.internal.connection.RealCall;

/**
 * Reads from X's own API as the signed-in account. It uses the HTTP client X makes its requests
 * with, which signs every request to X.
 */
final class XApi {
    private static final String HOST = "api.x.com";
    private static final String GRAPHQL_PATH = "/graphql";

    private static volatile OkHttpClient client;

    private XApi() {
    }

    /** Remembers the client of the requests that X signs, the timelines' one by preference. */
    static void onSignedRequest(Interceptor.Chain chain) {
        try {
            Request request = chain.request();
            if (client != null && !request.url().encodedPath().startsWith(GRAPHQL_PATH)) return;
            Call call = chain.call();
            if (call instanceof RealCall realCall) client = realCall.getClient();
        } catch (RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to find X's HTTP client", exception);
        }
    }

    /** Must not be called on the main thread. */
    static String get(String pathAndQuery) throws IOException {
        OkHttpClient signedIn = client;
        if (signedIn == null) throw new IOException("not connected");
        Request request = new Request.Builder().url("https://" + HOST + pathAndQuery).build();
        try (Response response = signedIn.newCall(request).execute()) {
            String body = response.body().string();
            int code = response.code();
            if (code != 200) {
                NewXLogger.printInfo(() -> "X answered " + code + " to " + pathAndQuery + ": " + body);
                throw new IOException("HTTP " + code);
            }
            return body;
        }
    }
}
