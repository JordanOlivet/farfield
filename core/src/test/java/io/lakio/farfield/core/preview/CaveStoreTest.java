package io.lakio.farfield.core.preview;

import io.lakio.farfield.core.lod.LodSection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The cave tiles (ADR-204) in their store: the views over them, the line between two, a removal. */
class CaveStoreTest {

    @Test
    void aViewOfBothKindsOfTilesHasNoSummary(@TempDir Path dir) throws Exception {
        for (int quarter : new int[]{0x11, 0x88}) {
            PreviewStore store = new PreviewStore(dir.resolve("" + quarter));
            store.write(1, 0, 0, CaveTest.tile(1));
            PreviewTile heights = new PreviewTile();
            heights.setQuarters(quarter);
            store.write(0, 0, 0, heights);
            assertNull(store.summary(0, 0));
            assertNotNull(store.summary(1, 1), "caves alone beside it");
        }
    }

    @Test
    void theWallOnTheLineBetweenTwoTilesIsSaidToExist(@TempDir Path dir) throws Exception {
        // Each side in turn: a cave up to the line, whose wall is the first block past it.
        int[][] sides = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
        for (int finest : new int[]{0, 3}) {
            int level = finest == 0 ? 0 : 5;
            int size = LodSection.SIZE << level;
            int blocks = PreviewStore.blocks(finest);
            for (int s = 0; s < sides.length; s++) {
                int dx = sides[s][0];
                int dz = sides[s][1];
                PreviewStore store = new PreviewStore(dir.resolve(finest + "-" + s));
                // Free one sample past the line, rock from the line on, little enough for its own block only.
                CaveTest.Shape shape = (x, y, z) -> {
                    int past = dx != 0 ? dx < 0 ? x : x - blocks : dz < 0 ? z : z - blocks;
                    boolean out = (dx + dz) * past > 0;
                    return out && y >= 64 && y < 96 ? -7 : past == 0 ? 1 : 7;
                };
                int[] layers = {0, 63, 64, 95, 96, 2000, 2016};
                store.write(finest, 0, 0, CaveTest.tile(finest, 0, 0, layers, shape));
                int bx = dx > 0 ? blocks - size : 0;
                int bz = dz > 0 ? blocks - size : 0;
                int y0 = finest == 0 ? 64 : 0;
                int chunk = bx * PreviewTile.CHUNKS / blocks;
                int chunkZ = bz * PreviewTile.CHUNKS / blocks;
                int along = Math.max(1, size * PreviewTile.CHUNKS / blocks) - 1;
                assertFalse(store.summary(finest, 0, 0).spans(chunk, chunkZ, chunk + along, chunkZ + along, y0, y0 + size,
                        1 << level), "the rock's own tile knows of no surface");
                assertFalse(CaveEdges.beside(store, level, finest, bx, y0, bz), "nothing beside yet");
                store.write(finest, dx, dz, CaveTest.tile(finest, dx, dz, layers, shape));
                assertTrue(CaveEdges.beside(store, level, finest, bx, y0, bz), "side " + s + " of level " + finest);
                assertFalse(CaveEdges.beside(store, level, finest, bx, y0 + 8 * size, bz), "far above");
            }
        }
    }

    @Test
    void thePlacesReadUnderAFarTile() {
        long under = PreviewStore.key(64, -1);
        assertArrayEquals(new long[]{under}, TilePlaces.under(6, 1, -1, java.util.Set.of(under, PreviewStore.key(63, -1),
                PreviewStore.key(128, -1), PreviewStore.key(64, 0), PreviewStore.key(64, -65))));
    }

    @Test
    void aTileAndTheFourBesideIt() {
        long[] all = CaveEdges.withNeighbors(new long[]{PreviewStore.key(2, -1, 0)});
        assertArrayEquals(new long[]{PreviewStore.key(2, -1, 0), PreviewStore.key(2, -2, 0), PreviewStore.key(2, 0, 0),
                PreviewStore.key(2, -1, -1), PreviewStore.key(2, -1, 1)}, all);
    }

    @Test
    void aRemovedCoarseTileTellsOnlyThePlacesItShowedIn(@TempDir Path dir) throws Exception {
        PreviewStore store = new PreviewStore(dir);
        store.write(2, 0, 0, CaveTest.tile(2));
        store.write(1, 0, 0, CaveTest.tile(1));
        store.write(0, 0, 0, CaveTest.tile(0));
        List<Long> places = new ArrayList<>();
        store.addListener(places::add);
        assertTrue(store.remove(1, 0, 0));
        assertEquals(List.of(PreviewStore.key(1, 0), PreviewStore.key(0, 1), PreviewStore.key(1, 1)).stream().sorted().toList(),
                places.stream().sorted().toList(), "not (0, 0), which shows the finer tile");
    }

    @Test
    void aRemovedTileLeavesItsPlacesToACoarserOne(@TempDir Path dir) throws Exception {
        PreviewStore store = new PreviewStore(dir);
        store.write(1, 0, 0, CaveTest.tile(1));
        store.write(0, 0, 0, CaveTest.tile(0));
        store.write(0, 5, 5, CaveTest.tile(0, 5, 5, CaveTile.evenLayers(0, 128, 8), CaveTest::caves));
        assertEquals(0, PreviewStore.level(store.coarseSource(0, 10, 10)));
        List<Long> places = new ArrayList<>();
        List<Long> tiles = new ArrayList<>();
        store.addListener(places::add);
        store.addTileListener(tiles::add);

        assertTrue(store.remove(0, 0, 0));
        assertEquals(List.of(PreviewStore.key(0, 0)), places);
        assertEquals(List.of(PreviewStore.key(0, 0, 0)), tiles);
        assertEquals(PreviewStore.key(1, 0, 0), store.coarseSource(0, 10, 10));
        assertEquals(1, store.read(store.coarseSource(0, 10, 10)).level(), "the coarser tile shows there");
        assertNull(store.readFile(0, 0, 0));
        assertFalse(store.remove(0, 0, 0), "a second time");

        PreviewTile quarter = CaveTest.tile(0);
        quarter.setQuarters(0x11);
        store.write(0, 0, 0, quarter);
        PreviewTile.Summary joined = store.summary(0, 0);
        assertSame(joined, store.summary(0, 0), "kept between reads");
        assertTrue(store.remove(0, 0, 0));
        assertNotSame(joined, store.summary(0, 0));

        assertTrue(store.remove(0, 5, 5));
        assertNull(store.read(5, 5));
        assertNull(store.summary(5, 5));
        PreviewStore again = new PreviewStore(dir);
        assertEquals(1, again.size(), "the files are gone too");
    }

    @Test
    void theStoreGivesEachPlaceItsFinestTile(@TempDir Path dir) throws Exception {
        PreviewStore store = new PreviewStore(dir);
        List<Long> heard = new ArrayList<>();
        store.addListener(heard::add);
        store.write(2, 0, 0, CaveTest.tile(2));
        assertEquals(16, heard.size());
        assertNotNull(store.summary(3, 3).caves());
        PreviewTile fine = CaveTest.tile(0);
        fine.setQuarters(0x11);
        store.write(0, 0, 0, fine);
        assertEquals(PreviewStore.key(0, 0, 0), store.coarseSource(0, 10, 10));
        assertEquals(PreviewStore.key(2, 0, 0), store.coarseSource(0, 300, 10));
        assertEquals(0, store.read(store.coarseSource(0, 10, 10)).level());
        PreviewTile.Summary joined = store.summary(0, 0);
        assertTrue(joined.complete());
        assertNotNull(joined.caves());
        // A tile written again is read again, at level 0 too.
        store.write(0, 0, 0, CaveTest.slabs(0, 34, 97));
        assertTrue(store.read(PreviewStore.key(0, 0, 0)).cave().solid(0, 0, 33, 0));
        assertFalse(store.read(PreviewStore.key(0, 0, 0)).cave().solid(0, 0, 34, 0));
        assertNotNull(new PreviewStore(dir).summary(0, 0).caves(), "read again at the next start");
    }
}
