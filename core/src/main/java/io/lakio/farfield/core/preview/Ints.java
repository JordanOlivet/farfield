package io.lakio.farfield.core.preview;

/** A growable list of ints. */
final class Ints {
    private int[] data = new int[16];
    private int size;

    void add(int v) {
        if (size == data.length) {
            data = java.util.Arrays.copyOf(data, size * 2);
        }
        data[size++] = v;
    }

    void addAll(int[] from, int at, int n) {
        for (int i = 0; i < n; i++) {
            add(from[at + i]);
        }
    }

    void clear() {
        size = 0;
    }

    int[] toIntArray() {
        return java.util.Arrays.copyOf(data, size);
    }
}
