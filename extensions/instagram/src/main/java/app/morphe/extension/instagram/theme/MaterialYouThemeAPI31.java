/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import android.app.Activity;
import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.loader.ResourcesLoader;
import android.content.res.loader.ResourcesProvider;
import android.os.Looper;
import android.os.ParcelFileDescriptor;

import androidx.annotation.RequiresApi;

import app.morphe.extension.shared.Logger;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RequiresApi(31)
final class MaterialYouThemeAPI31 {
    private static final String MATERIAL_YOU_LIGHT_OVERLAY_ASSET =
            "piko/material_you_light.arsc";
    private static final String MATERIAL_YOU_DARK_OVERLAY_ASSET =
            "piko/material_you_dark.arsc";
    private static final String AMOLED_OVERLAY_ASSET = "piko/amoled.arsc";
    private static final String AMOLED_MATERIAL_YOU_OVERLAY_ASSET =
            "piko/amoled_material_you.arsc";
    private static final String MATERIAL_YOU_LIGHT_SEED_OVERLAY_ASSET =
            "piko/material_you_light_seed.arsc";
    private static final String MATERIAL_YOU_DARK_SEED_OVERLAY_ASSET =
            "piko/material_you_dark_seed.arsc";
    private static final String AMOLED_MATERIAL_YOU_SEED_OVERLAY_ASSET =
            "piko/amoled_material_you_seed.arsc";
    private static final OverlayMode[] SEEDED_MODES = {
            OverlayMode.MATERIAL_YOU_LIGHT,
            OverlayMode.MATERIAL_YOU_DARK,
            OverlayMode.AMOLED_MATERIAL_YOU
    };
    private static final Pattern SEED_OVERLAY_FILE =
            Pattern.compile("piko-.+-seed-([0-9a-f]{6})\\.arsc");
    private static final Map<Resources, OverlayMode> APPLIED_MODES = new WeakHashMap<>();
    private static final Map<OverlayMode, ResourcesProvider> PROVIDERS =
            new EnumMap<>(OverlayMode.class);
    private static final Map<OverlayMode, ResourcesLoader> LOADERS =
            new EnumMap<>(OverlayMode.class);
    // Loaders replaced by a seed change. Live Resources may still hold them, so they are
    // removed from every target and their providers are never closed.
    private static final List<ResourcesLoader> RETIRED_LOADERS = new ArrayList<>();

    private static Context applicationContext;
    // Seed the Material You loaders were built from; null means the system palette.
    private static Integer activeSeed;
    // True when initialize fell back to the system palette for some seeded mode.
    private static boolean seedFallback;

    private MaterialYouThemeAPI31() {
    }

    static synchronized void initialize(Context context, Integer seed) throws IOException {
        if (applicationContext != null) {
            return;
        }

        Context preparedContext = context.getApplicationContext();
        if (preparedContext == null) {
            preparedContext = context;
        }

        applicationContext = preparedContext;
        activeSeed = seed;
        seedFallback = false;
        IOException failure = null;
        try {
            prepareSeededOverlay(preparedContext, OverlayMode.MATERIAL_YOU_LIGHT, seed);
            prepareSeededOverlay(preparedContext, OverlayMode.MATERIAL_YOU_DARK, seed);
        } catch (IOException exception) {
            failure = exception;
        }
        try {
            prepareOverlay(preparedContext, OverlayMode.AMOLED, null, PROVIDERS, LOADERS);
        } catch (IOException exception) {
            if (failure == null) {
                failure = exception;
            }
        }
        try {
            prepareSeededOverlay(preparedContext, OverlayMode.AMOLED_MATERIAL_YOU, seed);
        } catch (IOException exception) {
            if (failure == null) {
                failure = exception;
            }
        }

        if (LOADERS.isEmpty()) {
            applicationContext = null;
            throw failure != null ? failure : new IOException("Unable to prepare theme resources");
        }
    }

    static synchronized boolean isReady(ThemeMode mode) {
        switch (mode) {
            case MATERIAL_YOU:
                return LOADERS.containsKey(OverlayMode.MATERIAL_YOU_LIGHT)
                        && LOADERS.containsKey(OverlayMode.MATERIAL_YOU_DARK);
            case AMOLED:
                return LOADERS.containsKey(OverlayMode.AMOLED);
            case AMOLED_MATERIAL_YOU:
                return LOADERS.containsKey(OverlayMode.AMOLED_MATERIAL_YOU);
            default:
                return false;
        }
    }

    /**
     * Rebuilds the Material You overlays from {@code seed}, or from the system palette when
     * {@code seed} is null. On failure the current loaders stay in place and false is returned.
     * Callers must re-apply the overlay with {@link #setResourcesMode} afterwards.
     */
    static synchronized boolean setSeedColor(Integer seed) {
        if (applicationContext == null) {
            return false;
        }
        if (!seedFallback && Objects.equals(seed, activeSeed)) {
            return true;
        }

        Map<OverlayMode, ResourcesProvider> providers = new EnumMap<>(OverlayMode.class);
        Map<OverlayMode, ResourcesLoader> loaders = new EnumMap<>(OverlayMode.class);
        try {
            for (OverlayMode mode : SEEDED_MODES) {
                prepareOverlay(applicationContext, mode, seed, providers, loaders);
            }
        } catch (IOException exception) {
            for (OverlayMode mode : providers.keySet()) {
                // A provider cannot be closed while a loader still references it.
                loaders.get(mode).clearProviders();
                providers.get(mode).close();
            }
            return false;
        }

        for (OverlayMode mode : SEEDED_MODES) {
            ResourcesLoader retired = LOADERS.get(mode);
            if (retired != null) {
                RETIRED_LOADERS.add(retired);
            }
        }
        PROVIDERS.putAll(providers);
        LOADERS.putAll(loaders);
        activeSeed = seed;
        seedFallback = false;

        // Unlinking is safe even while another process (e.g. :fbns) still maps the file.
        File directory = applicationContext.getCodeCacheDir();
        for (String name : staleSeedFiles(directory.list(), seed)) {
            new File(directory, name).delete();
        }
        return true;
    }

    /**
     * True when the Material You overlays are built from {@code seed} (null meaning the system
     * palette) and no mode fell back to the system palette.
     */
    static synchronized boolean isSeedApplied(Integer seed) {
        return Objects.equals(seed, activeSeed) && !seedFallback;
    }

    static String seedOverlayFileName(String baseName, int seedArgb) {
        return baseName + "-seed-" + seedHex(seedArgb) + ".arsc";
    }

    /**
     * Returns the names in {@code existing} that are seeded overlay files not built from
     * {@code currentSeed}, in their original order. Other files are never returned.
     */
    static List<String> staleSeedFiles(String[] existing, Integer currentSeed) {
        List<String> stale = new ArrayList<>();
        if (existing == null) {
            return stale;
        }
        String currentHex = currentSeed == null ? null : seedHex(currentSeed);
        for (String name : existing) {
            Matcher matcher = SEED_OVERLAY_FILE.matcher(name);
            if (matcher.matches() && !matcher.group(1).equals(currentHex)) {
                stale.add(name);
            }
        }
        return stale;
    }

    private static String seedHex(int seedArgb) {
        return String.format(Locale.ROOT, "%06x", seedArgb & 0xffffff);
    }

    static synchronized int getSystemNightMask() {
        int resourceNightMask = Resources.getSystem().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        if (applicationContext == null) {
            return resourceNightMask;
        }

        UiModeManager uiModeManager =
                applicationContext.getSystemService(UiModeManager.class);
        if (uiModeManager == null) {
            return resourceNightMask;
        }
        int managerMode = uiModeManager.getNightMode();
        return MaterialYouState.resolveSystemNightMask(
                managerMode,
                resourceNightMask
        );
    }

    static synchronized boolean setResourcesMode(
            Activity activity,
            ThemeMode mode,
            boolean instagramDark
    ) {
        OverlayMode requestedOverlay = overlayFor(mode, instagramDark);
        if (applicationContext == null
                || activity == null
                || Looper.myLooper() != Looper.getMainLooper()
                || (requestedOverlay != null && !LOADERS.containsKey(requestedOverlay))) {
            return false;
        }

        List<Resources> resources = distinctTargets(
                activity.getResources(),
                applicationContext.getResources()
        );

        List<Resources> changedResources = new ArrayList<>();
        Map<Resources, OverlayMode> previousModes = new WeakHashMap<>();
        try {
            for (Resources target : resources) {
                OverlayMode previousMode = APPLIED_MODES.get(target);
                previousModes.put(target, previousMode);
                changedResources.add(target);
                replaceLoader(target, requestedOverlay);
                if (requestedOverlay == null) {
                    APPLIED_MODES.remove(target);
                } else {
                    APPLIED_MODES.put(target, requestedOverlay);
                }
            }
            return true;
        } catch (Exception exception) {
            rollbackResources(changedResources, previousModes);
            return false;
        }
    }

    private static void prepareSeededOverlay(Context context, OverlayMode mode, Integer seed)
            throws IOException {
        if (seed != null) {
            try {
                prepareOverlay(context, mode, seed, PROVIDERS, LOADERS);
                return;
            } catch (IOException exception) {
                // Keep a theme: fall back to the system palette for this mode.
                seedFallback = true;
                Logger.printException(
                        () -> "Failed to build " + mode + " resources from the seed color, "
                                + "using the system palette: ",
                        exception
                );
            }
        }
        prepareOverlay(context, mode, null, PROVIDERS, LOADERS);
    }

    private static void prepareOverlay(
            Context context,
            OverlayMode mode,
            Integer seed,
            Map<OverlayMode, ResourcesProvider> providers,
            Map<OverlayMode, ResourcesLoader> loaders
    ) throws IOException {
        ResourcesProvider provider = null;
        try {
            File overlayFile;
            byte[] overlay;
            if (seed == null) {
                overlayFile = new File(
                        context.getCodeCacheDir(),
                        overlayBaseName(mode) + ".arsc"
                );
                overlay = readAsset(context, overlayAsset(mode, false));
            } else {
                overlayFile = new File(
                        context.getCodeCacheDir(),
                        seedOverlayFileName(overlayBaseName(mode), seed)
                );
                overlay = SeedOverlayTable.apply(
                        readAsset(context, overlayAsset(mode, true)),
                        seed
                );
            }
            writeAtomically(overlayFile, overlay);

            try (ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(
                    overlayFile,
                    ParcelFileDescriptor.MODE_READ_ONLY
            )) {
                provider = ResourcesProvider.loadFromTable(descriptor, null);
            }

            ResourcesLoader loader = new ResourcesLoader();
            loader.addProvider(provider);
            providers.put(mode, provider);
            loaders.put(mode, loader);
        } catch (Exception exception) {
            if (provider != null) {
                provider.close();
            }
            if (exception instanceof IOException) {
                throw (IOException) exception;
            }
            throw new IOException("Unable to prepare " + mode + " resources", exception);
        }
    }

    /** Overlay file name without the {@code .arsc} extension. */
    private static String overlayBaseName(OverlayMode mode) {
        switch (mode) {
            case MATERIAL_YOU_LIGHT:
                return "piko-material-you-light";
            case MATERIAL_YOU_DARK:
                return "piko-material-you-dark";
            case AMOLED:
                return "piko-amoled";
            case AMOLED_MATERIAL_YOU:
                return "piko-amoled-material-you";
            default:
                throw new IllegalArgumentException("No overlay for " + mode);
        }
    }

    private static String overlayAsset(OverlayMode mode, boolean seeded) {
        switch (mode) {
            case MATERIAL_YOU_LIGHT:
                return seeded
                        ? MATERIAL_YOU_LIGHT_SEED_OVERLAY_ASSET
                        : MATERIAL_YOU_LIGHT_OVERLAY_ASSET;
            case MATERIAL_YOU_DARK:
                return seeded
                        ? MATERIAL_YOU_DARK_SEED_OVERLAY_ASSET
                        : MATERIAL_YOU_DARK_OVERLAY_ASSET;
            case AMOLED:
                if (!seeded) {
                    return AMOLED_OVERLAY_ASSET;
                }
                break;
            case AMOLED_MATERIAL_YOU:
                return seeded
                        ? AMOLED_MATERIAL_YOU_SEED_OVERLAY_ASSET
                        : AMOLED_MATERIAL_YOU_OVERLAY_ASSET;
        }
        throw new IllegalArgumentException(
                "No " + (seeded ? "seeded " : "") + "overlay for " + mode
        );
    }

    private static OverlayMode overlayFor(ThemeMode mode, boolean instagramDark) {
        switch (mode) {
            case MATERIAL_YOU:
                return instagramDark
                        ? OverlayMode.MATERIAL_YOU_DARK
                        : OverlayMode.MATERIAL_YOU_LIGHT;
            case AMOLED:
                return OverlayMode.AMOLED;
            case AMOLED_MATERIAL_YOU:
                return OverlayMode.AMOLED_MATERIAL_YOU;
            default:
                return null;
        }
    }

    private static void replaceLoader(Resources target, OverlayMode mode) {
        ResourcesLoader requestedLoader = mode == null ? null : LOADERS.get(mode);
        for (ResourcesLoader loader : LOADERS.values()) {
            target.removeLoaders(loader);
        }
        for (ResourcesLoader loader : RETIRED_LOADERS) {
            target.removeLoaders(loader);
        }
        if (requestedLoader != null) {
            target.addLoaders(requestedLoader);
        }
    }

    private static List<Resources> distinctTargets(Resources primary, Resources secondary) {
        List<Resources> targets = new ArrayList<>(2);
        if (primary != null) {
            targets.add(primary);
        }
        if (secondary != null && secondary != primary) {
            targets.add(secondary);
        }
        return targets;
    }

    private static void writeAtomically(File outputFile, byte[] overlay) throws IOException {
        if (hasContent(outputFile, overlay)) {
            return;
        }

        // Other processes of the app (e.g. :fbns) may have the current file mapped through
        // ResourcesProvider. Truncating it in place makes their next read past the new end
        // raise SIGBUS, so write a private copy and atomically rename it over the old one.
        File tempFile = File.createTempFile(
                outputFile.getName() + ".",
                ".tmp",
                outputFile.getParentFile()
        );
        try {
            try (FileOutputStream output = new FileOutputStream(tempFile)) {
                output.write(overlay);
            }
            if (!tempFile.renameTo(outputFile)) {
                throw new IOException("Unable to replace " + outputFile.getName());
            }
        } catch (IOException exception) {
            tempFile.delete();
            throw exception;
        }
    }

    private static byte[] readAsset(Context context, String assetName) throws IOException {
        try (InputStream input = context.getAssets().open(assetName)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = input.read(buffer)) != -1) {
                output.write(buffer, 0, bytesRead);
            }
            return output.toByteArray();
        }
    }

    private static boolean hasContent(File file, byte[] expected) {
        if (file.length() != expected.length) {
            return false;
        }

        byte[] actual = new byte[expected.length];
        try (DataInputStream input = new DataInputStream(new FileInputStream(file))) {
            input.readFully(actual);
        } catch (IOException exception) {
            return false;
        }
        return Arrays.equals(expected, actual);
    }

    private static void rollbackResources(
            List<Resources> changedResources,
            Map<Resources, OverlayMode> previousModes
    ) {
        for (int index = changedResources.size() - 1; index >= 0; index--) {
            Resources target = changedResources.get(index);
            OverlayMode previousMode = previousModes.get(target);
            try {
                replaceLoader(target, previousMode);
                if (previousMode == null) {
                    APPLIED_MODES.remove(target);
                } else {
                    APPLIED_MODES.put(target, previousMode);
                }
            } catch (Exception ignored) {
                // Keep the last successful state if Android rejects rollback.
            }
        }
    }

    private enum OverlayMode {
        MATERIAL_YOU_LIGHT,
        MATERIAL_YOU_DARK,
        AMOLED,
        AMOLED_MATERIAL_YOU
    }
}
