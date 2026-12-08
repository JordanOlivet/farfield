package io.lakio.farfield.core.render;

import io.lakio.farfield.core.config.RenderConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FogHandOffTest {

    /** A render distance of 8 chunks. */
    private static final float FAR_PLANE = 128f;

    /** A world that does not wrap around: nothing stops the view. */
    private static final double ENDLESS = Double.POSITIVE_INFINITY;

    @Test
    void theGamesOwnFogIsTheEdgesFog() {
        assertTrue(FogHandOff.isEdgeFog(FAR_PLANE, FAR_PLANE));
        assertTrue(FogHandOff.isEdgeFog(FAR_PLANE * 0.9f, FAR_PLANE));
    }

    @Test
    void aFogEndingCloserOrPastTheFarPlaneIsNotTheEdgesFog() {
        assertFalse(FogHandOff.isEdgeFog(FAR_PLANE * 0.85f, FAR_PLANE));
        assertFalse(FogHandOff.isEdgeFog(FAR_PLANE * 1.5f, FAR_PLANE));
    }

    @Test
    void theMovedFogEndsAtTheFogDistanceAndStartsAtSixtyPercent() {
        assertEquals(4096f, FogHandOff.movedEnd(4096, ENDLESS, FAR_PLANE));
        assertEquals(4096f * 0.6f, FogHandOff.movedStart(4096, ENDLESS, FAR_PLANE, true));
        assertEquals(4096f * 0.6f, FogHandOff.movedStart(4096, ENDLESS, FAR_PLANE, false));
    }

    @Test
    void aWrappedWorldsFogTurnsOpaqueWhereItsViewStops() {
        assertEquals(512f, FogHandOff.movedEnd(4096, 512, FAR_PLANE));
        assertEquals(256f, FogHandOff.movedEnd(256, 512, FAR_PLANE));
        assertEquals(512f, FogHandOff.movedEnd(4096, 300, 512f));
        assertEquals(512f * 0.6f, FogHandOff.movedStart(4096, 512, FAR_PLANE, true));
    }

    @Test
    void theMovedFogNeverEndsBeforeTheFarPlane() {
        assertEquals(512f, FogHandOff.movedEnd(256, ENDLESS, 512f));
    }

    @Test
    void normalFogNeverStartsBeforeVanillasOwn() {
        // Vanilla's start: the far plane less a tenth of it, 4 to 64 blocks.
        assertEquals(512f - 51.2f, FogHandOff.movedStart(256, ENDLESS, 512f, true));
        assertEquals(2048f - 64f, FogHandOff.movedStart(256, ENDLESS, 2048f, true));
        assertEquals(512f * 0.6f, FogHandOff.movedStart(256, ENDLESS, 512f, false));
    }

    @Test
    void theFogTurnedOffStartsPastAnythingDrawn() {
        float start = FogHandOff.movedStart(RenderConfig.FOG_OFF, ENDLESS, FAR_PLANE, true);
        assertTrue(start >= RenderConfig.MAX_FOG_DISTANCE * 8.0);
        assertEquals(start * 2, FogHandOff.movedEnd(RenderConfig.FOG_OFF, ENDLESS, FAR_PLANE));
        // Off in a world that wraps around too.
        assertEquals(start, FogHandOff.movedStart(RenderConfig.FOG_OFF, 512, FAR_PLANE, true));
    }
}
