package io.lakio.farfield.core.preview;

/** Puts together a tile from the quarters of several (ADR-127). */
final class PreviewTileQuarters {

    private PreviewTileQuarters() {
    }

    /**
     * Copies quarter {@code q} of a level-0 tile (a view) into {@code to}: its
     * samples (the shared edges included), cells, chunks with their plants
     * and trees by material, the feature columns over its blocks (and the
     * margin beside it at the tile's edges), the buildings, light sources
     * and dug columns whose place lies in it.
     */
    static void copyQuarter(PreviewTile to, PreviewTile from, int q) {
        int qx = q & 1;
        int qz = q >> 1;
        int s0x = qx * PreviewTile.QUARTER_SAMPLES;
        int s0z = qz * PreviewTile.QUARTER_SAMPLES;
        for (int k = s0z; k <= s0z + PreviewTile.QUARTER_SAMPLES; k++) {
            for (int i = s0x; i <= s0x + PreviewTile.QUARTER_SAMPLES; i++) {
                to.setHeight(i, k, from.sample(i, k));
                to.setUnderside(i, k, from.underside(i, k));
            }
        }
        for (int cz = s0z; cz < s0z + PreviewTile.QUARTER_SAMPLES; cz++) {
            for (int cx = s0x; cx < s0x + PreviewTile.QUARTER_SAMPLES; cx++) {
                int i = cz * PreviewTile.CELLS + cx;
                to.top[i] = from.top[i];
                to.filler[i] = from.filler[i];
                to.canopy[i] = from.canopy[i];
                to.frozen[i >> 6] = (to.frozen[i >> 6] & ~(1L << i)) | (from.frozen[i >> 6] & 1L << i);
            }
        }
        int c0x = qx * PreviewTile.CHUNKS / 2;
        int c0z = qz * PreviewTile.CHUNKS / 2;
        for (int cz = c0z; cz < c0z + PreviewTile.CHUNKS / 2; cz++) {
            for (int cx = c0x; cx < c0x + PreviewTile.CHUNKS / 2; cx++) {
                int c = cz * PreviewTile.CHUNKS + cx;
                to.biomes[c] = from.biomes[c];
                to.plants[c] = remapPlants(to, from, from.plants[c]);
                to.seaPlants[c] = remapPlants(to, from, from.seaPlants[c]);
                to.trees[c] = remapTrees(to, from, from.trees[c]);
            }
        }
        int half = PreviewTile.BLOCKS / 2;
        int bx0 = qx * half;
        int bz0 = qz * half;
        int bx1 = bx0 + half;
        int bz1 = bz0 + half;
        // The tile's margin beside an edge quarter is that quarter's.
        int mx0 = qx == 0 ? -PreviewTile.FEATURE_MARGIN : bx0;
        int mz0 = qz == 0 ? -PreviewTile.FEATURE_MARGIN : bz0;
        int mx1 = qx == 1 ? PreviewTile.BLOCKS + PreviewTile.FEATURE_MARGIN : bx1;
        int mz1 = qz == 1 ? PreviewTile.BLOCKS + PreviewTile.FEATURE_MARGIN : bz1;
        for (int fz = 0; fz < PreviewTile.FEATURE_SIDE; fz++) {
            int bz = fz * PreviewTile.FEATURE_VOXEL - PreviewTile.FEATURE_MARGIN;
            if (bz < mz0 || bz >= mz1) {
                continue;
            }
            for (int fx = 0; fx < PreviewTile.FEATURE_SIDE; fx++) {
                int bx = fx * PreviewTile.FEATURE_VOXEL - PreviewTile.FEATURE_MARGIN;
                if (bx >= mx0 && bx < mx1) {
                    int c = fz * PreviewTile.FEATURE_SIDE + fx;
                    to.features[c] = from.features[c] == null ? null : from.features[c].clone();
                }
            }
        }
        to.buildings.removeIf(b -> b.x() >= bx0 && b.x() < bx1 && b.z() >= bz0 && b.z() < bz1);
        for (PreviewTile.Building b : from.buildings) {
            if (b.x() >= bx0 && b.x() < bx1 && b.z() >= bz0 && b.z() < bz1) {
                to.buildings.add(b);
            }
        }
        java.util.function.IntPredicate inside = word -> {
            int x = PreviewTile.lightX(word);
            int z = PreviewTile.lightZ(word);
            return x >= mx0 && x < mx1 && z >= mz0 && z < mz1;
        };
        Ints kept = new Ints();
        for (int i = 0; i < to.lights.length; i += 2) {
            if (!inside.test(to.lights[i])) {
                kept.add(to.lights[i]);
                kept.add(to.lights[i + 1]);
            }
        }
        for (int i = 0; i < from.lights.length; i += 2) {
            if (inside.test(from.lights[i])) {
                kept.add(from.lights[i]);
                kept.add(from.lights[i + 1]);
            }
        }
        to.lights = kept.toIntArray();
        kept.clear();
        for (int i = 0; i < to.pits.length; i += PreviewTile.PIT_INTS) {
            int x = PreviewTile.pitX(to.pits[i]);
            int z = PreviewTile.pitZ(to.pits[i]);
            if (!(x >= mx0 && x < mx1 && z >= mz0 && z < mz1)) {
                kept.addAll(to.pits, i, PreviewTile.PIT_INTS);
            }
        }
        for (int i = 0; i < from.pits.length; i += PreviewTile.PIT_INTS) {
            int x = PreviewTile.pitX(from.pits[i]);
            int z = PreviewTile.pitZ(from.pits[i]);
            if (x >= mx0 && x < mx1 && z >= mz0 && z < mz1) {
                kept.addAll(from.pits, i, PreviewTile.PIT_INTS);
            }
        }
        to.pits = PreviewTile.sortedPits(kept.toIntArray());
    }

    /** Gives {@code to} the tile-wide values of another tile: its ground, sea, ice, plant ground, canopy snow. */
    static void copyTileValues(PreviewTile to, PreviewTile from) {
        to.below = from.below;
        to.water = from.water;
        to.seaLevel = from.seaLevel;
        to.ice = from.ice;
        to.iceberg = from.iceberg;
        to.plantGround = from.plantGround;
        to.canopySnow = from.canopySnow;
    }

    /** A chunk's plant entries of another tile with {@code to}'s kinds; null for none. */
    private static int[] remapPlants(PreviewTile to, PreviewTile from, int[] entries) {
        if (entries == null) {
            return null;
        }
        int[] out = new int[entries.length];
        int n = 0;
        for (int e : entries) {
            int kind = to.plantKind(from.plantMaterial(e & 0xFF));
            if (kind >= 0) {
                out[n++] = e & ~0xFF | kind;
            }
        }
        return n == 0 ? null : java.util.Arrays.copyOf(out, n);
    }

    private static int[] remapTrees(PreviewTile to, PreviewTile from, int[] list) {
        if (list == null) {
            return null;
        }
        int[] out = new int[list.length];
        int n = 0;
        for (int t : list) {
            int kind = to.kind(from.treeKind(t >>> 8));
            if (kind >= 0) {
                out[n++] = t & 0xFF | kind << 8;
            }
        }
        return n == 0 ? null : java.util.Arrays.copyOf(out, n);
    }

    /** The summary of a level-0 view, quarter q from {@code parts[q]}, cut from the tile of key {@code sources[q]}. */
    static PreviewTile.Summary summary(PreviewTile.Summary[] parts, long[] sources) {
        int caves = 0;
        for (PreviewTile.Summary part : parts) {
            caves += part.caves() == null ? 0 : 1;
        }
        if (caves > 0) {
            return caves < 4 ? null : CaveSlices.join(parts); // both kinds: the dimension's ceiling came or went
        }
        short[] min = new short[PreviewTile.CHUNKS * PreviewTile.CHUNKS];
        short[] max = new short[min.length];
        int sea = Integer.MIN_VALUE;
        int half = PreviewTile.CHUNKS / 2;
        for (int q = 0; q < 4; q++) {
            PreviewTile.Summary part = parts[q];
            sea = PreviewStore.level(sources[q]) == 0 || sea == Integer.MIN_VALUE ? Math.max(sea, part.sea()) : sea;
            for (int cz = (q >> 1) * half; cz < (q >> 1) * half + half; cz++) {
                for (int cx = (q & 1) * half; cx < (q & 1) * half + half; cx++) {
                    min[cz * PreviewTile.CHUNKS + cx] = part.chunkMin()[cz * PreviewTile.CHUNKS + cx];
                    max[cz * PreviewTile.CHUNKS + cx] = part.chunkMax()[cz * PreviewTile.CHUNKS + cx];
                }
            }
        }
        return new PreviewTile.Summary(min, max, sea, PreviewTile.ALL_QUARTERS);
    }

    /** The feature runs of two quarters over one column: every voxel of both, the material of {@code runs} where both have one. */
    static int[] mergedRuns(int[] old, int[] runs) {
        java.util.TreeMap<Integer, Integer> voxels = new java.util.TreeMap<>();
        for (int[] list : new int[][]{old, runs}) {
            for (int r = 0; r < list.length; r += 2) {
                int y = list[r] >> 8;
                for (int v = 0; v < (list[r] & 0xFF); v++) {
                    voxels.put(y + v, list[r + 1]);
                }
            }
        }
        Ints out = new Ints();
        int runY = 0;
        int length = 0;
        int material = -1;
        for (var e : voxels.entrySet()) {
            if (length > 0 && e.getKey() == runY + length && e.getValue() == material && length < 255) {
                length++;
                continue;
            }
            if (length > 0) {
                out.add(PreviewTile.featureRun(runY, length));
                out.add(material);
            }
            runY = e.getKey();
            length = 1;
            material = e.getValue();
        }
        out.add(PreviewTile.featureRun(runY, length));
        out.add(material);
        return out.toIntArray();
    }
}
