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

import app.morphe.extension.instagram.theme.MaterialYouState.Seeds;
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
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RequiresApi(31)
final class MaterialYouThemeAPI31 {
    private static final EnumSet<OverlayMode> SEEDED_MODES = EnumSet.of(
            OverlayMode.MATERIAL_YOU_LIGHT,
            OverlayMode.MATERIAL_YOU_DARK,
            OverlayMode.AMOLED_MATERIAL_YOU
    );
    private static final Pattern SEED_OVERLAY_FILE =
            Pattern.compile("piko-.+-seed-([0-9a-f]{6})\\.arsc");
    private static final Map<Resources, OverlayMode> APPLIED_MODES = new WeakHashMap<>();
    private static final Map<OverlayMode, ResourcesLoader> LOADERS =
            new EnumMap<>(OverlayMode.class);
    private static final int[] ACCENT1_RESOURCES = {
            android.R.color.system_accent1_0,
            android.R.color.system_accent1_10,
            android.R.color.system_accent1_50,
            android.R.color.system_accent1_100,
            android.R.color.system_accent1_200,
            android.R.color.system_accent1_300,
            android.R.color.system_accent1_400,
            android.R.color.system_accent1_500,
            android.R.color.system_accent1_600,
            android.R.color.system_accent1_700,
            android.R.color.system_accent1_800,
            android.R.color.system_accent1_900,
            android.R.color.system_accent1_1000,
    };

    private static Context applicationContext;
    private static Seeds activeSeeds;
    // Retry the same seed if initialization or a rollback left the palette incomplete.
    private static final EnumSet<OverlayMode> FALLBACK_MODES = EnumSet.noneOf(OverlayMode.class);

    private MaterialYouThemeAPI31() {
    }

    static synchronized void initialize(Context context, Seeds seeds) throws IOException {
        if (applicationContext != null) {
            return;
        }

        Context preparedContext = context.getApplicationContext();
        if (preparedContext == null) {
            preparedContext = context;
        }

        Map<Integer, SeedPalette> palettes = new HashMap<>();
        applicationContext = preparedContext;
        activeSeeds = seeds;
        FALLBACK_MODES.clear();
        IOException failure = null;
        for (OverlayMode mode : OverlayMode.values()) {
            try {
                prepareSeededOverlay(preparedContext, mode, mode.palette(seeds, palettes), mode.white(seeds));
            } catch (IOException exception) {
                if (failure == null) failure = exception;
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

    static synchronized boolean setSeedColor(Seeds seeds) {
        if (applicationContext == null || Looper.myLooper() != Looper.getMainLooper()) {
            return false;
        }
        if (isSeedApplied(seeds)) {
            return true;
        }

        Map<OverlayMode, ResourcesProvider> providers = new EnumMap<>(OverlayMode.class);
        Map<OverlayMode, List<ResourcesProvider>> previous = new EnumMap<>(OverlayMode.class);
        try {
            Map<Integer, SeedPalette> palettes = new HashMap<>();
            for (OverlayMode mode : SEEDED_MODES) {
                if (!isOverlayApplied(seeds, mode)) {
                    providers.put(mode, loadProvider(applicationContext, mode,
                            mode.palette(seeds, palettes), mode.white(seeds)));
                }
            }
            // A previous AssetManager can still use the table while an activity is recreated.
            // Never close a published provider: let Android release its ApkAssets after the last reader.
            for (OverlayMode mode : providers.keySet()) {
                ResourcesLoader loader = LOADERS.computeIfAbsent(mode, ignored -> new ResourcesLoader());
                // Notifications can fail after the swap, so record this mode before setProviders.
                previous.put(mode, loader.getProviders());
                loader.setProviders(Collections.singletonList(providers.get(mode)));
            }
        } catch (IOException | RuntimeException exception) {
            previous.forEach((mode, old) -> {
                try {
                    LOADERS.get(mode).setProviders(old);
                    if (old.isEmpty()) LOADERS.remove(mode);
                } catch (RuntimeException rollbackFailure) {
                    FALLBACK_MODES.add(mode);
                    exception.addSuppressed(rollbackFailure);
                }
            });
            providers.forEach((mode, provider) -> {
                if (!previous.containsKey(mode)) {
                    provider.close();
                }
            });
            Logger.printException(() -> "Failed to change Material You color: ", exception);
            return false;
        }

        activeSeeds = seeds;
        FALLBACK_MODES.clear();

        // Unlinking is safe even while another process (e.g. :fbns) still maps the file.
        File directory = applicationContext.getCodeCacheDir();
        for (String name : staleSeedFiles(directory.list(), seeds)) {
            new File(directory, name).delete();
        }
        return true;
    }

    private static boolean isOverlayApplied(Seeds seeds, OverlayMode mode) {
        return LOADERS.containsKey(mode) && !FALLBACK_MODES.contains(mode)
                && seeds.matches(activeSeeds, mode != OverlayMode.MATERIAL_YOU_LIGHT);
    }

    static synchronized boolean isModeApplied(Seeds seeds, ThemeMode mode, boolean night) {
        return !MaterialYouState.hasMaterialYou(mode) || isOverlayApplied(seeds, overlayFor(mode, night));
    }

    static synchronized boolean isSeedApplied(Seeds seeds) {
        for (OverlayMode mode : SEEDED_MODES) {
            if (!isOverlayApplied(seeds, mode)) return false;
        }
        return true;
    }

    static String seedOverlayFileName(String baseName, int seedArgb) {
        return baseName + "-seed-" + seedHex(seedArgb) + ".arsc";
    }

    static List<String> staleSeedFiles(String[] existing, Seeds seeds) {
        List<String> stale = new ArrayList<>();
        if (existing == null) {
            return stale;
        }
        String light = seeds.light == null ? null : seedHex(seeds.light);
        String dark = seeds.dark == null ? null : seedHex(seeds.dark);
        for (String name : existing) {
            Matcher matcher = SEED_OVERLAY_FILE.matcher(name);
            if (matcher.matches() && !matcher.group(1).equals(light) && !matcher.group(1).equals(dark)) {
                stale.add(name);
            }
        }
        return stale;
    }

    private static String seedHex(int seedArgb) {
        return String.format(Locale.ROOT, "%06x", seedArgb & 0xffffff);
    }

    static synchronized int[] resolveAccentShades(Context context, ThemeMode mode, boolean dark) {
        Seeds seeds = activeSeeds;
        // A single overlay can fall back to system colors while the requested seed is retained for retry.
        OverlayMode overlay = overlayFor(mode, dark);
        Integer seed = seeds != null && overlay != null && isOverlayApplied(seeds, overlay)
                ? overlay.seed(seeds) : null;
        SeedPalette palette = seed == null ? null : new SeedPalette(seed);
        int[] shades = new int[ACCENT1_RESOURCES.length];
        if (palette != null) {
            try {
                for (int index = 0; index < shades.length; index++) {
                    shades[index] = palette.color(0, index);
                }
                return shades;
            } catch (IOException ignored) {
                // Fall through to the platform dynamic palette.
            }
        }
        for (int index = 0; index < shades.length; index++) {
            shades[index] = context.getColor(ACCENT1_RESOURCES[index]);
        }
        return shades;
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

    private static void prepareSeededOverlay(Context context, OverlayMode mode,
            SeedPalette palette, boolean white) throws IOException {
        if (palette != null || white) {
            try {
                prepareOverlay(context, mode, palette, white);
                return;
            } catch (IOException exception) {
                // Keep a theme: fall back to the system palette for this mode.
                FALLBACK_MODES.add(mode);
                Logger.printException(
                        () -> "Failed to build " + mode + " resources, "
                                + "using the system palette: ",
                        exception
                );
            }
        }
        prepareOverlay(context, mode, null, false);
    }

    private static void prepareOverlay(Context context, OverlayMode mode,
            SeedPalette palette, boolean white) throws IOException {
        ResourcesLoader loader = new ResourcesLoader();
        ResourcesProvider provider = loadProvider(context, mode, palette, white);
        try {
            loader.addProvider(provider);
        } catch (RuntimeException exception) {
            loader.clearProviders();
            provider.close();
            throw new IOException("Unable to initialize " + mode + " resources", exception);
        }
        LOADERS.put(mode, loader);
    }

    private static ResourcesProvider loadProvider(Context context, OverlayMode mode,
            SeedPalette palette, boolean white) throws IOException {
        ResourcesProvider provider = null;
        try {
            boolean seeded = palette != null;
            String cacheName = mode.cacheName + (white ? "-white" : "");
            String fileName = seeded
                    ? seedOverlayFileName(cacheName, palette.seedArgb)
                    : cacheName + ".arsc";
            File overlayFile = new File(context.getCodeCacheDir(), fileName);
            String assetName = mode.assetName + (white ? "_white" : "");
            byte[] overlay = readAsset(context, assetName + (seeded ? "_seed.arsc" : ".arsc"));
            if (seeded) overlay = SeedOverlayTable.apply(overlay, palette);
            writeAtomically(overlayFile, overlay);

            try (ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(
                    overlayFile,
                    ParcelFileDescriptor.MODE_READ_ONLY
            )) {
                provider = ResourcesProvider.loadFromTable(descriptor, null);
            }

            return provider;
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
        MATERIAL_YOU_LIGHT("material_you_light"),
        MATERIAL_YOU_DARK("material_you_dark"),
        AMOLED("amoled"),
        AMOLED_MATERIAL_YOU("amoled_material_you");

        final String assetName;
        final String cacheName;

        boolean white(Seeds seeds) {
            return this == MATERIAL_YOU_LIGHT && seeds.whiteBackground;
        }

        Integer seed(Seeds seeds) {
            if (this == AMOLED) return null;
            return this == MATERIAL_YOU_LIGHT ? seeds.light : seeds.dark;
        }

        SeedPalette palette(Seeds seeds, Map<Integer, SeedPalette> palettes) {
            Integer seed = seed(seeds);
            return seed == null ? null : palettes.computeIfAbsent(seed, SeedPalette::new);
        }

        OverlayMode(String name) {
            assetName = "piko/" + name;
            cacheName = "piko-" + name.replace('_', '-');
        }
    }
}
