package io.lakio.farfield.core.render;

import java.util.Arrays;

/**
 * Colors baked into looks that a mod may change at any time: a block color
 * that asks no biome resolver, which Ecliptic Seasons moves with the season
 * (birch and spruce leaves). Read again once per period, they give the ids
 * whose color changed, to be baked again. A followed id's first read gives
 * it in any case: its look may come from the looks cache, baked in another
 * season. Followed only once a mod's tints are (ADR-194). Not thread-safe.
 */
public final class FollowedColors {

    /** The current color of a followed id. */
    @FunctionalInterface
    public interface Source {
        int color(int id);
    }

    private static final int[] NONE = new int[0];

    private final long periodNanos;
    private int[] ids = new int[16];
    private int[] colors = new int[16];
    private boolean[] read = new boolean[16];
    private int size;
    private boolean started;
    private long nextReadNanos;

    /** @param periodNanos time between two reads */
    public FollowedColors(long periodNanos) {
        this.periodNanos = periodNanos;
    }

    /** Follows an id's color from the next read; once per id. */
    public void follow(int id) {
        for (int i = 0; i < size; i++) {
            if (ids[i] == id) {
                return;
            }
        }
        if (size == ids.length) {
            ids = Arrays.copyOf(ids, size * 2);
            colors = Arrays.copyOf(colors, size * 2);
            read = Arrays.copyOf(read, size * 2);
        }
        ids[size] = id;
        read[size] = false;
        size++;
    }

    /**
     * The followed ids whose color changed since their last read, and those
     * never read, in the order they were followed; none before the period
     * since the last read has passed.
     */
    public int[] changed(Source source, long nowNanos) {
        if (started && nowNanos - nextReadNanos < 0) {
            return NONE;
        }
        started = true;
        nextReadNanos = nowNanos + periodNanos;
        int[] changed = new int[size];
        int count = 0;
        for (int i = 0; i < size; i++) {
            int color = source.color(ids[i]);
            if (!read[i] || color != colors[i]) {
                changed[count++] = ids[i];
            }
            colors[i] = color;
            read[i] = true;
        }
        return count == 0 ? NONE : Arrays.copyOf(changed, count);
    }

    /** Forgets every id (another world, a resource reload); the next call reads at once. */
    public void clear() {
        size = 0;
        started = false;
    }

    public int size() {
        return size;
    }
}
