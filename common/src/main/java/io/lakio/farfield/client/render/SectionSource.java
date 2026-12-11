package io.lakio.farfield.client.render;

import io.lakio.farfield.client.StreamClient;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.select.LodSelector;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.RenderSettings;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongConsumer;

/**
 * What the renderer reads of the LOD store and learns of its writes: the
 * decoded sections its mesher threads share, the sections written since the
 * last frame, and the selection's cache of which sections the store holds.
 *
 * <p>The renderer's keys are the game's; the store, the mirror and the stream
 * hold each section at its position inside the world. In a world that wraps
 * around (roadmap R-23) the two differ past the world's edge, and this is
 * where one becomes the other ({@link SectionFrame}): every key given here
 * is the renderer's, and so is every key it gives back.
 */
final class SectionSource {

    private static final byte EXISTS = 1;
    private static final byte ABSENT = 2;

    /** Decoded sections for the mesher threads; the store's writes invalidate them. */
    private final SectionCache cache = new SectionCache();
    /** Written sections, as the store's keys. */
    private final ConcurrentLinkedQueue<Long> rewritten = new ConcurrentLinkedQueue<>();
    /** The renderer's keys of the written section being given out. Render thread. */
    private final LongArrayList copies = new LongArrayList();
    private volatile SectionFrame frame = SectionFrame.PLAIN;
    /**
     * The real sections' existence cache belongs to the selection's thread
     * (ADR-147): the render thread queues the sections the store wrote, and a
     * clear on a new world. Keyed by the store's keys, so every copy of a
     * section learns of its write.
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
        return cache.read(world, frame.fold(key));
    }

    /** Reads served from the cache, and all reads, since the last call. */
    long[] takeCounts() {
        return cache.takeCounts();
    }

    /** A new world, in {@code level} (null for none): nothing of the previous one is kept. Render thread. */
    void attach(Level level) {
        frame = level == null ? SectionFrame.PLAIN : SectionFrame.of(level);
        copies.clear();
        clearExistence.set(true); // the selection's cache (ADR-147)
        existenceOps.clear();
        cache.clear();
        rewritten.clear();
    }

    /**
     * The next section the store wrote, or null: each of its copies around the
     * camera in turn. The selection's cache learns it (ADR-147). Render thread.
     */
    Long pollWritten(double camX, double camZ) {
        while (copies.isEmpty()) {
            Long written = rewritten.poll();
            if (written == null) {
                return null;
            }
            existenceOps.add(written);
            frame.copies(written, camX, camZ, copies::add);
        }
        return copies.removeLong(copies.size() - 1);
    }

    /** The store's and the stream's key of a section, {@link SectionFrame#NONE} when they hold none for it. */
    long fold(long key) {
        return frame.fold(key);
    }

    /** How far the world lets a view reach, in blocks; the fog ends there too (ADR-191). */
    double reach() {
        return frame.reach();
    }

    /** The draw distance in blocks a world allows: each of its places is drawn once. */
    double reach(double distance) {
        return frame.reach(distance);
    }

    /**
     * Whether the preview is drawn: the player's setting, never in a world
     * that wraps (ADR-191), where a mirror or a store may still hold tiles of
     * the plain noise.
     */
    boolean previewShown() {
        return RenderSettings.noisePreview() && !frame.wraps();
    }

    /** Whether the store holds a real section, read directly (debug lines). Render thread. */
    boolean storeHas(LodWorld world, long key) {
        try {
            return world != null && world.exists(frame.fold(key));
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
        long stored = frame.fold(key);
        byte known = existence.get(stored);
        if (known != 0) {
            return known == EXISTS;
        }
        boolean exists;
        try {
            exists = world.exists(stored);
        } catch (IOException e) {
            exists = false;
        }
        existence.put(stored, exists ? EXISTS : ABSENT);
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
            return stream != null ? stream.exists(frame.fold(key)) : SectionSource.this.exists(world, key);
        }

        @Override
        public boolean pending(long key) {
            return stream != null && stream.indexPending(frame.fold(key));
        }

        @Override
        public boolean crossing(long key) {
            return frame.crossing(key);
        }
    }
}
