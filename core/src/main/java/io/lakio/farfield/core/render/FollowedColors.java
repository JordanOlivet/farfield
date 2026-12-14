package io.lakio.farfield.core.render;

import java.util.Arrays;
import java.util.function.IntPredicate;

/**
 * Colors baked into looks that a mod may change at any time: a block color
 * that asks no biome resolver, which Ecliptic Seasons moves with the season
 * (birch and spruce leaves). Read again once per period, they give the ids
 * whose color changed, to be baked again. A followed id's first read gives
 * it in any case, as its look may come from the looks cache, baked in another
 * season; an id not ready (its look not built) is not read, and comes back at
 * the next read. A period's read is spread over calls, a slice per call, so
 * many followed colors never weigh on one frame. Followed only once a mod's
 * tints are (ADR-194). Not thread-safe.
 */
public final class FollowedColors {

    /** The current color of a followed id. */
    @FunctionalInterface
    public interface Source {
        int color(int id);
    }

    private static final int[] NONE = new int[0];

    private final long periodNanos;
    private final int slice;
    private int[] ids = new int[16];
    private int[] colors = new int[16];
    private boolean[] read = new boolean[16];
    private int size;
    private boolean started;
    private long nextReadNanos;
    /** Next id of the period's read, and whether one is under way. */
    private int cursor;
    private boolean reading;
    private long readStartNanos;
    private int moved;
    private int movedInRead;

    /**
     * @param periodNanos time from the start of a read to the start of the next
     * @param slice       ids read per call at most
     */
    public FollowedColors(long periodNanos, int slice) {
        this.periodNanos = periodNanos;
        this.slice = slice;
    }

    /** Follows an id's color from its next read; once per id. */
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

    /** Whether {@link #changed} would read anything now: a read is under way or due. */
    public boolean due(long nowNanos) {
        return reading || !started || nowNanos - nextReadNanos >= 0;
    }

    /**
     * Reads the next slice of the period's read, once due: the ids whose color
     * changed since their last read and the ready ones never read, in the order
     * they were followed; none when not due.
     */
    public int[] changed(Source source, IntPredicate ready, long nowNanos) {
        if (!due(nowNanos)) {
            return NONE;
        }
        if (!reading) {
            reading = true;
            readStartNanos = nowNanos;
            cursor = 0;
            movedInRead = 0;
        }
        int end = Math.min(size, cursor + slice);
        int[] changed = new int[end - cursor];
        int count = 0;
        for (; cursor < end; cursor++) {
            int id = ids[cursor];
            if (!ready.test(id)) {
                continue;
            }
            int color = source.color(id);
            if (!read[cursor]) {
                changed[count++] = id;
            } else if (color != colors[cursor]) {
                changed[count++] = id;
                movedInRead++;
            }
            colors[cursor] = color;
            read[cursor] = true;
        }
        if (cursor >= size) {
            reading = false;
            started = true;
            nextReadNanos = readStartNanos + periodNanos;
            moved = movedInRead;
        }
        return count == 0 ? NONE : Arrays.copyOf(changed, count);
    }

    /**
     * Ids whose color changed from an earlier read in the last read finished
     * since the previous call, first reads left out; 0 when none finished.
     */
    public int takeMoved() {
        int n = moved;
        moved = 0;
        return n;
    }

    /** Whether a read is under way (its slices not all read). */
    public boolean reading() {
        return reading;
    }

    /** Forgets every id (another world, a resource reload); the next call reads at once. */
    public void clear() {
        size = 0;
        started = false;
        reading = false;
        moved = 0;
    }

    public int size() {
        return size;
    }
}
