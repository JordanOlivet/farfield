package io.lakio.farfield.client.render;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ObjLongConsumer;

/**
 * Preview sections meshed again for one mask change, drawn when it
 * came: their new meshes go in together, in one frame. Put in one by
 * one as their jobs ended, a preview column showed for a frame or two
 * its new sea top without its new floor (lighter bands on the sea) or
 * the other way round (a dark strip) (ADR-092). Render thread.
 */
final class MeshSwaps {

    /** A swap goes in after this long anyway: a section of it left the view or was not meshed again. */
    static final long SWAP_TIMEOUT_NANOS = 250_000_000L;

    private final QuadBuffer quads;
    private final StaleSections stale;
    private final MeshRequests requests;
    private final Long2ObjectOpenHashMap<Swap> open =
            new Long2ObjectOpenHashMap<>();
    private final Long2LongOpenHashMap swapOf = newSwapOf();
    private long swapSeq;
    /** Swaps put in since the last report, those at the time limit, and the longest wait. */
    private long swapsDone;
    private long swapsTimedOut;
    private long swapMaxNanos;

    MeshSwaps(QuadBuffer quads, StaleSections stale, MeshRequests requests) {
        this.quads = quads;
        this.stale = stale;
        this.requests = requests;
    }

    /**
     * A swap's mesh whose quads are already in the quad buffer at
     * {@code start} (-1: not sent yet), outside any drawn range (ADR-148):
     * the swap's frame then only points the sections at them. 400 to 600
     * meshes sent in that frame took 10 to 17 ms.
     */
    private record Staged(MeshResult mesh, long start) {
    }

    private static final class Swap {
        final LongOpenHashSet waiting = new LongOpenHashSet();
        final List<Staged> ready = new ArrayList<>();
        final long since;

        Swap(long since) {
            this.since = since;
        }
    }

    private static Long2LongOpenHashMap newSwapOf() {
        Long2LongOpenHashMap map = new Long2LongOpenHashMap();
        map.defaultReturnValue(-1);
        return map;
    }

    /** The number of a new swap, for {@link #join}. */
    long begin() {
        return swapSeq++;
    }

    /** Makes a drawn preview section, just marked stale, part of {@code swap}, leaving any older one. */
    void join(long swap, long key, long now) {
        long old = swapOf.put(key, swap);
        if (old >= 0 && old != swap) {
            Swap o = open.get(old);
            if (o != null) {
                o.waiting.remove(key);
                o.ready.removeIf(st -> st.mesh().key() == key && unstage(st)); // a newer mesh replaces it
            }
        }
        open.computeIfAbsent(swap, b -> new Swap(now)).waiting.add(key);
    }

    /**
     * Holds back a mesh that belongs to a swap until the whole swap is
     * meshed; a mesh begun before its section went stale goes in as usual.
     */
    boolean defer(MeshResult m) {
        long id = swapOf.get(m.key());
        if (id < 0 || stale.contains(m.key())) {
            return false;
        }
        swapOf.remove(m.key());
        Swap swap = open.get(id);
        if (swap == null) {
            return false;
        }
        swap.waiting.remove(m.key());
        if (requests.current(m)) {
            long start = -1;
            if (m.quads().length > 0) {
                start = quads.allocate(m.quads().length); // no growth nor eviction here: sent at the swap if full
                if (start >= 0) {
                    quads.send(start, m.quads());
                }
            }
            swap.ready.add(new Staged(m, start));
        }
        return true;
    }

    /** Whether a swap holds quads sent ahead of it: their ranges are in the arena but no resident's. */
    boolean hasStagedQuads() {
        for (Swap swap : open.values()) {
            for (Staged st : swap.ready) {
                if (st.start() >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Frees a staged mesh's quads; true, for removeIf. */
    private boolean unstage(Staged st) {
        if (st.start() >= 0) {
            quads.release(st.start(), st.mesh().quads().length);
        }
        return true;
    }

    /** Puts in the swaps whose sections are all meshed, or that waited too long; {@code putIn} uploads a mesh whose quads are at its number, -1 when not sent. */
    void flush(long now, ObjLongConsumer<MeshResult> putIn) {
        if (open.isEmpty()) {
            return;
        }
        var it = open.long2ObjectEntrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            Swap swap = e.getValue();
            boolean timedOut = now - swap.since > SWAP_TIMEOUT_NANOS;
            if (!swap.waiting.isEmpty() && !timedOut) {
                continue;
            }
            if (FrameProbe.enabled()) {
                FrameProbe.note("swap" + swap.ready.size() + (swap.waiting.isEmpty() ? "" : "timedOut"));
            }
            for (Staged st : swap.ready) {
                putIn.accept(st.mesh(), st.start());
            }
            LongIterator keys = swap.waiting.iterator();
            while (keys.hasNext()) {
                swapOf.remove(keys.nextLong());
            }
            swapsDone++;
            swapsTimedOut += swap.waiting.isEmpty() ? 0 : 1;
            swapMaxNanos = Math.max(swapMaxNanos, now - swap.since);
            it.remove();
        }
    }

    /** Another world: the quads sent ahead are freed. */
    void clear() {
        for (Swap swap : open.values()) {
            for (Staged st : swap.ready) {
                unstage(st);
            }
        }
        open.clear();
        swapOf.clear();
    }

    /** Swaps put in since the last call, those at the time limit, and the longest wait in nanoseconds. */
    long[] takeCounts() {
        long[] counts = {swapsDone, swapsTimedOut, swapMaxNanos};
        swapsDone = 0;
        swapsTimedOut = 0;
        swapMaxNanos = 0;
        return counts;
    }
}
