package io.lakio.farfield.server;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.core.preview.PreviewPyramid;
import io.lakio.farfield.core.util.Renewed;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

/**
 * Copies of a generator with its own terrain, for the far tiles (ADR-202).
 * Such a generator may keep all it computes for the places it is asked. That
 * suits a game that generates around its players; a far tile's samples lie
 * thousands of blocks apart, each on new ground, and a few dozen tiles filled
 * the heap. So the far tiles ask a copy, let go with all it kept after a few
 * quarters.
 *
 * <p>A copy is made as the game makes the generator when it opens the world:
 * read from its saved form, then given the world's seed with its structures.
 */
final class GeneratorCopies {

    /**
     * Quarters a copy serves. Archipelago World keeps up to about 67 MB for
     * each; a copy takes a few milliseconds to make, a quarter about 200.
     */
    private static final int QUARTERS = 4;

    private final ServerLevel level;
    private final AskedGenerator own;
    private final GeneratorTerrain.Look look;
    private final boolean fluid;
    private final Climate.Sampler sampler;
    private final Renewed<AskedGenerator> copies = new Renewed<>(QUARTERS, this::make);
    private volatile boolean refused;
    private boolean told;

    GeneratorCopies(ServerLevel level, AskedGenerator own, GeneratorTerrain.Look look, boolean fluid,
                    Climate.Sampler sampler) {
        this.level = level;
        this.own = own;
        this.look = look;
        this.fluid = fluid;
        this.sampler = sampler;
    }

    /** The generator to ask for one quarter of a far tile: the world's own when it has no terrain of its own. */
    AskedGenerator next() {
        return own.terrain() == null || refused ? own : copies.next();
    }

    /** No far quarter is left to build: the last copy goes, unless the mod itself holds what it kept. */
    void drop() {
        copies.drop();
    }

    private AskedGenerator make() {
        if (refused) {
            return own;
        }
        try {
            long start = System.nanoTime();
            var ops = RegistryOps.create(NbtOps.INSTANCE, level.registryAccess());
            var saved = ChunkGenerator.CODEC.encodeStart(ops, own.generator());
            var read = ChunkGenerator.CODEC.parse(ops, saved.result().orElseThrow(
                    () -> new IllegalStateException("not saved: " + saved.error())));
            NoiseBasedChunkGenerator generator = (NoiseBasedChunkGenerator) read.result().orElseThrow(
                    () -> new IllegalStateException("not read back: " + read.error()));
            generator.createState(level.registryAccess().lookup(Registries.STRUCTURE_SET).orElseThrow(),
                    level.getChunkSource().randomState(), level.getSeed());
            AskedGenerator copy = new AskedGenerator(generator, generator.getBiomeSource(),
                    new GeneratorTerrain(level, generator, look, fluid));
            int other = differences(copy);
            if (other > 0) {
                throw new IllegalStateException(other + " of " + GeneratorTerrain.PLACES
                        + " places have another height or biome");
            }
            if (!told) {
                told = true;
                Farfield.LOG.info("Noise preview of {}: tiles of level {} and up ask a copy of its generator, a new"
                        + " one every {} quarters (ADR-202), the first made in {} ms", level.dimension().location(),
                        PreviewPyramid.GROUND_ONLY, QUARTERS, (System.nanoTime() - start) / 1_000_000);
            }
            return copy;
        } catch (RuntimeException | LinkageError e) {
            refused = true;
            Farfield.LOG.warn("Noise preview of {}: its generator cannot be copied, the far tiles ask the world's own;"
                    + " it may keep much memory at a long draw distance", level.dimension().location(), e);
            return own;
        }
    }

    /** At how many of the places a generator is looked at the copy answers another height or biome. */
    private int differences(AskedGenerator copy) {
        int count = 0;
        for (int i = 0; i < GeneratorTerrain.PLACES; i++) {
            int x = GeneratorTerrain.placeX(i);
            int z = GeneratorTerrain.placeZ(i);
            int height = own.terrain().height(x, z);
            if (copy.terrain().height(x, z) != height || !biome(copy, x, height, z).equals(biome(own, x, height, z))) {
                count++;
            }
        }
        return count;
    }

    private Object biome(AskedGenerator asked, int x, int y, int z) {
        return Mc.noiseBiome(asked.biomes(), QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z),
                sampler);
    }
}
