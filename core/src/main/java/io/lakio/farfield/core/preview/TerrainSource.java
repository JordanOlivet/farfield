package io.lakio.farfield.core.preview;

/**
 * Where the preview of a dimension reads the shape of its ground (ADR-199):
 * in the noise the game's generator fills its chunks from, or by asking a
 * generator that fills them its own way.
 */
public enum TerrainSource {
    /** The noise router: the game's own generator, or one that answers the same heights. */
    NOISE,
    /** The generator's own height answer. */
    GENERATOR,
    /** Neither tells the ground: no preview, rather than a terrain the world never has. */
    NONE;

    /**
     * The longest a height may take, in microseconds. A quarter of a tile
     * asks 4,225 of them: two seconds at this limit. The game's own answer
     * takes about 2,300 (ADR-037), the preview's search 25 to 42 (ADR-133).
     */
    public static final double MAX_HEIGHT_MICROS = 500;

    /**
     * @param ownFill       the generator fills its chunks itself
     * @param ownHeight     it answers heights itself too
     * @param sameAsNoise   its heights are those of the noise (read only with {@code ownHeight})
     * @param heightMicros  the time one height takes (read only with {@code ownHeight})
     */
    public static TerrainSource choose(boolean ownFill, boolean ownHeight, boolean sameAsNoise, double heightMicros) {
        if (!ownFill) {
            return NOISE;
        }
        if (!ownHeight) {
            return NONE;
        }
        if (sameAsNoise) {
            return NOISE;
        }
        return heightMicros <= MAX_HEIGHT_MICROS ? GENERATOR : NONE;
    }
}
