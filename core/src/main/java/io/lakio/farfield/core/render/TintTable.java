package io.lakio.farfield.core.render;

import java.util.Arrays;

/**
 * The biome tints the LOD shader reads: per biome slot, {@code stride} ints,
 * the first {@code kinds} of them the slot's tint of each kind (ABGR8), the
 * others white. Built again after {@link #reset()} or when the slots grow.
 */
public final class TintTable {

    /** The tint of a biome slot for a kind, ABGR8. */
    @FunctionalInterface
    public interface Source {
        int tint(int slot, int kind);
    }

    private static final int WHITE = 0xFFFFFFFF;

    private final int stride;
    private int[] table = new int[0];
    private int slots;
    private boolean dirty = true;

    public TintTable(int stride) {
        this.stride = stride;
    }

    /** Builds everything again at the next update (new level, resource reload, a new kind). */
    public void reset() {
        dirty = true;
    }

    /**
     * Builds the table again when it was reset or the slots grew.
     *
     * @param size  the biome slots in use
     * @param kinds the tint kinds in use, at most the stride
     * @return true if the table changed and must be uploaded
     */
    public boolean update(int size, int kinds, Source source) {
        if (!dirty && size == slots) {
            return false;
        }
        if (table.length < size * stride) {
            table = Arrays.copyOf(table, Math.max(size, slots * 2) * stride);
        }
        for (int slot = 0; slot < size; slot++) {
            for (int kind = 0; kind < stride; kind++) {
                table[slot * stride + kind] = kind < kinds ? source.tint(slot, kind) : WHITE;
            }
        }
        slots = size;
        dirty = false;
        return true;
    }

    /** Per slot, {@code stride} ints; valid up to {@link #length()}. */
    public int[] table() {
        return table;
    }

    /** Valid entries of {@link #table()}. */
    public int length() {
        return slots * stride;
    }
}
