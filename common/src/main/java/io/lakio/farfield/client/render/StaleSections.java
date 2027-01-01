package io.lakio.farfield.client.render;

import io.lakio.farfield.core.select.MeshJobs;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

/**
 * The resident sections that wait for a new mesh, why, and for how long: a
 * real section still being written rests first (ADR-156). Render thread, but
 * for {@link #builtPartial}.
 */
final class StaleSections {

    /**
     * A real section written again is meshed again once its writes rest this long (ADR-156): a server
     * generating terrain writes a section once per chunk, and each write meshed it again, 4.2 meshes a
     * section at a new world's spawn. At most {@link #REAL_REST_MAX_NANOS} after the first write: the
     * preview holds a chunk 2 s for the real terrain (ADR-154).
     */
    private static final long REAL_REST_NANOS = 250_000_000L;
    private static final long REAL_REST_MAX_NANOS = 1_000_000_000L;

    private final LongOpenHashSet stale = new LongOpenHashSet();
    /** Why each section of {@link #stale} waits for a new mesh ({@link MeshJobs}), for the performance logs. */
    private final Long2ByteOpenHashMap staleCauses =
            new Long2ByteOpenHashMap();
    /** Per real section resting: its first and its last write since its mesh was last asked. */
    private final Long2LongOpenHashMap restFirst =
            new Long2LongOpenHashMap();
    private final Long2LongOpenHashMap restLast =
            new Long2LongOpenHashMap();
    /** When the next resting section may be asked: the selection orders the meshes again then; 0 for none. */
    private long nextRest;
    /**
     * The preview sections whose last build missed a tile ({@link PreviewBuilder#builtPartial}): their next mesh
     * brings coverage. Written by the mesher threads, read by the render thread, under its own lock.
     */
    private final LongOpenHashSet previewPartial = new LongOpenHashSet();
    /** Sections meshed before the looks of their materials were built: meshed again once they are. */
    private final LongOpenHashSet provisional = new LongOpenHashSet();

    StaleSections() {
        staleCauses.defaultReturnValue((byte) MeshJobs.OTHER); // marked without a cause (a resource reload)
    }

    boolean contains(long key) {
        return stale.contains(key);
    }

    int size() {
        return stale.size();
    }

    LongIterator iterator() {
        return stale.iterator();
    }

    /** Takes a section off the list as its new mesh is asked; whether it was on it. Its cause stays. */
    boolean remove(long key) {
        return stale.remove(key);
    }

    /** Every section at once, without a cause: a resource reload. */
    void addAll(LongSet keys) {
        stale.addAll(keys);
    }

    /** Marks a resident section for a new mesh, with what asked for it ({@link MeshJobs}); the first cause is kept. */
    void mark(long key, int cause) {
        stale.add(key);
        staleCauses.putIfAbsent(key, (byte) cause);
    }

    /** Notes a write of a resident real section: its new mesh waits for its writes to rest (ADR-156). */
    void rest(long key, long now) {
        restFirst.putIfAbsent(key, now);
        restLast.put(key, now);
    }

    /** Before the resting sections are asked in turn ({@link #resting}). */
    void beginRest() {
        nextRest = 0;
    }

    /**
     * Whether a real section's writes have not rested yet; then {@link #nextRest}
     * holds the earliest time one of them will have.
     */
    boolean resting(long key, long now) {
        long last = restLast.get(key);
        if (last == 0) {
            return false;
        }
        long until = Math.min(last + REAL_REST_NANOS, restFirst.get(key) + REAL_REST_MAX_NANOS);
        if (until <= now) {
            return false;
        }
        nextRest = nextRest == 0 ? until : Math.min(nextRest, until);
        return true;
    }

    /** Whether a resting section may be asked now: said once. */
    boolean restOver() {
        if (nextRest != 0 && System.nanoTime() >= nextRest) {
            nextRest = 0;
            return true;
        }
        return false;
    }

    /** Whether a preview section's last build missed a tile: its new mesh brings coverage (ADR-155). */
    boolean partial(long key) {
        synchronized (previewPartial) {
            return previewPartial.contains(key);
        }
    }

    /** A preview section was built, with a tile missing or not. Mesher threads. */
    void builtPartial(long key, boolean missed) {
        synchronized (previewPartial) {
            if (missed) {
                previewPartial.add(key);
            } else {
                previewPartial.remove(key);
            }
        }
    }

    /** A section's new mesh is asked: its writes rested. Returns what asked for it ({@link MeshJobs}). */
    int takeCause(long key) {
        restFirst.remove(key);
        restLast.remove(key);
        return staleCauses.remove(key);
    }

    /** A section on the list is resident no more. */
    void dropCause(long key) {
        staleCauses.remove(key);
    }

    /** A section is evicted; its place on the list goes at the next order of the meshes. */
    void evicted(long key) {
        takeCause(key);
        if (PreviewLayer.isPreview(key)) {
            synchronized (previewPartial) {
                previewPartial.remove(key);
            }
        }
    }

    /** A section's mesh came, its cutout guessed for materials without their look, or not. */
    void meshed(long key, boolean guessed) {
        if (guessed) {
            provisional.add(key);
        } else {
            provisional.remove(key);
        }
    }

    /**
     * New looks were built: the sections meshed with guessed flags for
     * materials without their look are meshed again once they have one.
     * Whether some were.
     */
    boolean looksBuilt(ResidentSections resident, MaterialLooks colors) {
        boolean some = false;
        LongIterator it = provisional.iterator();
        while (it.hasNext()) {
            long k = it.nextLong();
            Resident r = resident.get(k);
            if (r == null || r.looksReady(colors)) {
                if (r != null) {
                    mark(k, MeshJobs.LOOKS);
                }
                it.remove();
                some = true;
            }
        }
        return some;
    }

    void clear() {
        stale.clear();
        staleCauses.clear();
        restFirst.clear();
        restLast.clear();
        nextRest = 0;
        synchronized (previewPartial) {
            previewPartial.clear();
        }
        provisional.clear();
    }
}
