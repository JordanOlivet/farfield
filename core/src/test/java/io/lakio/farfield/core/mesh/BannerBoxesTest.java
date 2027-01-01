package io.lakio.farfield.core.mesh;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BannerBoxesTest {

    @Test
    void aStandingClothRisesAboveItsBlock() {
        int box = BannerBoxes.standing(0);
        assertEquals(3, ShapeBoxes.min(box, 1));
        assertEquals(29, ShapeBoxes.max(box, 1));
        assertFalse(ShapeBoxes.lowered(box));
    }

    @Test
    void aStandingClothFacesItsRotation() {
        assertCloth(BannerBoxes.standing(0), 2, 9);  // south
        assertCloth(BannerBoxes.standing(4), 0, 6);  // west
        assertCloth(BannerBoxes.standing(8), 2, 6);  // north
        assertCloth(BannerBoxes.standing(12), 0, 9); // east
    }

    @Test
    void aRotationBetweenTwoSidesTakesTheNearest() {
        assertEquals(BannerBoxes.standing(4), BannerBoxes.standing(3));
        assertEquals(BannerBoxes.standing(4), BannerBoxes.standing(5));
        assertEquals(BannerBoxes.standing(0), BannerBoxes.standing(15));
    }

    @Test
    void aWallClothHangsAgainstTheWallBehindIt() {
        assertCloth(BannerBoxes.wall(Quad.POS_Z), 2, 2);
        assertCloth(BannerBoxes.wall(Quad.NEG_Z), 2, 13);
        assertCloth(BannerBoxes.wall(Quad.POS_X), 0, 2);
        assertCloth(BannerBoxes.wall(Quad.NEG_X), 0, 13);
    }

    @Test
    void aWallClothHangsIntoTheBlockBelow() {
        int box = BannerBoxes.wall(Quad.POS_Z);
        assertTrue(ShapeBoxes.lowered(box));
        assertEquals(3, ShapeBoxes.min(box, 1));
        assertEquals(30, ShapeBoxes.max(box, 1));
    }

    @Test
    void loweringABoxKeepsItsCorners() {
        int box = ShapeBoxes.pack(1, 2, 3, 29, 30, 31);
        int low = ShapeBoxes.lower(box);
        assertFalse(ShapeBoxes.lowered(box));
        assertTrue(ShapeBoxes.lowered(low));
        for (int axis = 0; axis < 3; axis++) {
            assertEquals(ShapeBoxes.min(box, axis), ShapeBoxes.min(low, axis));
            assertEquals(ShapeBoxes.max(box, axis), ShapeBoxes.max(low, axis));
        }
    }

    /** A cloth one sixteenth thick at {@code depth} along {@code axis}, 14 wide across it. */
    private static void assertCloth(int box, int axis, int depth) {
        int across = 2 - axis;
        assertEquals(depth, ShapeBoxes.min(box, axis));
        assertEquals(depth + 1, ShapeBoxes.max(box, axis));
        assertEquals(1, ShapeBoxes.min(box, across));
        assertEquals(15, ShapeBoxes.max(box, across));
    }
}
