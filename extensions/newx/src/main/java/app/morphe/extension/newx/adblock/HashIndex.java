/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import java.util.Arrays;

/** Append-only map from a hash to several values, stored as two sorted arrays once frozen. */
final class HashIndex<T> {
    private long[] keys = new long[64];
    private Object[] values = new Object[64];
    private int size;

    void add(long key, T value) {
        if (size == keys.length) {
            keys = Arrays.copyOf(keys, size * 2);
            values = Arrays.copyOf(values, size * 2);
        }
        keys[size] = key;
        values[size++] = value;
    }

    void freeze() {
        Integer[] order = new Integer[size];
        for (int index = 0; index < size; index++) order[index] = index;
        long[] unsortedKeys = keys;
        Object[] unsortedValues = values;
        Arrays.sort(order, (left, right) -> Long.compare(unsortedKeys[left], unsortedKeys[right]));
        keys = new long[size];
        values = new Object[size];
        for (int index = 0; index < size; index++) {
            keys[index] = unsortedKeys[order[index]];
            values[index] = unsortedValues[order[index]];
        }
    }

    /** Index of the first value of {@code key}, or {@link #size()} when there is none. */
    int first(long key) {
        int low = 0;
        int high = size;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (keys[middle] < key) low = middle + 1;
            else high = middle;
        }
        return low < size && keys[low] == key ? low : size;
    }

    boolean holds(int index, long key) {
        return index < size && keys[index] == key;
    }

    @SuppressWarnings("unchecked")
    T valueAt(int index) {
        return (T) values[index];
    }

    int size() {
        return size;
    }
}
