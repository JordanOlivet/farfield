package io.lakio.farfield.core.preview;

/** Cuts a tile of the pyramid into the level-0 tiles its readers see (ADR-126). */
final class PreviewTileExpansion {

    private PreviewTileExpansion() {
    }

    /**
     * The level-0 tile at offset ({@code ox}, {@code oz}) inside {@code tile}, 0
     * to {@code (1 << level) - 1} each (the tile itself at level 0): its
     * samples interpolated from the tile's, its cells, chunks and canopy
     * those it lies in, the canopy turned into feature runs ({@link
     * #growCanopy}). Neither the tile nor its arrays are shared with it.
     */
    static PreviewTile expand(PreviewTile tile, int ox, int oz) {
        int scale = 1 << tile.level;
        if (ox < 0 || oz < 0 || ox >= scale || oz >= scale) {
            throw new IllegalArgumentException("offset " + ox + ", " + oz + " in a level-" + tile.level + " tile");
        }
        PreviewTile t = new PreviewTile();
        int bx0 = ox * PreviewTile.BLOCKS;
        int bz0 = oz * PreviewTile.BLOCKS;
        expandHeights(tile, t, bx0, bz0);
        t.below = tile.below;
        t.water = tile.water;
        t.seaLevel = tile.seaLevel;
        t.ice = tile.ice;
        t.iceberg = tile.iceberg;
        t.plantGround = tile.plantGround;
        t.canopySnow = tile.canopySnow;
        t.plantKinds.addAll(tile.plantKinds);
        int cellShift = Integer.numberOfTrailingZeros(PreviewTile.GRID) + tile.level;
        for (int cz = 0; cz < PreviewTile.CELLS; cz++) {
            int from = ((bz0 + cz * PreviewTile.GRID) >> cellShift) * PreviewTile.CELLS;
            for (int cx = 0; cx < PreviewTile.CELLS; cx++) {
                int c = from + ((bx0 + cx * PreviewTile.GRID) >> cellShift);
                int i = cz * PreviewTile.CELLS + cx;
                t.top[i] = tile.top[c];
                t.filler[i] = tile.filler[c];
                t.canopy[i] = tile.canopy[c];
                if ((tile.frozen[c >> 6] >>> c & 1) != 0) {
                    t.frozen[i >> 6] |= 1L << i;
                }
            }
        }
        int chunkShift = 4 + tile.level;
        for (int cz = 0; cz < PreviewTile.CHUNKS; cz++) {
            for (int cx = 0; cx < PreviewTile.CHUNKS; cx++) {
                int c = ((bz0 + cz * 16) >> chunkShift) * PreviewTile.CHUNKS + ((bx0 + cx * 16) >> chunkShift);
                int i = cz * PreviewTile.CHUNKS + cx;
                t.biomes[i] = tile.biomes[c];
                t.plants[i] = tile.plants[c] == null ? null : tile.plants[c].clone();
                t.seaPlants[i] = tile.seaPlants[c] == null ? null : tile.seaPlants[c].clone();
            }
        }
        if (tile.level == 0) {
            t.kinds.addAll(tile.kinds);
            for (int c = 0; c < tile.trees.length; c++) {
                t.trees[c] = tile.trees[c] == null ? null : tile.trees[c].clone();
            }
            t.buildings.addAll(tile.buildings);
            for (int c = 0; c < tile.features.length; c++) {
                t.features[c] = tile.features[c] == null ? null : tile.features[c].clone();
            }
            t.lights = tile.lights.clone();
            t.pits = tile.pits.clone();
        }
        growCanopy(t);
        return t;
    }

    /**
     * The {@link PreviewTile#summary()} of the level-0 tile {@link #expand} would cut at
     * offset ({@code ox}, {@code oz}), without growing its canopy into runs:
     * a section's existence asks it on the render thread.
     */
    static PreviewTile.Summary expandedSummary(PreviewTile tile, int ox, int oz) {
        int scale = 1 << tile.level;
        if (ox < 0 || oz < 0 || ox >= scale || oz >= scale) {
            throw new IllegalArgumentException("offset " + ox + ", " + oz + " in a level-" + tile.level + " tile");
        }
        PreviewTile t = new PreviewTile();
        int bx0 = ox * PreviewTile.BLOCKS;
        int bz0 = oz * PreviewTile.BLOCKS;
        expandHeights(tile, t, bx0, bz0);
        t.water = tile.water;
        t.seaLevel = tile.seaLevel;
        t.canopySnow = tile.canopySnow;
        int cellShift = Integer.numberOfTrailingZeros(PreviewTile.GRID) + tile.level;
        for (int cz = 0; cz < PreviewTile.CELLS; cz++) {
            int from = ((bz0 + cz * PreviewTile.GRID) >> cellShift) * PreviewTile.CELLS;
            for (int cx = 0; cx < PreviewTile.CELLS; cx++) {
                t.canopy[cz * PreviewTile.CELLS + cx] = tile.canopy[from + ((bx0 + cx * PreviewTile.GRID) >> cellShift)];
            }
        }
        return t.summary();
    }

    /** Sets the samples of {@code t} from {@code tile}'s, its corner at block (bx0, bz0) of that one. */
    private static void expandHeights(PreviewTile tile, PreviewTile t, int bx0, int bz0) {
        // In longs: from level 10 the products, from level 14 the area itself, overflow an int (E.3d).
        long span = (long) PreviewTile.GRID << tile.level;
        long area = span * span;
        for (int k = 0; k < PreviewTile.SAMPLES; k++) {
            int pz = bz0 + k * PreviewTile.GRID;
            int ck = (int) Math.min(pz / span, PreviewTile.SAMPLES - 2);
            long fz = pz - ck * span;
            for (int i = 0; i < PreviewTile.SAMPLES; i++) {
                int px = bx0 + i * PreviewTile.GRID;
                int ci = (int) Math.min(px / span, PreviewTile.SAMPLES - 2);
                long fx = px - ci * span;
                int[] c = tile.undersides == null ? null
                        : tile.floatingCorners(ci, ck, (fx * 2 >= span ? 1 : 0) | (fz * 2 >= span ? 2 : 0));
                long h00 = c == null ? tile.sample(ci, ck) : c[0];
                long h10 = c == null ? tile.sample(ci + 1, ck) : c[1];
                long h01 = c == null ? tile.sample(ci, ck + 1) : c[2];
                long h11 = c == null ? tile.sample(ci + 1, ck + 1) : c[3];
                long a = h00 * (span - fx) + h10 * fx;
                long b = h01 * (span - fx) + h11 * fx;
                t.setHeight(i, k, (int) Math.floorDiv(a * (span - fz) + b * fz + area / 2, area));
                if (tile.undersides != null) {
                    if (c == null) {
                        t.setUnderside(i, k, PreviewTile.SOLID_DOWN);
                    } else {
                        long ua = (long) c[4] * (span - fx) + (long) c[5] * fx;
                        long ub = (long) c[6] * (span - fx) + (long) c[7] * fx;
                        t.setUnderside(i, k, (int) Math.floorDiv(ua * (span - fz) + ub * fz + area / 2, area));
                    }
                }
            }
        }
    }

    /**
     * Turns the canopy of a level-0 tile into feature runs: every feature
     * column of the tile under a cell with a canopy and no runs of its own
     * gets one run of the canopy's material from {@code top - thickness} to
     * {@code top} blocks above the ground there, and a voxel of snow over it
     * when the canopy is snowy. The canopy stays.
     */
    private static void growCanopy(PreviewTile t) {
        if (t.level != 0) {
            throw new IllegalStateException("a level-" + t.level + " tile grows its canopy once cut");
        }
        int first = PreviewTile.FEATURE_MARGIN / PreviewTile.FEATURE_VOXEL;
        int last = (PreviewTile.FEATURE_MARGIN + PreviewTile.BLOCKS) / PreviewTile.FEATURE_VOXEL;
        for (int fz = first; fz < last; fz++) {
            int bz = fz * PreviewTile.FEATURE_VOXEL - PreviewTile.FEATURE_MARGIN;
            for (int fx = first; fx < last; fx++) {
                int bx = fx * PreviewTile.FEATURE_VOXEL - PreviewTile.FEATURE_MARGIN;
                int word = t.canopy[(bz / PreviewTile.GRID) * PreviewTile.CELLS + bx / PreviewTile.GRID];
                int c = fz * PreviewTile.FEATURE_SIDE + fx;
                if (word == 0 || t.features[c] != null) {
                    continue;
                }
                int ground = t.height(bx, bz);
                int topY = ground + PreviewTile.canopyTop(word);
                int bottomY = Math.max(ground, topY - PreviewTile.canopyThickness(word));
                int vy0 = Math.floorDiv(bottomY, PreviewTile.FEATURE_VOXEL);
                int vy1 = Math.floorDiv(topY - 1, PreviewTile.FEATURE_VOXEL) + 1;
                boolean snow = PreviewTile.canopySnowy(word) && t.canopySnow >= 0;
                int[] runs = snow ? new int[4] : new int[2];
                runs[0] = PreviewTile.featureRun(vy0, Math.max(1, vy1 - vy0));
                runs[1] = PreviewTile.canopyMaterial(word);
                if (snow) {
                    runs[2] = PreviewTile.featureRun(vy0 + Math.max(1, vy1 - vy0), 1);
                    runs[3] = t.canopySnow;
                }
                t.features[c] = runs;
            }
        }
    }
}
