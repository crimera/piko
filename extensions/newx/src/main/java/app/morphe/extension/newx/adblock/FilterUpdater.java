/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.shared.Utils;

/**
 * Downloads the enabled filter lists and compiles them. All methods return at once except
 * {@link #awaitEngine}, which WebView's network threads use to hold the first requests of a page.
 */
final class FilterUpdater {
    interface UpdateListener {
        /** Called on the main thread before each list, and once at the end with {@code done == total}. */
        void onProgress(int done, int total, int failed);
    }

    private static final String DIRECTORY = "piko_adblock";
    private static final long MAX_AGE_MILLIS = TimeUnit.DAYS.toMillis(4);
    /** Keeps a list whose server is down from being requested again on every opened link. */
    private static final long RETRY_INTERVAL_MILLIS = TimeUnit.MINUTES.toMillis(15);
    private static final int CONNECT_TIMEOUT_MILLIS = 15_000;
    private static final int READ_TIMEOUT_MILLIS = 30_000;
    private static final int MAX_LIST_BYTES = 24 * 1024 * 1024;
    private static final int MAX_REDIRECTS = 5;

    private final AdblockSettings settings;
    private final ExecutorService downloads = daemonExecutor("piko-adblock-download");
    private final ExecutorService builds = daemonExecutor("piko-adblock-build");
    private final AtomicBoolean updating = new AtomicBoolean();
    private final AtomicInteger requestedBuild = new AtomicInteger();
    private final Object engineLock = new Object();
    private final Set<String> failedLists = new HashSet<>();
    private volatile FilterEngine engine;
    /** Holds only the scriptlet filters, which are ready long before {@link #engine} at a cold start. */
    private volatile FilterEngine scriptlets;
    private volatile long lastAutomaticAttempt;

    private FilterUpdater(AdblockSettings settings) {
        this.settings = settings;
    }

    static FilterUpdater shared() {
        return Holder.INSTANCE;
    }

    // region engine

    /** Compiles the stored lists unless that already happened, and refreshes the outdated ones. */
    void prepare() {
        if (engine == null && requestedBuild.get() == 0) rebuild();
        updateOutdated();
    }

    /** The compiled filters, waiting up to {@code timeoutMillis} for the first build, or null. */
    FilterEngine awaitEngine(long timeoutMillis) {
        return await(this::engineOrNull, timeoutMillis);
    }

    /** Like {@link #awaitEngine}, but only the scriptlet filters of the result are complete. */
    FilterEngine awaitScriptlets(long timeoutMillis) {
        return await(this::scriptletsOrNull, timeoutMillis);
    }

    private FilterEngine await(Supplier<FilterEngine> source, long timeoutMillis) {
        FilterEngine current = source.get();
        if (current != null) return current;
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        synchronized (engineLock) {
            while ((current = source.get()) == null) {
                long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (remaining <= 0) return null;
                try {
                    engineLock.wait(remaining);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
            return current;
        }
    }

    FilterEngine engineOrNull() {
        return engine;
    }

    FilterEngine scriptletsOrNull() {
        FilterEngine current = engine;
        return current != null ? current : scriptlets;
    }

    /** Recompiles in the background. Calls that arrive while a build waits are merged into it. */
    void rebuild() {
        int request = requestedBuild.incrementAndGet();
        builds.execute(() -> {
            if (request != requestedBuild.get()) return;
            try {
                FilterEngine built = build();
                synchronized (engineLock) {
                    engine = built;
                    scriptlets = null;
                    engineLock.notifyAll();
                }
                NewXLogger.printInfo(() -> "Ad blocking filters ready: " + built.networkFilterCount()
                        + " network, " + built.cosmeticFilterCount() + " cosmetic");
            } catch (IOException | RuntimeException exception) {
                NewXLogger.printException(() -> "Failed to build ad blocking filters", exception);
            }
        });
    }

    private FilterEngine build() throws IOException {
        // Pages need these together with the filters, and reading them takes a moment.
        AdblockResources.shared();
        FilterEngine.Builder builder = new FilterEngine.Builder();
        List<File> files = new ArrayList<>();
        Set<File> trustedFiles = new HashSet<>();
        for (FilterList list : settings.enabledLists()) {
            File file = fileOf(list);
            if (!file.isFile()) continue;
            files.add(file);
            if (list.isTrusted()) trustedFiles.add(file);
        }
        String[] userFilters = settings.userFilters().split("\n");
        if (engine == null) publishScriptlets(files, trustedFiles, userFilters);
        for (File file : files) {
            try (BufferedReader reader = open(file)) {
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    builder.collectDisabled(line);
                }
            }
        }
        for (String line : userFilters) builder.collectDisabled(line);
        for (File file : files) {
            try (BufferedReader reader = open(file)) {
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    builder.add(line, trustedFiles.contains(file));
                }
            }
        }
        for (String line : userFilters) builder.add(line, false);
        return builder.build();
    }

    /** Opened pages wait for these, so they do not wait for the other filters. */
    private void publishScriptlets(List<File> files, Set<File> trustedFiles, String[] userFilters)
            throws IOException {
        FilterEngine.Builder builder = new FilterEngine.Builder();
        for (File file : files) {
            try (BufferedReader reader = open(file)) {
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    if (FilterParser.isScriptlet(line)) builder.add(line, trustedFiles.contains(file));
                }
            }
        }
        for (String line : userFilters) {
            if (FilterParser.isScriptlet(line)) builder.add(line, false);
        }
        FilterEngine built = builder.build();
        synchronized (engineLock) {
            scriptlets = built;
            engineLock.notifyAll();
        }
    }

    private static BufferedReader open(File file) throws IOException {
        return new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8));
    }

    // endregion

    // region updates

    boolean isUpdating() {
        return updating.get();
    }

    /** When the stored copy was downloaded, or 0 when there is none. */
    long updatedAt(FilterList list) {
        return fileOf(list).lastModified();
    }

    boolean hasFailed(FilterList list) {
        synchronized (failedLists) {
            return failedLists.contains(list.id);
        }
    }

    /** Downloads every enabled list again. Returns false when an update is already running. */
    boolean updateEnabled(UpdateListener listener) {
        return update(settings.enabledLists(), listener);
    }

    /** Downloads the enabled lists that are missing or older than a few days. */
    void updateOutdated() {
        long now = System.currentTimeMillis();
        if (now - lastAutomaticAttempt < RETRY_INTERVAL_MILLIS) return;
        List<FilterList> outdated = new ArrayList<>();
        for (FilterList list : settings.enabledLists()) {
            if (now - updatedAt(list) > MAX_AGE_MILLIS) outdated.add(list);
        }
        if (outdated.isEmpty()) return;
        if (update(outdated, null)) lastAutomaticAttempt = now;
    }

    /** Fetches a list that was just turned on or added, or only recompiles when it is stored. */
    void onListEnabled(FilterList list, UpdateListener listener) {
        if (updatedAt(list) != 0) {
            rebuild();
            return;
        }
        List<FilterList> lists = new ArrayList<>();
        lists.add(list);
        downloads.execute(() -> download(lists, listener));
    }

    void delete(FilterList list) {
        downloads.execute(() -> {
            File file = fileOf(list);
            if (file.exists() && !file.delete()) {
                NewXLogger.printInfo(() -> "Could not delete filter list " + file);
            }
        });
    }

    private boolean update(List<FilterList> lists, UpdateListener listener) {
        if (!updating.compareAndSet(false, true)) return false;
        downloads.execute(() -> {
            try {
                download(lists, listener);
            } finally {
                updating.set(false);
            }
        });
        return true;
    }

    private void download(List<FilterList> lists, UpdateListener listener) {
        int failed = 0;
        for (int index = 0; index < lists.size(); index++) {
            FilterList list = lists.get(index);
            report(listener, index, lists.size(), failed);
            boolean success = download(list);
            if (!success) failed++;
            synchronized (failedLists) {
                if (success) failedLists.remove(list.id);
                else failedLists.add(list.id);
            }
        }
        if (failed < lists.size()) rebuild();
        report(listener, lists.size(), lists.size(), failed);
    }

    private static void report(UpdateListener listener, int done, int total, int failed) {
        if (listener != null) Utils.runOnMainThread(() -> listener.onProgress(done, total, failed));
    }

    private boolean download(FilterList list) {
        for (String url : list.urls) {
            try {
                String text = fetch(url);
                if (!looksLikeFilterList(text)) throw new IOException("Not a filter list");
                store(fileOf(list), new FilterListPreprocessor(FilterUpdater::fetch).process(url, text));
                return true;
            } catch (IOException | RuntimeException exception) {
                NewXLogger.printInfo(() -> "Could not download filter list " + list.id + ": " + exception);
            }
        }
        return false;
    }

    /** A captive portal or an error page answers with HTML, which would wipe the stored list. */
    static boolean looksLikeFilterList(String text) {
        String start = text.substring(0, Math.min(text.length(), 512)).trim();
        return !start.isEmpty() && start.charAt(0) != '<';
    }

    private static void store(File file, String text) throws IOException {
        File directory = file.getParentFile();
        if (directory != null && !directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Could not create " + directory);
        }
        File partial = new File(file.getPath() + ".part");
        try (FileOutputStream output = new FileOutputStream(partial)) {
            output.write(text.getBytes(StandardCharsets.UTF_8));
        }
        if (!partial.renameTo(file)) throw new IOException("Could not replace " + file);
    }

    private static String fetch(String url) throws IOException {
        URL current = new URL(url);
        for (int redirects = 0; redirects <= MAX_REDIRECTS; redirects++) {
            if (!"https".equalsIgnoreCase(current.getProtocol())) throw new IOException("Not an HTTPS address");
            HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
                connection.setReadTimeout(READ_TIMEOUT_MILLIS);
                int status = connection.getResponseCode();
                String location = connection.getHeaderField("Location");
                if (status >= 300 && status < 400 && location != null) {
                    current = new URL(current, location);
                    continue;
                }
                if (status != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + status);
                try (InputStream input = connection.getInputStream()) {
                    return read(input);
                }
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    private static String read(InputStream input) throws IOException {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream(64 * 1024);
        byte[] buffer = new byte[16 * 1024];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > MAX_LIST_BYTES) throw new IOException("The list is too large");
            output.write(buffer, 0, count);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }

    // endregion

    private static File fileOf(FilterList list) {
        Context context = Utils.getContext();
        if (context == null) throw new IllegalStateException("Shared context is not initialized");
        return new File(new File(context.getFilesDir(), DIRECTORY), list.id + ".txt");
    }

    private static ExecutorService daemonExecutor(String name) {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        });
    }

    private static final class Holder {
        private static final FilterUpdater INSTANCE = new FilterUpdater(AdblockSettings.shared());
    }
}
