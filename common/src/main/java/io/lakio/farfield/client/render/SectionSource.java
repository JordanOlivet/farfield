package io.lakio.farfield.client.render;

import io.lakio.farfield.client.StreamClient;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.select.LodSelector;
import io.lakio.farfield.core.world.LodWorld;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;

import java.io.IOException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongConsumer;

/**
 * What the renderer reads of the LOD store and learns of its writes: the
 * decoded sections its mesher threads share, the sections written since the
 * last frame, and the selection's cache of which sections the store holds.
 */
final class SectionSource {

    private static final byte EXISTS = 1;
    private static final byte ABSENT = 2;

    /** Decoded sections for the mesher threads; the store's writes invalidate them. */
    private final SectionCache cache = new SectionCache();
    private final ConcurrentLinkedQueue<Long> rewritten = new ConcurrentLinkedQueue<>();
    /**
     * The real sections' existence cache belongs to the selection's thread
     * (ADR-147): the render thread queues the sections the store wrote, and a
     * clear on a new world.
     */
    private final Long2ByteOpenHashMap existence = new Long2ByteOpenHashMap();
    private final ConcurrentLinkedQueue<Long> existenceOps = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean clearExistence = new AtomicBoolean();

    /** The store's write listener. Any thread. */
    final LongConsumer listener = key -> {
        cache.invalidate(key);
        rewritten.add(key);
    };

    /** A stored section, decoded once while the cache keeps it; null when not stored. Mesher threads. */
    LodSection read(LodWorld world, long key) throws IOException {
        return cache.read(world, key);
    }

    /** Reads served from the cache, and all reads, since the last call. */
    long[] takeCounts() {
        return cache.takeCounts();
    }

    /** A new world: nothing of the previous one is kept. Render thread. */
    void forget() {
        clearExistence.set(true); // the selection's cache (ADR-147)
        existenceOps.clear();
        cache.clear();
        rewritten.clear();
    }

    /** The next section the store wrote, or null; the selection's cache learns it (ADR-147). Render thread. */
    Long pollWritten() {
        Long key = rewritten.poll();
        if (key != null) {
            existenceOps.add(key);
        }
        return key;
    }

    /** Whether the store holds a real section, read directly (debug lines). Render thread. */
    boolean storeHas(LodWorld world, long key) {
        try {
            return world != null && world.exists(key);
        } catch (IOException e) {
            return false;
        }
    }

    /** Takes the writes and the clear queued since the last selection. The selection's thread, at its start. */
    void beginSelection() {
        if (clearExistence.getAndSet(false)) {
            existence.clear();
        }
        Long written;
        while ((written = existenceOps.poll()) != null) {
            existence.put(written.longValue(), EXISTS);
        }
    }

    /** Whether the store holds a real section; the selection's thread, its cache (ADR-147). */
    private boolean exists(LodWorld world, long key) {
        if (world == null) {
            return false;
        }
        byte known = existence.get(key);
        if (known != 0) {
            return known == EXISTS;
        }
        boolean exists;
        try {
            exists = world.exists(key);
        } catch (IOException e) {
            exists = false;
        }
        existence.put(key, exists ? EXISTS : ABSENT);
        return exists;
    }

    /**
     * The store's and the stream's answers to a selection; the renderer adds
     * what its meshes know. The selection's thread.
     */
    abstract class Selection implements LodSelector.Sections {

        private final StreamClient stream;
        private final LodWorld world;

        /** @param stream the server's stream, null when the LODs come from a local store */
        Selection(StreamClient stream, LodWorld world) {
            this.stream = stream;
            this.world = world;
        }

        @Override
        public boolean exists(long key) {
            return stream != null ? stream.exists(key) : SectionSource.this.exists(world, key);
        }

        @Override
        public boolean pending(long key) {
            return stream != null && stream.indexPending(key);
        }
    }
}
