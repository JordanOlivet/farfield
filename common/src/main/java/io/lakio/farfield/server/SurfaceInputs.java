package io.lakio.farfield.server;

import io.lakio.farfield.compat.Mc;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.blending.Blender;

/**
 * What the generator's surface rules are given to read in the preview, in
 * place of the real generation's: a noise chunk that computes no density but
 * the estimate {@link GeneratorSurface} needs, and biomes sampled once a
 * quart column.
 */
final class SurfaceInputs {

    private SurfaceInputs() {
    }

    /**
     * A noise chunk for the surface rules of one tile, from chunk (chunkX,
     * chunkZ): it computes no density, the rules ask it only for the
     * preliminary surface level, under which {@code abovePreliminarySurface}
     * fails; the preview reads the top block, above it. Computed, it cost 30
     * to 50 ms a chunk in the user's pack (C2ME's compiled density functions,
     * and nothing cached across chunks), 1 to 3 ms in dev.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static NoiseChunk surfaceNoise(ServerLevel level, NoiseBasedChunkGenerator surface, BlockState fluid,
                                   int seaLevel, int chunkX, int chunkZ) {
        return noise(level, surface, fluid, seaLevel, chunkX, chunkZ, false);
    }

    /** The same with the game's estimate of the preliminary surface, for {@link GeneratorSurface}. */
    static NoiseChunk estimatingNoise(ServerLevel level, NoiseBasedChunkGenerator surface, BlockState fluid,
                                      int seaLevel, int chunkX, int chunkZ) {
        return noise(level, surface, fluid, seaLevel, chunkX, chunkZ, true);
    }

    private static NoiseChunk noise(ServerLevel level, NoiseBasedChunkGenerator surface, BlockState fluid,
                                    int seaLevel, int chunkX, int chunkZ, boolean estimates) {
        //? if >=26.3 {
        /*return null; // 26.3: the material rules read the densities themselves (SurfaceColumns)
        *///?} else {
        var random = level.getChunkSource().randomState();
        {
            var noiseSettings = surface.generatorSettings().value();
            var clamped = noiseSettings.noiseSettings().clampToHeightAccessor(level);
            Aquifer.FluidStatus sea = new Aquifer.FluidStatus(seaLevel,
                    fluid != null ? fluid : Blocks.AIR.defaultBlockState());
            Beardifier none = Mc.emptyBeardifier();
            return estimates
                    ? new NoiseChunk(16 / clamped.getCellWidth(), random, chunkX << 4, chunkZ << 4, clamped,
                    none, noiseSettings, (x, y, z) -> sea, Blender.empty())
                    : new SurfaceNoise(16 / clamped.getCellWidth(), random, chunkX << 4, chunkZ << 4, clamped,
                    none, noiseSettings, (x, y, z) -> sea, level.getMinBuildHeight());
        }
        //?}
    }

    /**
     * The biomes the surface rules read. A named class with a constructor of its own, not an
     * anonymous one: an anonymous class takes its constructor's parameter names from the game's
     * class, and the 1.20.1 game jar CI builds (no recompile there) names both of them alike,
     * which javac refuses.
     */
    static final class SurfaceBiomes extends net.minecraft.world.level.biome.BiomeManager {
        //? if >=26.3 {
        /*SurfaceBiomes(net.minecraft.world.level.biome.BiomeResolver source, long obfuscatedSeed) {
            super(source, obfuscatedSeed);
        }
        *///?} else {
        SurfaceBiomes(net.minecraft.world.level.biome.BiomeManager.NoiseBiomeSource source, long obfuscatedSeed) {
            super(source, obfuscatedSeed);
        }
        //?}
    }

    //? if <26.3 {
    /** A noise chunk for the surface rules alone: every block is above its preliminary surface. */
    private static final class SurfaceNoise extends NoiseChunk {
        private final int bottom;

        SurfaceNoise(int cells, net.minecraft.world.level.levelgen.RandomState random, int x, int z,
                     net.minecraft.world.level.levelgen.NoiseSettings settings, Beardifier beardifier,
                     net.minecraft.world.level.levelgen.NoiseGeneratorSettings generator, Aquifer.FluidPicker fluid,
                     int bottom) {
            super(cells, random, x, z, settings, beardifier, generator, fluid, Blender.empty());
            this.bottom = bottom;
        }

        @Override
        public int preliminarySurfaceLevel(int x, int z) {
            return bottom;
        }
    }
    //?}
}
