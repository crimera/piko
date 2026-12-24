/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import java.util.Arrays;

/** Compact set of 64-bit hashes; lists hold tens of thousands of bare host names. */
final class HashSet64 {
    private long[] values = new long[256];
    private int size;

    void add(long value) {
        if (size == values.length) values = Arrays.copyOf(values, size * 2);
        values[size++] = value;
    }

    void freeze() {
        values = Arrays.copyOf(values, size);
        Arrays.sort(values);
    }

    boolean containsAny(long[] sortedCandidates) {
        for (long candidate : sortedCandidates) {
            if (Arrays.binarySearch(values, candidate) >= 0) return true;
        }
        return false;
    }

    int size() {
        return size;
    }
}
