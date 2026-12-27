package io.lakio.farfield.server;

import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.compat.Palettes;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.BlockKeys;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The ground of a preview tile (ADR-101): the generator's own surface rules
 * run on what the preview knows of the terrain, one column a 4-block cell,
 * and each cell's top and filler block read into the tile. Column by column
 * where the rules allow it (ADR-134), else on a stand-in chunk; guessed tops
 * stay where the rules throw.
 */
final class PreviewGround {

    /** Dimensions whose surface rules threw once: guessed tops from then on, logged once. */
    private static final Set<String> SURFACE_FAILED = ConcurrentHashMap.newKeySet();
    /** Dimensions whose surface rules were told to run column by column, logged once per server. */
    private static final Set<String> COLUMNS_TOLD = ConcurrentHashMap.newKeySet();

    private final ServerLevel level;
    private final BiomeSource biomes;
    private final Climate.Sampler sampler;
    private final BlockState fluid;
    private final int seaLevel;
    private final LodWorld world;
    private final PreviewTile tile;
    private final int x0;
    private final int z0;
    /** Cells ({@code cz * CELLS + cx}) whose guessed top stays: the icebergs the preview raises itself. */
    private final boolean[] keepCells;
    /** The generator's surface rules lay the ground; null: the tile's guessed tops (another generator, or a failure). */
    private NoiseBasedChunkGenerator surface;
    private net.minecraft.world.level.biome.BiomeManager surfaceBiomes;
    /** The surface step of a generator with its own terrain, in place of the rules alone; null: the rules alone. */
    private GeneratorSurface own;
    /** The biome source's biomes by quart, for the surface rules: each sampled once a tile. */
    private final Long2ObjectOpenHashMap<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>> quarts =
            new Long2ObjectOpenHashMap<>();
    /** The noise chunk all stand-ins share for their surface rules ({@link #layGround}). */
    private NoiseChunk noiseChunk;
    /** Chunks of the tile whose cells were read from their surface. */
    private final boolean[] cellsRead = new boolean[PreviewTile.CHUNKS * PreviewTile.CHUNKS];
    private int surfacedChunks;
    private long surfaceNanos;
    /** The ground's parts, for the spike's report: the rules' chunks built, their cells read, the biomes. */
    private long rulesChunkNanos;
    private long readCellsNanos;
    private long groundBiomesNanos;
    /** The surface rules column by column (ADR-134); null before the first chunk or when they cannot run so. */
    private SurfaceColumns columns;
    private boolean columnsTried;
    private long columnsNanos;
    /** The spike's check: the stand-in chunks' cells against the columns', counted. */
    private boolean compareGround;
    private int groundCells;
    private int groundDiffer;
    private String groundExample = "";
    /** This level's chunk palettes (ADR-165); made once. */
    private Palettes palettes;

    PreviewGround(ServerLevel level, BiomeSource biomes, Climate.Sampler sampler, BlockState fluid, int seaLevel,
                  LodWorld world, PreviewTile tile, int x0, int z0, boolean[] keepCells) {
        this.level = level;
        this.biomes = biomes;
        this.sampler = sampler;
        this.fluid = fluid;
        this.seaLevel = seaLevel;
        this.world = world;
        this.tile = tile;
        this.x0 = x0;
        this.z0 = z0;
        this.keepCells = keepCells;
        if (level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator noise
                && !SURFACE_FAILED.contains(level.dimension().location().toString())) {
            this.surface = noise;
            // A subclass on purpose: ModernFix swaps a plain BiomeManager in the surface rules for a
            // lookup in the chunk's own biomes, and a stand-in holds one per quart column, at its
            // ground: the rules then saw another biome at every chunk's first cell row and column
            // (grass lines across a gravel beach, ADR-104).
            this.surfaceBiomes = new SurfaceInputs.SurfaceBiomes(this::quartBiome,
                    net.minecraft.world.level.biome.BiomeManager.obfuscateSeed(level.getSeed()));
            this.own = GeneratorSurface.of(level, noise, surfaceBiomes, fluid, seaLevel);
        }
    }

    /** Whether the surface rules still have to lay this chunk: one of the tile, not laid yet, with rules that run. */
    boolean pending(int chunkX, int chunkZ) {
        return surface != null && inTile(chunkX, chunkZ) && !cellsRead[cellsIndex(chunkX, chunkZ)];
    }

    /** Where the ground's time went, in milliseconds (the spike's report). */
    String timing() {
        return "surface rules " + surfaceNanos / 1_000_000 + " ms, " + surfacedChunks + " chunks; their chunks built "
                + rulesChunkNanos / 1_000_000 + " ms, cells read " + readCellsNanos / 1_000_000 + " ms, biomes "
                + groundBiomesNanos / 1_000_000 + " ms" + (columns != null ? ", column by column " + columnsNanos / 1_000_000 + " ms" : "")
                + (compareGround ? "; against the stand-in chunks " + groundDiffer + " of " + groundCells
                + " cells differ" + groundExample : "");
    }

    /** Samples the biomes of a chunk at its ground before the rules ask them, timed. */
    void sampleBiomes(int bx0, int bz0, int[] heights) {
        long start = System.nanoTime();
        biomes(bx0, bz0, heights);
        groundBiomesNanos += System.nanoTime() - start;
    }

    /**
     * One biome per quart column of a chunk, at its ground: features grow at
     * the ground and ask its biome there, and the surface rules then find the
     * same. Sampling every quart of the sections around cost 6 ms a chunk
     * (the climate noise).
     */
    @SuppressWarnings("unchecked")
    net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>[] biomes(int bx0, int bz0,
                                                                                         int[] heights) {
        net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>[] out = new net.minecraft.core.Holder[16];
        for (int q = 0; q < 16; q++) {
            int qx = q & 3;
            int qz = q >> 2;
            out[q] = quartBiome(QuartPos.fromBlock(bx0) + qx,
                    QuartPos.fromBlock(heights[(qz * 4 + 2) * 16 + qx * 4 + 2]), QuartPos.fromBlock(bz0) + qz);
        }
        return out;
    }

    /**
     * Runs the surface rules on a chunk of the tile and reads its cells:
     * column by column (ADR-134), else on a stand-in chunk; on a throw,
     * guessed tops from then on.
     */
    void surfaceChunk(int chunkX, int chunkZ, int[] heights, int lowest, BlockState below) {
        if (own != null) {
            // The whole step, not a column at a time: nothing tells which columns the generator changes.
            standInChunk(chunkX, chunkZ, heights, lowest, below);
            return;
        }
        if (!columnsTried) {
            columnsTried = true;
            columns = SurfaceColumns.create(level, surface, noiseChunk(chunkX, chunkZ), surfaceBiomes::getBiome,
                    fluid, seaLevel);
            if (columns != null && COLUMNS_TOLD.add(level.dimension().location().toString())) {
                Farfield.LOG.info("Noise preview of {}: the surface rules run column by column (ADR-134)",
                        level.dimension().location());
            }
        }
        if (columns != null) {
            int[] direct = compareGround ? new int[PreviewTile.CELLS * PreviewTile.CELLS * 2] : null;
            try {
                long start = System.nanoTime();
                columnsChunk(chunkX, chunkZ, heights, lowest, direct);
                columnsNanos += System.nanoTime() - start;
                if (direct == null) {
                    return;
                }
                standInChunk(chunkX, chunkZ, heights, lowest, below);
                compare(chunkX, chunkZ, direct);
                return;
            } catch (ReflectiveOperationException | RuntimeException e) {
                if (SURFACE_FAILED.add(level.dimension().location() + " columns")) {
                    Farfield.LOG.warn("Noise preview of {}: the surface rules failed column by column; the stand-in"
                            + " chunks lay the ground from now on", level.dimension().location(), e);
                }
                columns = null;
            }
        }
        standInChunk(chunkX, chunkZ, heights, lowest, below);
    }

    /** Turns on the spike's check of the columns' cells against the stand-in chunks' ({@link #timing}). */
    void compareGround() {
        compareGround = true;
    }

    /**
     * Sets the cells of a chunk from the surface rules run on their
     * {@link RulesStandIn#ruled} columns one by one ({@link SurfaceColumns}); with {@code
     * direct}, keeps them there instead ({@code (cz * CELLS + cx) * 2}: top,
     * filler) for the spike's check.
     */
    private void columnsChunk(int chunkX, int chunkZ, int[] heights, int lowest, int[] direct)
            throws ReflectiveOperationException {
        int bottom = Math.max(level.getMinBuildHeight(), Math.floorDiv(lowest - RulesStandIn.RULES_DEPTH, 16) * 16);
        columns.chunk(heights);
        int lx = chunkX - (x0 >> 4);
        int lz = chunkZ - (z0 >> 4);
        cellsRead[lz * PreviewTile.CHUNKS + lx] = true;
        BlockState[] out = new BlockState[2];
        int per = 16 / PreviewTile.GRID;
        for (int gz = 0; gz < per; gz++) {
            for (int gx = 0; gx < per; gx++) {
                int cx = lx * per + gx;
                int cz = lz * per + gz;
                if (keepCells != null && keepCells[cz * PreviewTile.CELLS + cx]) {
                    continue;
                }
                int x = gx * PreviewTile.GRID + PreviewTile.GRID / 2;
                int z = gz * PreviewTile.GRID + PreviewTile.GRID / 2;
                columns.column((chunkX << 4) + x, (chunkZ << 4) + z, heights[z * 16 + x], bottom, out);
                int[] snowed = snow(chunkX, chunkZ, gx, gz, heights, id(out[0]), id(out[1]));
                if (direct != null) {
                    direct[(cz * PreviewTile.CELLS + cx) * 2] = snowed[0];
                    direct[(cz * PreviewTile.CELLS + cx) * 2 + 1] = snowed[1];
                } else {
                    tile.setCell(cx, cz, snowed[0], snowed[1]);
                }
            }
        }
    }

    /** Counts the cells of a chunk where the columns' tops or fillers ({@code direct}) differ from the tile's. */
    private void compare(int chunkX, int chunkZ, int[] direct) {
        int lx = chunkX - (x0 >> 4);
        int lz = chunkZ - (z0 >> 4);
        int per = 16 / PreviewTile.GRID;
        for (int gz = 0; gz < per; gz++) {
            for (int gx = 0; gx < per; gx++) {
                int cx = lx * per + gx;
                int cz = lz * per + gz;
                if (keepCells != null && keepCells[cz * PreviewTile.CELLS + cx]) {
                    continue;
                }
                int top = direct[(cz * PreviewTile.CELLS + cx) * 2];
                int filler = direct[(cz * PreviewTile.CELLS + cx) * 2 + 1];
                groundCells++;
                if (top != tile.top(cx, cz) || filler != tile.filler(cx, cz)) {
                    groundDiffer++;
                    if (groundExample.length() < 600) {
                        groundExample += String.format(java.util.Locale.ROOT, " [%d %d: %s/%s, chunks %s/%s]",
                                x0 + cx * PreviewTile.GRID + 2, z0 + cz * PreviewTile.GRID + 2, name(top),
                                name(filler), name(tile.top(cx, cz)), name(tile.filler(cx, cz)));
                    }
                }
            }
        }
    }

    private String name(int material) {
        String key = world.blockStates().key(material);
        return key == null ? "?" : key.replace("minecraft:", "");
    }

    /** The surface rules on a stand-in chunk, its cells read (the way before ADR-134). */
    private void standInChunk(int chunkX, int chunkZ, int[] heights, int lowest, BlockState below) {
        long c0 = System.nanoTime();
        ProtoChunk ground = RulesStandIn.chunk(level, palettes(), fluid, seaLevel, chunkX, chunkZ, heights,
                lowest, below);
        rulesChunkNanos += System.nanoTime() - c0;
        try {
            long start = System.nanoTime();
            layGround(ground);
            surfaceNanos += System.nanoTime() - start;
            surfacedChunks++;
            long r0 = System.nanoTime();
            readCells(ground, heights);
            readCellsNanos += System.nanoTime() - r0;
        } catch (RuntimeException | LinkageError e) {
            if (own != null) {
                own.failed(e);
                own = null;
                surfaceChunk(chunkX, chunkZ, heights, lowest, below);
                return;
            }
            if (SURFACE_FAILED.add(level.dimension().location().toString())) {
                Farfield.LOG.warn("Noise preview of {}: the surface rules failed in the preview's stand-in"
                        + " world; tops guessed from the biomes from now on", level.dimension().location(), e);
            }
            surface = null;
        }
    }

    private boolean inTile(int chunkX, int chunkZ) {
        int lx = chunkX - (x0 >> 4);
        int lz = chunkZ - (z0 >> 4);
        return lx >= 0 && lz >= 0 && lx < PreviewTile.CHUNKS && lz < PreviewTile.CHUNKS;
    }

    private int cellsIndex(int chunkX, int chunkZ) {
        return (chunkZ - (z0 >> 4)) * PreviewTile.CHUNKS + chunkX - (x0 >> 4);
    }

    /**
     * For the spike of ADR-101: a stand-in chunk on the given heights (the
     * first free block above the ground per column, {@code z * 16 + x})
     * with the generator's surface rules run on it; null when they cannot.
     */
    ProtoChunk surfaced(int chunkX, int chunkZ, int[] heights) {
        if (surface == null) {
            return null;
        }
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int h : heights) {
            lowest = Math.min(lowest, h);
            highest = Math.max(highest, h);
        }
        // The quart columns' biomes at their ground first, as a tile's stand-ins sample them.
        for (int q = 0; q < 16; q++) {
            int qx = q & 3;
            int qz = q >> 2;
            quartBiome(QuartPos.fromBlock(chunkX << 4) + qx,
                    QuartPos.fromBlock(heights[(qz * 4 + 2) * 16 + qx * 4 + 2]), QuartPos.fromBlock(chunkZ << 4) + qz);
        }
        BlockState below = surface.generatorSettings().value().defaultBlock();
        ProtoChunk chunk = RulesStandIn.chunk(level, palettes(), fluid, seaLevel, chunkX, chunkZ, heights,
                lowest, below);
        long start = System.nanoTime();
        layGround(chunk);
        surfaceNanos += System.nanoTime() - start;
        surfacedChunks++;
        return chunk;
    }

    /** Time the surface rules took so far, in nanoseconds. */
    long surfaceNanos() {
        return surfaceNanos;
    }

    /**
     * Runs the generator's surface rules on a stand-in, as
     * {@code NoiseBasedChunkGenerator.buildSurface} does in the real world,
     * with the biome source's biomes. Its noise chunk carries no structure:
     * the generator's own would ask the real world for the chunk's structure
     * references, generating real chunks from the preview's thread.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void layGround(ProtoChunk chunk) {
        if (own != null) {
            own.lay(chunk);
            return;
        }
        //? if >=26.3 {
        /*// 26.3 (ADR-171): the material rules run column by column on the stand-in, as for the cells.
        layGroundByColumns(chunk);
        *///?} else {
        NoiseChunk shared = noiseChunk(Mc.chunkX(chunk.getPos()), Mc.chunkZ(chunk.getPos()));
        chunk.getOrCreateNoiseChunk(c -> shared);
        // Rules may raise the ground (badlands pillars, icebergs) or open it (a swamp's water, powder
        // snow): each block they set updates the chunk's heightmaps (ProtoChunk.setBlockState at the
        // noise status), no priming again after them.
        //? if >=26.2 {
        /*// Since 26.2 the rules take the biomes that can appear (null: any) instead of the registry.
        surface.buildSurface(chunk, new WorldGenerationContext(surface, level), level.getChunkSource().randomState(),
                level.structureManager(), surfaceBiomes, Blender.empty(), null);
        *///?} else {
        surface.buildSurface(chunk, new WorldGenerationContext(surface, level), level.getChunkSource().randomState(),
                level.structureManager(), surfaceBiomes, level.registryAccess().registryOrThrow(Registries.BIOME),
                Blender.empty());
        //?}
        //?}
    }

    //? if >=26.3 {
    /*/^*
     * The stand-in's top and filler from the material rules, column by column
     * ({@link SurfaceColumns}): 26.3's buildSurface asks for a noise chunk of
     * the real generation. The eroded badlands' pillars raise the column with
     * the dimension's default block.
     ^/
    private void layGroundByColumns(ProtoChunk chunk) {
        int chunkX = Mc.chunkX(chunk.getPos());
        int chunkZ = Mc.chunkZ(chunk.getPos());
        if (!columnsTried) {
            columnsTried = true;
            columns = SurfaceColumns.create(level, surface, null, surfaceBiomes::getBiome, fluid, seaLevel);
        }
        if (columns == null) {
            throw new IllegalStateException("the surface rules do not run column by column on 26.3");
        }
        int[] heights = new int[256];
        int lowest = Integer.MAX_VALUE;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int h = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z) + 1;
                heights[z * 16 + x] = h;
                lowest = Math.min(lowest, h);
            }
        }
        int bottom = Math.max(level.getMinBuildHeight(), Math.floorDiv(lowest - RulesStandIn.RULES_DEPTH, 16) * 16);
        columns.chunk(heights);
        BlockState[] out = new BlockState[2];
        BlockState stone = surface.generatorSettings().value().defaultBlock();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        try {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int h = heights[z * 16 + x];
                    int raised = columns.column((chunkX << 4) + x, (chunkZ << 4) + z, h, bottom, out);
                    for (int y = h; y < raised - 2; y++) {
                        chunk.setBlockState(pos.set(x, y, z), stone);
                    }
                    chunk.setBlockState(pos.set(x, raised - 1, z), out[0]);
                    chunk.setBlockState(pos.set(x, raised - 2, z), out[1]);
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
    *///?}

    /** The noise chunk the surface rules share for the tile, made at the first chunk asked. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private NoiseChunk noiseChunk(int chunkX, int chunkZ) {
        if (noiseChunk == null) {
            noiseChunk = SurfaceInputs.surfaceNoise(level, surface, fluid, seaLevel, chunkX, chunkZ);
        }
        return noiseChunk;
    }

    /**
     * The biome source's biome of a quart column, sampled once per tile at
     * the height first asked (the ground's: a stand-in's own biomes, then its
     * surface rules near the ground). Sampled per quart in three dimensions,
     * as the game's zoom asks, the surface rules took 30 ms a chunk in the
     * user's pack: each climate sample there costs about half a millisecond.
     * The surface has no underground biome to miss.
     */
    private net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> quartBiome(int qx, int qy, int qz) {
        long key = ChunkPos.asLong(qx, qz);
        var biome = quarts.get(key);
        if (biome == null) {
            biome = Mc.noiseBiome(biomes, qx, qy, qz, sampler);
            quarts.put(key, biome);
        }
        return biome;
    }

    /**
     * The tile's top and filler blocks of a surfaced chunk's cells, from each
     * cell's {@link RulesStandIn#ruled} column (its top block and the one
     * under it). The surface rules lay no snow: the game's snow layers come
     * with a feature (freeze_top_layer), so above the sea a cell cold enough
     * to snow keeps a snow top over the rules' block, as the guess had it.
     */
    private void readCells(ProtoChunk chunk, int[] heights) {
        int chunkX = Mc.chunkX(chunk.getPos());
        int chunkZ = Mc.chunkZ(chunk.getPos());
        int lx = chunkX - (x0 >> 4);
        int lz = chunkZ - (z0 >> 4);
        cellsRead[lz * PreviewTile.CHUNKS + lx] = true;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int per = 16 / PreviewTile.GRID;
        for (int gz = 0; gz < per; gz++) {
            for (int gx = 0; gx < per; gx++) {
                int cx = lx * per + gx;
                int cz = lz * per + gz;
                if (keepCells != null && keepCells[cz * PreviewTile.CELLS + cx]) {
                    continue;
                }
                int x = gx * PreviewTile.GRID + PreviewTile.GRID / 2;
                int z = gz * PreviewTile.GRID + PreviewTile.GRID / 2;
                int y = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z); // the top block itself
                int top = id(chunk.getBlockState(pos.set(x, y, z)));
                int filler = id(chunk.getBlockState(pos.set(x, y - 1, z)));
                int[] snowed = snow(chunkX, chunkZ, gx, gz, heights, top, filler);
                tile.setCell(cx, cz, snowed[0], snowed[1]);
            }
        }
    }

    /**
     * A cell's top and filler with the snow the surface rules do not lay:
     * above the sea a cell cold enough to snow keeps a snow top over the
     * rules' block, as the guess had it (the game's snow layers come with a
     * feature, freeze_top_layer).
     */
    private int[] snow(int chunkX, int chunkZ, int gx, int gz, int[] heights, int top, int filler) {
        int highest = Integer.MIN_VALUE;
        for (int hz = gz * PreviewTile.GRID; hz < (gz + 1) * PreviewTile.GRID; hz++) {
            for (int hx = gx * PreviewTile.GRID; hx < (gx + 1) * PreviewTile.GRID; hx++) {
                highest = Math.max(highest, heights[hz * 16 + hx]);
            }
        }
        int bx = (chunkX << 4) + gx * PreviewTile.GRID + PreviewTile.GRID / 2;
        int bz = (chunkZ << 4) + gz * PreviewTile.GRID + PreviewTile.GRID / 2;
        if (highest > seaLevel && GeneratorTerrain.snows(level)
                && Mc.coldEnoughToSnow(quartBiome(QuartPos.fromBlock(bx), QuartPos.fromBlock(highest), QuartPos.fromBlock(bz))
                .value(), new BlockPos(bx, highest, bz), seaLevel)) {
            return new int[]{id(Blocks.SNOW_BLOCK.defaultBlockState()), top};
        }
        return new int[]{top, filler};
    }

    int id(BlockState state) {
        return world.blockStates().id(BlockKeys.key(state));
    }

    Palettes palettes() {
        if (palettes == null) {
            palettes = new Palettes(level);
        }
        return palettes;
    }
}
