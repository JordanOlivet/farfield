package io.lakio.farfield.client.render;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.debug.ColumnFlicker;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.world.LodWorld;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.function.LongPredicate;

/**
 * The sections the last selection applied draws, real and preview, and what
 * they draw over a chunk column. Render thread.
 */
final class DrawnSections {

    private final ResidentSections resident;
    private final MaterialLooks colors;
    private LongOpenHashSet drawn = new LongOpenHashSet();
    /** The build height the selection ran with. */
    private int selectedMinY;
    private int selectedMaxY;

    DrawnSections(ResidentSections resident, MaterialLooks colors) {
        this.resident = resident;
        this.colors = colors;
    }

    /** Another selection's sections, with the build height it ran with; returns the set replaced, to reuse. */
    LongOpenHashSet replace(LongOpenHashSet sections, int minY, int maxY) {
        LongOpenHashSet before = drawn;
        drawn = sections;
        selectedMinY = minY; // with the sections: the columns' tests walk those it holds
        selectedMaxY = maxY;
        return before;
    }

    void clear() {
        drawn.clear();
    }

    boolean contains(long key) {
        return drawn.contains(key);
    }

    LongIterator iterator() {
        return drawn.iterator();
    }

    int minY() {
        return selectedMinY;
    }

    int maxY() {
        return selectedMaxY;
    }

    /** Whether a resident section of draw level {@code level} has quads in a chunk column it draws. */
    boolean drawsColumn(Resident r, int level, int chunkX, int chunkZ) {
        if (level > Resident.MAX_COLUMNS_LEVEL || r == null || r.columns == null || !r.looksReady(colors)) {
            return false;
        }
        int side = 2 << level;
        int bit = (chunkZ & (side - 1)) * side + (chunkX & (side - 1));
        return (r.columns[bit >> 6] >>> bit & 1) != 0;
    }

    /**
     * Whether any section the last selection draws, real or preview, has
     * quads in a chunk column: one without is a hole, the sky through the
     * terrain.
     */
    boolean columnDrawn(int chunkX, int chunkZ) {
        for (int level = 0; level < LodWorld.LEVELS; level++) {
            int size = LodSection.SIZE << level;
            int x = chunkX >> (level + 1);
            int z = chunkZ >> (level + 1);
            for (int y = Math.floorDiv(selectedMinY, size); y <= Math.floorDiv(selectedMaxY - 1, size); y++) {
                long key = LodKey.pack(level, x, y, z);
                if (drawn.contains(key) && drawsColumn(resident.get(key), level, chunkX, chunkZ)) {
                    return true;
                }
                long preview = PreviewLayer.toPreview(key);
                if (drawn.contains(preview) && drawsColumn(resident.get(preview), level, chunkX, chunkZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether the real terrain the last selection draws over a chunk column
     * draws it: some drawn real section has quads in that column, and none
     * covering it without quads there waits for a new mesh (it may be the
     * one that gets this chunk's terrain). The preview hides itself over new real chunks only then
     * (ADR-076, ADR-077).
     *
     * @param waiting whether a section waits for a new mesh, or has one being built
     */
    boolean realReady(int chunkX, int chunkZ, LongPredicate waiting) {
        boolean covered = false;
        for (int level = 0; level < LodWorld.LEVELS; level++) {
            int size = LodSection.SIZE << level;
            int x = chunkX >> (level + 1);
            int z = chunkZ >> (level + 1);
            for (int y = Math.floorDiv(selectedMinY, size); y <= Math.floorDiv(selectedMaxY - 1, size); y++) {
                long key = LodKey.pack(level, x, y, z);
                if (drawn.contains(key)) {
                    boolean draws = drawsColumn(resident.get(key), level, chunkX, chunkZ);
                    // Waiting for a new mesh holds the preview only where the mesh drawn has nothing
                    // in this column yet: at a generation front, sections already drawing it are meshed
                    // again for each new chunk beside, and the preview stayed over drawn terrain
                    // (ADR-087).
                    if (!draws && waiting.test(key)) {
                        return false;
                    }
                    covered |= draws;
                }
            }
        }
        return covered;
    }

    /** Whether a drawn real section with quads in a chunk column spans blocks [minY, maxY). */
    boolean realCovers(int chunkX, int chunkZ, int minY, int maxY) {
        for (int level = 0; level < LodWorld.LEVELS; level++) {
            int size = LodSection.SIZE << level;
            int x = chunkX >> (level + 1);
            int z = chunkZ >> (level + 1);
            for (int y = Math.floorDiv(minY, size); y <= Math.floorDiv(maxY - 1, size); y++) {
                long key = LodKey.pack(level, x, y, z);
                if (drawn.contains(key) && drawsColumn(resident.get(key), level, chunkX, chunkZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The blocks [minY, maxY) of the highest drawn preview section with quads
     * in a chunk column, packed {@code minY << 32 | maxY}; Long.MIN_VALUE for none.
     */
    long previewTop(int chunkX, int chunkZ) {
        int bestMin = Integer.MIN_VALUE;
        int bestMax = Integer.MIN_VALUE;
        for (int level = 0; level < LodWorld.LEVELS; level++) {
            int size = LodSection.SIZE << level;
            int x = chunkX >> (level + 1);
            int z = chunkZ >> (level + 1);
            for (int y = Math.floorDiv(selectedMaxY - 1, size); y >= Math.floorDiv(selectedMinY, size); y--) {
                long p = PreviewLayer.toPreview(LodKey.pack(level, x, y, z));
                if (drawn.contains(p) && drawsColumn(resident.get(p), level, chunkX, chunkZ)) {
                    if ((y + 1) * size > bestMax) {
                        bestMin = y * size;
                        bestMax = (y + 1) * size;
                    }
                    break; // the highest at this level
                }
            }
        }
        return bestMax == Integer.MIN_VALUE ? Long.MIN_VALUE : (long) bestMin << 32 | (bestMax & 0xFFFFFFFFL);
    }

    /**
     * The finest real level with quads in a chunk column, else the finest
     * preview level, else nothing; a real level with preview quads in the
     * same column is both drawn over each other.
     */
    int columnState(int chunkX, int chunkZ) {
        int none = ColumnFlicker.NONE;
        int real = none;
        int preview = none;
        for (int level = 0; level < LodWorld.LEVELS; level++) {
            int size = LodSection.SIZE << level;
            int x = chunkX >> (level + 1);
            int z = chunkZ >> (level + 1);
            for (int y = Math.floorDiv(selectedMinY, size); y <= Math.floorDiv(selectedMaxY - 1, size); y++) {
                long key = LodKey.pack(level, x, y, z);
                if (real == none && drawn.contains(key) && drawsColumn(resident.get(key), level, chunkX, chunkZ)) {
                    real = level;
                }
                if (preview == none) {
                    long p = PreviewLayer.toPreview(key);
                    if (drawn.contains(p) && drawsColumn(resident.get(p), level, chunkX, chunkZ)) {
                        preview = ColumnFlicker.preview(level);
                    }
                }
            }
        }
        if (real == none) {
            return preview;
        }
        return preview == none ? ColumnFlicker.real(real)
                : ColumnFlicker.both(real);
    }

    /** A section for the frame probe's notes: R (real) or P (preview), its level, [x,y,z]. */
    static String probeName(long key) {
        return (PreviewLayer.isPreview(key) ? "P" : "R") + PreviewLayer.drawLevel(key) + "[" + LodKey.x(key) + "," + LodKey.y(key)
                + "," + LodKey.z(key) + "]";
    }
}
