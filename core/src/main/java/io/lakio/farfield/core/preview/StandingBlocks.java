package io.lakio.farfield.core.preview;

import io.lakio.farfield.core.lod.LodSection;

/**
 * What stands on a preview tile's ground: the trees, the world's own
 * features and the buildings that reach a section, stamped into it ({@link
 * SectionStamp}; see {@link PreviewVoxels} for the rules).
 */
final class StandingBlocks {

    private static final int S = LodSection.SIZE;

    private StandingBlocks() {
    }

    /** Stamps the trees whose blocks fall in the section (see {@link PreviewVoxels}). */
    static LodSection trees(LodSection section, int level, int ox, int oy, int oz, PreviewColumns.TileCache cache,
                            PreviewVoxels.Mask mask, int air, int layerAxis, int layerIndex, PreviewVoxels.Shown shown) {
        int s = 1 << level;
        int size = S * s;
        SectionStamp stamp = new SectionStamp(section, level, ox, oy, oz, size, mask, air, layerAxis, layerIndex);
        try {
            return trees(stamp, ox, oy, oz, size, cache, mask, shown);
        } finally {
            stamp.giveBack();
        }
    }

    private static LodSection trees(SectionStamp stamp, int ox, int oy, int oz, int size,
                                    PreviewColumns.TileCache cache, PreviewVoxels.Mask mask,
                                    PreviewVoxels.Shown shown) {
        // Crowns reach less than a chunk: the chunks around the footprint are enough.
        for (int chunkZ = (oz >> 4) - 1; chunkZ <= ((oz + size - 1) >> 4) + 1; chunkZ++) {
            for (int chunkX = (ox >> 4) - 1; chunkX <= ((ox + size - 1) >> 4) + 1; chunkX++) {
                PreviewTile tile = cache.tile(Math.floorDiv(chunkX, PreviewTile.CHUNKS), Math.floorDiv(chunkZ, PreviewTile.CHUNKS));
                if (tile == null || !shown.trees() || mask != null && mask.real(chunkX, chunkZ)) {
                    continue;
                }
                for (int t : tile.trees(Math.floorMod(chunkX, PreviewTile.CHUNKS), Math.floorMod(chunkZ, PreviewTile.CHUNKS))) {
                    PreviewTile.TreeKind k = tile.treeKind(t >>> 8);
                    int bx = chunkX * 16 + (t & 15);
                    int bz = chunkZ * 16 + (t >> 4 & 15);
                    int ground = tile.height(Math.floorMod(bx, PreviewTile.BLOCKS), Math.floorMod(bz, PreviewTile.BLOCKS));
                    stamp.tree(k, bx, ground, bz, chunkX, chunkZ);
                }
            }
        }
        // Features reach at most their margin out of their tile: the tiles around are enough.
        int reach = PreviewTile.FEATURE_MARGIN;
        for (int tz = Math.floorDiv(oz - reach, PreviewTile.BLOCKS); tz <= Math.floorDiv(oz + size + reach, PreviewTile.BLOCKS); tz++) {
            for (int tx = Math.floorDiv(ox - reach, PreviewTile.BLOCKS); tx <= Math.floorDiv(ox + size + reach, PreviewTile.BLOCKS); tx++) {
                PreviewTile tile = cache.tile(tx, tz);
                if (tile != null) {
                    features(stamp, tile, tx * PreviewTile.BLOCKS, tz * PreviewTile.BLOCKS, ox, oy, oz, size, mask,
                            shown);
                }
            }
        }
        // Buildings stay within 16 blocks of their tile: the tiles around the footprint are enough.
        for (int tz = Math.floorDiv(oz - 16, PreviewTile.BLOCKS); tz <= Math.floorDiv(oz + size + 16, PreviewTile.BLOCKS); tz++) {
            for (int tx = Math.floorDiv(ox - 16, PreviewTile.BLOCKS); tx <= Math.floorDiv(ox + size + 16, PreviewTile.BLOCKS); tx++) {
                PreviewTile tile = cache.tile(tx, tz);
                if (tile == null || !shown.others()) {
                    continue;
                }
                for (PreviewTile.Building b : tile.buildings()) {
                    int bx = tx * PreviewTile.BLOCKS + b.x();
                    int bz = tz * PreviewTile.BLOCKS + b.z();
                    if (mask != null && mask.real(bx >> 4, bz >> 4)) {
                        continue;
                    }
                    stamp.building(b, bx, bz);
                }
            }
        }
        return stamp.finish();
    }

    /** Stamps the feature runs of one tile (its west and north side at x0, z0) that reach the section. */
    private static void features(SectionStamp stamp, PreviewTile tile, int x0, int z0, int ox, int oy, int oz, int size,
                                 PreviewVoxels.Mask mask, PreviewVoxels.Shown shown) {
        stamp.water = tile.water();
        int v = PreviewTile.FEATURE_VOXEL;
        int margin = PreviewTile.FEATURE_MARGIN;
        int fx0 = Math.max(0, Math.floorDiv(ox - x0 + margin, v));
        int fx1 = Math.min(PreviewTile.FEATURE_SIDE - 1, Math.floorDiv(ox + size - 1 - x0 + margin, v));
        int fz0 = Math.max(0, Math.floorDiv(oz - z0 + margin, v));
        int fz1 = Math.min(PreviewTile.FEATURE_SIDE - 1, Math.floorDiv(oz + size - 1 - z0 + margin, v));
        for (int fz = fz0; fz <= fz1; fz++) {
            for (int fx = fx0; fx <= fx1; fx++) {
                int[] runs = tile.featureColumn(fx, fz);
                if (runs.length == 0) {
                    continue;
                }
                int bx = x0 + fx * v - margin;
                int bz = z0 + fz * v - margin;
                if (mask != null && mask.real(bx >> 4, bz >> 4)) {
                    continue; // real terrain draws its own trees there
                }
                for (int r = 0; r < runs.length; r += 2) {
                    int y = PreviewTile.featureRunY(runs[r]);
                    int blocks = PreviewTile.featureRunBlocks(runs[r]);
                    if (y + blocks > oy && y < oy + size && (shown.all() || shown.run(runs, r))) {
                        stamp.box(bx, y, bz, v, blocks, v, runs[r + 1]);
                    }
                }
            }
        }
    }
}
