package io.lakio.farfield.core.preview;

import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.util.ByteReader;
import io.lakio.farfield.core.util.ByteWriter;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The tiles of a dimension under a ceiling and the sections built from them (ADR-204). */
class CaveTest {

    private static final int S = LodSection.SIZE;
    private static final int AIR = 0;
    private static final int ROCK = 1;
    private static final int LAVA = 2;
    private static final int FLOOR = 10;
    private static final int FILLER = 11;
    private static final int CEILING = 12;

    /** Whether the world is solid on a sample of it. */
    private interface Shape {
        double density(int x, int y, int z);
    }

    /** Rolling caves between a solid bottom and a solid roof, 128 blocks high. */
    private static double caves(int x, int y, int z) {
        double wave = Math.sin(x / 23.0) + Math.cos(z / 19.0) + 1.4 * Math.sin(y / 11.0 + x / 41.0);
        return wave * 4 + Math.max(0, 10 - y) + Math.max(0, y - 112);
    }

    private static PreviewTile tile(int level, int tileX, int tileZ, int[] layers, Shape shape) {
        PreviewTile tile = new PreviewTile();
        tile.setLevel(level);
        tile.setBelow(ROCK);
        CaveTile cave = new CaveTile(layers);
        int spacing = PreviewTile.GRID << level;
        for (int k = 0; k < PreviewTile.SAMPLES; k++) {
            for (int i = 0; i < PreviewTile.SAMPLES; i++) {
                for (int j = 0; j < cave.layers(); j++) {
                    cave.setValue(i, k, j, CaveTile.stored(shape.density(
                            (tileX * PreviewTile.CELLS + i) * spacing, layers[j], (tileZ * PreviewTile.CELLS + k) * spacing)));
                }
            }
        }
        for (int cz = 0; cz < PreviewTile.CELLS; cz++) {
            for (int cx = 0; cx < PreviewTile.CELLS; cx++) {
                for (int j = 0; j < cave.boxes(); j++) {
                    cave.setGround(cx, cz, j, new CaveTile.Ground(FLOOR, FILLER, CEILING));
                }
            }
        }
        tile.setCave(cave);
        return tile;
    }

    private static PreviewTile tile(int level) {
        return tile(level, 0, 0, CaveTile.evenLayers(0, 128, 8), CaveTest::caves);
    }

    private static PreviewTile slabs(int level, int floor, int roof) {
        int[] layers = {0, floor - 1, floor, roof - 1, roof, 128};
        return tile(level, 0, 0, layers, (x, y, z) -> y < floor || y >= roof ? 7 : -7);
    }

    private static LodSection section(PreviewTile tile, int level, int sx, int sy, int sz) {
        return CaveVoxels.build(level, sx, sy, sz, (x, z) -> tile, null, AIR, -1, 0);
    }

    private static PreviewTile copy(PreviewTile tile) {
        ByteWriter out = new ByteWriter(1024);
        tile.encode(out);
        return PreviewTile.decode(new ByteReader().reset(out.array(), 0, out.length()));
    }

    @Test
    void aDensityAboveZeroIsNeverStoredAsFree() {
        assertEquals(1, CaveTile.stored(0.01));
        assertEquals(0, CaveTile.stored(0));
        assertEquals(0, CaveTile.stored(-0.01));
        assertEquals(CaveTile.MOST, CaveTile.stored(1e9));
        assertEquals(-CaveTile.MOST, CaveTile.stored(-1e9));
    }

    @Test
    void layersMustRise() {
        assertThrows(IllegalArgumentException.class, () -> new CaveTile(new int[]{0, 8, 8}));
        assertThrows(IllegalArgumentException.class, () -> new CaveTile(new int[]{0}));
    }

    @Test
    void aTileComesBackWholeFromItsBytes() {
        PreviewTile t = tile(2);
        t.setWater(LAVA, 32);
        t.setQuarters(0x13);
        t.cave().setBiome(3, 4, 5, 77);
        PreviewTile back = copy(t);
        assertEquals(2, back.level());
        assertEquals(0x13, back.quarters());
        assertEquals(LAVA, back.water());
        assertEquals(32, back.seaLevel());
        assertEquals(ROCK, back.below());
        assertArrayEquals(t.cave().layers, back.cave().layers);
        assertArrayEquals(t.cave().values, back.cave().values);
        assertArrayEquals(t.cave().boxes, back.cave().boxes);
        assertArrayEquals(t.cave().biomes, back.cave().biomes);
        assertEquals(t.cave().grounds, back.cave().grounds);
        assertEquals(77, back.cave().biome(3, 4, 5 * CaveTile.SLICE + 2));
        assertEquals(-1, back.cave().biome(3, 4, 6 * CaveTile.SLICE));
    }

    @Test
    void aTileOfHeightsKeepsItsFormat() {
        ByteWriter out = new ByteWriter(1024);
        new PreviewTile().encode(out);
        assertEquals(23, new ByteReader().reset(out.array(), 0, out.length()).readVarInt());
        assertNull(copy(new PreviewTile()).cave());
    }

    @Test
    void blocksLieBetweenTheSamplesAsTheGamePlacesThem() {
        PreviewTile t = tile(0);
        for (int y = 0; y < 128; y += 8) {
            for (int n = 0; n < 40; n++) {
                int i = n * 3;
                int k = 127 - n * 2;
                assertEquals(t.cave().value(i, k, y / 8) > 0, t.cave().solid(0, i * 4, y, k * 4), "on a sample");
            }
        }
        PreviewTile slope = tile(0, 0, 0, new int[]{0, 8}, (x, y, z) -> y == 0 ? 4 : -4);
        assertTrue(slope.cave().solid(0, 5, 3, 5));
        assertFalse(slope.cave().solid(0, 5, 4, 5), "half way, zero is free");
        assertFalse(slope.cave().solid(0, 5, -1, 5));
        assertFalse(slope.cave().solid(0, 5, 8, 5));
    }

    @Test
    void theFinestSectionIsTheDensityBlockByBlock() {
        PreviewTile t = tile(0);
        for (int sy = 0; sy < 4; sy++) {
            LodSection s = section(t, 0, 3, sy, 5);
            for (int y = 0; y < S; y++) {
                for (int z = 0; z < S; z += 3) {
                    for (int x = 0; x < S; x += 3) {
                        int bx = 3 * S + x;
                        int by = sy * S + y;
                        int bz = 5 * S + z;
                        assertEquals(block(t, bx, by, bz), s == null ? AIR : s.material(x, y, z), bx + " " + by + " " + bz);
                    }
                }
            }
        }
    }

    /** The block expected on the finest level: by the free blocks over and under it. */
    private static int block(PreviewTile t, int x, int y, int z) {
        CaveTile c = t.cave();
        if (!c.solid(0, x, y, z)) {
            return AIR;
        }
        if (!c.solid(0, x, y + 1, z)) {
            return FLOOR;
        }
        boolean hangs = y > 0 && !c.solid(0, x, y - 1, z);
        if (hangs) {
            return CEILING;
        }
        for (int up = 2; up <= 1 + PreviewTile.FILLER_DEPTH; up++) {
            if (!c.solid(0, x, y + up, z)) {
                return FILLER;
            }
        }
        return ROCK;
    }

    @Test
    void aCoarseVoxelIsSolidFromTwoOfItsEightParts() {
        PreviewTile t = tile(0);
        for (int level = 1; level <= 3; level++) {
            int s = 1 << level;
            LodSection section = section(t, level, 1, 0, 0);
            for (int y = 0; y < Math.min(S, 128 / s); y += 3) {
                for (int z = 0; z < S; z += 5) {
                    for (int x = 0; x < S; x += 5) {
                        int solid = 0;
                        for (int p = 0; p < 8; p++) {
                            solid += t.cave().solid(0, (S + x) * s + part(s, p & 1), y * s + part(s, p >> 1 & 1),
                                    z * s + part(s, p >> 2)) ? 1 : 0;
                        }
                        boolean expected = solid >= 2;
                        assertEquals(expected, section.material(x, y, z) != AIR, level + ": " + x + " " + y + " " + z);
                    }
                }
            }
        }
    }

    private static int part(int s, int half) {
        return half == 0 ? s / 4 : s * 3 / 4;
    }

    @Test
    void aFloorStandsAtItsHeightInsideACoarseVoxel() {
        LodSection s = section(slabs(0, 37, 100), 3, 0, 0, 0);
        assertEquals(FLOOR, s.material(4, 4, 4));
        assertEquals((5 * 16 + 7) / 8 - 1, s.fill().get(4, 4, 4), "blocks 32 to 36 of 32 to 39");
        assertEquals(15, s.fill().get(4, 3, 4));
        assertEquals(AIR, s.material(4, 5, 4));
        assertEquals(CEILING, s.material(4, 12, 4), "blocks 100 to 103 of 96 to 103");
        assertEquals(15, s.fill().get(4, 12, 4));
    }

    @Test
    void aFlatTileHoldsItsFloorAndItsRoofToTheBlock() {
        for (int level : new int[]{4, 9, 15}) {
            CaveTile c = slabs(level, 34, 97).cave();
            for (int y = 0; y < 128; y++) {
                assertEquals(y < 34 || y >= 97, c.solid(level, 300, y, 77), "level " + level + ", block " + y);
            }
        }
    }

    @Test
    void aVoxelTallerThanTheWorldIsAFullSlab() {
        for (int level = 7; level <= 15; level++) {
            LodSection s = section(slabs(level - 2, 34, 97), level, 0, 0, 0);
            assertEquals(FLOOR, s.material(3, 0, 3), "level " + level);
            assertEquals(AIR, s.material(3, 1, 3));
        }
    }

    @Test
    void everySectionThatShowsAFaceIsSaidToExist() {
        for (int tileLevel : new int[]{0, 2}) {
            // One cave in the rock, its floor, roof and east wall on the borders of sections.
            int[] layers = {0, 16, 32, 63, 64, 95, 96, 160, 255, 256};
            PreviewTile t = tile(tileLevel, 0, 0, layers, (x, y, z) -> {
                boolean free = y >= 64 && y < 96 && x >> tileLevel >= 40 && x >> tileLevel <= 64;
                return !free ? 7 : x >> tileLevel == 64 ? 1 : -7;
            });
            PreviewTile.Summary summary = t.summary();
            int absent = 0;
            for (int level = tileLevel; level <= tileLevel + 2; level++) {
                int size = S << level;
                int chunk = 16 << tileLevel;
                for (int sy = -1; sy <= 256 / size; sy++) {
                    for (int sx = 1; sx < 3; sx++) {
                        LodSection s = section(t, level, sx, sy, 1);
                        int c0 = sx * size / chunk;
                        int z0 = size / chunk;
                        int chunks = Math.max(1, size / chunk);
                        boolean exists = summary.spans(c0, z0, c0 + chunks - 1, z0 + chunks - 1, sy * size,
                                (sy + 1) * size, 1 << level);
                        absent += exists ? 0 : 1;
                        if (!exists) {
                            assertFalse(showsFace(t, s, level, sx, sy), "level " + level + ", " + sx + " " + sy);
                        }
                    }
                }
            }
            assertTrue(absent > 0, "some section must be left out");
        }
    }

    /** Whether a voxel of the section stands beside a free one, in it or in the sections around. */
    private static boolean showsFace(PreviewTile t, LodSection s, int level, int sx, int sy) {
        if (s == null) {
            return false;
        }
        LodSection[] around = {section(t, level, sx - 1, sy, 1), section(t, level, sx + 1, sy, 1),
                section(t, level, sx, sy - 1, 1), section(t, level, sx, sy + 1, 1), section(t, level, sx, sy, 0),
                section(t, level, sx, sy, 2)};
        int[][] step = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};
        for (int y = 0; y < S; y++) {
            for (int z = 0; z < S; z++) {
                for (int x = 0; x < S; x++) {
                    if (s.material(x, y, z) == AIR) {
                        continue;
                    }
                    for (int d = 0; d < 6; d++) {
                        int nx = x + step[d][0];
                        int ny = y + step[d][1];
                        int nz = z + step[d][2];
                        if (sy == 0 && ny < 0) {
                            continue; // under the world, never seen
                        }
                        boolean inside = ((nx | ny | nz) & ~31) == 0;
                        LodSection n = inside ? s : around[d];
                        if (n == null || n.material(nx & 31, ny & 31, nz & 31) == AIR) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    @Test
    void aChunksSurfacesAreToldByHeight() {
        // A cave from 64 to 95 over chunks 0 to 3, rock everywhere else.
        PreviewTile t = tile(0, 0, 0, new int[]{0, 63, 64, 95, 96, 128}, (x, y, z) -> y >= 64 && y < 96 && x < 64 ? -7 : 7);
        CaveSlices caves = t.summary().caves();
        assertTrue(caves.surface(1, 7, 32, 64), "the floor's blocks");
        assertTrue(caves.surface(1, 7, 64, 96));
        assertFalse(caves.surface(1, 7, 0, 32));
        assertFalse(caves.surface(9, 7, 32, 64), "another chunk's");
        assertFalse(caves.surface(7, 1, 32, 64), "x and z are not swapped");
        t.setWater(LAVA, 32);
        assertTrue(t.summary().caves().surface(9, 7, 0, 32), "the sea's surface");
        assertFalse(t.summary().caves().surface(9, 7, 32, 64));
    }

    @Test
    void oneLayerAloneIsTheWholeSectionsLayer() {
        PreviewTile t = tile(0);
        t.setWater(LAVA, 32);
        for (int level = 0; level <= 2; level += 2) {
            LodSection whole = section(t, level, 1, 0, 1);
            for (int axis = 0; axis < 3; axis++) {
                for (int index : new int[]{0, S - 1}) {
                    LodSection layer = CaveVoxels.build(level, 1, 0, 1, (x, z) -> t, null, AIR, axis, index);
                    for (int a = 0; a < S; a++) {
                        for (int b = 0; b < S; b++) {
                            int x = axis == 0 ? index : a;
                            int y = axis == 1 ? index : axis == 0 ? a : b;
                            int z = axis == 2 ? index : b;
                            assertEquals(whole.material(x, y, z), layer.material(x, y, z));
                            assertEquals(whole.fill().get(x, y, z), layer.fill().get(x, y, z));
                            assertEquals(whole.blockLight().get(x, y, z), layer.blockLight().get(x, y, z));
                        }
                    }
                }
            }
        }
    }

    @Test
    void theFluidFillsTheFreeBlocksUnderItsLevelAndLightsThoseOver() {
        PreviewTile t = slabs(0, 20, 40);
        t.setWater(LAVA, 32);
        LodSection s = section(t, 0, 0, 0, 0);
        assertEquals(FLOOR, s.material(5, 19, 5));
        assertEquals(LAVA, s.material(5, 20, 5));
        assertEquals(LAVA, s.material(5, 31, 5));
        assertEquals(15, s.blockLight().get(5, 25, 5));
        assertEquals(0, s.skyLight().get(5, 25, 5));
        LodSection over = section(t, 0, 0, 1, 0);
        assertEquals(AIR, over.material(5, 0, 5));
        assertEquals(14, over.blockLight().get(5, 0, 5));
        assertEquals(7, over.blockLight().get(5, 7, 5));
        assertEquals(0, over.blockLight().get(5, 8, 5), "the roof's first block");
        assertEquals(CEILING, over.material(5, 8, 5));
        PreviewTile shelf = tile(0, 0, 0, new int[]{0, 19, 20, 39, 40, 41, 42, 128}, (x, y, z) -> y < 20 || y == 40 || y == 41 ? 7 : -7);
        shelf.setWater(LAVA, 32);
        LodSection shaded = section(shelf, 0, 0, 1, 0);
        assertEquals(7, shaded.blockLight().get(5, 7, 5));
        assertEquals(0, shaded.blockLight().get(5, 10, 5), "over the shelf");
        // A floor under the fluid's surface in the same coarse voxel: the fluid shows.
        PreviewTile shallow = slabs(0, 30, 90);
        shallow.setWater(LAVA, 32);
        assertEquals(LAVA, section(shallow, 3, 0, 0, 0).material(2, 3, 2));
        assertNull(CaveVoxels.build(0, 0, 8, 0, (x, z) -> t, null, AIR, -1, 0), "nothing over the world");
    }

    @Test
    void realChunksAreLeftEmpty() {
        PreviewTile t = slabs(0, 34, 97);
        LodSection s = CaveVoxels.build(0, 0, 0, 0, (x, z) -> t, (cx, cz) -> cx == 1, AIR, -1, 0);
        assertEquals(ROCK, s.material(15, 5, 5));
        assertEquals(AIR, s.material(16, 5, 5));
    }

    @Test
    void biomesFollowTheHeight() {
        PreviewTile t = slabs(0, 34, 97);
        for (int slice = 0; slice < 8; slice++) {
            t.cave().setBiome(0, 0, slice, 100 + slice);
        }
        LodSection s = section(t, 0, 0, 1, 0);
        assertEquals(102, s.biome(1, 0, 1));
        assertEquals(103, s.biome(1, 7, 1));
    }

    @Test
    void aTileMovesToAnotherStoresIds() {
        PreviewTile t = tile(0);
        t.setWater(LAVA, 32);
        t.cave().setBiome(1, 1, 1, 2);
        int[] materials = new int[13];
        for (int i = 0; i < materials.length; i++) {
            materials[i] = 100 + i;
        }
        t.remapIds(materials, new int[]{5, 6, 7});
        assertEquals(100 + LAVA, t.water());
        assertEquals(100 + ROCK, t.below());
        assertEquals(List.of(new CaveTile.Ground(110, 111, 112)), t.cave().grounds);
        assertEquals(7, t.cave().biome(1, 1, 20));
        assertEquals(-1, t.cave().biome(2, 1, 20));
    }

    @Test
    void aQuarterBuiltLaterJoinsTheOthers() {
        PreviewTile whole = tile(0);
        for (int c = 0; c < PreviewTile.CHUNKS; c++) {
            whole.cave().setBiome(c, c, 2, 40 + c);
        }
        CaveTile joined = new CaveTile(whole.cave().layers);
        for (int q = 3; q >= 0; q--) {
            joined.copyQuarter(whole.cave(), q);
        }
        assertArrayEquals(whole.cave().values, joined.values);
        assertArrayEquals(whole.cave().boxes, joined.boxes);
        assertArrayEquals(whole.cave().biomes, joined.biomes);
        assertThrows(IllegalArgumentException.class, () -> joined.copyQuarter(slabs(0, 34, 97).cave(), 0));
    }

    @Test
    void groundsPastTheMostKeepTheirFloor() {
        CaveTile c = tile(0).cave();
        int set = 0;
        for (int cz = 0; cz < PreviewTile.CELLS && set < 400; cz++) {
            for (int cx = 0; cx < PreviewTile.CELLS && set < 400; cx++) {
                for (int j = 0; j < c.boxes(); j++) {
                    if (c.surface(cx, cz, j)) {
                        c.setGround(cx, cz, j, new CaveTile.Ground(set % 50, 1000 + set, 2000));
                        assertEquals(set % 50, c.ground(cx, cz, j).floor());
                        set++;
                    }
                }
            }
        }
        assertEquals(CaveTile.MAX_GROUNDS, c.grounds.size());
    }

    @Test
    void aRemovedTileLeavesItsPlacesToACoarserOne(@TempDir Path dir) throws Exception {
        PreviewStore store = new PreviewStore(dir);
        store.write(1, 0, 0, tile(1));
        store.write(0, 0, 0, tile(0));
        store.write(0, 5, 5, tile(0, 5, 5, CaveTile.evenLayers(0, 128, 8), CaveTest::caves));
        assertEquals(0, PreviewStore.level(store.coarseSource(0, 10, 10)));
        List<Long> places = new ArrayList<>();
        List<Long> tiles = new ArrayList<>();
        store.addListener(places::add);
        store.addTileListener(tiles::add);

        assertTrue(store.remove(0, 0, 0));
        assertEquals(List.of(PreviewStore.key(0, 0)), places);
        assertEquals(List.of(PreviewStore.key(0, 0, 0)), tiles);
        assertEquals(PreviewStore.key(1, 0, 0), store.coarseSource(0, 10, 10));
        assertNotNull(store.read(0, 0), "the coarser tile shows there");
        assertNull(store.readFile(0, 0, 0));
        assertFalse(store.remove(0, 0, 0), "a second time");

        PreviewTile quarter = tile(0);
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
        store.write(2, 0, 0, tile(2));
        assertEquals(16, heard.size());
        assertNotNull(store.summary(3, 3).caves());
        PreviewTile fine = tile(0);
        fine.setQuarters(0x11);
        store.write(0, 0, 0, fine);
        assertEquals(PreviewStore.key(0, 0, 0), store.coarseSource(0, 10, 10));
        assertEquals(PreviewStore.key(2, 0, 0), store.coarseSource(0, 300, 10));
        assertEquals(0, store.read(store.coarseSource(0, 10, 10)).level());
        PreviewTile.Summary joined = store.summary(0, 0);
        assertTrue(joined.complete());
        assertNotNull(joined.caves());
        // A tile written again is read again, at level 0 too.
        store.write(0, 0, 0, slabs(0, 34, 97));
        assertTrue(store.read(PreviewStore.key(0, 0, 0)).cave().solid(0, 0, 33, 0));
        assertFalse(store.read(PreviewStore.key(0, 0, 0)).cave().solid(0, 0, 34, 0));
        assertNotNull(new PreviewStore(dir).summary(0, 0).caves(), "read again at the next start");
    }

    @Test
    void aDimensionsShapeIsTheMedianOfItsColumns() {
        int[] layers = CaveTile.evenLayers(0, 32, 8);
        double[][] columns = {
                {4, -4, -4, -4, 4},   // free from 4 to 27
                {4, 4, -4, -4, 4},    // free from 12 to 27
                {4, 4, -4, 4, 4},     // free from 12 to 19
                {9, 9, 9, 9, 9}};     // no cave: told by none
        CaveShape shape = CaveShape.of(layers, columns);
        assertEquals(12, shape.floor());
        assertEquals(29, shape.roof(), "zero is free, at 28");
        assertEquals(4, shape.most());
        assertEquals(CaveTile.MOST, shape.stored(4));
        assertEquals(CaveTile.MOST, shape.stored(400));
        assertEquals(1, shape.stored(1e-6));
        assertArrayEquals(new int[]{0, 11, 12, 28, 29, 32}, shape.flatLayers());
    }

    @Test
    void aFlatTileKeepsItsShapesFloorAndRoof() {
        int[] layers = CaveTile.evenLayers(-64, 128, 8);
        int[][] shapes = {{-20, 30}, {-64, 30}, {-20, 64}, {-64, 64}, {-63, 63}, {5, 6}, {64, 64}};
        for (int[] s : shapes) {
            CaveShape shape = new CaveShape(layers, 1, s[0], s[1]);
            CaveTile tile = new CaveTile(shape.flatLayers());
            for (int j = 0; j < tile.layers(); j++) {
                for (int c = 0; c < 4; c++) {
                    tile.setValue(c & 1, c >> 1, j, shape.flat(tile.layer(j)));
                }
            }
            for (int y = -64; y < 64; y++) {
                assertEquals(y < s[0] || y >= s[1], tile.solid(5, 40, y, 40), s[0] + " to " + s[1] + ", block " + y);
            }
        }
    }

    @Test
    void aWorldWithoutCaveOrWithoutRoofHasAShape() {
        int[] layers = CaveTile.evenLayers(0, 16, 8);
        CaveShape rock = CaveShape.of(layers, new double[][]{{2, 2, 2}});
        assertEquals(16, rock.floor());
        assertEquals(16, rock.roof());
        CaveShape open = CaveShape.of(layers, new double[][]{{2, -2, -2}});
        assertEquals(4, open.floor());
        assertEquals(16, open.roof());
        assertEquals(1, CaveShape.of(layers, new double[][]{{0, 0, 0}}).most(), "never divided by zero");
    }
}
