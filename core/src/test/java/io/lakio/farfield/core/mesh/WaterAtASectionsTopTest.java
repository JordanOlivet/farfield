package io.lakio.farfield.core.mesh;

import io.lakio.farfield.core.lod.LodSection;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The light of a sea whose surface is the top of its section, as a sea at 64 is (ADR-201). */
class WaterAtASectionsTopTest {

    private static final int WATER = 1;
    private static final MaterialClassifier CLASSES = new MaterialClassifier() {
        @Override
        public int classOf(int m) {
            return m == WATER ? TRANSLUCENT : AIR;
        }

        @Override
        public boolean isFluid(int m) {
            return m == WATER;
        }
    };

    private static MeshBuffer mesh(boolean storedTerrain) {
        LodSection section = new LodSection(0);
        for (int z = 0; z < 32; z++) {
            for (int x = 0; x < 32; x++) {
                section.set(x, 31, z, WATER);
                section.skyLight().set(x, 31, z, 14);
                section.blockLight().set(x, 31, z, 6);
            }
        }
        section.compact();
        BinaryGreedyMesher mesher = new BinaryGreedyMesher();
        mesher.setEmptyColumnsUnknown(storedTerrain);
        MeshBuffer out = new MeshBuffer();
        mesher.mesh(section, CLASSES, null, out);
        return out;
    }

    private static long top(boolean storedTerrain) {
        MeshBuffer out = mesh(storedTerrain);
        assertEquals(1, out.count(Quad.POS_Y));
        return out.quads(Quad.POS_Y)[0];
    }

    @Test
    void thePreviewsSeaIsUnderTheOpenSky() {
        assertEquals(15, Quad.skyLight(top(false)));
        assertEquals(6, Quad.blockLight(top(false)));
    }

    @Test
    void itsSidesKeepTheWatersLight() {
        MeshBuffer out = mesh(false);
        for (int side : new int[]{Quad.NEG_X, Quad.POS_X, Quad.NEG_Z, Quad.POS_Z}) {
            assertEquals(1, out.count(side));
            assertEquals(14, Quad.skyLight(out.quads(side)[0]));
        }
    }

    @Test
    void storedWaterKeepsItsLightUntilTheSectionAboveIsKnown() {
        assertEquals(14, Quad.skyLight(top(true)));
    }
}
