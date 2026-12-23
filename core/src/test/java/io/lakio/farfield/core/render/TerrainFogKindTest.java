package io.lakio.farfield.core.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TerrainFogKindTest {

    /** A render distance of 8 chunks: the far plane the game gives its terrain fog setup. */
    private static final float FAR = 128.0F;

    private static TerrainFogKind open(float start, float end) {
        return TerrainFogKind.of(start, end, FAR, false, false, false);
    }

    @Test
    void theGamesNormalFogEndsAtTheEdge() {
        // Vanilla's normal branch: from the far plane less a tenth (4 to 64 blocks) to the far plane.
        assertEquals(TerrainFogKind.EDGE, open(115.2F, 128.0F));
    }

    @Test
    void aModsFogInTheLastTenthIsTheEdgesFog() {
        assertEquals(TerrainFogKind.EDGE, open(60.0F, 116.0F));
    }

    @Test
    void theEdgeStartsAtNineTenthsOfTheFarPlane() {
        assertEquals(TerrainFogKind.EDGE, open(10.0F, FAR * 0.9F));
    }

    @Test
    void aModsFogEndingCloserIsItsThickAir() {
        assertEquals(TerrainFogKind.MOD_THICK, open(10.0F, 80.0F));
    }

    @Test
    void aFogPastTheFarPlaneIsLeftAlone() {
        assertEquals(TerrainFogKind.OTHER, open(10.0F, 200.0F));
    }

    @Test
    void theDimensionsThickFogAsTheGameSetsIt() {
        assertEquals(TerrainFogKind.THICK, TerrainFogKind.of(FAR * 0.05F, 64.0F, FAR, false, true, false));
    }

    @Test
    void theThickFogStopsAt192Blocks() {
        float far = 512.0F;
        assertEquals(TerrainFogKind.THICK, TerrainFogKind.of(far * 0.05F, 96.0F, far, false, true, false));
    }

    @Test
    void aFluidComesFirst() {
        assertEquals(TerrainFogKind.FLUID, TerrainFogKind.of(FAR * 0.05F, 64.0F, FAR, true, true, false));
        assertEquals(TerrainFogKind.FLUID, TerrainFogKind.of(0.0F, 2.0F, FAR, true, false, false));
    }

    @Test
    void theLodsTakeTheFogOfBlindnessOrDarkness() {
        // Vanilla's: blindness from 1.25 to 5 blocks, darkness from 11.25 to 15 at its darkest, both
        // eased from the far plane.
        assertTrue(TerrainFogKind.of(1.25F, 5.0F, FAR, false, false, true).takenByLods(false));
        assertTrue(TerrainFogKind.of(11.25F, 15.0F, FAR, false, false, true).takenByLods(false));
        assertTrue(TerrainFogKind.of(96.0F, 128.0F, FAR, false, false, true).takenByLods(false));
    }

    @Test
    void aThickFogAskedThatAModOpenedToTheEdgeMovesOutAsTheThickFog() {
        // Nether Overworld 1.0.0 on 1.21.1: the game asks for the Nether's thick fog, and the mod sets
        // its own from the far plane less a tenth to the far plane, the game's terrain then ending in fog.
        assertEquals(TerrainFogKind.THICK_OPENED, TerrainFogKind.of(115.2F, 128.0F, FAR, false, true, false));
    }

    @Test
    void theLodsTakeTheFogOfBlindnessWhereTheGameAskedForThickFog() {
        assertTrue(TerrainFogKind.of(1.25F, 5.0F, FAR, false, true, true).takenByLods(false));
        assertTrue(TerrainFogKind.of(115.2F, 128.0F, FAR, false, true, true).takenByLods(false));
    }

    @Test
    void theGamesOwnThickFogIsNeverReadAsOpened() {
        // Every render distance from 2 to 32 chunks: the thick fog ends at most at half the far plane.
        for (int chunks = 2; chunks <= 32; chunks++) {
            float far = chunks * 16.0F;
            float end = Math.min(far, 192.0F) * 0.5F;
            assertEquals(TerrainFogKind.THICK, TerrainFogKind.of(far * 0.05F, end, far, false, true, false),
                    "far plane " + far);
        }
    }

    @Test
    void aThickFogAskedThatAModMadeThickerIsLeftAlone() {
        assertEquals(TerrainFogKind.OTHER, TerrainFogKind.of(2.0F, 30.0F, FAR, false, true, false));
    }

    @Test
    void theLodsTakeAFluidsFogAndTheThickFogsNotMovedOut() {
        assertTrue(TerrainFogKind.FLUID.takenByLods(false));
        assertTrue(TerrainFogKind.THICK.takenByLods(false));
        assertTrue(TerrainFogKind.THICK_OPENED.takenByLods(false));
        assertTrue(TerrainFogKind.MOD_THICK.takenByLods(false));
    }

    @Test
    void theLodsKeepTheirOwnFogOnceTheGamesMovedOut() {
        assertFalse(TerrainFogKind.EDGE.takenByLods(true));
        assertFalse(TerrainFogKind.THICK.takenByLods(true));
        assertFalse(TerrainFogKind.THICK_OPENED.takenByLods(true));
        assertFalse(TerrainFogKind.MOD_THICK.takenByLods(true));
    }

    @Test
    void theLodsKeepTheirOwnFogUnderTheEdgesFogAndOneLeftAlone() {
        assertFalse(TerrainFogKind.EDGE.takenByLods(false));
        assertFalse(TerrainFogKind.OTHER.takenByLods(false));
    }
}
