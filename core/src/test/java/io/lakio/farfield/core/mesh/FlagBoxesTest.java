package io.lakio.farfield.core.mesh;

import io.lakio.farfield.core.lod.LodSection;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FlagBoxesTest {

    @Test
    void aClothFliesPastItsBlockOnThePositiveSides() {
        assertCloth(Quad.POS_X, 0, 9, 31);
        assertCloth(Quad.POS_Z, 2, 9, 31);
    }

    @Test
    void aClothFliesPastItsBlockOnTheNegativeSides() {
        // The same cloth mirrored in its block: 16 - 31 and 16 - 9.
        assertCloth(Quad.NEG_X, 0, -15, 7);
        assertCloth(Quad.NEG_Z, 2, -15, 7);
    }

    @Test
    void aBlockOverOrUnderAFlagHidesNoFaceOfItsCloth() {
        // As high as its block, the cloth meets both stones, but most of it flies past them.
        for (int direction : new int[] {Quad.POS_X, Quad.NEG_Z}) {
            assertEquals(Quad.DIRECTIONS, facesBetweenStones(FlagBoxes.cloth(direction)));
        }
        // A box that stays in its voxel still loses the two faces against them.
        assertEquals(Quad.DIRECTIONS - 2, facesBetweenStones(ShapeBoxes.pack(6, 0, 6, 10, 16, 10)));
    }

    private static int facesBetweenStones(int box) {
        int stone = 1;
        int shaped = 2;
        MaterialClassifier classes = new MaterialClassifier() {
            @Override
            public int classOf(int material) {
                return material == shaped ? SHAPED : material == stone ? OPAQUE : AIR;
            }

            @Override
            public int boxCount(int material) {
                return material == shaped ? 1 : 0;
            }

            @Override
            public int box(int material, int index) {
                return box;
            }
        };
        LodSection section = new LodSection(0);
        section.set(5, 4, 5, stone);
        section.set(5, 5, 5, shaped);
        section.set(5, 6, 5, stone);
        section.compact();
        MeshBuffer out = new MeshBuffer();
        new BinaryGreedyMesher().mesh(section, classes, null, out);
        int faces = 0;
        for (int d = 0; d < Quad.DIRECTIONS; d++) {
            for (int i = 0; i < out.count(d); i++) {
                faces += Quad.material(out.quads(d)[i]) == shaped ? 1 : 0;
            }
        }
        return faces;
    }

    /** A cloth as high as its block, one sixteenth thick, from {@code from} to {@code to} where it is drawn. */
    private static void assertCloth(int direction, int axis, int from, int to) {
        int box = FlagBoxes.cloth(direction);
        int moved = ShapeBoxes.backAxis(box) == axis ? 16 : 0;
        assertEquals(moved == 0 ? -1 : axis, ShapeBoxes.backAxis(box));
        assertEquals(from, ShapeBoxes.min(box, axis) - moved);
        assertEquals(to, ShapeBoxes.max(box, axis) - moved);
        int across = 2 - axis;
        assertEquals(7, ShapeBoxes.min(box, across));
        assertEquals(8, ShapeBoxes.max(box, across));
        assertEquals(0, ShapeBoxes.min(box, 1));
        assertEquals(16, ShapeBoxes.max(box, 1));
    }
}
