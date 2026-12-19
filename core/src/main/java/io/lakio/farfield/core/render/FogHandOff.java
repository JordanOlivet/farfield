package io.lakio.farfield.core.render;

import io.lakio.farfield.core.config.RenderConfig;

/**
 * The distances of the fog hand-off with the game's terrain (ADR-011): where
 * the game's terrain fog goes while LODs are drawn. The game's own fog, and a
 * mod's that still ends by the edge of the game's terrain, moves out to the
 * player's fog distance (ADR-034, ADR-181).
 */
public final class FogHandOff {

    /** A fog ending at least this far, as a share of the far plane, is the edge's fog (ADR-181). */
    private static final float EDGE_FOG = 0.9f;

    /**
     * Fog distance meaning no fog: beyond anything drawn, the LODs' farthest
     * extent included (ADR-143): a lower value would begin, past 16 million
     * blocks drawn, nearer than the farthest fog shown (60 % of the distance),
     * and hiding the fog would show more of it.
     */
    private static final float NO_FOG = (float) (RenderConfig.MAX_FOG_DISTANCE * 8.0);

    private FogHandOff() {
    }

    /** Where the game's own terrain fog starts: the far plane less a tenth of it, 4 to 64 blocks. */
    public static float gameStart(float farPlane) {
        return farPlane - Math.max(4f, Math.min(64f, farPlane / 10f));
    }

    /** Whether a fog ending at {@code end} hides the edge of the game's terrain, as the game's own does. */
    public static boolean isEdgeFog(float end, float farPlane) {
        return end >= farPlane * EDGE_FOG && end <= farPlane;
    }

    /**
     * Where the moved fog starts: at 60 % of its end; for normal fog never
     * before vanilla's own fog start, so near terrain stays as clear as
     * without LODs.
     *
     * @param distance the player's fog distance in blocks, or {@link RenderConfig#FOG_OFF}
     * @param reach    how far the world lets a view reach, in blocks (ADR-191)
     * @param normal   the fog of a dimension without thick fog
     */
    public static float movedStart(int distance, double reach, float farPlane, boolean normal) {
        if (distance == RenderConfig.FOG_OFF) {
            return NO_FOG;
        }
        float end = movedEnd(distance, reach, farPlane);
        float start = end * 0.6f;
        if (normal) {
            start = Math.max(start, gameStart(farPlane));
        }
        return Math.min(start, end);
    }

    /**
     * Where the moved fog is opaque: at the fog distance, or where a world
     * that wraps around stops the view (ADR-191), never closer than the far
     * plane. The fog turned off stays off in such a world too.
     */
    public static float movedEnd(int distance, double reach, float farPlane) {
        if (distance == RenderConfig.FOG_OFF) {
            return NO_FOG * 2;
        }
        return Math.max((float) Math.min(distance, reach), farPlane);
    }

    /**
     * Where a fog set as shares of the far plane starts once the LODs are
     * drawn (ADR-192): at the same share of the moved fog's end, so the mod's
     * fog keeps its shape, its rain and its caves over the LODs; never past
     * where it is opaque, as the moved fog.
     *
     * @param start where the mod's fog starts, in blocks
     * @param end   where it is opaque, in blocks
     * @param reach how far the world lets a view reach, in blocks (ADR-191)
     */
    public static float scaledStart(float start, float end, float farPlane, int distance, double reach) {
        if (distance == RenderConfig.FOG_OFF) {
            return NO_FOG;
        }
        return Math.min(start / farPlane * movedEnd(distance, reach, farPlane),
                scaledEnd(end, farPlane, distance, reach));
    }

    /**
     * Where that fog is opaque: at its share of the moved fog's end, so in a
     * world that wraps around before the view stops, as the moved fog.
     */
    public static float scaledEnd(float end, float farPlane, int distance, double reach) {
        if (distance == RenderConfig.FOG_OFF) {
            return NO_FOG * 2;
        }
        return end / farPlane * movedEnd(distance, reach, farPlane);
    }

    /**
     * The distance another mod's fog is asked at, in the place of the far plane (ADR-196): the moved
     * fog's end. With the fog turned off, the default fog distance's, so that a fog that follows the
     * render distance is still told from a constant one, and goes with the fog.
     */
    public static float askedDistance(int distance, double reach, float farPlane) {
        return movedEnd(distance == RenderConfig.FOG_OFF ? RenderConfig.DEFAULT_FOG_DISTANCE : distance, reach,
                farPlane);
    }

    /**
     * Where a mod's fog that follows the render distance starts (ADR-196): where the game's setup put it
     * when asked at {@link #askedDistance}; past anything drawn with the fog turned off, as the game's.
     */
    public static float followedStart(float answerStart, int distance) {
        return distance == RenderConfig.FOG_OFF ? NO_FOG : answerStart;
    }

    /** Where that fog is opaque. */
    public static float followedEnd(float answerEnd, int distance) {
        return distance == RenderConfig.FOG_OFF ? NO_FOG * 2 : answerEnd;
    }

    /**
     * The render distance, in chunks, the game's fog setup is given while the LODs are drawn, on 1.21.11
     * and later (ADR-197): the moved fog's end, rounded up, so a mod's fog that follows the render
     * distance comes out at the LOD fog distance, and a constant one comes out the same. A thick fog left
     * at vanilla keeps the game's render distance, as the moved fog never ends before the far plane.
     *
     * @param chunks   the game's render distance, in chunks
     * @param distance the player's fog distance in blocks, {@link RenderConfig#FOG_OFF} or
     *                 {@link RenderConfig#FOG_VANILLA}
     * @param reach    how far the world lets a view reach, in blocks (ADR-191)
     */
    public static int setupChunks(int chunks, int distance, double reach) {
        return (int) Math.ceil(movedEnd(distance, reach, chunks * 16f) / 16f);
    }

    /**
     * An ambience fog ending closer than this is thick: a dimension's own (the Nether's 96 blocks; the
     * Overworld's ends at 1024, rain's at 768 or more), or one a mod shortened (ADR-184).
     */
    public static final float THICK_AMBIENCE_END = 512f;

    /**
     * Whether an ambience fog a mod shortened, in a dimension without thick fog of its own, is a thick
     * air the mod wants rather than the edge's fog (ADR-184): it ends closer than the edge of the game's
     * far plane and of the render distance the setup was given, which is the LOD fog's end on 1.21.11 and
     * later (ADR-197). A mod may measure its fog from either: from the setup's, or from the game's options.
     *
     * @param farPlaneBlocks      the game's render distance, in blocks
     * @param setupDistanceBlocks the render distance the game's fog setup was given, in blocks
     */
    public static boolean isModThickAmbience(float end, float farPlaneBlocks, float setupDistanceBlocks) {
        return end < THICK_AMBIENCE_END && !isEdgeFog(end, farPlaneBlocks) && !isEdgeFog(end, setupDistanceBlocks);
    }
}
