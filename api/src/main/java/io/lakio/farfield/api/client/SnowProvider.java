package io.lakio.farfield.api.client;

/**
 * A seasons mod's snow, per biome, for Farfield's far terrain (the LODs).
 * Farfield asks it on the render thread, once a second for each biome of
 * the world, and draws a top block of the LODs as snow when it stands at or
 * above the biome's snow line, or when the biome's cover is above a draw
 * fixed by the block's position (0 to 99). Since Farfield 1.4.0.
 *
 * <p>Keep both calls cheap and free of side effects: a world has some dozens
 * of biomes, a large pack some hundreds. A call that throws is logged once,
 * and Farfield falls back to its own guess from the game's precipitation.
 */
public interface SnowProvider {

    /** {@link #snowLine} for a biome without a snow line. */
    int NO_LINE = Integer.MAX_VALUE;

    /**
     * The share of the biome's top blocks that are snow now, 0 to 100.
     *
     * @param biomeId the biome's id, such as {@code minecraft:plains}
     */
    int cover(String biomeId);

    /**
     * The block height from which every top block of the biome is snow, or
     * {@link #NO_LINE}.
     *
     * @param biomeId the biome's id, such as {@code minecraft:plains}
     */
    int snowLine(String biomeId);
}
