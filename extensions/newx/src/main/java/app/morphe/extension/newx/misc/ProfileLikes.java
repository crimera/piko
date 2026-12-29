/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;

import app.morphe.extension.newx.settings.NewXLogger;

/**
 * The number of posts that accounts liked. NewX does not ask X for it, so it is requested the way
 * the old X app does.
 */
final class ProfileLikes {
    private static final String USERS_PATH = "/1.1/users/lookup.json?user_id=";
    private static final int MAX_ACCOUNTS = 200;
    private static final long KEEP_MILLIS = 10 * 60 * 1000;
    private static final long KEEP_FAILURE_MILLIS = 60 * 1000;

    interface Source {
        long likesOf(long accountId) throws IOException;
    }

    /** Either the count or why there is none. */
    record Answer(Long count, String error, long expiresAt) {
    }

    private final Source source;
    private final Executor background;
    private final Executor main;
    private final Map<Long, Answer> answers = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Answer> eldest) {
            return size() > MAX_ACCOUNTS;
        }
    };
    /** What to run when a request that is under way ends. */
    private final Map<Long, Runnable> pending = new HashMap<>();

    ProfileLikes(Source source, Executor background, Executor main) {
        this.source = source;
        this.background = background;
        this.main = main;
    }

    /**
     * Returns the known answer, or null. When there is none yet, requests it and then runs the
     * latest {@code onLoaded} given for the account on the main thread.
     */
    Answer get(long accountId, Runnable onLoaded) {
        synchronized (this) {
            Answer answer = answers.get(accountId);
            if (answer != null && System.currentTimeMillis() < answer.expiresAt) return answer;
            if (pending.put(accountId, onLoaded) != null) return null;
        }
        background.execute(() -> load(accountId));
        return null;
    }

    private void load(long accountId) {
        Answer answer;
        try {
            answer = new Answer(source.likesOf(accountId), null, System.currentTimeMillis() + KEEP_MILLIS);
        } catch (IOException | RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to get the number of likes", exception);
            answer = new Answer(
                    null, String.valueOf(exception.getMessage()), System.currentTimeMillis() + KEEP_FAILURE_MILLIS);
        }
        Runnable onLoaded;
        synchronized (this) {
            answers.put(accountId, answer);
            onLoaded = pending.remove(accountId);
        }
        if (onLoaded != null) main.execute(onLoaded);
    }

    static long request(long accountId) throws IOException {
        return parse(XApi.get(USERS_PATH + accountId), accountId);
    }

    static long parse(String response, long accountId) throws IOException {
        try {
            JSONArray users = new JSONArray(response);
            for (int index = 0; index < users.length(); index++) {
                JSONObject user = users.getJSONObject(index);
                if (String.valueOf(accountId).equals(user.getString("id_str"))) {
                    return user.getLong("favourites_count");
                }
            }
            throw new IOException("account not found");
        } catch (JSONException exception) {
            throw new IOException("unexpected answer", exception);
        }
    }
}
