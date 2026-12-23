package io.lakio.farfield.core.render;

/**
 * The terrain fog the game's fog setup left on Minecraft 1.20.1 and 1.21.1, as the LOD fog hand-off
 * reads it (ADR-034, ADR-181): what moves out to the LOD fog distance, and what the LODs take as it is.
 */
public enum TerrainFogKind {
    /** The game's normal fog, or a mod's, ending by the edge of the game's terrain: moves out. */
    EDGE,
    /** The dimension's thick fog as the game sets it (the Nether): moves out unless set to vanilla. */
    THICK,
    /**
     * The game asked for thick fog and a mod set one ending by the edge of the game's terrain instead
     * (ADR-193): moves out as the thick fog does, so the edge of the game's terrain does not end in fog.
     */
    THICK_OPENED,
    /** A mod's fog ending closer than the edge: the thick air it wants, taken by the LODs. */
    MOD_THICK,
    /** The camera is in water, lava or powder snow: the LODs take the game's fog. */
    FLUID,
    /** The player has blindness or darkness: the LODs take the game's fog, which hides them (ADR-198). */
    EFFECT,
    /** A thick fog asked that a mod made thicker, or a fog ending past the far plane: left alone. */
    OTHER;

    /**
     * @param start      the fog's start, in blocks, once the game's setup returned
     * @param end        the fog's end, in blocks
     * @param farPlane   the distance the game gave its terrain fog setup
     * @param fluid      the camera is in a fluid
     * @param thickAsked the game asked for thick fog (the dimension's, a boss bar's)
     * @param effect     the player has blindness or darkness
     */
    public static TerrainFogKind of(float start, float end, float farPlane, boolean fluid, boolean thickAsked,
                                    boolean effect) {
        if (fluid) {
            return FLUID;
        }
        // Vanilla's thick branch: from 5 % of the far plane to half of it, at most 192 blocks.
        if (thickAsked && start == farPlane * 0.05F && end == Math.min(farPlane, 192.0F) * 0.5F) {
            return THICK;
        }
        if (effect) {
            return EFFECT;
        }
        if (thickAsked) {
            return FogHandOff.isEdgeFog(end, farPlane) ? THICK_OPENED : OTHER;
        }
        if (FogHandOff.isEdgeFog(end, farPlane)) {
            return EDGE;
        }
        return end < farPlane ? MOD_THICK : OTHER;
    }

    /**
     * Whether the LODs take the game's fog as it is, in the place of their own far fog.
     *
     * @param moved the fog was moved out, or scaled, to the LOD fog distance
     */
    public boolean takenByLods(boolean moved) {
        return switch (this) {
            case FLUID, EFFECT -> true;
            case THICK, THICK_OPENED, MOD_THICK -> !moved;
            case EDGE, OTHER -> false;
        };
    }
}
