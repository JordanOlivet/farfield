package io.lakio.farfield.core.preview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TerrainSourceTest {

    @TempDir
    Path dir;

    @Test
    void theGamesOwnFillReadsTheNoiseHoweverItsHeightAnswers() {
        assertEquals(TerrainSource.NOISE, TerrainSource.choose(false, false, false, 2300));
        assertEquals(TerrainSource.NOISE, TerrainSource.choose(false, true, false, 1));
    }

    @Test
    void aFillOfItsOwnWithItsHeightsAsksTheGenerator() {
        assertEquals(TerrainSource.GENERATOR, TerrainSource.choose(true, true, false, 9));
    }

    @Test
    void aFillThatKeepsTheNoisesHeightsStaysOnTheNoiseHoweverSlow() {
        assertEquals(TerrainSource.NOISE, TerrainSource.choose(true, true, true, 2300));
    }

    @Test
    void aFillOfItsOwnWithoutUsableHeightsGetsNoPreview() {
        assertEquals(TerrainSource.NONE, TerrainSource.choose(true, false, true, 1));
        assertEquals(TerrainSource.NONE, TerrainSource.choose(true, true, false, 2300));
    }

    private static PreviewTile tile(int level) {
        PreviewTile t = new PreviewTile();
        t.setLevel(level);
        return t;
    }

    private PreviewStore twoTiles() throws IOException {
        PreviewStore store = new PreviewStore(dir);
        store.write(0, 3, -2, tile(0));
        store.write(4, 0, -1, tile(4));
        return store;
    }

    @Test
    void aFolderFromBeforeTheRecordKeepsItsTilesOnTheNoise() throws IOException {
        PreviewStore store = twoTiles();
        assertFalse(PreviewSource.use(store, PreviewSource.NOISE));
        assertEquals(2, store.size());
        assertFalse(Files.exists(dir.resolve(PreviewSource.FILE)));
    }

    @Test
    void anotherSourceDropsTheTilesOnceFromMemoryAndDisk() throws IOException {
        PreviewStore store = twoTiles();
        assertNotNull(store.read(3, -2));
        assertTrue(PreviewSource.use(store, "a.mod.Generator"));
        assertEquals(0, store.size());
        assertNull(store.read(3, -2));
        assertEquals(-1, store.coarseSource(0, 10, -10));
        assertEquals(0, new PreviewStore(dir).size());

        store.write(0, 3, -2, tile(0));
        PreviewStore reopened = new PreviewStore(dir);
        assertFalse(PreviewSource.use(reopened, "a.mod.Generator"));
        assertEquals(1, reopened.size());
    }

    @Test
    void backToTheNoiseDropsTheModsTiles() throws IOException {
        PreviewStore store = twoTiles();
        PreviewSource.use(store, "a.mod.Generator");
        store.write(0, 3, -2, tile(0));
        assertTrue(PreviewSource.use(store, PreviewSource.NOISE));
        assertEquals(0, store.size());
        assertFalse(Files.exists(dir.resolve(PreviewSource.FILE)));
    }

    @Test
    void aRefusalKeepsTheTilesTheGeneratorToldAndDropsTheNoises() throws IOException {
        PreviewStore store = twoTiles();
        assertTrue(PreviewSource.refuse(store, "a.mod.Generator"));
        assertEquals(0, store.size());

        // The generator answers again: its source changed though no tile was left to drop.
        assertTrue(PreviewSource.use(store, "a.mod.Generator"));
        store.write(0, 3, -2, tile(0));
        assertFalse(PreviewSource.refuse(store, "a.mod.Generator"));
        assertEquals(1, store.size());
        assertFalse(PreviewSource.use(store, "a.mod.Generator"));
    }

    /** Whether y is in one of the solid runs {from, to} (both included). */
    private static int underside(int surface, int sea, int... runs) {
        return FloatingGround.underside(y -> {
            assertTrue(y >= -64, "read under the world at " + y);
            for (int i = 0; i < runs.length; i += 2) {
                if (y >= runs[i] && y <= runs[i + 1]) {
                    return true;
                }
            }
            return false;
        }, surface, -64, sea);
    }

    @Test
    void groundDownToTheBottomDoesNotFloat() {
        assertEquals(PreviewTile.SOLID_DOWN, underside(80, 63, -64, 79));
    }

    @Test
    void anIslandOverTheVoidFloatsAtAnyHeight() {
        assertEquals(100, underside(121, -64, 100, 120));
        assertEquals(20, underside(41, 63, 20, 40));
    }

    @Test
    void anIslandOverTheSeaFloatsAboveTheSeabed() {
        assertEquals(140, underside(161, 63, 140, 160, -64, 40));
    }

    @Test
    void aCaveUnderTheSeasLevelLeavesTheGroundSolid() {
        assertEquals(PreviewTile.SOLID_DOWN, underside(80, 63, 50, 79, -64, 40));
    }

    @Test
    void aColumnWithoutGroundHasItsUndersideAtItsHeight() {
        assertEquals(-64, underside(-64, 63));
    }
}
