package io.lakio.farfield.core.preview;

import io.lakio.farfield.core.lod.LodSection;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreviewSeaTest {

    private static final int AIR = 0;
    private static final int STONE = 3;
    private static final int WATER = 4;
    private static final int SAND = 5;
    private static final int SEA = 63;

    /** Ground all of sand, rising one block per sample along X from {@code from}, under a sea at 63. */
    private static PreviewTile shore(int from) {
        PreviewTile t = new PreviewTile();
        for (int k = 0; k < PreviewTile.SAMPLES; k++) {
            for (int i = 0; i < PreviewTile.SAMPLES; i++) {
                t.setHeight(i, k, from + i);
            }
        }
        for (int cz = 0; cz < PreviewTile.CELLS; cz++) {
            for (int cx = 0; cx < PreviewTile.CELLS; cx++) {
                t.setCell(cx, cz, SAND, SAND);
            }
        }
        t.setBelow(STONE);
        t.setWater(WATER, SEA);
        return t;
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4})
    void aColumnUnderTheSeaShowsItsWaterFromAbove(int level) {
        // A coarse voxel holding both the ground's top and the sea's surface: as ground it stood
        // lower than the water beside it, whose side the mesher hides against a voxel filled only
        // partly, and the view went through that gap to the unlit sea floor (black strips).
        PreviewTile tile = shore(50);
        PreviewVoxels.Tiles tiles = (x, z) -> x == 0 && z == 0 ? tile : null;
        PreviewVoxels.TileCache cache = new PreviewVoxels.TileCache(tiles);
        int s = 1 << level;
        LodSection section = PreviewVoxels.build(level, 0, 0, 0, tiles, null, AIR, -64, -1, -1, -1, 0);
        int[] cell = new int[3];
        int wet = 0;
        for (int x = 0; x < LodSection.SIZE && x * s < PreviewTile.BLOCKS; x++) {
            int height = PreviewVoxels.columnHeight(cache, x * s, 0, s, cell);
            int vy = (SEA - 1) / s;
            if (height >= SEA || vy >= LodSection.SIZE) {
                continue;
            }
            wet++;
            assertEquals(WATER, section.material(x, vy, 0), "ground up to " + height + " at x " + x * s);
            assertEquals(((SEA - vy * s) * 16 + s - 1) / s - 1, section.fill().get(x, vy, 0), "the sea's height");
        }
        assertTrue(wet > 0, "no column under the sea");
    }
}
