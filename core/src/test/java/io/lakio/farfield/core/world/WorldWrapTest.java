package io.lakio.farfield.core.world;

import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static io.lakio.farfield.core.world.WorldWrap.NOT_WHOLE;
import static io.lakio.farfield.core.world.WorldWrap.pack;
import static io.lakio.farfield.core.world.WorldWrap.x;
import static io.lakio.farfield.core.world.WorldWrap.z;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldWrapTest {

    /** Exotic Worlds' small torus preset: X and Z from -512 to 511. */
    private static final WorldWrap SMALL_TORUS = WorldWrap.of(true, -512, 1024, true, -512, 1024, 0);
    /** A cylinder looping on X only, 992 blocks wide: not a multiple of a 64-block section. */
    private static final WorldWrap ODD_CYLINDER = WorldWrap.of(true, -496, 992, false, 0, 0, 0);
    /** A torus whose X moves 64 blocks at each lap along Z. */
    private static final WorldWrap SHIFTED_TORUS = WorldWrap.of(true, -512, 1024, true, -512, 1024, 64);

    @Test
    void foldsPositionsPastEitherEdgeBackIntoTheWorld() {
        assertEquals(pack(-504, 0), SMALL_TORUS.fold(520, 0));
        assertEquals(pack(511, 0), SMALL_TORUS.fold(-513, 0));
        assertEquals(pack(100, -504), SMALL_TORUS.fold(100, 520));
        assertEquals(pack(-512, 511), SMALL_TORUS.fold(-512, 511));
        assertEquals(pack(-512, 511), SMALL_TORUS.fold(-512 + 3 * 1024, 511 - 5 * 1024));
    }

    @Test
    void leavesTheAxisThatDoesNotLoopAlone() {
        assertEquals(pack(-472, 40_000), ODD_CYLINDER.fold(520, 40_000));
        assertEquals(pack(0, -9_999_999), ODD_CYLINDER.fold(992, -9_999_999));
    }

    @Test
    void movesAlongXAtEachLapAlongZ() {
        // The block at (x, z + width) is the block at (x + shift, z).
        assertEquals(pack(64, -512), SHIFTED_TORUS.fold(0, 512));
        assertEquals(pack(-64, -512), SHIFTED_TORUS.fold(0, -1536));
        assertEquals(pack(-480, -512), SHIFTED_TORUS.fold(480, 512));
    }

    @Test
    void foldedPositionsStayInsideTheWorldAndFoldToThemselves() {
        SplittableRandom random = new SplittableRandom(7);
        for (WorldWrap wrap : new WorldWrap[] {SMALL_TORUS, SHIFTED_TORUS}) {
            for (int i = 0; i < 100_000; i++) {
                int x = random.nextInt(-5_000_000, 5_000_000);
                int z = random.nextInt(-5_000_000, 5_000_000);
                long folded = wrap.fold(x, z);
                assertTrue(x(folded) >= -512 && x(folded) < 512, "x " + x(folded));
                assertTrue(z(folded) >= -512 && z(folded) < 512, "z " + z(folded));
                assertEquals(folded, wrap.fold(x(folded), z(folded)));
            }
        }
    }

    @Test
    void theNearestCopyIsAcrossTheEdgeForAPlayerBesideIt() {
        assertEquals(pack(520, 0), SMALL_TORUS.nearestCopy(-504, 0, 500, 0));
        assertEquals(pack(-504, 0), SMALL_TORUS.nearestCopy(-504, 0, 0, 0));
        assertEquals(pack(-504 + 2048, 30), SMALL_TORUS.nearestCopy(-504, 30, 1700, 10));
    }

    @Test
    void theNearestCopyIsACopyAndNoOtherCopyIsNearer() {
        SplittableRandom random = new SplittableRandom(11);
        for (WorldWrap wrap : new WorldWrap[] {SMALL_TORUS, SHIFTED_TORUS, ODD_CYLINDER}) {
            for (int i = 0; i < 20_000; i++) {
                int x = random.nextInt(-3_000, 3_000);
                int z = random.nextInt(-3_000, 3_000);
                int refX = random.nextInt(-3_000, 3_000);
                int refZ = random.nextInt(-3_000, 3_000);
                long copy = wrap.nearestCopy(x, z, refX, refZ);
                assertEquals(wrap.fold(x, z), wrap.fold(x(copy), z(copy)));
                long found = squared(x(copy) - refX, z(copy) - refZ);
                for (int a = -4; a <= 4; a++) {
                    for (int k = wrap.loopsZ() ? -4 : 0; k <= (wrap.loopsZ() ? 4 : 0); k++) {
                        int otherX = x(copy) + a * wrap.widthX() - k * (wrap == SHIFTED_TORUS ? 64 : 0);
                        int otherZ = z(copy) + k * wrap.widthZ();
                        assertFalse(squared(otherX - refX, otherZ - refZ) < found,
                                "copy (" + otherX + ", " + otherZ + ") nearer than " + x(copy) + ", " + z(copy));
                    }
                }
            }
        }
    }

    @Test
    void theNearestCopyIsExactWithAShiftAndUnequalWidths() {
        // X four times wider than Z, a shift of a quarter of X: the nearest copy can be several laps along Z away.
        WorldWrap wide = WorldWrap.of(true, -2048, 4096, true, -512, 1024, 1024);
        // A Z-only cylinder with a shift: X never folds, so the lap along Z alone brings X nearer.
        WorldWrap shiftedCylinder = WorldWrap.of(false, 0, 0, true, -512, 1024, 300);
        SplittableRandom random = new SplittableRandom(13);
        for (WorldWrap wrap : new WorldWrap[] {wide, shiftedCylinder}) {
            int shift = wrap == wide ? 1024 : 300;
            for (int i = 0; i < 20_000; i++) {
                int x = random.nextInt(-6_000, 6_000);
                int z = random.nextInt(-6_000, 6_000);
                int refX = random.nextInt(-6_000, 6_000);
                int refZ = random.nextInt(-6_000, 6_000);
                long copy = wrap.nearestCopy(x, z, refX, refZ);
                long found = squared(x(copy) - refX, z(copy) - refZ);
                for (int k = -40; k <= 40; k++) {
                    for (int a = wrap.loopsX() ? -6 : 0; a <= (wrap.loopsX() ? 6 : 0); a++) {
                        long otherX = (long) x(copy) + (long) a * wrap.widthX() - (long) k * shift;
                        long otherZ = (long) z(copy) + (long) k * wrap.widthZ();
                        assertFalse(squared(otherX - refX, otherZ - refZ) < found,
                                "copy (" + otherX + ", " + otherZ + ") nearer than " + x(copy) + ", " + z(copy));
                    }
                }
                double box = WorldWrap.boxDistanceSquared(wrap, x, z, 1, refX, refZ);
                assertTrue(box <= found, "the square of the block is no farther than its nearest copy: " + box
                        + " against " + found);
            }
        }
    }

    @Test
    void aSectionCrossesTheEdgeOnlyWhereItStraddlesIt() {
        // x 448 to 511 crosses the edge at 496; x 512 to 575 lies past it, whole, off the 64-block grid.
        assertTrue(ODD_CYLINDER.crossesEdge(1, 7, 0));
        assertFalse(ODD_CYLINDER.crossesEdge(1, 8, 0));
        assertEquals(NOT_WHOLE, ODD_CYLINDER.foldSection(1, 8, 0));
        // The small torus: its level-5 sections hold both halves of the world; level 4 fits.
        assertTrue(SMALL_TORUS.crossesEdge(5, 0, 0));
        assertFalse(SMALL_TORUS.crossesEdge(4, 1, 0));
        // An edge on an odd chunk: the level-0 section over it straddles it.
        WorldWrap oddEdge = WorldWrap.of(true, -496, 1024, false, 0, 0, 0);
        assertTrue(oddEdge.crossesEdge(0, -16, 0));
        assertFalse(oddEdge.crossesEdge(0, -15, 0));
    }

    @Test
    void foldsAWholeSectionPastTheEdge() {
        // Level 0, 32 blocks: x 512 to 543 is x -512 to -481.
        assertEquals(pack(-16, 3), SMALL_TORUS.foldSection(0, 16, 3));
        // Level 3, 256 blocks: x 512 to 767 is x -512 to -257, z -1024 to -769 is z 0 to 255.
        assertEquals(pack(-2, 0), SMALL_TORUS.foldSection(3, 2, -4));
        assertEquals(pack(-1, -1), SMALL_TORUS.foldSection(4, 1, -1));
    }

    @Test
    void aSectionAcrossTheEdgeIsNotWhole() {
        // Level 5, 1,024 blocks: x 0 to 1023 holds the world's east half and a copy of its west half.
        assertEquals(NOT_WHOLE, SMALL_TORUS.foldSection(5, 0, 0));
        // Level 1, 64 blocks: x 448 to 511 crosses the edge at 496.
        assertEquals(NOT_WHOLE, ODD_CYLINDER.foldSection(1, 7, 0));
    }

    @Test
    void aSectionMovedByLessThanItsSpanIsNotWhole() {
        // 992 blocks are 31 sections of 32 but 15.5 sections of 64.
        assertEquals(pack(-15, 5), ODD_CYLINDER.foldSection(0, 16, 5));
        assertEquals(NOT_WHOLE, ODD_CYLINDER.foldSection(1, 8, 5));
        // A lap shift of 64 blocks moves a 64-block section by one, a 128-block one by half.
        assertEquals(pack(1, -8), SHIFTED_TORUS.foldSection(1, 0, 8));
        assertEquals(NOT_WHOLE, SHIFTED_TORUS.foldSection(2, 0, 4));
    }

    @Test
    void givesTheCopiesOfASectionAroundAPlayer() {
        java.util.Set<Long> copies = new java.util.HashSet<>();
        SMALL_TORUS.sectionCopies(0, -16, 0, 500, 0, copies::add);
        java.util.Set<Long> expected = new java.util.HashSet<>();
        for (int sx : new int[] {-16, 16, 48}) {
            for (int sz : new int[] {-32, 0, 32}) {
                expected.add(pack(sx, sz));
            }
        }
        assertEquals(expected, copies);
        // 992 blocks are 15.5 sections of 64: the copy one lap away is off the grid, the one two laps away on it.
        copies.clear();
        ODD_CYLINDER.sectionCopies(1, -7, 0, 480, 0, copies::add);
        assertEquals(java.util.Set.of(pack(-7, 0), pack(24, 0)), copies);
        // A section across the edge is not one section anywhere.
        copies.clear();
        SMALL_TORUS.sectionCopies(5, 0, 0, 100, 100, copies::add);
        assertTrue(copies.isEmpty(), copies.toString());
    }

    @Test
    void measuresTheDistanceToASquareAroundTheWorld() {
        assertEquals(64, WorldWrap.boxDistanceSquared(null, 0, 0, 32, 40, 10));
        // The west edge's section is 12 blocks east of a player near the east edge, in any lap.
        assertEquals(144, WorldWrap.boxDistanceSquared(SMALL_TORUS, -512, 0, 32, 500, 16));
        assertEquals(144, WorldWrap.boxDistanceSquared(SMALL_TORUS, -512, 0, 32, 500 + 3 * 1024, 16 - 2 * 1024));
        assertEquals(0, WorldWrap.boxDistanceSquared(SMALL_TORUS, -512, 0, 32, 1024 - 500, 1024 + 5));
        // One lap along Z, the square stands 64 blocks further west.
        assertEquals(4900, WorldWrap.boxDistanceSquared(SHIFTED_TORUS, 0, -512, 64, 70, 520));
        assertEquals(40_000 * 40_000L, WorldWrap.boxDistanceSquared(ODD_CYLINDER, 0, 0, 32, 10, 40_032));
    }

    @Test
    void aViewReachesHalfTheNarrowestLoop() {
        assertEquals(512, SMALL_TORUS.viewBlocks());
        assertEquals(496, ODD_CYLINDER.viewBlocks());
        assertEquals(128, WorldWrap.of(true, -128, 256, true, -512, 1024, 0).viewBlocks());
    }

    @Test
    void refusesAWrapWithNoLoopingAxisOrNoWidth() {
        assertThrows(IllegalArgumentException.class, () -> WorldWrap.of(false, 0, 0, false, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> WorldWrap.of(true, 0, 0, false, 0, 0, 0));
    }

    private static long squared(long dx, long dz) {
        return dx * dx + dz * dz;
    }
}
