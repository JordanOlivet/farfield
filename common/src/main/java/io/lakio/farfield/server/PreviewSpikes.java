package io.lakio.farfield.server;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.compat.Mc; // for 26.3: stonecutter.gradle writes getNoiseBiome through it
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.world.LodWorld;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;

import java.io.IOException;
import java.util.function.BooleanSupplier;

/**
 * The measures an operator runs on the noise preview ({@code /farfield spike
 * tile}, {@code coarse}, {@code heights}): each builds on the calling thread
 * what {@link NoisePreview} builds on its own, and reports its times and its
 * errors.
 */
final class PreviewSpikes {

    private static final int TILE = PreviewTile.BLOCKS;

    private final NoisePreview preview;
    private final TileBuilder builder;
    private final BooleanSupplier stopped;

    PreviewSpikes(NoisePreview preview, TileBuilder builder, BooleanSupplier stopped) {
        this.preview = preview;
        this.builder = builder;
        this.stopped = stopped;
    }

    /**
     * Spike for ADR-079: builds one tile now, on the calling thread; returns
     * the time of each {@link TileBuilder#STAGES} in nanoseconds, then the features that
     * failed, or null when the dimension has no preview.
     */
    long[] buildNow(ServerLevel level, LodWorld world, int tileX, int tileZ) {
        PreviewDimension d = preview.opened(level, world);
        if (d == null) {
            return null;
        }
        d.enter(world);
        for (int i = 0; i < TileBuilder.STAGES.length; i++) {
            d.stageNanos.set(i, 0);
        }
        d.featureFailures.set(0);
        // The four quarters on a fresh tile, then the tile written once.
        StringBuilder timing = new StringBuilder();
        FeatureCosts costs = new FeatureCosts();
        PreviewTile tile = new PreviewTile();
        tile.setQuarters(0);
        try {
            for (int q = 0; q < 4; q++) {
                if (builder.buildFine(d, tileX, tileZ, q, tile, costs, System.nanoTime()) < 0) {
                    return null;
                }
                timing.append(q == 0 ? "" : "; ").append("quarter ").append(q).append(": ").append(d.lastFeatureTiming);
            }
            long t = System.nanoTime();
            world.preview().write(0, tileX, tileZ, tile);
            TileBuilder.stage(d, TileBuilder.WRITE, t);
        } catch (IOException | RuntimeException e) {
            Farfield.LOG.warn("Noise preview of {}: the spike's tile {}, {} failed", d.key.location(), tileX, tileZ, e);
            return null;
        }
        long[] out = new long[TileBuilder.STAGES.length + 1];
        for (int i = 0; i < TileBuilder.STAGES.length; i++) {
            out[i] = d.stageNanos.getAndSet(i, 0);
        }
        out[TileBuilder.STAGES.length] = d.featureFailures.getAndSet(0);
        lastTiming = timing + "; " + costs.report(12) + "; " + d.budget.excludedCount()
                + " features left out for their cost so far (ADR-131)";
        return out;
    }

    /**
     * Spike for E.3a: builds the level-{@code tileLevel} tile over block (x,
     * z) now on the calling thread, on a fresh tile, and stores it; reports
     * its time a quarter by stage, then its cells' top and filler against the
     * level-0 tile stored there (build it first with the tile spike), cell
     * center by cell center, and the guess's against the same. False without
     * a preview there.
     */
    boolean coarseSpike(ServerLevel level, LodWorld world, int tileLevel, int x, int z,
                        java.util.function.Consumer<String> report) throws IOException {
        PreviewDimension d = preview.opened(level, world);
        if (d == null) {
            return false;
        }
        d.enter(world);
        int size = PreviewStore.blocks(tileLevel);
        int tileX = Math.floorDiv(x, size);
        int tileZ = Math.floorDiv(z, size);
        int spacing = PreviewTile.GRID << tileLevel;
        for (int i = 0; i < TileBuilder.STAGES.length; i++) {
            d.stageNanos.set(i, 0);
        }
        PreviewTile tile = new PreviewTile();
        tile.setLevel(tileLevel);
        tile.setQuarters(0);
        long start = System.nanoTime();
        for (int q = 0; q < 4; q++) {
            if (builder.buildCoarse(d, tileLevel, tileX, tileZ, q, System.nanoTime(), tile) < 0) {
                return true;
            }
        }
        long nanos = System.nanoTime() - start;
        world.preview().write(tileLevel, tileX, tileZ, tile);
        StringBuilder stages = new StringBuilder();
        for (int i = 0; i < TileBuilder.STAGES.length; i++) {
            stages.append(i == 0 ? "" : ", ").append(TileBuilder.STAGES[i]).append(' ')
                    .append(d.stageNanos.getAndSet(i, 0) / 4 / 1_000_000);
        }
        report.accept(String.format(java.util.Locale.ROOT, "level %d tile %d, %d (%d blocks, cells of %d): %d ms,"
                + " %d ms a quarter (%s)", tileLevel, tileX, tileZ, size, spacing, nanos / 1_000_000,
                nanos / 4 / 1_000_000, stages));
        int fx = Math.floorDiv(x, TILE);
        int fz = Math.floorDiv(z, TILE);
        PreviewTile fine = world.preview().load(0, fx, fz);
        if (fine == null || (fine.quarters() & 0xF) != 0xF) {
            report.accept("no whole level-0 tile at " + fx + ", " + fz + " to compare with (run the tile spike there)");
            return true;
        }
        TileCells.Materials m = new TileCells.Materials(world, d);
        int cells = 0;
        int ruledTop = 0;
        int ruledBoth = 0;
        int guessedTop = 0;
        int guessedBoth = 0;
        StringBuilder examples = new StringBuilder();
        int x0 = tileX * size;
        int z0 = tileZ * size;
        int cliff = TileCells.CLIFF_RISE * spacing / PreviewTile.GRID;
        for (int cz = 0; cz < PreviewTile.CELLS; cz++) {
            for (int cx = 0; cx < PreviewTile.CELLS; cx++) {
                int bx = x0 + cx * spacing + spacing / 2;
                int bz = z0 + cz * spacing + spacing / 2;
                if (Math.floorDiv(bx, TILE) != fx || Math.floorDiv(bz, TILE) != fz) {
                    continue;
                }
                int fcx = (bx - fx * TILE) / PreviewTile.GRID;
                int fcz = (bz - fz * TILE) / PreviewTile.GRID;
                int top = fine.top(fcx, fcz);
                int filler = fine.filler(fcx, fcz);
                cells++;
                boolean sameTop = tile.top(cx, cz) == top;
                ruledTop += sameTop ? 1 : 0;
                ruledBoth += sameTop && tile.filler(cx, cz) == filler ? 1 : 0;
                if (!sameTop && examples.length() < 500) {
                    examples.append(String.format(java.util.Locale.ROOT, " [%d %d: %s, level 0 %s]", bx, bz,
                            blockName(world, tile.top(cx, cz)), blockName(world, top)));
                }
                int h = Math.max(Math.max(tile.sample(cx, cz), tile.sample(cx + 1, cz)),
                        Math.max(tile.sample(cx, cz + 1), tile.sample(cx + 1, cz + 1)));
                int low = Math.min(Math.min(tile.sample(cx, cz), tile.sample(cx + 1, cz)),
                        Math.min(tile.sample(cx, cz + 1), tile.sample(cx + 1, cz + 1)));
                Holder<Biome> biome = d.biomes.getNoiseBiome(QuartPos.fromBlock(bx), QuartPos.fromBlock(h),
                        QuartPos.fromBlock(bz), d.columnSampler.get());
                m.surface(biome, bx - spacing / 2, h, bz - spacing / 2, h - low >= cliff);
                guessedTop += m.top == top ? 1 : 0;
                guessedBoth += m.top == top && m.filler == filler ? 1 : 0;
            }
        }
        report.accept(String.format(java.util.Locale.ROOT, "against level 0 at %d cell centers: the rules' top"
                + " matches %.1f %% (top and filler %.1f %%), the guess's %.1f %% (%.1f %%); differing tops:%s",
                cells, 100.0 * ruledTop / Math.max(1, cells), 100.0 * ruledBoth / Math.max(1, cells),
                100.0 * guessedTop / Math.max(1, cells), 100.0 * guessedBoth / Math.max(1, cells), examples));
        return true;
    }

    private static String blockName(LodWorld world, int material) {
        String key = world.blockStates().key(material);
        return key == null ? "?" : key.replace("minecraft:", "");
    }

    /** Blocks between the samples of the grids {@link #heightsSpike} times: tile levels 0, 2, 4, 6, 8, 12 and 15. */
    private static final int[] SPIKE_SPACINGS = {4, 16, 64, 256, 1024, 16384, 131072};
    /** One agreeing sample in this many is checked against the generator's own height. */
    private static final int SPIKE_EXACT_EVERY = 64;

    /**
     * Spike for the coarse-to-fine study
     * ({@code docs/analysis/preview-coarse-to-fine.md}) and the border study
     * ({@code docs/analysis/preview-to-the-border.md}): the heights of one
     * tile's grid ({@link PreviewTile#SAMPLES} a side) centered on a block,
     * at each of {@link #SPIKE_SPACINGS}, by three searches: from the
     * neighbor's height as {@link TileBuilder} does, from the top of the world, and
     * each column on its own from vanilla's preliminary surface on the density
     * without caves ({@link SurfaceSearch#surfaceFromEstimate}). One line of times and one
     * of errors per spacing, against the generator's own height
     * ({@code getBaseHeight}, exact and slow) on the samples where the searches
     * differ and on one sample in {@link #SPIKE_EXACT_EVERY} of the others.
     * False when the dimension has no preview.
     */
    boolean heightsSpike(ServerLevel level, int x, int z, java.util.function.Consumer<String> report) {
        PreviewDimension d = preview.opened(level, null);
        if (d == null) {
            return false;
        }
        report.accept("cave branches cut from the density: " + d.cutBranches
                + (d.cutBranches == 0 ? " (none found: the estimate's search runs on the full density)" : "")
                + "; " + UncutDensity.seen);
        int n = PreviewTile.SAMPLES;
        int[][] grids = new int[SPIKE_SEARCHES.length][n * n];
        // Once unmeasured: the first grid would pay for the compiler.
        for (int s = 0; s < SPIKE_SEARCHES.length; s++) {
            heightsGrid(d, x, z, PreviewTile.GRID, s, grids[s]);
        }
        for (int spacing : SPIKE_SPACINGS) {
            if (stopped.getAsBoolean()) {
                return true;
            }
            long[] nanos = new long[SPIKE_SEARCHES.length];
            for (int s = 0; s < SPIKE_SEARCHES.length; s++) {
                long t0 = System.nanoTime();
                heightsGrid(d, x, z, spacing, s, grids[s]);
                nanos[s] = System.nanoTime() - t0;
            }
            int x0 = x - spacing * (n / 2);
            int z0 = z - spacing * (n / 2);
            int checked = 0;
            int shown = 0;
            int differ = 0;
            long[] error = new long[SPIKE_SEARCHES.length];
            int[] off = new int[SPIKE_SEARCHES.length];
            int[] worst = new int[SPIKE_SEARCHES.length];
            for (int i = 0; i < n * n && d.generator != null; i++) {
                boolean differs = false;
                for (int s = 1; s < SPIKE_SEARCHES.length; s++) {
                    differs |= grids[s][i] != grids[0][i];
                }
                differ += differs ? 1 : 0;
                if (!differs && i % SPIKE_EXACT_EVERY != 0) {
                    continue;
                }
                int exact = d.generator.getBaseHeight(x0 + i % n * spacing, z0 + i / n * spacing,
                        net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, level,
                        level.getChunkSource().randomState());
                checked++;
                if (Math.abs(grids[2][i] - exact) > SPIKE_OFF && shown < 6 && spacing == SPIKE_SPACINGS[0]) {
                    shown++;
                    int bx = x0 + i % n * spacing;
                    int bz = z0 + i / n * spacing;
                    int e = SurfaceSearch.preliminary(d, bx, bz, NoisePreview.UNKNOWN);
                    int raw = SurfaceSearch.surfaceFromEstimate(d, d.columnUncut.get(), false, bx, bz, e);
                    int full = SurfaceSearch.surfaceFromEstimate(d, d.columnDensity.get(), false, bx, bz, e);
                    report.accept(String.format(java.util.Locale.ROOT, "off at %d %d: exact %d, neighbor %d, top %d,"
                                    + " estimate %d -> uncut %d (checked %d), full from the estimate %d", bx, bz, exact,
                            grids[0][i], grids[1][i], e, raw, grids[2][i], full));
                }
                for (int s = 0; s < SPIKE_SEARCHES.length; s++) {
                    int e = Math.abs(grids[s][i] - exact);
                    error[s] += e;
                    off[s] += e > SPIKE_OFF ? 1 : 0;
                    worst[s] = Math.max(worst[s], e);
                }
            }
            StringBuilder times = new StringBuilder();
            StringBuilder errors = new StringBuilder();
            for (int s = 0; s < SPIKE_SEARCHES.length; s++) {
                times.append(String.format(java.util.Locale.ROOT, "%s%s %d ms (%.1f us a sample)", s == 0 ? "" : ", ",
                        SPIKE_SEARCHES[s], nanos[s] / 1_000_000, nanos[s] / 1e3 / (n * n)));
                errors.append(String.format(java.util.Locale.ROOT, "%s%s mean %.2f, %d off by more than %d, worst %d",
                        s == 0 ? "" : "; ", SPIKE_SEARCHES[s], error[s] / (double) Math.max(1, checked), off[s],
                        SPIKE_OFF, worst[s]));
            }
            report.accept(String.format(java.util.Locale.ROOT, "samples every %d blocks (tile level %d): %s;"
                            + " %d of %d samples differ between the searches", spacing,
                    Integer.numberOfTrailingZeros(spacing / PreviewTile.GRID), times, differ, n * n));
            report.accept(String.format(java.util.Locale.ROOT, "samples every %d blocks, against the generator"
                    + " (%d samples checked): %s", spacing, checked, errors));
        }
        return true;
    }

    /** The searches {@link #heightsSpike} compares, in {@link #heightsGrid}'s order. */
    private static final String[] SPIKE_SEARCHES = {"from the neighbor", "from the top", "from the estimate"};
    /** Blocks from the generator's height past which the spike counts a sample as wrong. */
    private static final int SPIKE_OFF = 8;

    /**
     * The surface of a grid of {@link PreviewTile#SAMPLES} samples a side
     * centered on (x, z), row by row into {@code out}, by search {@code s} of
     * {@link #SPIKE_SEARCHES}.
     */
    private static void heightsGrid(PreviewDimension d, int x, int z, int spacing, int s, int[] out) {
        int n = PreviewTile.SAMPLES;
        int x0 = x - spacing * (n / 2);
        int z0 = z - spacing * (n / 2);
        int previous = NoisePreview.UNKNOWN;
        int rowEstimate = NoisePreview.UNKNOWN;
        int estimate = NoisePreview.UNKNOWN;
        for (int k = 0; k < n; k++) {
            int seed = k == 0 ? NoisePreview.UNKNOWN : out[(k - 1) * n];
            for (int i = 0; i < n; i++) {
                int bx = x0 + i * spacing;
                int bz = z0 + k * spacing;
                int h;
                if (s == 2) {
                    // As the tiles: the generator's own, or the estimate (smooth, no caves) from the previous one.
                    estimate = d.terrain != null ? NoisePreview.UNKNOWN
                            : SurfaceSearch.preliminary(d, bx, bz, i == 0 ? rowEstimate : estimate);
                    if (i == 0) {
                        rowEstimate = estimate;
                    }
                    h = d.terrain != null ? d.terrain.height(bx, bz)
                            : SurfaceSearch.surfaceFromEstimate(d, d.columnUncut.get(), true, bx, bz, estimate);
                } else {
                    h = SurfaceSearch.surface(d, bx, bz, s == 1 ? NoisePreview.UNKNOWN : i == 0 ? seed : previous);
                }
                out[k * n + i] = h;
                previous = h;
            }
        }
    }

    /** Where the last tile {@link #buildNow} built spent its feature time. */
    volatile String lastTiming = "";
}
