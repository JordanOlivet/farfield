package io.lakio.farfield.core.preview;

import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.lod.NibbleBricks;

/** The block light of the features' light sources over a preview section (ADR-117). */
final class PreviewLight {

    private static final int S = LodSection.SIZE;

    private PreviewLight() {
    }

    /** Lights the section's voxels from the light sources of the tiles around (see {@link PreviewVoxels}). */
    static void blockLight(LodSection section, int level, int ox, int oy, int oz, PreviewColumns.TileCache cache, PreviewVoxels.Mask mask,
                                   int layerAxis, int layerIndex, PreviewVoxels.Shown shown) {
        int s = 1 << level;
        int size = S * s;
        // A source of 15 lights blocks up to 14 away; its tile holds it up to its margin out.
        int reach = 14 + PreviewTile.FEATURE_MARGIN;
        for (int tz = Math.floorDiv(oz - reach, PreviewTile.BLOCKS); tz <= Math.floorDiv(oz + size - 1 + reach, PreviewTile.BLOCKS); tz++) {
            for (int tx = Math.floorDiv(ox - reach, PreviewTile.BLOCKS); tx <= Math.floorDiv(ox + size - 1 + reach, PreviewTile.BLOCKS); tx++) {
                PreviewTile tile = cache.tile(tx, tz);
                if (tile == null) {
                    continue;
                }
                int[] lights = tile.lights();
                for (int j = 0; j < lights.length; j += 2) {
                    int word = lights[j];
                    int emission = PreviewTile.lightEmission(word);
                    int x = tx * PreviewTile.BLOCKS + PreviewTile.lightX(word);
                    int y = lights[j + 1];
                    int z = tz * PreviewTile.BLOCKS + PreviewTile.lightZ(word);
                    if (gap(x, ox, ox + size - 1) + gap(y, oy, oy + size - 1) + gap(z, oz, oz + size - 1) >= emission
                            || mask != null && mask.real(x >> 4, z >> 4)
                            || !shown.all() && !lightShown(tile, tx * PreviewTile.BLOCKS, tz * PreviewTile.BLOCKS, x, y,
                            z, shown)) {
                        continue;
                    }
                    light(section.blockLight(), level, ox, oy, oz, x, y, z, emission, layerAxis, layerIndex);
                }
            }
        }
    }

    /**
     * Whether a light source at block (x, y, z) of a tile (its west and north
     * side at x0, z0) shows: the feature run holding it shows. A source in no
     * run (a dug lake's lava) always does.
     */
    static boolean lightShown(PreviewTile tile, int x0, int z0, int x, int y, int z, PreviewVoxels.Shown shown) {
        int v = PreviewTile.FEATURE_VOXEL;
        int fx = Math.floorDiv(x - x0 + PreviewTile.FEATURE_MARGIN, v);
        int fz = Math.floorDiv(z - z0 + PreviewTile.FEATURE_MARGIN, v);
        if (fx < 0 || fz < 0 || fx >= PreviewTile.FEATURE_SIDE || fz >= PreviewTile.FEATURE_SIDE) {
            return true;
        }
        int[] runs = tile.featureColumn(fx, fz);
        for (int r = 0; r < runs.length; r += 2) {
            int from = PreviewTile.featureRunY(runs[r]);
            if (y >= from && y < from + PreviewTile.featureRunBlocks(runs[r])) {
                return shown.run(runs, r);
            }
        }
        return true;
    }

    /** Raises the voxels within reach of a source at block (x, y, z) to its light there. */
    static void light(NibbleBricks light, int level, int ox, int oy, int oz, int x, int y, int z, int emission,
                      int layerAxis, int layerIndex) {
        int s = 1 << level;
        int r = emission - 1;
        int vy0 = Math.max(0, Math.floorDiv(y - r - oy, s));
        int vy1 = Math.min(S - 1, Math.floorDiv(y + r - oy, s));
        int vz0 = Math.max(0, Math.floorDiv(z - r - oz, s));
        int vz1 = Math.min(S - 1, Math.floorDiv(z + r - oz, s));
        int vx0 = Math.max(0, Math.floorDiv(x - r - ox, s));
        int vx1 = Math.min(S - 1, Math.floorDiv(x + r - ox, s));
        for (int vy = vy0; vy <= vy1; vy++) {
            if (layerAxis == 1 && vy != layerIndex) {
                continue;
            }
            int dy = gap(y, oy + vy * s, oy + vy * s + s - 1);
            for (int vz = vz0; vz <= vz1; vz++) {
                if (layerAxis == 2 && vz != layerIndex) {
                    continue;
                }
                int dyz = dy + gap(z, oz + vz * s, oz + vz * s + s - 1);
                if (dyz >= emission) {
                    continue;
                }
                for (int vx = vx0; vx <= vx1; vx++) {
                    if (layerAxis == 0 && vx != layerIndex) {
                        continue;
                    }
                    int value = emission - dyz - gap(x, ox + vx * s, ox + vx * s + s - 1);
                    if (value > light.get(vx, vy, vz)) {
                        light.set(vx, vy, vz, value);
                    }
                }
            }
        }
    }

    /** Blocks from {@code p} to the nearest of [lo, hi], 0 inside. */
    private static int gap(int p, int lo, int hi) {
        return p < lo ? lo - p : p > hi ? p - hi : 0;
    }
}
