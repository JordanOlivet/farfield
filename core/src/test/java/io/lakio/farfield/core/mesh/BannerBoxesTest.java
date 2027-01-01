package io.lakio.farfield.core.mesh;

import io.lakio.farfield.core.lod.LodSection;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BannerBoxesTest {

    @Test
    void aStandingClothRisesAboveItsBlock() {
        int box = side(0);
        assertEquals(3, ShapeBoxes.min(box, 1));
        assertEquals(29, ShapeBoxes.max(box, 1));
        assertEquals(-1, ShapeBoxes.backAxis(box));
    }

    @Test
    void aStandingClothFacesItsRotation() {
        assertCloth(side(0), 2, 9);  // south
        assertCloth(side(4), 0, 6);  // west
        assertCloth(side(8), 2, 6);  // north
        assertCloth(side(12), 0, 9); // east
    }

    @Test
    void aRotationBetweenTwoSidesTakesTheNearest() {
        for (int side = 0; side < 16; side += 4) {
            assertEquals(side(side), side(side + 1));
            assertEquals(side(side), side((side + 15) % 16));
        }
    }

    @Test
    void aClothOnADiagonalGoesFromCornerToCorner() {
        // South-west and north-east: Z grows with X; the two others: Z falls.
        assertSteps(BannerBoxes.standing(2), true);
        assertSteps(BannerBoxes.standing(10), true);
        assertSteps(BannerBoxes.standing(6), false);
        assertSteps(BannerBoxes.standing(14), false);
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
        assertEquals(1, ShapeBoxes.backAxis(box));
        assertEquals(3, ShapeBoxes.min(box, 1));
        assertEquals(30, ShapeBoxes.max(box, 1));
    }

    @Test
    void movingABoxBackKeepsItsCorners() {
        int box = ShapeBoxes.pack(1, 2, 3, 29, 30, 31);
        assertEquals(-1, ShapeBoxes.backAxis(box));
        for (int along = 0; along < 3; along++) {
            int moved = ShapeBoxes.back(box, along);
            assertEquals(along, ShapeBoxes.backAxis(moved));
            for (int axis = 0; axis < 3; axis++) {
                assertEquals(ShapeBoxes.min(box, axis), ShapeBoxes.min(moved, axis));
                assertEquals(ShapeBoxes.max(box, axis), ShapeBoxes.max(moved, axis));
            }
        }
    }

    @Test
    void aClothThatLeavesItsVoxelKeepsItsFacesAndItsLight() {
        // Stone over and under the banner: neither hides a face of the cloths that reach into them.
        int stone = 1;
        int banner = 2;
        int[] boxes = {BannerBoxes.standing(0)[0], BannerBoxes.wall(Quad.POS_Z)};
        MaterialClassifier classes = new MaterialClassifier() {
            @Override
            public int classOf(int material) {
                return material == banner ? SHAPED : material == stone ? OPAQUE : AIR;
            }

            @Override
            public int boxCount(int material) {
                return material == banner ? boxes.length : 0;
            }

            @Override
            public int box(int material, int index) {
                return boxes[index];
            }
        };
        LodSection section = new LodSection(0);
        section.set(5, 4, 5, stone);
        section.set(5, 5, 5, banner);
        section.set(5, 6, 5, stone);
        section.skyLight().set(5, 5, 5, 9);
        section.compact();
        MeshBuffer out = new MeshBuffer();
        new BinaryGreedyMesher().mesh(section, classes, null, out);

        int faces = 0;
        for (int d = 0; d < Quad.DIRECTIONS; d++) {
            for (int i = 0; i < out.count(d); i++) {
                long q = out.quads(d)[i];
                if (Quad.material(q) == banner) {
                    faces++;
                    assertEquals(9, Quad.skyLight(q));
                }
            }
        }
        assertEquals(boxes.length * Quad.DIRECTIONS, faces);
    }

    /** The one box of a cloth that faces a side. */
    private static int side(int rotation) {
        int[] boxes = BannerBoxes.standing(rotation);
        assertEquals(1, boxes.length);
        return boxes[0];
    }

    /** Boxes that touch by their corners and cover 3 to 13 across both axes, whole from either side. */
    private static void assertSteps(int[] boxes, boolean rising) {
        assertTrue(boxes.length <= ShapeBoxes.MAX);
        int x = 3;
        int z = rising ? 3 : 13;
        for (int box : boxes) {
            assertEquals(x, ShapeBoxes.min(box, 0));
            assertEquals(z, rising ? ShapeBoxes.min(box, 2) : ShapeBoxes.max(box, 2));
            assertEquals(3, ShapeBoxes.min(box, 1));
            assertEquals(29, ShapeBoxes.max(box, 1));
            x = ShapeBoxes.max(box, 0);
            z = rising ? ShapeBoxes.max(box, 2) : ShapeBoxes.min(box, 2);
        }
        assertEquals(13, x);
        assertEquals(rising ? 13 : 3, z);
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
