package io.lakio.farfield.core.preview;

import java.util.Arrays;

/**
 * Which heights of a cave tile hold a surface, per chunk (ADR-204): a
 * section of solid rock or of free air has nothing to draw, and most of a
 * cave dimension is one or the other.
 */
public final class CaveSlices {

    private static final int CHUNKS = PreviewTile.CHUNKS;
    /** Slices a mask holds. */
    private static final int SLICES = 64;

    private final int bottom;
    /** Blocks of a slice: 16, more in a world taller than 1,024 blocks. */
    private final int blocks;
    private final long[] masks;

    private CaveSlices(int bottom, int blocks, long[] masks) {
        this.bottom = bottom;
        this.blocks = blocks;
        this.masks = masks;
    }

    /** The slices of a tile; {@code sea}, the first free block above its fluid, or {@code Integer.MIN_VALUE}. */
    static CaveSlices of(CaveTile tile, int sea) {
        int height = tile.top() - tile.bottom();
        int blocks = Math.max(CaveTile.SLICE, (height + SLICES - 1) / SLICES);
        CaveSlices out = new CaveSlices(tile.bottom(), blocks, new long[CHUNKS * CHUNKS]);
        // The fluid's surface lies inside boxes of free corners: every chunk may show it.
        Arrays.fill(out.masks, sea == Integer.MIN_VALUE ? 0 : out.bits(sea - 1, sea));
        long[] box = new long[tile.boxes()];
        for (int j = 0; j < box.length; j++) {
            box[j] = out.bits(tile.layer(j), tile.layer(j + 1));
        }
        int perChunk = PreviewTile.CELLS / CHUNKS;
        for (int cz = 0; cz < PreviewTile.CELLS; cz++) {
            for (int cx = 0; cx < PreviewTile.CELLS; cx++) {
                int chunk = cz / perChunk * CHUNKS + cx / perChunk;
                for (int j = 0; j < box.length; j++) {
                    if ((out.masks[chunk] & box[j]) != box[j] && tile.surface(cx, cz, j)) {
                        out.masks[chunk] |= box[j];
                    }
                }
            }
        }
        return out;
    }

    /** The slices blocks [y0, y1) touch. */
    private long bits(long y0, long y1) {
        long first = Math.max(0, Math.floorDiv(y0 - bottom, (long) blocks));
        long last = Math.min(SLICES - 1, Math.floorDiv(y1 - 1 - bottom, (long) blocks));
        return last < first ? 0 : -1L >>> (SLICES - 1 - (last - first)) << first;
    }

    /** The summary of the level-0 place ({@code ox}, {@code oz}) under a tile of this {@code level}. */
    static PreviewTile.Summary expand(PreviewTile.Summary whole, int level, int ox, int oz) {
        return new PreviewTile.Summary(null, null, whole.sea(), PreviewTile.ALL_QUARTERS,
                whole.caves().cut(level, ox, oz));
    }

    private CaveSlices cut(int level, int ox, int oz) {
        long[] cut = new long[masks.length];
        for (int cz = 0; cz < CHUNKS; cz++) {
            for (int cx = 0; cx < CHUNKS; cx++) {
                cut[cz * CHUNKS + cx] = masks[(oz * CHUNKS + cz >> level) * CHUNKS + (ox * CHUNKS + cx >> level)];
            }
        }
        return new CaveSlices(bottom, blocks, cut);
    }

    /** The summary of a level-0 view, its quarter q from {@code parts[q]}, all of one dimension. */
    static PreviewTile.Summary join(PreviewTile.Summary[] parts) {
        CaveSlices first = parts[0].caves();
        long[] joined = first.masks.clone();
        int half = CHUNKS / 2;
        for (int q = 1; q < 4; q++) {
            for (int cz = (q >> 1) * half; cz < (q >> 1) * half + half; cz++) {
                int at = cz * CHUNKS + (q & 1) * half;
                System.arraycopy(parts[q].caves().masks, at, joined, at, half);
            }
        }
        return new PreviewTile.Summary(null, null, parts[0].sea(), PreviewTile.ALL_QUARTERS,
                new CaveSlices(first.bottom, first.blocks, joined));
    }

    /** Whether a surface passes through blocks [y0, y1) of a chunk, to the slice. */
    public boolean surface(int chunkX, int chunkZ, int y0, int y1) {
        return (masks[chunkZ * CHUNKS + chunkX] & bits(y0, y1)) != 0;
    }

    /**
     * Whether blocks [y0, y1) may hold a drawn voxel of {@code voxel} blocks
     * over chunks [cx0, cx1] x [cz0, cz1] of the tile. A surface a voxel away
     * counts: the wall of a cave beside the section stands in the section. One in the
     * next tile is {@link CaveEdges}'s.
     */
    boolean spans(int cx0, int cz0, int cx1, int cz1, int y0, int y1, int voxel) {
        long wanted = bits((long) y0 - voxel, (long) y1 + voxel);
        for (int cz = Math.max(0, cz0 - 1); cz <= Math.min(CHUNKS - 1, cz1 + 1); cz++) {
            for (int cx = Math.max(0, cx0 - 1); cx <= Math.min(CHUNKS - 1, cx1 + 1); cx++) {
                if ((masks[cz * CHUNKS + cx] & wanted) != 0) {
                    return true;
                }
            }
        }
        return false;
    }
}
