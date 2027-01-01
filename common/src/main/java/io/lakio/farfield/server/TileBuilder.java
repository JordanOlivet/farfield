package io.lakio.farfield.server;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.compat.Mc; // for 26.3: stonecutter.gradle writes getNoiseBiome through it
import io.lakio.farfield.core.preview.PreviewPyramid;
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.world.LodWorld;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntBinaryOperator;

/**
 * Builds one quarter of a preview tile, or one biome's sample, on the calling
 * thread: the heights, the biomes, the cells ({@link TileCells}), then at
 * level 0 the villages, the ground and the world's own features, on coarser
 * levels the canopy and plants the biomes' profiles give. Which quarter, and
 * when, is {@link NoisePreview}'s.
 */
final class TileBuilder {

    /** Chunks a side a biome's sample decorates (a chunk more around for what spills over). */
    private static final int SAMPLE_CHUNKS = 4;
    private static final long SNOW_SALT = 0x5DEECE66DL;
    /** The steps of a tile build, timed for the report line. */
    static final String[] STAGES = {"heights", "cells", "biomes", "villages", "ground", "features", "write"};
    static final int HEIGHTS = 0;
    private static final int CELLS = 1;
    static final int BIOMES = 2;
    private static final int VILLAGES = 3;
    static final int GROUND = 4;
    private static final int FEATURES = 5;
    static final int WRITE = 6;

    private static final int TILE = PreviewTile.BLOCKS;

    /** The preview stops: a build under way ends at its next check and writes nothing. */
    private final BooleanSupplier stopped;
    private final CaveBuilder caves;

    TileBuilder(BooleanSupplier stopped) {
        this.stopped = stopped;
        caves = new CaveBuilder(stopped);
    }

    /** The names of the stages {@link PreviewSpikes#buildNow} times. */
    static String[] stages() {
        return STAGES.clone();
    }

    /** Adds the time since {@code from} to a stage; returns now. */
    static long stage(PreviewDimension d, int stage, long from) {
        long now = System.nanoTime();
        d.stageNanos.addAndGet(stage, now - from);
        return now;
    }

    /**
     * Builds a quarter of a level-0 tile with the world's own features
     * (unless the settings turn them off) and stores the tile (ADR-127): its
     * samples, cells and chunks, and those a chunk around inside the tile,
     * where the features spill over; the quarters built before kept. On
     * {@code base} (a fresh tile) instead of the stored one when given.
     * Returns the tile's quarters, or -1 when the preview stopped meanwhile.
     */
    int buildFine(PreviewDimension d, int tileX, int tileZ, int q, PreviewTile base, FeatureCosts costs, long start)
            throws IOException {
        if (d.ceiling) {
            return caves.build(d, 0, tileX, tileZ, q, base, start);
        }
        LodWorld world = d.world;
        d.profiles(); // read with the features the cost guard left out, before any feature runs
        PreviewTile tile = base != null ? base : world.preview().load(0, tileX, tileZ);
        if (tile == null) {
            tile = new PreviewTile();
            tile.setQuarters(0);
        }
        int built = tile.quarters() & 0xF & ~(1 << q);
        int half = PreviewTile.QUARTER_SAMPLES;
        int qx = q & 1;
        int qz = q >> 1;
        int i0 = Math.max(0, qx * half - 4);
        int i1 = Math.min(PreviewTile.SAMPLES - 1, qx * half + half + 4);
        int k0 = Math.max(0, qz * half - 4);
        int k1 = Math.min(PreviewTile.SAMPLES - 1, qz * half + half + 4);
        int x0 = tileX * TILE;
        int z0 = tileZ * TILE;
        if (!SurfaceSearch.heights(d, d.own, tile, x0, z0, PreviewTile.GRID, i0, i1, k0, k1, built, stopped)) {
            return -1;
        }
        // Biomes at the sea's top by quart, shared by the icebergs (samples) and the frozen cells.
        @SuppressWarnings("unchecked")
        Holder<Biome>[] seaBiomes = new Holder[PreviewTile.SAMPLES * PreviewTile.SAMPLES];
        boolean[] icebergs = TileBiomes.icebergs(d, d.own, tile, x0, z0, PreviewTile.GRID, seaBiomes, i0, i1, k0, k1, built);
        long t = stage(d, HEIGHTS, start);
        TileCells.Materials m = new TileCells.Materials(world, d);
        Holder<Biome>[] chunkBiomes = TileBiomes.chunks(d, d.own, tile, x0, z0, 0, world, i0 / 4, (i1 + 3) / 4, k0 / 4, (k1 + 3) / 4);
        t = stage(d, BIOMES, t);
        boolean[] icebergCells = TileCells.cells(d, d.own, tile, x0, z0, PreviewTile.GRID, m, chunkBiomes, icebergs, seaBiomes, null,
                null, i0, i1, k0, k1, built);
        t = stage(d, CELLS, t);
        if (stopped.getAsBoolean()) {
            return -1;
        }
        int bx0 = x0 + qx * TILE / 2;
        int bz0 = z0 + qz * TILE / 2;
        List<PreviewVillages.Village> villages = villages(d, tile, x0, z0, m, bx0, bz0, bx0 + TILE / 2,
                bz0 + TILE / 2, x0 + i0 * PreviewTile.GRID, z0 + k0 * PreviewTile.GRID, x0 + i1 * PreviewTile.GRID,
                z0 + k1 * PreviewTile.GRID);
        t = stage(d, VILLAGES, t);
        io.lakio.farfield.core.config.ServerConfig settings = StreamServer.settings();
        PreviewFeatures features = new PreviewFeatures(d.level, d.biomes, d.columnSampler.get(), d.fluid, d.seaLevel,
                d.world, settings, tile, tileX, tileZ, (x, z) -> inVillage(villages, x, z), icebergCells);
        features.budget(d.budget);
        if (costs != null) {
            features.measure(costs);
            features.compareGround();
        }
        int lx0 = qx * PreviewTile.CHUNKS / 2;
        int lz0 = qz * PreviewTile.CHUNKS / 2;
        features.groundWindow(lx0, lz0, PreviewTile.CHUNKS / 2);
        t = stage(d, GROUND, t);
        boolean grow = settings.previewFeatures();
        if (grow) {
            features.decorateWindow(lx0, lz0, PreviewTile.CHUNKS / 2);
            d.featureFailures.addAndGet(features.failures());
            t = stage(d, FEATURES, t);
        }
        d.lastFeatureTiming = features.timing();
        tile.setQuarter(q, true);
        if (stopped.getAsBoolean()) {
            return -1; // the stores close next
        }
        if (base == null) {
            world.preview().write(0, tileX, tileZ, tile, 1 << q);
        }
        stage(d, WRITE, t);
        d.lightSources.addAndGet(tile.lights().length / 2);
        d.dugColumns.addAndGet(tile.pits().length / PreviewTile.PIT_INTS);
        if (grow) {
            d.profiles().record(tile, lx0, lz0, PreviewTile.CHUNKS / 2);
        }
        return tile.quarters();
    }

    /**
     * Builds a quarter of a coarse tile of the pyramid and stores the tile
     * (ADR-126, ADR-127): its samples {@code 4 << level} blocks apart, then
     * the ground, plants and canopy from what the features grow in each
     * biome. A biome not measured yet goes to the samples' queue and the
     * quarter stays incomplete, built again once it is measured. Returns the
     * tile's quarters, or -1 when the preview stopped meanwhile.
     */
    int buildCoarse(PreviewDimension d, int level, int tileX, int tileZ, int q, long start) throws IOException {
        return buildCoarse(d, level, tileX, tileZ, q, start, null);
    }

    /** Like {@link #buildCoarse(PreviewDimension, int, int, int, int, long)}, on {@code base} (unstored) when given. */
    int buildCoarse(PreviewDimension d, int level, int tileX, int tileZ, int q, long start, PreviewTile base)
            throws IOException {
        if (d.ceiling) {
            return caves.build(d, level, tileX, tileZ, q, base, start);
        }
        LodWorld world = d.world;
        PreviewTile tile = base != null ? base : world.preview().load(level, tileX, tileZ);
        if (tile == null) {
            tile = new PreviewTile();
            tile.setLevel(level);
            tile.setQuarters(0);
        }
        int built = tile.quarters() & 0xF & ~(1 << q);
        int half = PreviewTile.QUARTER_SAMPLES;
        int i0 = (q & 1) * half;
        int k0 = (q >> 1) * half;
        int spacing = PreviewTile.GRID << level;
        int x0 = tileX * PreviewStore.blocks(level);
        int z0 = tileZ * PreviewStore.blocks(level);
        // From GROUND_ONLY up (E.3a): the surface rules' ground, no plants, canopy or biome sample.
        boolean groundOnly = level >= PreviewPyramid.GROUND_ONLY;
        AskedGenerator asked = groundOnly ? d.copies.next() : d.own;
        if (!SurfaceSearch.heights(d, asked, tile, x0, z0, spacing, i0, i0 + half, k0, k0 + half, built, stopped)) {
            return -1;
        }
        @SuppressWarnings("unchecked")
        Holder<Biome>[] seaBiomes = new Holder[PreviewTile.SAMPLES * PreviewTile.SAMPLES];
        boolean[] icebergs = TileBiomes.icebergs(d, asked, tile, x0, z0, spacing, seaBiomes, i0, i0 + half, k0, k0 + half, built);
        long t = stage(d, HEIGHTS, start);
        TileCells.Materials m = new TileCells.Materials(world, d);
        int ch0x = i0 / 4;
        int ch0z = k0 / 4;
        int chunks = PreviewTile.CHUNKS / 2;
        Holder<Biome>[] chunkBiomes = TileBiomes.chunks(d, asked, tile, x0, z0, level, world, ch0x, ch0x + chunks, ch0z, ch0z + chunks);
        t = stage(d, BIOMES, t);
        boolean grow = !groundOnly && StreamServer.settings().previewFeatures();
        int[] waiting = grow ? queueSamples(d, tile, x0, z0, level, ch0x, ch0z, chunks) : new int[0];
        CoarseGround rules = groundOnly ? CoarseGround.create(d.level, asked.generator(), asked.biomes(),
                d.columnSampler.get(), d.fluid, d.seaLevel, tile, x0, z0, spacing) : null;
        boolean[] icebergCells = TileCells.cells(d, asked, tile, x0, z0, spacing, m, chunkBiomes, icebergs, seaBiomes,
                groundOnly ? null : d.profiles(), rules, i0, i0 + half, k0, k0 + half, built);
        if (grow) {
            profileCover(d, tile, x0, z0, m, icebergCells, ch0x, ch0z, chunks);
        }
        t = stage(d, CELLS, t);
        tile.setQuarter(q, waiting.length == 0);
        long pendingKey = PreviewStore.key(level, tileX, tileZ) | (long) q << 62;
        if (waiting.length == 0) {
            d.pending.remove(pendingKey);
        } else {
            d.pending.put(pendingKey, waiting);
        }
        if (stopped.getAsBoolean()) {
            return -1;
        }
        if (base == null) {
            world.preview().write(level, tileX, tileZ, tile, 1 << q);
        }
        stage(d, WRITE, t);
        return tile.quarters();
    }

    /**
     * Queues a sample of each biome of a coarse quarter's chunks its profiles
     * do not know yet (once or twice a biome, where its first coarse chunk
     * lies); returns the biomes still waiting for one.
     */
    private static int[] queueSamples(PreviewDimension d, PreviewTile tile, int x0, int z0, int level, int ch0x, int ch0z,
                                      int chunks) {
        PreviewProfiles profiles = d.profiles();
        Set<Integer> seen = new HashSet<>();
        List<Integer> waiting = new ArrayList<>();
        for (int cz = ch0z; cz < ch0z + chunks; cz++) {
            for (int cx = ch0x; cx < ch0x + chunks; cx++) {
                int id = tile.biome(cx, cz);
                if (id < 0 || !seen.add(id) || profiles.known(id)) {
                    continue;
                }
                if (!d.sampling.contains(id) && profiles.takeSample(id)) {
                    d.sampling.add(id);
                    d.sampleQueue.add(new int[]{id, x0 + ((cx * 16 + 8) << level), z0 + ((cz * 16 + 8) << level)});
                }
                if (d.sampling.contains(id)) {
                    waiting.add(id);
                }
            }
        }
        return waiting.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Runs one queued biome sample ({@link #sample}); then the biome waits no more. */
    void runSample(PreviewDimension d, int[] request) {
        try {
            sample(d, request[1], request[2], new TileCells.Materials(d.world, d));
            d.biomesSampled.incrementAndGet();
        } catch (RuntimeException e) {
            if (!stopped.getAsBoolean()) {
                Farfield.LOG.warn("Noise preview of {}: a biome's sample at {}, {} failed", d.key.location(),
                        request[1], request[2], e);
            }
        } finally {
            d.sampling.remove(request[0]);
            d.samplesInFlight.decrementAndGet();
        }
    }

    /**
     * Decorates {@link #SAMPLE_CHUNKS} x {@link #SAMPLE_CHUNKS} chunks around
     * block (bx, bz), kept inside its level-0 tile, on their own heights and
     * the surface rules' ground, and measures what grew there into the
     * profiles, each chunk under its own biome.
     */
    private void sample(PreviewDimension d, int bx, int bz, TileCells.Materials m) {
        int tileX = Math.floorDiv(bx, TILE);
        int tileZ = Math.floorDiv(bz, TILE);
        int x0 = tileX * TILE;
        int z0 = tileZ * TILE;
        int window = SAMPLE_CHUNKS + 2;
        int lx = Math.max(0, Math.min(PreviewTile.CHUNKS - window, Math.floorMod(bx >> 4, PreviewTile.CHUNKS) - window / 2));
        int lz = Math.max(0, Math.min(PreviewTile.CHUNKS - window, Math.floorMod(bz >> 4, PreviewTile.CHUNKS) - window / 2));
        PreviewTile tile = new PreviewTile();
        int i0 = lx * 4;
        int i1 = (lx + window) * 4;
        int k0 = lz * 4;
        int k1 = (lz + window) * 4;
        if (!SurfaceSearch.heights(d, d.own, tile, x0, z0, PreviewTile.GRID, i0, i1, k0, k1, 0, stopped)) {
            return;
        }
        // Outside the window, the window's edge: a stand-in the features reach past it stands on that.
        for (int k = 0; k < PreviewTile.SAMPLES; k++) {
            for (int i = 0; i < PreviewTile.SAMPLES; i++) {
                if (i < i0 || i > i1 || k < k0 || k > k1) {
                    tile.setHeight(i, k, tile.sample(Math.max(i0, Math.min(i1, i)), Math.max(k0, Math.min(k1, k))));
                }
            }
        }
        Holder<Biome>[] chunkBiomes = TileBiomes.chunks(d, d.own, tile, x0, z0, 0, d.world, lx, lx + window, lz, lz + window);
        Holder<Biome> fallback = chunkBiomes[lz * PreviewTile.CHUNKS + lx];
        for (int c = 0; c < chunkBiomes.length; c++) {
            if (chunkBiomes[c] == null) {
                chunkBiomes[c] = fallback;
                tile.setBiome(c % PreviewTile.CHUNKS, c / PreviewTile.CHUNKS, -1);
            }
        }
        @SuppressWarnings("unchecked")
        Holder<Biome>[] seaBiomes = new Holder[PreviewTile.SAMPLES * PreviewTile.SAMPLES];
        TileCells.cells(d, d.own, tile, x0, z0, PreviewTile.GRID, m, chunkBiomes, new boolean[PreviewTile.SAMPLES * PreviewTile.SAMPLES],
                seaBiomes, null, null, i0, i1, k0, k1, 0);
        PreviewFeatures features = new PreviewFeatures(d.level, d.biomes, d.columnSampler.get(), d.fluid, d.seaLevel,
                d.world, StreamServer.settings(), tile, tileX, tileZ, (x, z) -> false, null);
        features.budget(d.budget);
        features.decorateWindow(lx + 1, lz + 1, SAMPLE_CHUNKS);
        d.featureFailures.addAndGet(features.failures());
        d.profiles().record(tile, lx + 1, lz + 1, SAMPLE_CHUNKS);
    }

    /**
     * Lays the plants and canopy the profiles give each biome over the
     * {@code chunks} x {@code chunks} chunks of a tile of any level from
     * chunk (ch0x, ch0z) and their cells (ADR-126): a chunk's plants are its
     * biome's mean; a cell on land takes its biome's canopy where a hash of
     * its place falls under the biome's cover, so the share of the ground
     * under the canopy holds, and its snow where another hash falls under
     * the snowy share.
     */
    private static void profileCover(PreviewDimension d, PreviewTile tile, int x0, int z0, TileCells.Materials m,
                                     boolean[] icebergCells, int ch0x, int ch0z, int chunks) {
        PreviewProfiles profiles = d.profiles();
        Map<Integer, PreviewProfiles.Canopy> canopies = new java.util.HashMap<>();
        for (int cz = ch0z; cz < ch0z + chunks; cz++) {
            for (int cx = ch0x; cx < ch0x + chunks; cx++) {
                int[] plants = profiles.plants(tile.biome(cx, cz));
                int[] entries = new int[plants.length / 2];
                int n = 0;
                for (int i = 0; i < plants.length; i += 2) {
                    int kind = tile.plantKind(plants[i]);
                    if (kind >= 0) {
                        entries[n++] = PreviewTile.plantEntry(kind, plants[i + 1] / 16.0);
                    }
                }
                tile.setPlants(cx, cz, java.util.Arrays.copyOf(entries, n));
            }
        }
        tile.setCanopySnow(m.snowLayer);
        int level = tile.level();
        int cellBlocks = PreviewTile.GRID << level;
        int cellX0 = Math.floorDiv(x0, cellBlocks);
        int cellZ0 = Math.floorDiv(z0, cellBlocks);
        for (int cz = ch0z * 4; cz < (ch0z + chunks) * 4; cz++) {
            for (int cx = ch0x * 4; cx < (ch0x + chunks) * 4; cx++) {
                tile.setCanopy(cx, cz, 0);
                if (icebergCells[cz * PreviewTile.CELLS + cx]) {
                    continue;
                }
                int h = Math.max(Math.max(tile.sample(cx, cz), tile.sample(cx + 1, cz)),
                        Math.max(tile.sample(cx, cz + 1), tile.sample(cx + 1, cz + 1)));
                if (h <= d.landAbove) {
                    continue; // under the sea, or over the void: no canopy
                }
                PreviewProfiles.Canopy c = canopies.computeIfAbsent(tile.biome(cx >> 2, cz >> 2), profiles::canopy);
                if (c == null || c.cover() <= 0 || c.material() < 0
                        || !chance(d.seed, cellX0 + cx, cellZ0 + cz, level, c.cover())) {
                    continue;
                }
                boolean snow = chance(d.seed ^ SNOW_SALT, cellX0 + cx, cellZ0 + cz, level, c.snow());
                tile.setCanopy(cx, cz, PreviewTile.canopyWord(c.material(), c.top(), c.thickness(), snow));
            }
        }
    }

    /** Whether a hash of a cell's place, its level and the world's seed falls under {@code share} (0 to 1). */
    private static boolean chance(long seed, int cellX, int cellZ, int level, double share) {
        long h = seed ^ cellX * 0x9E3779B97F4A7C15L ^ cellZ * 0xC2B2AE3D27D4EB4FL ^ (long) level << 56;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) * 0x1.0p-53 < share;
    }

    /**
     * Adds the houses of the villages near a tile whose corner lies in the
     * blocks [bx0, bx1) x [bz0, bz1) (a quarter); returns the villages near
     * it (no trees grow in them). The tile's heights stand for the ground
     * within [hx0, hx1] x [hz0, hz1], the ones just computed.
     */
    private static List<PreviewVillages.Village> villages(PreviewDimension d, PreviewTile tile, int x0, int z0, TileCells.Materials m,
                                                          int bx0, int bz0, int bx1, int bz1, int hx0, int hz0,
                                                          int hx1, int hz1) {
        int reach = PreviewVillages.RADIUS + 16;
        IntBinaryOperator surface = (x, z) -> x >= hx0 && z >= hz0 && x < hx1 && z < hz1
                ? tile.height(x - x0, z - z0) : SurfaceSearch.surfaceAt(d, x, z);
        List<PreviewVillages.Village> villages = d.villages.within(bx0 - reach, bz0 - reach, bx1 + reach,
                bz1 + reach, (x, z) -> d.biomes.getNoiseBiome(QuartPos.fromBlock(x),
                        QuartPos.fromBlock(surface.applyAsInt(x, z)), QuartPos.fromBlock(z), d.columnSampler.get()));
        for (PreviewVillages.Village v : villages) {
            if (v.x() >= bx0 && v.z() >= bz0 && v.x() < bx1 && v.z() < bz1) {
                d.villagesBuilt.incrementAndGet();
            }
            int[] materials = m.village(v.style());
            for (PreviewVillages.House h : PreviewVillages.houses(v, d.seed, d.landAbove, surface)) {
                if (h.x() >= bx0 && h.z() >= bz0 && h.x() < bx1 && h.z() < bz1) {
                    tile.addBuilding(new PreviewTile.Building(h.x() - x0, h.z() - z0, h.width(), h.depth(), h.floor(),
                            h.top(), materials[0], materials[1]));
                }
            }
        }
        return villages;
    }

    private static boolean inVillage(List<PreviewVillages.Village> villages, int x, int z) {
        for (PreviewVillages.Village v : villages) {
            int dx = x - v.x();
            int dz = z - v.z();
            if (dx * dx + dz * dz < PreviewVillages.RADIUS * PreviewVillages.RADIUS) {
                return true;
            }
        }
        return false;
    }
}
