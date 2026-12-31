package io.lakio.farfield.client.render;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.world.LodWorld;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.phys.Vec3;

import static org.lwjgl.opengl.GL46C.*;

/**
 * Hides the preview, in the shader, over the chunk columns a real mesh just
 * began to draw, until the preview's own meshes leave them (ADR-100).
 * Render thread.
 */
final class PreviewHandOver {

    /** The grid of hidden columns the shader reads: this many chunks a side, centered on the camera. */
    private static final int HIDDEN_SIDE = 256;
    /** A column is handed over for this long at most: the preview's new meshes come well before. */
    static final long HAND_OVER_NANOS = 5_000_000_000L;

    private final DrawnSections drawn;
    /**
     * Chunk columns a real mesh just began to draw while the preview showed
     * them, with the time it came: until the preview's own meshes leave them,
     * both drew there, and two sea tops blended into a lighter band for the
     * frame or two the preview took to be meshed again (ADR-100).
     */
    private final Long2LongOpenHashMap handOver =
            new Long2LongOpenHashMap();
    /** Of those, the ones the real terrain drew once: hidden from the preview until it leaves them. */
    private final LongOpenHashSet hidingPreview = new LongOpenHashSet();
    /** The columns hidden from the preview this frame. */
    private final LongOpenHashSet hiddenColumns = new LongOpenHashSet();
    /** Preview sections (level, x, 0, z) over a hidden column: drawn with the discarding shader. */
    private final LongOpenHashSet previewOverHidden = new LongOpenHashSet();
    /** Chunk columns whose preview fragments are discarded ({@link #handOver}), around the camera. */
    private GlBuffer previewHidden;
    private final int[] hiddenBits = new int[HIDDEN_SIDE * HIDDEN_SIDE / 32];
    private int hiddenMinX;
    private int hiddenMinZ;
    private boolean hiddenUploaded;
    /** Columns handed over since the last report, and those still under the preview at the time limit. */
    private long handedOver;
    private long handOverExpired;

    PreviewHandOver(DrawnSections drawn) {
        this.drawn = drawn;
    }

    void create() {
        previewHidden = new GlBuffer((long) HIDDEN_SIDE * HIDDEN_SIDE / 8);
    }

    void bind() {
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 8, previewHidden.id());
    }

    /** Sets where the grid of hidden columns lies. */
    void use(LodShader s) {
        glUniform2i(s.hiddenMin, hiddenMinX, hiddenMinZ);
    }

    /** Notes the chunk columns a real section's new mesh draws that its old one did not. */
    void note(long key, long[] before, long[] after) {
        if (after == null) {
            return;
        }
        int side = 2 << LodKey.level(key);
        int baseX = LodKey.x(key) * side;
        int baseZ = LodKey.z(key) * side;
        long now = System.nanoTime();
        for (int i = 0; i < after.length; i++) {
            long added = before == null || i >= before.length ? after[i] : after[i] & ~before[i];
            while (added != 0) {
                int bit = i * 64 + Long.numberOfTrailingZeros(added);
                added &= added - 1;
                int chunkX = baseX + bit % side;
                int chunkZ = baseZ + bit / side;
                handOver.putIfAbsent((long) chunkX << 32 | (chunkZ & 0xFFFFFFFFL), now);
            }
        }
    }

    /**
     * After the selection: a handed-over column is hidden from the preview
     * in this frame's shader once a drawn real section with quads there
     * spans the height of the preview's top there (its sea, its ground), and
     * stays hidden until the preview's meshes no longer draw there (shown
     * again for a frame, the preview flickered over the real sea). Not
     * {@link DrawnSections#realReady}: it waits for every section over the column, and the
     * overlap lasted as long; nor any real quads there: a section under the
     * sea left holes where the preview's sea was hidden. Render thread.
     */
    void update(Vec3 cam, long now) {
        hiddenColumns.clear();
        previewOverHidden.clear();
        var it = handOver.long2LongEntrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            long c = e.getLongKey();
            int chunkX = (int) (c >> 32);
            int chunkZ = (int) c;
            long top = drawn.previewTop(chunkX, chunkZ);
            if (top == Long.MIN_VALUE) {
                it.remove(); // the preview's new meshes left it, or it never drew there
                hidingPreview.remove(c);
                continue;
            }
            if (now - e.getLongValue() > HAND_OVER_NANOS) {
                handOverExpired++;
                it.remove();
                hidingPreview.remove(c);
                continue;
            }
            if (hidingPreview.contains(c) || drawn.realCovers(chunkX, chunkZ, (int) (top >> 32), (int) top)) {
                hidingPreview.add(c);
                hiddenColumns.add(c);
                for (int level = 0; level < LodWorld.LEVELS; level++) {
                    previewOverHidden.add(LodKey.pack(level, chunkX >> (level + 1), 0, chunkZ >> (level + 1)));
                }
            }
        }
        handedOver += hiddenColumns.size();
        if (hiddenColumns.isEmpty() && !hiddenUploaded) {
            return;
        }
        hiddenMinX = ((int) Math.floor(cam.x) >> 4) - HIDDEN_SIDE / 2;
        hiddenMinZ = ((int) Math.floor(cam.z) >> 4) - HIDDEN_SIDE / 2;
        java.util.Arrays.fill(hiddenBits, 0);
        LongIterator columns = hiddenColumns.iterator();
        while (columns.hasNext()) {
            long c = columns.nextLong();
            int gx = (int) (c >> 32) - hiddenMinX;
            int gz = (int) c - hiddenMinZ;
            if (gx >= 0 && gz >= 0 && gx < HIDDEN_SIDE && gz < HIDDEN_SIDE) {
                int bit = gz * HIDDEN_SIDE + gx;
                hiddenBits[bit >> 5] |= 1 << (bit & 31);
            }
        }
        previewHidden.upload(0, hiddenBits);
        hiddenUploaded = !hiddenColumns.isEmpty();
    }

    /** A preview section over a hidden column: its fragments there are discarded. */
    boolean hides(long key) {
        return !previewOverHidden.isEmpty() && PreviewLayer.isPreview(key)
                && previewOverHidden.contains(LodKey.pack(PreviewLayer.drawLevel(key), LodKey.x(key), 0, LodKey.z(key)));
    }

    /** For the stat line: the columns hidden frame by frame since the last call, and those given up at the time limit. */
    long[] takeCounts() {
        long[] counts = {handedOver, handOverExpired};
        handedOver = 0;
        handOverExpired = 0;
        return counts;
    }
}
