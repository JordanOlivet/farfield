package io.lakio.farfield.core.preview;

import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.lod.MipBuilder;
import io.lakio.farfield.core.lod.NibbleBricks;

import java.util.function.IntPredicate;

/**
 * Turns preview tiles into LOD sections of any level (ADR-039), on demand.
 * A voxel column of a level-L section ({@code s = 2^L} blocks wide) stands
 * at the highest surface of its blocks (interpolated per block below 4
 * blocks, the highest sample of its footprint above, like the real mip
 * rule); the top voxel shows the top block of the cell where that highest
 * surface lies, the next
 * {@link PreviewTile#FILLER_DEPTH} blocks its filler, then the tile's
 * ground; water fills up to the sea, its top block ice over frozen cells
 * (the voxel holding it, on coarse levels). Only a skin is built: a column goes
 * one voxel below the lowest of its four neighbors, so cliffs stay closed
 * and nothing is buried; next to a chunk with real data the neighbor's
 * height is the real ground's, so a preview column beside a real sea goes
 * down to the real sea floor instead of leaving a gap under it.
 *
 * <p>Columns of chunks with real data hold what hides the preview's faces
 * toward them without being drawn (the renderer drops their quads):
 * {@code maskGround}, an opaque material, up to the real ground, and
 * {@code maskFluid}, a translucent one, up to the real fluid's top. So the
 * preview's water shows no wall toward real water, and its land shows its
 * cliff toward a real sea.
 *
 * <p>Trees and plants (ADR-040) stand on the interpolated surface, village
 * buildings (ADR-041) on their stored floor: block by block on the finest
 * level; on coarser levels a voxel takes their material when they fill a
 * quarter of it, like the real mip rule's two full children of eight.
 * Those of real chunks are left out. A snowy crown (ADR-049) takes a snow
 * layer over the top block of each of its columns on the finest level; on
 * coarser levels a tree voxel holding such a top block shows the snow, as
 * the real mip rule's view from above.
 *
 * <p>The world's own features (ADR-079) stand where the tile's runs put
 * them: on the finest level each {@link PreviewTile#FEATURE_VOXEL}-block
 * voxel of a run fills its blocks; on coarser levels a voxel takes a run's
 * material when runs fill a quarter of it, the trees' rule. Runs over real
 * chunks are left out.
 *
 * <p>The player chooses what the preview shows (plan item D.3,
 * {@link Shown}): its trees (the features' tree blocks and the older tree
 * lists), its plants (without collision and under the sea), and the rest
 * (the features' other blocks, villages). A hidden kind's light sources
 * go with it.
 *
 * <p>Plants without collision (ADR-060) grow on the tile's plant ground at
 * their chunk's density: on the finest level one in the block above the
 * ground where the block's hash falls under the chunk's cover, of a kind
 * drawn by count; on coarser levels the top voxel takes the ground covered
 * by the chunk's most common plant, in quarters of that cover, as the real
 * mip rule ({@link MipBuilder.Shapes#covered}).
 *
 * <p>The lakes the features dug (ADR-118) lower the ground of their
 * columns to the lake's bottom on the finest level, filled with the lake's
 * fluid; on coarser levels the top voxel shows the fluid where it covers
 * half the voxel's columns.
 *
 * <p>The features' light sources (ADR-117) light the voxels around them:
 * a voxel takes the brightest of {@code emission - distance}, the distance
 * counted in blocks from the source to the voxel's nearest block along each
 * axis (vanilla's block light spreads one level per block, and the real mip
 * rule keeps a voxel's brightest block). Walls between them are not
 * counted, as sources under the ground are not kept. Sources over real
 * chunks are left out: the real LODs carry their own light.
 */
public final class PreviewVoxels {

    /** Block-state key of the opaque mask material: real ground. */
    public static final String MASK_GROUND_KEY = "farfield:preview_mask";
    /** Block-state key of the translucent mask material: real fluid. */
    public static final String MASK_FLUID_KEY = "farfield:preview_mask_fluid";

    /** The stored tiles, by tile coordinates; null where none is stored. */
    @FunctionalInterface
    public interface Tiles {
        PreviewTile tile(int tileX, int tileZ);
    }

    /** Chunks that have real LOD data, which replaces the preview, and their real heights. */
    @FunctionalInterface
    public interface Mask {
        boolean real(int chunkX, int chunkZ);

        /** The first block above the real ground of a real chunk; {@link Integer#MIN_VALUE} when unknown. */
        default int ground(int chunkX, int chunkZ) {
            return NONE;
        }

        /** The first block above the real fluid over that ground, or the ground without fluid. */
        default int fluidTop(int chunkX, int chunkZ) {
            return ground(chunkX, chunkZ);
        }
    }

    private static final int S = LodSection.SIZE;
    private static final int NONE = Integer.MIN_VALUE;

    private PreviewVoxels() {
    }

    /**
     * The section at level {@code level} and section coordinates (sx, sy, sz),
     * or null when it holds nothing.
     *
     * @param minY       the world's lowest block
     * @param maskGround the material of real ground, -1 to leave real chunks empty
     * @param maskFluid  the material of real fluid
     * @param layerAxis  -1 for the whole section, else 0, 1 or 2: only voxels
     *                   whose coordinate on that axis is {@code layerIndex}
     *                   (the border layer a neighbor section meshes against),
     *                   without trees or buildings
     */
    public static LodSection build(int level, int sx, int sy, int sz, Tiles tiles, Mask mask, int air, int minY,
                                   int maskGround, int maskFluid, int layerAxis, int layerIndex) {
        return build(level, sx, sy, sz, tiles, mask, air, minY, maskGround, maskFluid, layerAxis, layerIndex, null);
    }

    /**
     * Like {@link #build(int, int, int, int, Tiles, Mask, int, int, int, int, int, int)};
     * {@code covers} gives the covered grounds of coarse levels, null to leave plants out there.
     */
    public static LodSection build(int level, int sx, int sy, int sz, Tiles tiles, Mask mask, int air, int minY,
                                   int maskGround, int maskFluid, int layerAxis, int layerIndex,
                                   MipBuilder.Shapes covers) {
        return build(level, sx, sy, sz, tiles, mask, air, minY, maskGround, maskFluid, layerAxis, layerIndex, covers,
                false);
    }

    /**
     * Like {@link #build(int, int, int, int, Tiles, Mask, int, int, int, int, int, int, MipBuilder.Shapes)};
     * {@code blockLight} lights the voxels around the features' light sources (ADR-117).
     */
    public static LodSection build(int level, int sx, int sy, int sz, Tiles tiles, Mask mask, int air, int minY,
                                   int maskGround, int maskFluid, int layerAxis, int layerIndex,
                                   MipBuilder.Shapes covers, boolean blockLight) {
        return build(level, sx, sy, sz, tiles, mask, air, minY, maskGround, maskFluid, layerAxis, layerIndex, covers,
                blockLight, Shown.ALL);
    }

    /**
     * What the preview shows of a tile's features (plan item D.3): its
     * trees, its plants, and the rest (rocks, ice spikes, every mod's other
     * features, villages).
     *
     * @param tree  whether a material id is a tree block (logs, leaves, huge
     *              mushrooms): the tiles keep the features as blocks, not as kinds
     * @param cover whether a material id is a cover (snow, ice) laid on top of
     *              what is there: it shows with the run right under it, and on
     *              no run always
     */
    public record Shown(boolean trees, boolean plants, boolean others, IntPredicate tree, IntPredicate cover) {

        public static final Shown ALL = new Shown(true, true, true, material -> false, material -> false);

        /** Whether a feature block of this material shows (a cover: see {@link #run}). */
        public boolean feature(int material) {
            return tree.test(material) ? trees : others;
        }

        /**
         * Whether run {@code r} of a feature column shows: by its material, or
         * for a cover, as the run right under it (touching it), shown on its own.
         */
        public boolean run(int[] runs, int r) {
            int material = runs[r + 1];
            if (!cover.test(material)) {
                return feature(material);
            }
            if (r == 0) {
                return true;
            }
            int below = r - 2;
            boolean touching = PreviewTile.featureRunY(runs[below]) + PreviewTile.featureRunBlocks(runs[below])
                    == PreviewTile.featureRunY(runs[r]);
            return !touching || run(runs, below);
        }

        public boolean all() {
            return trees && plants && others;
        }
    }

    /**
     * Like {@link #build(int, int, int, int, Tiles, Mask, int, int, int, int, int, int, MipBuilder.Shapes, boolean)};
     * {@code shown} leaves out the kinds of features the player turned off.
     */
    public static LodSection build(int level, int sx, int sy, int sz, Tiles tiles, Mask mask, int air, int minY,
                                   int maskGround, int maskFluid, int layerAxis, int layerIndex,
                                   MipBuilder.Shapes covers, boolean blockLight, Shown shown) {
        return build(level, sx, sy, sz, tiles, mask, air, minY, maskGround, maskFluid, layerAxis, layerIndex, covers,
                blockLight, shown, false);
    }

    /**
     * A far section (E.3b: draw levels above the level-0 tile's, 32-block
     * voxels and coarser) from tiles as stored, of any level: {@code tiles}
     * gives, by level-0 place, the coarse tile over it, not cut into a view
     * (each tile's level scales its samples and cells). The ground, sea and
     * ice only: no lakes, trees, plants or block light, which such voxels
     * would not show (the coarse levels hold none from level 3 up).
     */
    public static LodSection buildFar(int level, int sx, int sy, int sz, Tiles tiles, Mask mask, int air, int minY,
                                      int maskGround, int maskFluid, int layerAxis, int layerIndex) {
        return build(level, sx, sy, sz, tiles, mask, air, minY, maskGround, maskFluid, layerAxis, layerIndex, null,
                false, Shown.ALL, true);
    }

    private static LodSection build(int level, int sx, int sy, int sz, Tiles tiles, Mask mask, int air, int minY,
                                    int maskGround, int maskFluid, int layerAxis, int layerIndex,
                                    MipBuilder.Shapes covers, boolean blockLight, Shown shown, boolean far) {
        int s = 1 << level;
        int size = S * s;
        int ox = sx * size;
        int oy = sy * size;
        int oz = sz * size;
        TileCache cache = new TileCache(tiles);
        // The columns' arrays are the thread's, cleared (ADR-141): a new set per build, neighbors' layers
        // included, was a sixth of the client's garbage in flight.
        Scratch scratch = Scratch.take();
        try {
            return build(level, tiles, mask, air, minY, maskGround, maskFluid, layerAxis, layerIndex, covers,
                    blockLight, shown, far, s, size, ox, oy, oz, cache, scratch);
        } finally {
            scratch.give();
        }
    }

    /** Per thread, the arrays of a build's columns; a nested build takes new ones. */
    private static final class Scratch {
        private static final int N = (S + 2) * (S + 2);
        private static final ThreadLocal<Scratch> MINE = ThreadLocal.withInitial(Scratch::new);
        final int[] h = new int[N];
        final int[] low = new int[N];
        /** Per column, the underside of floating ground (ADR-159); NONE where it goes down solid. */
        final int[] under = new int[N];
        final int[] cells = new int[N];
        final boolean[] real = new boolean[N];
        final int[] ground = new int[N];
        final int[] fluid = new int[N];
        final int[] lake = new int[N];
        final int[] lakeTop = new int[N];
        final boolean[] dug = new boolean[N];
        final int[] seas = new int[S * S];
        private boolean taken;
        private boolean shared;
        /**
         * The columns of this thread's last whole build (all 34 x 34 of its
         * grid: a section, or its layer along Y), and where: a layer along Y
         * at the same place reads the same columns, whatever its height. The
         * neighbors' layers of a mesh job follow its section's build on the
         * same thread, so they read the tiles as that build did.
         */
        private Kept kept;

        private static final class Kept {
            final int[] h = new int[N];
            final int[] low = new int[N];
            final int[] under = new int[N];
            final int[] cells = new int[N];
            final boolean[] real = new boolean[N];
            final int[] ground = new int[N];
            final int[] fluid = new int[N];
            final int[] lake = new int[N];
            final int[] lakeTop = new int[N];
            final boolean[] dug = new boolean[N];
            int level;
            int ox;
            int oz;
            boolean far;
            boolean masked;
            boolean valid;
        }

        /** Whether the columns kept are those of a build at this place; copied into the arrays if so. */
        boolean reuse(int level, int ox, int oz, boolean far, Mask mask) {
            Kept k = kept;
            // The mask is made per build (the same world's): only whether there is one is compared.
            if (!shared || k == null || !k.valid || k.level != level || k.ox != ox || k.oz != oz || k.far != far
                    || k.masked != (mask != null)) {
                return false;
            }
            System.arraycopy(k.h, 0, h, 0, N);
            System.arraycopy(k.low, 0, low, 0, N);
            System.arraycopy(k.under, 0, under, 0, N);
            System.arraycopy(k.cells, 0, cells, 0, N);
            System.arraycopy(k.real, 0, real, 0, N);
            System.arraycopy(k.ground, 0, ground, 0, N);
            System.arraycopy(k.fluid, 0, fluid, 0, N);
            System.arraycopy(k.lake, 0, lake, 0, N);
            System.arraycopy(k.lakeTop, 0, lakeTop, 0, N);
            System.arraycopy(k.dug, 0, dug, 0, N);
            return true;
        }

        /** Keeps the columns of a whole build at this place, or forgets the kept ones. */
        void keep(boolean whole, int level, int ox, int oz, boolean far, Mask mask) {
            if (!shared) {
                return;
            }
            if (!whole) {
                return; // a layer along X or Z fills only its own rows: the kept columns stay
            }
            Kept k = kept;
            if (k == null) {
                k = new Kept();
                kept = k;
            }
            System.arraycopy(h, 0, k.h, 0, N);
            System.arraycopy(low, 0, k.low, 0, N);
            System.arraycopy(under, 0, k.under, 0, N);
            System.arraycopy(cells, 0, k.cells, 0, N);
            System.arraycopy(real, 0, k.real, 0, N);
            System.arraycopy(ground, 0, k.ground, 0, N);
            System.arraycopy(fluid, 0, k.fluid, 0, N);
            System.arraycopy(lake, 0, k.lake, 0, N);
            System.arraycopy(lakeTop, 0, k.lakeTop, 0, N);
            System.arraycopy(dug, 0, k.dug, 0, N);
            k.level = level;
            k.ox = ox;
            k.oz = oz;
            k.far = far;
            k.masked = mask != null;
            k.valid = true;
        }

        static Scratch take() {
            Scratch t = MINE.get();
            Scratch s = t.taken ? new Scratch() : t;
            s.taken = true;
            s.shared = s == t;
            java.util.Arrays.fill(s.h, 0);
            java.util.Arrays.fill(s.low, 0);
            java.util.Arrays.fill(s.cells, 0);
            java.util.Arrays.fill(s.real, false);
            java.util.Arrays.fill(s.ground, 0);
            java.util.Arrays.fill(s.fluid, 0);
            java.util.Arrays.fill(s.lake, -1); // per column, a dug lake's fluid (ADR-118); -1 for none
            java.util.Arrays.fill(s.lakeTop, 0);
            java.util.Arrays.fill(s.dug, false);
            return s;
        }

        void give() {
            if (shared) {
                taken = false;
            }
        }
    }

    private static LodSection build(int level, Tiles tiles, Mask mask, int air, int minY,
                                    int maskGround, int maskFluid, int layerAxis, int layerIndex,
                                    MipBuilder.Shapes covers, boolean blockLight, Shown shown, boolean far, int s,
                                    int size, int ox, int oy, int oz, TileCache cache, Scratch scratch) {
        int[] h = scratch.h;
        int[] low = scratch.low;
        int[] under = scratch.under;
        int[] cells = scratch.cells;
        boolean[] real = scratch.real;
        int[] ground = scratch.ground;
        int[] fluid = scratch.fluid;
        int[] lake = scratch.lake;
        int[] lakeTop = scratch.lakeTop;
        boolean[] dug = scratch.dug;
        int[] cell = new int[3];
        int[] pit = new int[3];
        // The lakes are read per column, so the few tiles around the section are looked up once each.
        // Not for a far section: no lakes there, and its area spans up to 2,048 tiles a side (level 15).
        Tiles near = far ? tiles : new NearTiles(tiles, ox - s - PreviewTile.FEATURE_MARGIN,
                oz - s - PreviewTile.FEATURE_MARGIN, ox + size + s + PreviewTile.FEATURE_MARGIN,
                oz + size + s + PreviewTile.FEATURE_MARGIN);
        // A layer along X or Z needs only its own row of columns and the two beside it.
        int iMin = layerAxis == 0 ? layerIndex - 1 : -1;
        int iMax = layerAxis == 0 ? layerIndex + 1 : S;
        int kMin = layerAxis == 2 ? layerIndex - 1 : -1;
        int kMax = layerAxis == 2 ? layerIndex + 1 : S;
        // A layer along Y right after its section's build (a mesh job's neighbors): the same columns.
        // They were computed three times per preview mesh job, 3,876 columns where 1,564 differ.
        boolean reused = layerAxis == 1 && scratch.reuse(level, ox, oz, far, mask);
        if (reused) {
            kMax = kMin - 1; // the column loop below is skipped
        }
        for (int k = kMin; k <= kMax; k++) {
            for (int i = iMin; i <= iMax; i++) {
                int c = (k + 1) * (S + 2) + i + 1;
                int bx = ox + i * s;
                int bz = oz + k * s;
                h[c] = columnHeight(cache, bx, bz, s, cell);
                cells[c] = cell[0];
                low[c] = cell[1];
                under[c] = cell[2];
                real[c] = mask != null && mask.real(bx >> 4, bz >> 4);
                if (real[c]) {
                    ground[c] = mask.ground(bx >> 4, bz >> 4);
                    fluid[c] = mask.fluidTop(bx >> 4, bz >> 4);
                } else if (h[c] != NONE && !far) {
                    dug[c] = dig(near, bx, bz, s, c, h, low, lake, lakeTop, pit);
                }
            }
        }
        if (!reused) {
            scratch.keep(layerAxis < 0 || layerAxis == 1, level, ox, oz, far, mask);
        }
        LodSection section = null;
        int[] seas = scratch.seas; // per column, the sea's first free block; NONE without a preview sea
        java.util.Arrays.fill(seas, NONE);
        for (int k = 0; k < S; k++) {
            if (layerAxis == 2 && k != layerIndex) {
                continue;
            }
            for (int i = 0; i < S; i++) {
                if (layerAxis == 0 && i != layerIndex) {
                    continue;
                }
                int c = (k + 1) * (S + 2) + i + 1;
                if (real[c]) {
                    if (maskGround >= 0 && ground[c] != NONE) {
                        section = mask(section, air, i, k, oy, s, ground[c], fluid[c], minY, maskGround, maskFluid,
                                layerAxis, layerIndex);
                    }
                    continue;
                }
                int height = h[c];
                if (height == NONE) {
                    continue;
                }
                // Down to under the lowest of the eight columns around, diagonals included: a
                // column a block thick beside a much lower diagonal neighbor let the view pass
                // along their shared edge into the hollow under it, and the sky showed through
                // the sea floor (white specks on underwater ridges, far away). Under their lowest
                // block, not their columns: a finer level beside, on the seam between two levels,
                // has columns that low, and the view passed under this column into its hollow.
                int floor = height;
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx != 0 || dz != 0) {
                            floor = Math.min(floor, lower(height, c + dz * (S + 2) + dx, low, real, ground));
                        }
                    }
                }
                floor = Math.max(floor - s, minY);
                if (under[c] != NONE) {
                    // Floating ground (ADR-159): whole from its underside up, seen from below too, and not
                    // past it toward a lower neighbor (the void beside an island's edge).
                    floor = under[c];
                }
                int bx = ox + i * s;
                int bz = oz + k * s;
                PreviewTile tile = cache.tile(Math.floorDiv(bx, PreviewTile.BLOCKS), Math.floorDiv(bz, PreviewTile.BLOCKS));
                int cellX = cells[c] % PreviewTile.CELLS;
                int cellZ = cells[c] / PreviewTile.CELLS;
                int top = tile.top(cellX, cellZ);
                int filler = tile.filler(cellX, cellZ);
                int water = tile.water();
                int sea = tile.seaLevel();
                boolean frozen = tile.frozen(cellX, cellZ);
                if (water >= 0) {
                    seas[k * S + i] = sea;
                }
                for (int vy = 0; vy < S; vy++) {
                    if (layerAxis == 1 && vy != layerIndex) {
                        continue;
                    }
                    int bottom = oy + vy * s;
                    if (bottom + s <= floor) {
                        continue;
                    }
                    int material;
                    int blocks;
                    if (bottom < height && !(water >= 0 && PreviewSea.coversGround(height, floor, sea, bottom, s))) {
                        blocks = Math.min(s, height - bottom);
                        if (height - 1 < bottom + s) {
                            // A dug column's floor is the ground the lake laid bare: the filler.
                            material = level > 0 && lake[c] >= 0 ? lake[c] : level == 0 && dug[c] ? filler
                                    : level > 0 && covers != null && shown.plants() && top == tile.plantGround()
                                    ? coveredTop(tile, bx, bz, top, covers) : top;
                        } else if (bottom + s > height - 1 - PreviewTile.FILLER_DEPTH) {
                            material = filler;
                        } else {
                            // Icebergs are ice to their foot, not stone under a few blocks of filler.
                            material = filler == tile.iceberg() ? filler : tile.below();
                        }
                    } else if (lake[c] >= 0 && bottom < lakeTop[c]) {
                        blocks = Math.min(s, lakeTop[c] - bottom);
                        material = lake[c];
                    } else if (water >= 0 && bottom < sea) {
                        blocks = Math.min(s, sea - bottom);
                        // The voxel holding the sea's top block shows it, as the real mip rule's view from above.
                        material = frozen && bottom + s >= sea ? tile.ice() : water;
                    } else {
                        break;
                    }
                    if (section == null) {
                        section = new LodSection(air);
                    }
                    section.set(i, vy, k, material);
                    if (level > 0) {
                        section.fill().set(i, vy, k, (blocks * 16 + s - 1) / s - 1);
                    }
                    if (bottom >= height || water >= 0 && blocks < s) {
                        // Sky light fades by one per block of water, as vanilla's (the face of the
                        // floor takes the light of the water in front of it): its highest block's.
                        // A ground voxel filled only partly lights the faces seen above its fill
                        // (a neighbor's side): the water's light too, not full light.
                        section.skyLight().set(i, vy, k, PreviewSea.skyLight(Math.min(bottom + s, sea) - 1, sea, bottom + s > sea));
                    }
                }
                if (level == 0 && shown.plants() && top == tile.plantGround() && top >= 0 && (water < 0 || height >= sea)
                        && lake[c] < 0
                        && height >= oy && height < oy + S && layerAxis < 0) { // plants hide no neighbor face
                    int plant = plantAt(tile, bx, bz);
                    if (plant >= 0) {
                        if (section == null) {
                            section = new LodSection(air);
                        }
                        section.set(i, height - oy, k, plant);
                    }
                }
                if (level == 0 && shown.plants() && water >= 0 && height < sea - 1 && layerAxis < 0) {
                    // Kelp and seagrass on the sea floor, in the water they stand in (ADR-105).
                    int entry = seaPlantAt(tile, bx, bz);
                    if (entry >= 0) {
                        int material = tile.plantMaterial(PreviewTile.seaPlantKind(entry));
                        int to = Math.min(height + PreviewTile.seaPlantHeight(entry), sea - 1);
                        for (int y = Math.max(height, oy); y < Math.min(to, oy + S); y++) {
                            if (section == null) {
                                section = new LodSection(air);
                            }
                            section.set(i, y - oy, k, material);
                        }
                    }
                }
            }
        }
        if (section != null) {
            PreviewSea.light(section, seas, oy, s, layerAxis, layerIndex);
        }
        if (layerAxis < 0 && !far) {
            // Layers only hide a neighbor's water faces: trees there are left out (a
            // water face against a trunk on a section border stays, behind the trunk).
            section = StandingBlocks.trees(section, level, ox, oy, oz, cache, mask, air, layerAxis, layerIndex, shown);
        }
        if (section != null && blockLight) {
            blockLight(section, level, ox, oy, oz, cache, mask, layerAxis, layerIndex, shown);
        }
        if (section != null) {
            for (int cz = 0; cz < LodSection.BIOME_CELLS_PER_AXIS; cz++) {
                for (int cx = 0; cx < LodSection.BIOME_CELLS_PER_AXIS; cx++) {
                    int bx = ox + (cx * 4 + 2) * s;
                    int bz = oz + (cz * 4 + 2) * s;
                    PreviewTile tile = cache.tile(Math.floorDiv(bx, PreviewTile.BLOCKS),
                            Math.floorDiv(bz, PreviewTile.BLOCKS));
                    if (tile == null) {
                        continue;
                    }
                    int t = tile.level();
                    int biome = tile.biome(Math.floorMod(bx, PreviewTile.BLOCKS << t) >> t >> 4,
                            Math.floorMod(bz, PreviewTile.BLOCKS << t) >> t >> 4);
                    for (int cy = 0; cy < LodSection.BIOME_CELLS_PER_AXIS; cy++) {
                        section.setBiome(cx, cy, cz, biome);
                    }
                }
            }
        }
        return section;
    }

    /**
     * Applies the lakes the features dug (ADR-118) to column {@code c}. On
     * the finest level the column's ground goes down to the lake's bottom
     * (its neighbors then reach down beside it, the lake's banks) and the
     * fluid fills it from there. On coarser levels, where the fluid covers
     * half the footprint's columns or more (read on a 4 x 4 grid of them),
     * the top voxel shows it, as the real mip rule's view from above; the
     * column keeps its height. Returns whether the finest level lowered it.
     */
    private static boolean dig(Tiles tiles, int bx, int bz, int s, int c, int[] h, int[] low, int[] lake, int[] lakeTop,
                            int[] pit) {
        if (s == 1) {
            if (!pitAt(tiles, bx, bz, pit)) {
                return false;
            }
            int surface = h[c];
            int bottom = Math.min(pit[0], surface);
            int top = Math.min(pit[1], surface);
            h[c] = bottom;
            low[c] = Math.min(low[c], bottom);
            if (pit[2] >= 0 && top > bottom) {
                lake[c] = pit[2];
                lakeTop[c] = top;
            }
            return true;
        }
        if (!pitsNear(tiles, bx, bz, s)) {
            return false;
        }
        // Four by four columns at most: enough to tell half the footprint, at 16 reads.
        int step = Math.max(1, s / 4);
        int covered = 0;
        int samples = 0;
        int material = -1;
        for (int dz = step / 2; dz < s; dz += step) {
            for (int dx = step / 2; dx < s; dx += step) {
                samples++;
                if (pitAt(tiles, bx + dx, bz + dz, pit) && pit[2] >= 0 && pit[1] > pit[0]) {
                    covered++;
                    material = pit[2];
                }
            }
        }
        if (covered * 2 >= samples) {
            lake[c] = material;
        }
        return false;
    }

    /** Whether any tile whose features may reach the s-block footprint at (bx, bz) dug a column. */
    private static boolean pitsNear(Tiles tiles, int bx, int bz, int s) {
        int m = PreviewTile.FEATURE_MARGIN;
        for (int tz = Math.floorDiv(bz - m, PreviewTile.BLOCKS); tz <= Math.floorDiv(bz + s - 1 + m, PreviewTile.BLOCKS); tz++) {
            for (int tx = Math.floorDiv(bx - m, PreviewTile.BLOCKS); tx <= Math.floorDiv(bx + s - 1 + m, PreviewTile.BLOCKS); tx++) {
                PreviewTile tile = tiles.tile(tx, tz);
                if (tile != null && tile.pits().length > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The dug column at block (bx, bz), from its own tile or, within the
     * features' margin of a tile edge, from the tile beside whose features
     * reached it: {@code pit} receives its bottom, fluid top and fluid
     * material. False where nothing was dug.
     */
    static boolean pitAt(Tiles tiles, int bx, int bz, int[] pit) {
        int m = PreviewTile.FEATURE_MARGIN;
        int b = PreviewTile.BLOCKS;
        for (int tz = Math.floorDiv(bz - m, b); tz <= Math.floorDiv(bz + m, b); tz++) {
            for (int tx = Math.floorDiv(bx - m, b); tx <= Math.floorDiv(bx + m, b); tx++) {
                PreviewTile tile = tiles.tile(tx, tz);
                if (tile == null || tile.pits().length == 0) {
                    continue;
                }
                int i = tile.pit(bx - tx * b, bz - tz * b);
                if (i >= 0) {
                    int[] pits = tile.pits();
                    pit[0] = pits[i + 1];
                    pit[1] = pits[i + 2];
                    pit[2] = pits[i + 3];
                    return true;
                }
            }
        }
        return false;
    }

    /** Lights the section's voxels from the light sources of the tiles around (see the class comment). */
    private static void blockLight(LodSection section, int level, int ox, int oy, int oz, TileCache cache, Mask mask,
                                   int layerAxis, int layerIndex, Shown shown) {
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
    static boolean lightShown(PreviewTile tile, int x0, int z0, int x, int y, int z, Shown shown) {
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

    /** Share of a chunk's ground its plants cover: each of {@code count} per chunk lands on a random block. */
    static double plantCover(double perChunk) {
        return 1 - Math.exp(-perChunk / 256);
    }

    /** The plants per chunk of the chunk holding block (bx, bz), summed. */
    private static double plantsPerChunk(int[] entries) {
        double total = 0;
        for (int e : entries) {
            total += (e >>> 8) / 16.0;
        }
        return total;
    }

    private static int[] plantsOf(PreviewTile tile, int bx, int bz) {
        return tile.plants(Math.floorMod(bx, PreviewTile.BLOCKS) >> 4, Math.floorMod(bz, PreviewTile.BLOCKS) >> 4);
    }

    /** The plant material at block (bx, bz) on the finest level, -1 for none (see the class comment). */
    static int plantAt(PreviewTile tile, int bx, int bz) {
        int[] entries = plantsOf(tile, bx, bz);
        if (entries.length == 0) {
            return -1;
        }
        double total = plantsPerChunk(entries);
        long h = mix(bx * 0x9E3779B97F4A7C15L ^ bz * 0xC2B2AE3D27D4EB4FL);
        if ((h >>> 11) * 0x1.0p-53 >= plantCover(total)) {
            return -1;
        }
        double r = (mix(h) >>> 11) * 0x1.0p-53 * total;
        for (int e : entries) {
            r -= (e >>> 8) / 16.0;
            if (r < 0) {
                return tile.plantMaterial(e & 0xFF);
            }
        }
        return tile.plantMaterial(entries[entries.length - 1] & 0xFF);
    }

    /**
     * The entry of the plant under the sea at block (bx, bz) on the finest
     * level, -1 for none: each of the chunk's columns per chunk lands on a
     * random block, as {@link #plantAt}, with another hash.
     */
    static int seaPlantAt(PreviewTile tile, int bx, int bz) {
        int[] entries = tile.seaPlants(Math.floorMod(bx, PreviewTile.BLOCKS) >> 4,
                Math.floorMod(bz, PreviewTile.BLOCKS) >> 4);
        if (entries.length == 0) {
            return -1;
        }
        double total = 0;
        for (int e : entries) {
            total += PreviewTile.seaPlantColumns(e);
        }
        long h = mix(bx * 0xD6E8FEB86659FD93L ^ bz * 0x9E3779B97F4A7C15L ^ 0x5EA5EAL);
        if ((h >>> 11) * 0x1.0p-53 >= plantCover(total)) {
            return -1;
        }
        double r = (mix(h) >>> 11) * 0x1.0p-53 * total;
        for (int e : entries) {
            r -= PreviewTile.seaPlantColumns(e);
            if (r < 0) {
                return e;
            }
        }
        return entries[entries.length - 1];
    }

    /** The top material of a coarse voxel at block (bx, bz): its ground covered by the chunk's plants. */
    private static int coveredTop(PreviewTile tile, int bx, int bz, int top, MipBuilder.Shapes covers) {
        int[] entries = plantsOf(tile, bx, bz);
        if (entries.length == 0) {
            return top;
        }
        int quarters = (int) Math.round(plantCover(plantsPerChunk(entries)) * 4);
        int best = entries[0];
        for (int e : entries) {
            if ((e >>> 8) > (best >>> 8)) {
                best = e;
            }
        }
        return quarters > 0 ? covers.covered(top, tile.plantMaterial(best & 0xFF), quarters) : top;
    }

    /** SplitMix64's finalizer. */
    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /**
     * The lower of a column's height and a neighbor's: a real neighbor's
     * ground, else its preview footprint's lowest block ({@code low}); a
     * neighbor without either is ignored.
     */
    private static int lower(int height, int n, int[] low, boolean[] real, int[] ground) {
        int neighbor = real[n] ? ground[n] : low[n];
        return neighbor == NONE ? height : Math.min(height, neighbor);
    }

    /**
     * The column of a real chunk: opaque mask from one voxel under the real
     * ground up to it, translucent mask from there up to the fluid's top.
     */
    private static LodSection mask(LodSection section, int air, int i, int k, int oy, int s, int ground, int fluid,
                                   int minY, int maskGround, int maskFluid, int layerAxis, int layerIndex) {
        int floor = Math.max(ground - s, minY);
        int top = Math.max(ground, fluid);
        for (int vy = 0; vy < S; vy++) {
            if (layerAxis == 1 && vy != layerIndex) {
                continue;
            }
            int bottom = oy + vy * s;
            if (bottom + s <= floor) {
                continue;
            }
            if (bottom >= top) {
                break;
            }
            if (section == null) {
                section = new LodSection(air);
            }
            section.set(i, vy, k, bottom < ground ? maskGround : maskFluid);
            if (bottom >= ground) {
                // The preview's land faces show against the fluid mask (it hides only water
                // faces) and take its light: the real fluid's, not full light (light bands
                // where the preview meets real sea).
                section.skyLight().set(i, vy, k, PreviewSea.skyLight(Math.min(bottom + s, top) - 1, top, bottom + s > top));
            }
        }
        return section;
    }

    /**
     * The surface a voxel column stands at: below 4 blocks, the highest
     * interpolated block of its footprint; from 4 blocks, the highest sample
     * on or inside its footprint. {@link #NONE} without a tile. {@code cell}
     * receives the tile cell of that highest point, {@code z * CELLS + x},
     * then the lowest point of the footprint.
     */
    static int columnHeight(TileCache cache, int bx, int bz, int s, int[] cell) {
        PreviewTile tile = cache.tile(Math.floorDiv(bx, PreviewTile.BLOCKS), Math.floorDiv(bz, PreviewTile.BLOCKS));
        if (cell.length > 2) {
            cell[2] = NONE;
        }
        if (tile == null) {
            cell[1] = NONE;
            return NONE;
        }
        int lowest = Integer.MAX_VALUE;
        // The lowest underside of the footprint's floating ground (ADR-159); samples without ground (the void
        // around islands) count for nothing, and a column of them only holds nothing. Any sample going down
        // solid makes the column go down solid. Of two layers, an island over another, the column is the
        // higher one's alone (ADR-180): bestUnder is the underside of the highest point.
        boolean floats = tile.hasUndersides();
        boolean solidDown = !floats;
        int under = Integer.MAX_VALUE;
        int bestUnder = Integer.MAX_VALUE;
        // A tile as stored covers 512 << level blocks with the same samples (a far section's, E.3b; a view: level 0).
        int t = tile.level();
        int lx = Math.floorMod(bx, PreviewTile.BLOCKS << t) >> t;
        int lz = Math.floorMod(bz, PreviewTile.BLOCKS << t) >> t;
        s = Math.max(1, s >> t);
        int best = NONE;
        int last = PreviewTile.CELLS - 1;
        if (s < PreviewTile.GRID) {
            for (int dz = 0; dz < s; dz++) {
                for (int dx = 0; dx < s; dx++) {
                    int v = tile.height(lx + dx, lz + dz);
                    int u = PreviewTile.SOLID_DOWN;
                    if (floats) {
                        u = tile.blockUnderside(lx + dx, lz + dz);
                        if (u == PreviewTile.SOLID_DOWN) {
                            solidDown = true;
                        } else if (u >= v) {
                            continue;
                        } else {
                            under = Math.min(under, u);
                        }
                    }
                    lowest = Math.min(lowest, v);
                    if (v > best) {
                        best = v;
                        bestUnder = u;
                        cell[0] = (lz + dz) / PreviewTile.GRID * PreviewTile.CELLS + (lx + dx) / PreviewTile.GRID;
                    }
                }
            }
            if (floats && !solidDown && under < bestUnder) {
                // Ground lower than the highest point's own: of its layer, or of an island under it.
                int gap = tile.layerGap();
                under = bestUnder;
                for (boolean grown = true; grown;) {
                    grown = false;
                    for (int dz = 0; dz < s; dz++) {
                        for (int dx = 0; dx < s; dx++) {
                            int u = tile.blockUnderside(lx + dx, lz + dz);
                            if (u < under && u < tile.height(lx + dx, lz + dz)
                                    && tile.height(lx + dx, lz + dz) >= under - gap) {
                                under = u;
                                grown = true;
                            }
                        }
                    }
                }
            }
        } else {
            for (int k = lz / PreviewTile.GRID; k <= (lz + s) / PreviewTile.GRID; k++) {
                for (int i = lx / PreviewTile.GRID; i <= (lx + s) / PreviewTile.GRID; i++) {
                    int v = tile.sample(i, k);
                    int u = PreviewTile.SOLID_DOWN;
                    if (floats) {
                        u = tile.underside(i, k);
                        if (u == PreviewTile.SOLID_DOWN) {
                            solidDown = true;
                        } else if (u >= v) {
                            continue;
                        } else {
                            under = Math.min(under, u);
                        }
                    }
                    lowest = Math.min(lowest, v);
                    if (v > best) {
                        best = v;
                        bestUnder = u;
                        // A sample on the far edge belongs to the next tile's cell: keep the last one.
                        cell[0] = Math.min(k, last) * PreviewTile.CELLS + Math.min(i, last);
                    }
                }
            }
            if (floats && !solidDown && under < bestUnder) {
                // As above, on the samples themselves.
                int gap = tile.layerGap();
                under = bestUnder;
                for (boolean grown = true; grown;) {
                    grown = false;
                    for (int k = lz / PreviewTile.GRID; k <= (lz + s) / PreviewTile.GRID; k++) {
                        for (int i = lx / PreviewTile.GRID; i <= (lx + s) / PreviewTile.GRID; i++) {
                            int u = tile.underside(i, k);
                            if (u < under && u < tile.sample(i, k) && tile.sample(i, k) >= under - gap) {
                                under = u;
                                grown = true;
                            }
                        }
                    }
                }
            }
        }
        cell[1] = best == NONE ? NONE : lowest;
        if (cell.length > 2 && !solidDown && under != Integer.MAX_VALUE) {
            cell[2] = under;
        }
        return best;
    }

    /** Remembers the last tile asked for: columns come in runs over one tile. */
    /**
     * The tiles of a block area, each looked up from the source once, on
     * first use (ADR-118: a section reads its lakes per column, and the
     * client's store takes a shared lock on every read). Tiles outside the
     * area go to the source.
     */
    static final class NearTiles implements Tiles {
        private final Tiles tiles;
        private final int minX;
        private final int minZ;
        private final int width;
        private final int depth;
        private final PreviewTile[] near;
        private final boolean[] read;

        NearTiles(Tiles tiles, int minBlockX, int minBlockZ, int maxBlockX, int maxBlockZ) {
            this.tiles = tiles;
            minX = Math.floorDiv(minBlockX, PreviewTile.BLOCKS);
            minZ = Math.floorDiv(minBlockZ, PreviewTile.BLOCKS);
            width = Math.floorDiv(maxBlockX, PreviewTile.BLOCKS) - minX + 1;
            depth = Math.floorDiv(maxBlockZ, PreviewTile.BLOCKS) - minZ + 1;
            near = new PreviewTile[width * depth];
            read = new boolean[width * depth];
        }

        @Override
        public PreviewTile tile(int tileX, int tileZ) {
            int x = tileX - minX;
            int z = tileZ - minZ;
            if (x < 0 || z < 0 || x >= width || z >= depth) {
                return tiles.tile(tileX, tileZ);
            }
            int i = z * width + x;
            if (!read[i]) {
                near[i] = tiles.tile(tileX, tileZ);
                read[i] = true;
            }
            return near[i];
        }
    }

    static final class TileCache {
        private final Tiles tiles;
        private int lastX = Integer.MIN_VALUE;
        private int lastZ;
        private PreviewTile last;

        TileCache(Tiles tiles) {
            this.tiles = tiles;
        }

        PreviewTile tile(int x, int z) {
            if (x != lastX || z != lastZ) {
                lastX = x;
                lastZ = z;
                last = tiles.tile(x, z);
            }
            return last;
        }
    }
}
