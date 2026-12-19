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
        assertEquals(20f - 4f, FogHandOff.movedStart(20, ENDLESS, 20f, true));
        assertEquals(512f * 0.6f, FogHandOff.movedStart(256, ENDLESS, 512f, false));
    }

    /** Fog's defaults at a render distance of 8: 10 % to 85 % of the far plane. */
    @Test
    void aShareFogKeepsItsSharesOfTheFogDistance() {
        assertEquals(409.6f, FogHandOff.scaledStart(12.8f, 108.8f, FAR_PLANE, 4096, ENDLESS), 0.01f);
        assertEquals(3481.6f, FogHandOff.scaledEnd(108.8f, FAR_PLANE, 4096, ENDLESS), 0.01f);
    }

    /** Its rain brings the end to 76.5 % of the far plane, underground halves both. */
    @Test
    void aShareFogStaysThickerInRainAndUnderground() {
        assertEquals(3133.44f, FogHandOff.scaledEnd(97.92f, FAR_PLANE, 4096, ENDLESS), 0.01f);
        assertEquals(204.8f, FogHandOff.scaledStart(6.4f, 54.4f, FAR_PLANE, 4096, ENDLESS), 0.01f);
        assertEquals(1740.8f, FogHandOff.scaledEnd(54.4f, FAR_PLANE, 4096, ENDLESS), 0.01f);
    }

    @Test
    void aShareFogIsNeverCloserThanTheModsOwn() {
        assertEquals(51.2f, FogHandOff.scaledStart(51.2f, 435.2f, 512f, 256, ENDLESS), 0.01f);
        assertEquals(435.2f, FogHandOff.scaledEnd(435.2f, 512f, 256, ENDLESS), 0.01f);
    }

    /** Fog's defaults at a render distance of 8, in a world whose view stops at 512 blocks. */
    @Test
    void aWrappedWorldsShareFogTurnsOpaqueBeforeItsViewStops() {
        assertEquals(435.2f, FogHandOff.scaledEnd(108.8f, FAR_PLANE, 4096, 512), 0.01f);
        assertEquals(51.2f, FogHandOff.scaledStart(12.8f, 108.8f, FAR_PLANE, 4096, 512), 0.01f);
    }

    @Test
    void aShareFogNeverStartsPastItsEnd() {
        // Fog blends its distances over a few frames after a dimension change, an end before its start once.
        assertEquals(FogHandOff.scaledEnd(2.17f, FAR_PLANE, 4096, ENDLESS),
                FogHandOff.scaledStart(12.8f, 2.17f, FAR_PLANE, 4096, ENDLESS), 0.01f);
    }

    @Test
    void aShareFogGoesWithTheFogTurnedOff() {
        assertEquals(FogHandOff.movedStart(RenderConfig.FOG_OFF, ENDLESS, FAR_PLANE, true),
                FogHandOff.scaledStart(12.8f, 108.8f, FAR_PLANE, RenderConfig.FOG_OFF, ENDLESS));
        assertEquals(FogHandOff.movedEnd(RenderConfig.FOG_OFF, ENDLESS, FAR_PLANE),
                FogHandOff.scaledEnd(108.8f, FAR_PLANE, RenderConfig.FOG_OFF, ENDLESS));
    }

    @Test
    void aModsFogIsAskedAtTheFogDistance() {
        assertEquals(4096f, FogHandOff.askedDistance(4096, ENDLESS, FAR_PLANE));
        assertEquals(512f, FogHandOff.askedDistance(4096, 512, FAR_PLANE));
    }

    @Test
    void withTheFogTurnedOffAModsFogIsAskedAtTheDefaultDistance() {
        // Asked somewhere finite, so a fog that follows the render distance is told from a constant one.
        assertEquals((float) RenderConfig.DEFAULT_FOG_DISTANCE,
                FogHandOff.askedDistance(RenderConfig.FOG_OFF, ENDLESS, FAR_PLANE));
    }

    @Test
    void aFogThatFollowsTheRenderDistanceGoesWithTheFogTurnedOff() {
        assertEquals(FogHandOff.movedStart(RenderConfig.FOG_OFF, ENDLESS, FAR_PLANE, true),
                FogHandOff.followedStart(32f, RenderConfig.FOG_OFF));
        assertEquals(FogHandOff.movedEnd(RenderConfig.FOG_OFF, ENDLESS, FAR_PLANE),
                FogHandOff.followedEnd(3686.4f, RenderConfig.FOG_OFF));
    }

    @Test
    void theFogTurnedOffStartsPastAnythingDrawn() {
        float start = FogHandOff.movedStart(RenderConfig.FOG_OFF, ENDLESS, FAR_PLANE, true);
        assertTrue(start >= RenderConfig.MAX_FOG_DISTANCE * 8.0);
        assertEquals(start * 2, FogHandOff.movedEnd(RenderConfig.FOG_OFF, ENDLESS, FAR_PLANE));
        // Off in a world that wraps around too.
        assertEquals(start, FogHandOff.movedStart(RenderConfig.FOG_OFF, 512, FAR_PLANE, true));
    }

    @Test
    void theFogSetupIsGivenTheFogDistanceInChunks() {
        assertEquals(256, FogHandOff.setupChunks(8, 4096, ENDLESS));
        // Rounded up, so a fog that follows the render distance reaches the LOD fog's end.
        assertEquals(257, FogHandOff.setupChunks(8, 4100, ENDLESS));
    }

    @Test
    void theFogSetupIsGivenWhereAWrappedWorldStopsTheView() {
        assertEquals(32, FogHandOff.setupChunks(8, 4096, 512));
    }

    @Test
    void theFogSetupIsNeverGivenLessThanTheRenderDistance() {
        assertEquals(8, FogHandOff.setupChunks(8, 64, ENDLESS));
    }

    @Test
    void aThickFogLeftAtVanillaKeepsTheRenderDistance() {
        assertEquals(8, FogHandOff.setupChunks(8, RenderConfig.FOG_VANILLA, ENDLESS));
    }

    @Test
    void withTheFogTurnedOffTheFogSetupIsGivenADistancePastAnythingDrawn() {
        int chunks = FogHandOff.setupChunks(8, RenderConfig.FOG_OFF, ENDLESS);
        assertTrue(chunks * 16f >= FogHandOff.movedEnd(RenderConfig.FOG_OFF, ENDLESS, FAR_PLANE));
        // The game and the mods multiply it by 16 as an int.
        assertTrue(chunks * 16L <= Integer.MAX_VALUE);
    }

    @Test
    void anAmbienceFogShortenedToTheGivenDistanceIsTheEdgesFog() {
        // BCLib shortens the End's ambience fog to the distance the setup was given: 384 blocks.
        assertFalse(FogHandOff.isModThickAmbience(384f, FAR_PLANE, 384f));
        assertFalse(FogHandOff.isModThickAmbience(115.2f, FAR_PLANE, FAR_PLANE));
    }

    @Test
    void anAmbienceFogShortenedToTheGamesRenderDistanceIsTheEdgesFog() {
        // A mod that reads the render distance from the game's options, not from the setup.
        assertFalse(FogHandOff.isModThickAmbience(380f, 384f, 2048f));
    }

    @Test
    void anAmbienceFogShortenedCloserIsAModsThickAir() {
        assertTrue(FogHandOff.isModThickAmbience(64f, FAR_PLANE, FAR_PLANE));
        assertTrue(FogHandOff.isModThickAmbience(200f, FAR_PLANE, 384f));
    }

    @Test
    void anAmbienceFogEndingFarIsNotThick() {
        // The game's own ambience fog, and rain's, end at 768 blocks or more.
        assertFalse(FogHandOff.isModThickAmbience(1024f, FAR_PLANE, FAR_PLANE));
        assertFalse(FogHandOff.isModThickAmbience(768f, FAR_PLANE, 4096f));
    }
}
