package io.lakio.farfield.core.stream;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.mesh.MaterialClassifier;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CaveIndexTest {

    private static final int AIR = 0;
    private static final int ROCK = 1;
    private static final int LAVA = 2;
    private static final int FENCE = 3;
    private static final int SLAB = 4;
    private static final MaterialClassifier CLASSES = m -> m == ROCK ? MaterialClassifier.OPAQUE
            : m == LAVA ? MaterialClassifier.TRANSLUCENT : m == FENCE ? MaterialClassifier.SHAPED
            : m == SLAB ? MaterialClassifier.PARTIAL : MaterialClassifier.AIR;
    /** The middle of the block of rock of {@link #rock}. */
    private static final long MIDDLE = key(5, 1, 5);

    private final Map<Long, LodSection> store = rock();
    private final Map<Long, Long> versions = new HashMap<>();
    private final Map<Long, long[]> kept = new HashMap<>();
    private int reads;

    private static long key(int x, int y, int z) {
        return LodKey.pack(0, x, y, z);
    }

    /** Solid rock over 5 x 4 x 5 sections from (3, 0, 3), inside one region. */
    private static Map<Long, LodSection> rock() {
        Map<Long, LodSection> store = new HashMap<>();
        for (int z = 3; z <= 7; z++) {
            for (int x = 3; x <= 7; x++) {
                for (int y = 0; y <= 3; y++) {
                    store.put(key(x, y, z), new LodSection(ROCK));
                }
            }
        }
        return store;
    }

    private Set<Long> hidden() throws IOException {
        long[] keys = store.keySet().stream().mapToLong(Long::longValue).toArray();
        long[] at = new long[keys.length];
        for (int i = 0; i < at.length; i++) {
            at[i] = versions.getOrDefault(keys[i], 1L);
        }
        return Set.copyOf(CaveIndex.hidden(keys, at, k -> {
            reads++;
            return store.get(k);
        }, CLASSES, m -> false, kept, 0));
    }

    /** The section with one voxel of {@code material}, the rest rock. */
    private void dig(long key, int x, int y, int z, int material) {
        LodSection s = new LodSection(ROCK);
        s.set(x, y, z, material);
        store.put(key, s);
        versions.merge(key, 2L, Long::sum);
    }

    @Test
    void rockWithRockAroundHides() throws IOException {
        Set<Long> hidden = hidden();
        // Not the rim, whose neighbors are not stored, nor the top under what may be open; the bottom does.
        assertEquals(3 * 3 * 3, hidden.size());
        assertTrue(hidden.contains(key(4, 0, 4)), "the world's floor is not looked at from below");
        assertTrue(hidden.contains(key(6, 2, 6)));
        assertFalse(hidden.contains(key(5, 3, 5)), "the roof is seen from above");
        assertFalse(hidden.contains(key(3, 1, 5)), "a neighbor is not stored");
    }

    @Test
    void aCaveShowsItsOwnSectionAndTheWallsThatTouchIt() throws IOException {
        dig(MIDDLE, 16, 16, 16, AIR);
        Set<Long> hidden = hidden();
        assertFalse(hidden.contains(MIDDLE));
        assertTrue(hidden.contains(key(4, 1, 5)), "the cave stops before its wall");
        int last = LodSection.SIZE - 1;
        int[][] holes = {{0, 9, 9, 4, 1, 5}, {last, 9, 9, 6, 1, 5}, {9, 0, 9, 5, 0, 5}, {9, last, 9, 5, 2, 5},
                {9, 9, 0, 5, 1, 4}, {9, 9, last, 5, 1, 6}};
        for (int[] h : holes) {
            dig(MIDDLE, h[0], h[1], h[2], AIR);
            Set<Long> now = hidden();
            assertFalse(now.contains(key(h[3], h[4], h[5])), () -> "the wall at " + h[3] + " " + h[4] + " " + h[5]);
            assertEquals(3 * 3 * 3 - 2, now.size(), "the cave and that wall only");
        }
    }

    @Test
    void lavaIsSeenThrough() throws IOException {
        dig(MIDDLE, 0, 9, 9, LAVA);
        assertFalse(hidden().contains(MIDDLE));
        assertFalse(hidden().contains(key(4, 1, 5)));
    }

    @Test
    void theRockBehindAFenceOrASlabIsSent() throws IOException {
        for (int block : new int[]{FENCE, SLAB}) {
            dig(MIDDLE, 0, 9, 9, block);
            assertFalse(hidden().contains(key(4, 1, 5)));
        }
    }

    @Test
    void aSectionOnItsRegionsEdgeStays() throws IOException {
        Map<Long, LodSection> moved = new HashMap<>();
        store.forEach((k, s) -> moved.put(key(LodKey.x(k) - 5, LodKey.y(k), LodKey.z(k)), s));
        store.clear();
        store.putAll(moved);
        Set<Long> hidden = hidden();
        assertFalse(hidden.contains(key(0, 1, 5)));
        assertFalse(hidden.contains(key(-1, 1, 5)));
        assertTrue(hidden.contains(key(1, 1, 5)), "inside the region");
    }

    @Test
    void onlyTheFinestLevelHides() {
        assertFalse(CaveIndex.hidden(LodKey.pack(1, 5, 1, 5), k -> 0));
        assertTrue(CaveIndex.hidden(MIDDLE, k -> 0));
    }

    @Test
    void onlyAWrittenSectionIsReadAgain() throws IOException {
        hidden();
        assertEquals(store.size(), reads);
        dig(MIDDLE, 0, 9, 9, AIR);
        assertFalse(hidden().contains(MIDDLE));
        assertEquals(store.size() + 1, reads);
    }
}
