package io.lakio.farfield.server;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.core.preview.TerrainSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The ground of a generator with its own terrain (ADR-199, ADR-200), laid by
 * its own surface step on the preview's stand-in chunk: the game's rules, then
 * whatever the generator changes after them.
 *
 * <p>The game's rules skip what lies under the preliminary surface, which it
 * estimates from the noise. The game's own terrain stays above it, so the
 * preview does without that estimate elsewhere ({@link SurfaceInputs}); such a
 * generator ignores the noise, and its ground is often under it, left in bare
 * stone for its own step to cover. The estimate is therefore computed here.
 */
final class GeneratorSurface {

    /** Dimensions told once per server: the step runs, or it failed. */
    private static final Set<String> TOLD = ConcurrentHashMap.newKeySet();
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();

    private final ServerLevel level;
    private final NoiseBasedChunkGenerator generator;
    private final BlockState fluid;
    private final int seaLevel;
    private final FeatureSandbox sandbox;
    /** Shared by the tile's chunks: it keeps the estimates it made. */
    private NoiseChunk noise;

    private GeneratorSurface(ServerLevel level, NoiseBasedChunkGenerator generator, BiomeManager biomes,
                             BlockState fluid, int seaLevel) {
        this.level = level;
        this.generator = generator;
        this.fluid = fluid;
        this.seaLevel = seaLevel;
        sandbox = new FeatureSandbox(level, key -> {
            throw new IllegalStateException("the surface step asked for chunk " + ChunkPos.getX(key) + " "
                    + ChunkPos.getZ(key) + ", which the preview does not have");
        }, biomes);
    }

    /** The surface step for one tile; null when the generator keeps the game's terrain, or when its step failed here. */
    static GeneratorSurface of(ServerLevel level, NoiseBasedChunkGenerator generator, BiomeManager biomes,
                               BlockState fluid, int seaLevel) {
        //? if >=26.3 {
        /*return null; // 26.3: the surface step asks for a noise chunk of the real generation (SurfaceColumns)
        *///?} else {
        if (FAILED.contains(level.dimension().location().toString())
                || GeneratorTerrain.look(level, generator).source() != TerrainSource.GENERATOR) {
            return null;
        }
        return new GeneratorSurface(level, generator, biomes, fluid, seaLevel);
        //?}
    }

    /** Runs the generator's surface step on a rules' stand-in ({@link RulesStandIn}). */
    void lay(ProtoChunk chunk) {
        //? if <26.3 {
        ChunkPos pos = chunk.getPos();
        if (noise == null) {
            noise = SurfaceInputs.estimatingNoise(level, generator, fluid, seaLevel, Mc.chunkX(pos), Mc.chunkZ(pos));
        }
        chunk.getOrCreateNoiseChunk(c -> noise);
        if (!(sandbox.only(chunk) instanceof WorldGenRegion region)) {
            throw new IllegalStateException("no generation region over the stand-in world (ADR-178)");
        }
        generator.buildSurface(region, level.structureManager(), level.getChunkSource().randomState(), chunk);
        if (TOLD.add(level.dimension().location().toString())) {
            Farfield.LOG.info("Noise preview of {}: its generator's own surface step lays the ground (ADR-200)",
                    level.dimension().location());
        }
        //?}
    }

    /** Says once that the step failed in this dimension: the game's rules alone lay the ground from now on. */
    void failed(Throwable e) {
        if (FAILED.add(level.dimension().location().toString())) {
            Farfield.LOG.warn("Noise preview of {}: its generator's own surface step failed in the preview's stand-in"
                    + " world; the game's surface rules alone lay the ground from now on",
                    level.dimension().location(), e);
        }
    }
}
