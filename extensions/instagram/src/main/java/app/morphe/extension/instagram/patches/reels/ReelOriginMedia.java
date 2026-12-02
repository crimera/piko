/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * Ported from HushGram (https://github.com/SysAdminDoc/HushGram).
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.patches.reels;

/**
 * Bytecode-patched bridge methods for reading fields from {@code com.instagram.feed.media.Media}
 * regardless of Redex obfuscation.
 */
@SuppressWarnings("unused")
public final class ReelOriginMedia {
    private ReelOriginMedia() {
    }

    public static String mediaId(Object media) {
        return null;
    }

    public static Integer mediaType(Object media) {
        return null;
    }

    public static Boolean activeTrial(Object media) {
        return null;
    }
}
