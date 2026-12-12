package io.lakio.farfield.core.render;

import java.util.Arrays;

/**
 * The biome tints the LOD shader reads: per biome slot, {@code stride} ints,
 * the first {@code kinds} of them the slot's tint of each kind (ABGR8), the
 * others white. Built again after {@link #reset()} or when the slot count changes.
 * When its changes are followed, it is also read again once per period: a seasons
 * mod changes the colors its resolvers give while the biomes stay. The game's own
 * resolvers never do, so without such a mod nothing is read after the build (ADR-194).
 */
public final class TintTable {

    /** The tint of a biome slot for a kind, ABGR8. */
    @FunctionalInterface
    public interface Source {
        int tint(int slot, int kind);
    }

    /** What an update did to the table. */
    public enum Change {
        /** Nothing to upload. */
        NONE,
        /** Built again after a reset or for new slots. */
        BUILT,
        /** Read again after the period, and some tints differed. */
        CHANGED
    }

    private static final int WHITE = 0xFFFFFFFF;

    private final int stride;
    private final long periodNanos;
    private int[] table = new int[0];
    private int[] scratch = new int[0];
    private int slots;
    private boolean dirty = true;
    private boolean following;
    private long nextReadNanos;

    /**
     * @param stride      ints per slot, the most kinds
     * @param periodNanos how long tints are trusted before they are read again
     */
    public TintTable(int stride, long periodNanos) {
        this.stride = stride;
        this.periodNanos = periodNanos;
    }

    /**
     * Reads the tints again once per period from now on, starting with a build at
     * the next update: the deadline an unfollowed build left is never trusted.
     */
    public void followChanges() {
        following = true;
        dirty = true;
    }

    /**
     * Whether a resolver's class is the game's own: its dev names and its production
     * ones (Fabric's {@code net.minecraft.class_NNNN}) are all under {@code net.minecraft.}.
     * The game's resolvers give a biome one color for good; a mod's may not.
     */
    public static boolean isGameClass(String className) {
        return className.startsWith("net.minecraft.");
    }

    /** Builds everything again at the next update (new level, resource reload, a new kind). */
    public void reset() {
        dirty = true;
    }

    /**
     * Builds the table again when it was reset or the slot count changed; otherwise,
     * when changes are followed and the period has passed, reads the tints again and
     * keeps them if any differ.
     *
     * @param size     the biome slots in use
     * @param kinds    the tint kinds in use, at most the stride
     * @param nowNanos a monotonic clock, {@link System#nanoTime()}; any value while changes are not followed
     * @return what changed, so the caller knows whether to upload
     */
    public Change update(int size, int kinds, Source source, long nowNanos) {
        boolean build = dirty || size != slots;
        if (!build && (!following || nowNanos - nextReadNanos < 0)) {
            return Change.NONE;
        }
        nextReadNanos = nowNanos + periodNanos;
        if (build) {
            if (table.length < size * stride) {
                table = Arrays.copyOf(table, Math.max(size, slots * 2) * stride);
            }
            fill(table, size, kinds, source);
            slots = size;
            dirty = false;
            return Change.BUILT;
        }
        if (scratch.length != table.length) {
            scratch = new int[table.length];
        }
        fill(scratch, slots, kinds, source);
        int length = length();
        if (Arrays.equals(table, 0, length, scratch, 0, length)) {
            return Change.NONE;
        }
        int[] read = scratch;
        scratch = table;
        table = read;
        return Change.CHANGED;
    }

    /** Per slot, {@code stride} ints; valid up to {@link #length()}. */
    public int[] table() {
        return table;
    }

    /** Valid entries of {@link #table()}. */
    public int length() {
        return slots * stride;
    }

    private void fill(int[] into, int size, int kinds, Source source) {
        for (int slot = 0; slot < size; slot++) {
            for (int kind = 0; kind < stride; kind++) {
                into[slot * stride + kind] = kind < kinds ? source.tint(slot, kind) : WHITE;
            }
        }
    }
}
