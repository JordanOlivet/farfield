package io.lakio.farfield.core.world;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.anvil.ChunkData;
import io.lakio.farfield.core.anvil.SectionData;
import io.lakio.farfield.core.lod.LodSection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LodWorldTest {

    @TempDir
    Path dir;

    /** Chunk (cx, cz) with section -1 all stone and section 0 dirt in its lower half (y 0..7). */
    private static ChunkData chunk(LodWorld world, int cx, int cz) {
        int stone = world.blockStates().id("minecraft:stone");
        int dirt = world.blockStates().id("minecraft:dirt");
        int plains = world.biomes().id("minecraft:plains");
        ChunkData chunk = new ChunkData();
        chunk.beginLive(cx, cz);
        SectionData below = chunk.addLiveSection(-1);
        below.setBlockPalette(new int[]{stone}, 1);
        below.setBiomePalette(new int[]{plains}, 1);
        byte[] dark = new byte[SectionData.LIGHT_BYTES];
        below.setSkyLight(dark);
        SectionData ground = chunk.addLiveSection(0);
        ground.setBlockPalette(new int[]{world.air(), dirt}, 2);
        short[] indices = ground.blockIndicesForWrite();
        for (int i = 0; i < SectionData.BLOCK_COUNT; i++) {
            indices[i] = (short) ((i >> 8) < 8 ? 1 : 0);
        }
        ground.setBiomePalette(new int[]{plains}, 1);
        chunk.addLiveSection(1); // no blocks: ignored
        return chunk;
    }

    @Test
    void recordsMirrorAWorldAndTheirVersionMovesOnRewrite() throws IOException {
        Path server = dir.resolve("server");
        Path client = dir.resolve("client");
        long key = LodKey.pack(0, 1, 0, -1);
        try (LodWorld from = LodWorld.open(server, MaterialTable.SIMPLE);
             LodWorld to = LodWorld.open(client, MaterialTable.SIMPLE)) {
            from.ingest(chunk(from, 3, -1));
            from.flush(0);
            long version = from.version(key);
            assertTrue(version >= 0);
            assertEquals(-1, from.version(LodKey.pack(0, 9, 9, 9)));
            List<Long> regionKeys = new ArrayList<>();
            List<Long> regionVersions = new ArrayList<>();
            from.forEachVersion(0, 0, -1, (k, v) -> {
                regionKeys.add(k);
                regionVersions.add(v);
            });
            assertEquals(Set.of(key, LodKey.pack(0, 1, -1, -1)), Set.copyOf(regionKeys));
            for (int i = 0; i < regionKeys.size(); i++) {
                assertEquals(from.version(regionKeys.get(i)), regionVersions.get(i));
            }

            // The mirror takes the keys in the server's id order, then the records as they are.
            for (int id = 0; id < from.blockStates().size(); id++) {
                assertEquals(id, to.blockStates().id(from.blockStates().key(id)));
            }
            for (int id = 0; id < from.biomes().size(); id++) {
                assertEquals(id, to.biomes().id(from.biomes().key(id)));
            }
            List<Long> heard = new ArrayList<>();
            to.addListener(heard::add);
            byte[] record = from.readRecord(key);
            to.putRecord(key, record, 0, record.length);
            assertEquals(List.of(key), heard);
            LodSection mirrored = to.read(key);
            assertEquals(from.blockStates().id("minecraft:dirt"), mirrored.material(16, 7, 16));
            assertEquals(from.read(key).material(16, 8, 16), mirrored.material(16, 8, 16));
            assertTrue(!to.hasDirtyMips(), "a mirror never rebuilds coarse levels");

            // A mirror with a key of its own first: the server's ids land elsewhere, translated on receipt.
            try (LodWorld other = LodWorld.open(dir.resolve("other"), MaterialTable.SIMPLE)) {
                int own = other.blockStates().id("farfield:client_only");
                io.lakio.farfield.core.stream.KeyTranslation blocks =
                        new io.lakio.farfield.core.stream.KeyTranslation(other.blockStates());
                io.lakio.farfield.core.stream.KeyTranslation biomes =
                        new io.lakio.farfield.core.stream.KeyTranslation(other.biomes());
                String[] serverBlocks = new String[from.blockStates().size()];
                for (int id = 0; id < serverBlocks.length; id++) {
                    serverBlocks[id] = from.blockStates().key(id);
                }
                String[] serverBiomes = new String[from.biomes().size()];
                for (int id = 0; id < serverBiomes.length; id++) {
                    serverBiomes[id] = from.biomes().key(id);
                }
                assertTrue(blocks.add(0, serverBlocks));
                assertTrue(biomes.add(0, serverBiomes));
                assertTrue(blocks.add(1, java.util.Arrays.copyOfRange(serverBlocks, 1, 2)), "keys held again");
                assertFalse(blocks.add(serverBlocks.length + 1, new String[]{"x:gap"}));
                assertFalse(blocks.add(0, new String[]{"x:other"}));
                LodSection received = other.decodeRecord(key, record);
                assertTrue(received.remapIds(blocks.map(), biomes.map()));
                other.putSection(key, received);
                LodSection translated = other.read(key);
                assertEquals("minecraft:dirt", other.blockStates().key(translated.material(16, 7, 16)));
                assertTrue(translated.material(16, 7, 16) != own);
                LodSection original = from.read(key);
                assertEquals(from.biomes().key(original.biome(4, 1, 4)),
                        other.biomes().key(translated.biome(4, 1, 4)));
            }

            // Another chunk in the same section: a new record, a new version.
            from.ingest(chunk(from, 2, -1));
            from.flush(0);
            assertTrue(from.version(key) != version);
            long epoch = from.epoch();
            assertTrue(epoch != 0);
            assertEquals(epoch, from.epoch(), "the epoch is kept");
        }
    }

    @Test
    void ingestWritesTheChunkOctantsAndSkipsUnchangedSections() throws IOException {
        try (LodWorld world = LodWorld.open(dir, MaterialTable.SIMPLE)) {
            List<Long> written = new ArrayList<>();
            world.addListener(written::add);
            int stone = world.blockStates().id("minecraft:stone");
            int dirt = world.blockStates().id("minecraft:dirt");

            world.ingest(chunk(world, 3, -1));
            world.flush(0);
            assertEquals(2, world.sectionsWritten());
            LodSection below = world.read(LodKey.pack(0, 1, -1, -1));
            assertNotNull(below);
            assertEquals(stone, below.material(16, 16, 16));
            assertEquals(stone, below.material(31, 31, 31));
            assertEquals(world.air(), below.material(15, 31, 31), "other chunks' octants stay air");
            assertEquals(world.air(), below.material(31, 15, 31), "chunk section -2 is absent");
            assertEquals(0, below.skyLight().get(20, 20, 20));
            assertEquals(15, below.skyLight().get(0, 20, 20));
            LodSection ground = world.read(LodKey.pack(0, 1, 0, -1));
            assertEquals(dirt, ground.material(16, 7, 16));
            assertEquals(world.air(), ground.material(16, 8, 16));
            assertEquals(world.biomes().id("minecraft:plains"), ground.biome(5, 0, 5));

            world.ingest(chunk(world, 3, -1));
            world.flush(0);
            assertEquals(2, world.sectionsWritten());
            assertEquals(2, world.sectionsUnchanged());
            assertEquals(Set.of(LodKey.pack(0, 1, -1, -1), LodKey.pack(0, 1, 0, -1)), Set.copyOf(written));
            assertEquals(2, written.size());
        }
    }

    @Test
    void aRebuildQueuesEveryCoarseLevelApartAndBuildsItInSlices() throws IOException {
        try (LodWorld world = LodWorld.open(dir, MaterialTable.SIMPLE)) {
            // Chunks far apart: four level-0 columns of two sections (y -1 and 0), under eight
            // level-1 parents.
            for (int i = 0; i < 4; i++) {
                world.ingest(chunk(world, i * 4, 0));
            }
            world.flush(0);
            world.buildMips();
            long top = world.version(LodKey.pack(4, 0, -1, 0));
            assertTrue(top >= 0);

            assertEquals(8, world.rebuildCoarseLevels());
            int[] pending = world.coarseLevelsPending();
            assertEquals(8, pending[1]);
            assertTrue(pending[4] >= 1, "every level is queued, not only level 1");
            assertTrue(world.rebuilding());
            // The rebuild is apart from new chunks' work: building that leaves it as it was.
            assertTrue(!world.hasDirtyMips());
            world.ingest(chunk(world, 40, 0));
            world.flush(0);
            world.buildMips();
            assertEquals(8, world.coarseLevelsPending()[1]);
            // Slices of time until done, the finest level first.
            int slices = 0;
            while (world.rebuilding()) {
                world.buildRebuildSlice(null, 1_000_000L);
                slices++;
                assertTrue(slices < 10_000);
            }
            assertEquals(0, world.mipsToUpgrade());
            // Built again from the same level 0: the same data, so the top section is unchanged.
            assertEquals(top, world.version(LodKey.pack(4, 0, -1, 0)));
        }
    }

    @Test
    void aCancelledRebuildLeavesNothingToBuild() throws IOException {
        try (LodWorld world = LodWorld.open(dir, MaterialTable.SIMPLE)) {
            world.ingest(chunk(world, 0, 0));
            world.flush(0);
            world.buildMips();
            int queued = world.rebuildCoarseLevels();
            assertTrue(queued > 0);
            int total = 0;
            for (int n : world.coarseLevelsPending()) {
                total += n;
            }
            assertEquals(total, world.cancelRebuild());
            assertTrue(!world.rebuilding());
            assertEquals(0, world.mipsToUpgrade());
            assertEquals(0, world.cancelRebuild(), "nothing left to cancel");
        }
    }

    @Test
    void aMirrorNeverRebuildsItsCoarseLevels() throws IOException {
        try (LodWorld world = LodWorld.open(dir, MaterialTable.SIMPLE)) {
            world.ingest(chunk(world, 0, 0));
            world.flush(0);
            world.buildMips();
        }
        // An older mip rules version on disk: a store rebuilds at open, a mirror does not.
        java.nio.file.Files.writeString(dir.resolve("mips.version"), "1");
        try (LodWorld mirror = LodWorld.openMirror(dir, MaterialTable.SIMPLE)) {
            assertTrue(!mirror.rebuilding());
            assertEquals(0, mirror.mipsToUpgrade());
        }
        try (LodWorld store = LodWorld.open(dir, MaterialTable.SIMPLE)) {
            assertTrue(store.rebuilding());
        }
    }

    @Test
    void aStoreBuiltToFiveLevelsBuildsTheLevelsAboveFromItsTop() throws IOException {
        try (LodWorld world = LodWorld.open(dir, MaterialTable.SIMPLE)) {
            world.ingest(chunk(world, 0, 0));
            world.flush(0);
            world.buildMips();
            assertNotNull(world.read(LodKey.pack(LodWorld.LEVELS - 1, 0, -1, 0)), "a new store builds every level");
        }
        // A store of before ADR-137: levels 0 to 4, no marker.
        java.nio.file.Files.delete(dir.resolve("mips.levels"));
        for (int level = 5; level < LodWorld.LEVELS; level++) {
            Path levelDir = dir.resolve("sections").resolve("L" + level);
            try (var files = java.nio.file.Files.list(levelDir)) {
                for (Path f : (Iterable<Path>) files::iterator) {
                    java.nio.file.Files.delete(f);
                }
            }
            java.nio.file.Files.delete(levelDir);
        }
        try (LodWorld world = LodWorld.open(dir, MaterialTable.SIMPLE)) {
            assertNull(world.read(LodKey.pack(5, 0, -1, 0)));
            assertEquals(2 * (LodWorld.LEVELS - 5), world.mipsToUpgrade(), "two section heights a level, from 5 up");
            int[] pending = world.coarseLevelsPending();
            assertEquals(0, pending[1] + pending[2] + pending[3] + pending[4], "the levels under 5 untouched");
            while (world.rebuilding()) {
                world.buildRebuildSlice(null, 1_000_000L);
            }
            assertNotNull(world.read(LodKey.pack(7, 0, -1, 0)));
            assertEquals(Integer.toString(LodWorld.LEVELS), java.nio.file.Files.readString(dir.resolve("mips.levels")).trim());
        }
        try (LodWorld world = LodWorld.open(dir, MaterialTable.SIMPLE)) {
            assertEquals(0, world.mipsToUpgrade(), "built once");
            assertNotNull(world.read(LodKey.pack(8, 0, -1, 0)), "level 8 kept at a reopen (the old preview's L8 cleanup)");
        }
    }

    @Test
    void aStoreOfTheFourBitKeysIsConvertedAtOpen() throws IOException {
        long key = LodKey.pack(0, 0, -1, 0);
        int stone;
        try (LodWorld world = LodWorld.open(dir, MaterialTable.SIMPLE)) {
            stone = world.blockStates().id("minecraft:stone");
            world.ingest(chunk(world, 0, 0));
            world.flush(0);
            world.buildMips();
        }
        // Back to the layout before ADR-138 (level 4 bits, x 24, z 24, y 12), its marker gone.
        Path sections = dir.resolve("sections");
        try (var levels = java.nio.file.Files.list(sections)) {
            for (Path level : (Iterable<Path>) levels::iterator) {
                if (!java.nio.file.Files.isDirectory(level)) {
                    continue;
                }
                try (var files = java.nio.file.Files.list(level)) {
                    for (Path f : (Iterable<Path>) files::iterator) {
                        if (f.getFileName().toString().endsWith(".ffl")) {
                            io.lakio.farfield.core.storage.LogStore.rekey(f, k -> (long) LodKey.level(k) << 60
                                    | ((long) LodKey.x(k) & 0xFFFFFFL) << 36 | ((long) LodKey.z(k) & 0xFFFFFFL) << 12
                                    | (LodKey.y(k) & 0xFFFL));
                        }
                    }
                }
            }
        }
        java.nio.file.Files.delete(sections.resolve("keys.version"));
        try (LodWorld world = LodWorld.open(dir, MaterialTable.SIMPLE)) {
            LodSection section = world.read(key);
            assertNotNull(section, "found under the new layout");
            assertEquals(stone, section.material(0, 31, 0));
            assertNotNull(world.read(LodKey.pack(7, 0, -1, 0)));
        }
        assertEquals("2", java.nio.file.Files.readString(sections.resolve("keys.version")).trim());
    }

    @Test
    void buildMipsPropagatesToTheTopLevel() throws IOException {
        try (LodWorld world = LodWorld.open(dir, MaterialTable.SIMPLE)) {
            int stone = world.blockStates().id("minecraft:stone");
            world.ingest(chunk(world, 0, 0));
            assertNull(world.read(LodKey.pack(0, 0, -1, 0)), "cached, not written yet");
            assertEquals(2, world.pendingSections());
            world.flush(0);
            assertTrue(world.hasDirtyMips());
            int written = world.buildMips(Executors.newFixedThreadPool(2));
            assertTrue(written >= 4, "at least one parent per level: " + written);
            assertTrue(!world.hasDirtyMips());
            // Level 1 section (0, -1, 0) spans blocks -64..-1; chunk section -1 is
            // its top quarter (y 24..31 in level-1 voxels), x and z 0..7.
            LodSection level1 = world.read(LodKey.pack(1, 0, -1, 0));
            assertEquals(stone, level1.material(0, 31, 0));
            assertEquals(stone, level1.material(7, 24, 7));
            assertEquals(world.air(), level1.material(8, 31, 0));
            assertNotNull(world.read(LodKey.pack(4, 0, -1, 0)));
            assertEquals(0, world.buildMips(), "nothing left to build");
        }
    }

    @Test
    void reopenKeepsKeysAndSections() throws IOException {
        int stone;
        LodSection before;
        try (LodWorld world = LodWorld.open(dir, MaterialTable.SIMPLE)) {
            world.blockStates().id("minecraft:bedrock");
            world.ingest(chunk(world, -5, 7));
            world.flush(0);
            stone = world.blockStates().id("minecraft:stone");
            before = world.read(LodKey.pack(0, -3, -1, 3));
        }
        assertTrue(Files.readString(dir.resolve("block_states.txt")).startsWith("minecraft:air\n"));
        try (LodWorld world = LodWorld.open(dir, MaterialTable.SIMPLE)) {
            assertEquals(stone, world.blockStates().id("minecraft:stone"));
            LodSection after = world.read(LodKey.pack(0, -3, -1, 3));
            assertEquals(before.material(16, 16, 16), after.material(16, 16, 16));
            assertEquals(stone, after.material(16, 16, 16));
            assertNull(world.read(LodKey.pack(0, 100, 0, 100)));
        }
    }

    /** A chunk of mixed materials, sky light and biomes in sections -1 to 1, from {@code random}. */
    private static ChunkData randomChunk(LodWorld world, int cx, int cz, java.util.Random random) {
        // Five common blocks, then 30 rare ones: palettes past 16 and 32 entries, so they grow while copied.
        int[] blocks = new int[35];
        blocks[0] = world.air();
        blocks[1] = world.blockStates().id("minecraft:stone");
        blocks[2] = world.blockStates().id("minecraft:dirt");
        blocks[3] = world.blockStates().id("minecraft:water");
        blocks[4] = world.blockStates().id("minecraft:oak_leaves");
        for (int i = 5; i < blocks.length; i++) {
            blocks[i] = world.blockStates().id("minecraft:test_block_" + i);
        }
        int[] biomes = {world.biomes().id("minecraft:plains"), world.biomes().id("minecraft:forest")};
        ChunkData chunk = new ChunkData();
        chunk.beginLive(cx, cz);
        int ground = 8 + random.nextInt(24);
        for (int sy = -1; sy <= 1; sy++) {
            SectionData s = chunk.addLiveSection(sy);
            s.setBlockPalette(blocks, blocks.length);
            short[] indices = s.blockIndicesForWrite();
            for (int i = 0; i < SectionData.BLOCK_COUNT; i++) {
                int y = sy * 16 + (i >> 8);
                int under = y < ground ? (random.nextInt(40) == 0 ? 5 + random.nextInt(30) : 1 + random.nextInt(2))
                        : y < ground + 2 ? random.nextInt(5) : 0;
                indices[i] = (short) under;
            }
            s.setBiomePalette(biomes, 2);
            byte[] cells = s.biomeIndicesForWrite();
            for (int i = 0; i < SectionData.BIOME_COUNT; i++) {
                cells[i] = (byte) random.nextInt(2);
            }
            byte[] sky = new byte[SectionData.LIGHT_BYTES];
            random.nextBytes(sky);
            s.setSkyLight(sky);
        }
        return chunk;
    }

    /** Every stored key of the region (0, 0) on every level, encoded. */
    private static java.util.Map<Long, byte[]> encoded(LodWorld world) throws IOException {
        java.util.Map<Long, byte[]> out = new java.util.HashMap<>();
        io.lakio.farfield.core.storage.SectionCodec codec = new io.lakio.farfield.core.storage.SectionCodec();
        for (int level = 0; level < LodWorld.LEVELS; level++) {
            List<Long> keys = new ArrayList<>();
            world.forEachVersion(level, 0, 0, (k, v) -> keys.add(k));
            for (long key : keys) {
                io.lakio.farfield.core.util.ByteWriter w = new io.lakio.farfield.core.util.ByteWriter(1024);
                codec.encode(world.read(key), w);
                out.put(key, w.toByteArray());
            }
        }
        return out;
    }

    @Test
    void childrenKeptDecodedBuildTheSameParentsAsChildrenReadBack() throws IOException {
        var pool = Executors.newFixedThreadPool(3);
        try (LodWorld kept = LodWorld.open(dir.resolve("kept"), MaterialTable.SIMPLE);
             LodWorld read = LodWorld.open(dir.resolve("read"), MaterialTable.SIMPLE)) {
            read.keepWritten = false;
            java.util.Random seeds = new java.util.Random(7);
            for (int round = 0; round < 4; round++) {
                long seed = seeds.nextLong();
                for (LodWorld world : List.of(kept, read)) {
                    java.util.Random random = new java.util.Random(seed);
                    for (int cx = 0; cx < 6; cx++) {
                        for (int cz = 0; cz < 6; cz++) {
                            if (round == 0 || random.nextInt(3) == 0) {
                                world.ingest(randomChunk(world, cx, cz, random));
                            }
                        }
                    }
                    world.flush(0);
                    world.buildMips(pool);
                }
            }
            java.util.Map<Long, byte[]> a = encoded(kept);
            java.util.Map<Long, byte[]> b = encoded(read);
            assertEquals(b.keySet(), a.keySet());
            assertTrue(a.size() > 40, "sections on every level: " + a.size());
            for (long key : a.keySet()) {
                assertTrue(java.util.Arrays.equals(b.get(key), a.get(key)), LodKey.toString(key));
            }
        } finally {
            pool.shutdown();
        }
    }

    /** Every stored key of the regions around the origin on every level, encoded. */
    private static java.util.Map<Long, byte[]> encodedAround(LodWorld world) throws IOException {
        java.util.Map<Long, byte[]> out = new java.util.HashMap<>();
        io.lakio.farfield.core.storage.SectionCodec codec = new io.lakio.farfield.core.storage.SectionCodec();
        for (int level = 0; level < LodWorld.LEVELS; level++) {
            for (int rz = -1; rz <= 0; rz++) {
                for (int rx = -1; rx <= 0; rx++) {
                    List<Long> keys = new ArrayList<>();
                    world.forEachVersion(level, rx, rz, (k, v) -> keys.add(k));
                    for (long key : keys) {
                        io.lakio.farfield.core.util.ByteWriter w = new io.lakio.farfield.core.util.ByteWriter(1024);
                        codec.encode(world.read(key), w);
                        out.put(key, w.toByteArray());
                    }
                }
            }
        }
        return out;
    }

    @Test
    void parentsBuiltFromTheirChangedOctantsEqualParentsBuiltWhole() throws IOException {
        var pool = Executors.newFixedThreadPool(3);
        try (LodWorld partial = LodWorld.open(dir.resolve("partial"), MaterialTable.SIMPLE);
             LodWorld whole = LodWorld.open(dir.resolve("whole"), MaterialTable.SIMPLE)) {
            whole.partialBuilds = false;
            java.util.Random seeds = new java.util.Random(11);
            for (int round = 0; round < 5; round++) {
                long seed = seeds.nextLong();
                for (LodWorld world : List.of(partial, whole)) {
                    java.util.Random random = new java.util.Random(seed);
                    // Chunks on both sides of the origin: octants of negative coordinates too.
                    for (int cx = -6; cx < 6; cx++) {
                        for (int cz = -6; cz < 6; cz++) {
                            if (round == 0 || random.nextInt(4) == 0) {
                                world.ingest(randomChunk(world, cx, cz, random));
                            }
                        }
                    }
                    world.flush(0);
                    world.buildMips(pool);
                }
            }
            assertTrue(partial.partialParents.sum() > 50, "parents built in part: " + partial.partialParents.sum());
            assertEquals(0, whole.partialParents.sum());
            java.util.Map<Long, byte[]> a = encodedAround(partial);
            java.util.Map<Long, byte[]> b = encodedAround(whole);
            assertEquals(b.keySet(), a.keySet());
            assertTrue(a.size() > 100, "sections on every level: " + a.size());
            for (long key : a.keySet()) {
                assertTrue(java.util.Arrays.equals(b.get(key), a.get(key)), LodKey.toString(key));
            }
        } finally {
            pool.shutdown();
        }
    }
}
