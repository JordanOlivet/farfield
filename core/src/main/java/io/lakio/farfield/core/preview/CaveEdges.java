package io.lakio.farfield.core.preview;

import io.lakio.farfield.core.lod.LodSection;

import java.util.Arrays;

/**
 * The line between two tiles of caves (ADR-204). A wall that stands on it
 * belongs to the tile of the rock, whose own samples are solid throughout
 * there: only the tile beside it knows of the surface.
 */
public final class CaveEdges {

    private static final int[][] SIDES = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};

    private CaveEdges() {
    }

    /**
     * Whether a surface passes beside a section of draw level {@code level},
     * in a tile next to its own: the section, from block (bx, y0, bz), may
     * then hold the wall of that cave.
     *
     * @param finest the finest tile level a section of that draw level reads
     */
    public static boolean beside(PreviewStore store, int level, int finest, int bx, int y0, int bz) {
        int voxel = 1 << level;
        int size = LodSection.SIZE << level;
        for (int[] side : SIDES) {
            int x = side[0] > 0 ? bx + size : bx + side[0];
            int z = side[1] > 0 ? bz + size : bz + side[1];
            int tile = PreviewStore.blocks(finest);
            if (Math.floorDiv(x, tile) == Math.floorDiv(bx, tile) && Math.floorDiv(z, tile) == Math.floorDiv(bz, tile)) {
                continue; // its own tile
            }
            long source = finest == 0 ? PreviewStore.key(Math.floorDiv(x, tile), Math.floorDiv(z, tile))
                    : store.coarseSource(finest, x, z);
            PreviewTile.Summary summary = source < 0 && finest > 0 ? null : finest == 0
                    ? store.summary(PreviewStore.tileX(source), PreviewStore.tileZ(source)) : store.summary(source);
            if (summary == null || summary.caves() == null) {
                continue;
            }
            int blocks = PreviewStore.blocks(finest == 0 ? 0 : PreviewStore.level(source));
            int chunk = blocks / PreviewTile.CHUNKS;
            int cx = Math.floorMod(x, blocks) / chunk;
            int cz = Math.floorMod(z, blocks) / chunk;
            int along = Math.max(1, size / chunk) - 1;
            if (summary.spans(cx, cz, side[0] == 0 ? cx + along : cx, side[1] == 0 ? cz + along : cz, y0, y0 + size,
                    voxel)) {
                return true;
            }
        }
        return false;
    }

    /** The tiles (keys) and the four beside each, whose sections {@link #beside} reads them for. */
    public static long[] withNeighbors(long[] tiles) {
        long[] out = Arrays.copyOf(tiles, tiles.length * 5);
        int n = tiles.length;
        for (long tile : tiles) {
            for (int[] side : SIDES) {
                out[n++] = PreviewStore.key(PreviewStore.level(tile), PreviewStore.tileX(tile) + side[0],
                        PreviewStore.tileZ(tile) + side[1]);
            }
        }
        return out;
    }
}
