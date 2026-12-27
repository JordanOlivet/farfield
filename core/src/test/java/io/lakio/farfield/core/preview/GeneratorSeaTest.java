package io.lakio.farfield.core.preview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeneratorSeaTest {

    @TempDir
    Path dir;

    private static int level(int... surfaces) {
        return GeneratorSea.level(surfaces, 63);
    }

    @Test
    void theSeaStandsWhereMostPlacesHaveTheirWater() {
        assertEquals(64, level(64, 64, 64));
        assertEquals(63, level(63, 63, 63));
        assertEquals(64, level(90, 64, 90, 64, 64, 71));
    }

    @Test
    void aLakeSharedAsOftenAsTheSeaDoesNotRaiseIt() {
        assertEquals(64, level(90, 64, 90, 64));
    }

    @Test
    void lowGroundWithoutWaterHasNoSea() {
        assertEquals(GeneratorSea.NONE, level(40, 40, 52));
        assertEquals(64, level(40, 40, 64, 64));
    }

    @Test
    void aLoneLakeIsNotTheSea() {
        assertEquals(63, level(40, 40, 40, 90));
        assertEquals(63, level(90, 64));
    }

    @Test
    void withoutLowGroundTheLevelSaidStays() {
        assertEquals(63, level());
    }

    @Test
    void onlyASeaAtAnotherHeightThanSaidChangesTheSource() {
        assertEquals("a.mod.Generator", PreviewSource.name("a.mod.Generator", 63, 63));
        assertEquals("a.mod.Generator sea 64", PreviewSource.name("a.mod.Generator", 63, 64));
    }

    private static PreviewTile tile(int sea) {
        PreviewTile t = new PreviewTile();
        if (sea != Integer.MIN_VALUE) {
            t.setWater(1, sea);
        }
        return t;
    }

    @Test
    void tilesBuiltAtTheLevelSaidGoAndARefusalKeepsThoseOfTheRealSea() throws IOException {
        PreviewStore store = new PreviewStore(dir);
        PreviewSource.use(store, "a.mod.Generator");
        store.write(0, 0, tile(63));
        String real = PreviewSource.name("a.mod.Generator", 63, 64);
        assertTrue(PreviewSource.use(store, real));
        assertEquals(0, store.size());
        store.write(0, 0, tile(64));
        assertFalse(PreviewSource.refuse(store, "a.mod.Generator"));
        assertEquals(1, store.size());
        assertTrue(PreviewSource.refuse(store, "a.mod.Gen"));
    }

    @Test
    void theStoreTellsTheSeaOfItsTiles() throws IOException {
        PreviewStore store = new PreviewStore(dir);
        assertEquals(Integer.MIN_VALUE, store.seaLevel());
        store.write(0, 0, tile(64));
        store.write(1, 0, tile(Integer.MIN_VALUE));
        assertEquals(64, store.seaLevel());
        assertEquals(64, new PreviewStore(dir).seaLevel());
        store.write(2, 0, tile(63));
        assertEquals(63, store.seaLevel());
        assertEquals(64, new PreviewStore(dir).seaLevel());
        PreviewSource.use(store, "another");
        assertEquals(Integer.MIN_VALUE, store.seaLevel());
    }
}
