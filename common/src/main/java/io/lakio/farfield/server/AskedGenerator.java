package io.lakio.farfield.server;

import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

/**
 * The generator a tile is built from: the world's own, or a copy of it
 * ({@link GeneratorCopies}).
 *
 * @param terrain its own ground; null where the noise router tells it (ADR-199)
 */
record AskedGenerator(NoiseBasedChunkGenerator generator, BiomeSource biomes, GeneratorTerrain terrain) {
}
