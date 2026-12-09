package io.lakio.farfield.core.select;

import io.lakio.farfield.core.LodKey;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LodSelectorTest {

    /** Terrain everywhere in y -64..0 (sections that touch it exist), all ready unless listed. */
    private static LodSelector.Sections terrain(Set<Long> notReady) {
        return new LodSelector.Sections() {
            @Override
            public boolean exists(long key) {
                int size = 32 << LodKey.level(key);
                int minY = LodKey.y(key) * size;
                return minY < 0 && minY + size > -64;
            }

            @Override
            public boolean ready(long key) {
                return !notReady.contains(key);
            }
        };
    }

    /**
     * A world 1,024 blocks wide that wraps around, from -512 on X and Z, seen
     * in an endless frame: terrain in y -64..0 in every section that is one
     * whole section of a copy of the world; the others lie across an edge.
     */
    private static LodSelector.Sections wrappedTerrain() {
        io.lakio.farfield.core.world.WorldWrap wrap =
                io.lakio.farfield.core.world.WorldWrap.of(true, -512, 1024, true, -512, 1024, 0);
        LodSelector.Sections terrain = terrain(Set.of());
        return new LodSelector.Sections() {
            @Override
            public boolean crossing(long key) {
                return wrap.foldSection(LodKey.level(key), LodKey.x(key), LodKey.z(key))
                        == io.lakio.farfield.core.world.WorldWrap.NOT_WHOLE;
            }

            @Override
            public boolean exists(long key) {
                return !crossing(key) && terrain.exists(key);
            }

            @Override
            public boolean ready(long key) {
                return true;
            }
        };
    }

    @Test
    void sectionsAcrossTheEdgeOfAWrappedWorldAreDrawnAsTheirChildren() {
        LodSelector.Sections sections = wrappedTerrain();
        LodSelector selector = new LodSelector(16, 2.0);
        List<Long> draw = new ArrayList<>();
        List<Long> want = new ArrayList<>();
        // A player 12 blocks from the east edge, looking as far as half the world.
        selector.select(500, 70, 0, -64, 320, 512, sections, draw::add, want::add);
        assertTrue(want.isEmpty());
        assertTrue(draw.contains(LodKey.pack(0, 15, -1, 0)), "the player's own column at level 0");
        for (long key : draw) {
            assertTrue(!sections.crossing(key), LodKey.toString(key) + " lies across the edge");
            assertTrue(LodKey.level(key) <= 4, LodKey.toString(key) + " is wider than half the world");
        }
        // Every column around the player, past the edge too, is drawn by one section and one only.
        for (int x = 500 - 448; x <= 500 + 448; x += 32) {
            for (int z = -448; z <= 448; z += 32) {
                if (Math.hypot(x - 500, z) > 440) {
                    continue;
                }
                int covering = 0;
                for (long key : draw) {
                    int size = 32 << LodKey.level(key);
                    if (Math.floorDiv(x, size) == LodKey.x(key) && Math.floorDiv(z, size) == LodKey.z(key)
                            && Math.floorDiv(-32, size) == LodKey.y(key)) {
                        covering++;
                    }
                }
                assertEquals(1, covering, "sections drawn over " + x + ", " + z);
            }
        }
    }

    @Test
    void sectionsPastTheEdgeOffTheGridAreSkippedNotSplit() {
        // 10,000 blocks, 625 chunks: no copy past the edge is on any section grid, so nothing is drawn
        // there, and the selection must not descend through it down to level 0.
        io.lakio.farfield.core.world.WorldWrap wrap =
                io.lakio.farfield.core.world.WorldWrap.of(true, -5000, 10_000, false, 0, 0, 0);
        LodSelector.Sections terrain = terrain(Set.of());
        int[] asked = new int[1];
        LodSelector.Sections sections = new LodSelector.Sections() {
            @Override
            public boolean crossing(long key) {
                asked[0]++;
                return wrap.crossesEdge(LodKey.level(key), LodKey.x(key), LodKey.z(key));
            }

            @Override
            public boolean exists(long key) {
                return wrap.foldSection(LodKey.level(key), LodKey.x(key), LodKey.z(key))
                        != io.lakio.farfield.core.world.WorldWrap.NOT_WHOLE && terrain.exists(key);
            }

            @Override
            public boolean ready(long key) {
                return true;
            }
        };
        LodSelector selector = new LodSelector(16, 2.0);
        List<Long> draw = new ArrayList<>();
        selector.select(4900, 70, 0, -64, 320, 5000, sections, draw::add, k -> { });
        for (long key : draw) {
            int size = 32 << LodKey.level(key);
            assertTrue((long) LodKey.x(key) * size + size <= 5000, LodKey.toString(key) + " is past the edge");
        }
        assertTrue(draw.contains(LodKey.pack(0, 4900 >> 5, -1, 0)), "the player's own column");
        assertTrue(asked[0] < 20_000, asked[0] + " sections visited");
    }

    @Test
    void sectionsOutsideTheViewKeepTheUsualDetail() {
        // A zoomed view (detail 40) toward +X; behind it, the usual detail 2.
        LodSelector selector = new LodSelector(5, 40.0);
        selector.setOutsideView(key -> LodKey.x(key) >= 0, 2.0);
        List<Long> draw = new ArrayList<>();
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), draw::add, k -> { });
        int finestAhead = 0;
        int finestBehind = 0;
        for (long key : draw) {
            if (LodKey.level(key) == 0) {
                if (LodKey.x(key) >= 0) {
                    finestAhead++;
                } else {
                    finestBehind++;
                }
            }
        }
        // Ahead, level 0 reaches 40 sections of 32 blocks; behind, 2 of them.
        assertTrue(finestAhead > 20 * finestBehind, finestAhead + " ahead, " + finestBehind + " behind");
        assertTrue(finestBehind > 0);
    }

    @Test
    void aLevelLockDrawsNothingFinerOverTheWholeDistance() {
        LodSelector selector = new LodSelector(5, 2.0);
        selector.setForcedLevel(2);
        List<Long> draw = new ArrayList<>();
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), draw::add, k -> { });
        assertTrue(draw.stream().allMatch(k -> LodKey.level(k) >= 2), "nothing finer than the lock");
        // The locked level up close, coarser levels far away, up to the whole distance.
        assertTrue(draw.contains(LodKey.pack(2, 0, -1, 0)));
        assertTrue(draw.stream().anyMatch(k -> LodKey.level(k) == 4 && Math.abs(LodKey.x(k) * 512) > 3000));

        selector.setForcedLevel(-1);
        draw.clear();
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), draw::add, k -> { });
        assertTrue(draw.stream().anyMatch(k -> LodKey.level(k) == 0));
    }

    @Test
    void finerNearCoarserFarAndNoOverlap() {
        LodSelector selector = new LodSelector(5, 2.0);
        List<Long> draw = new ArrayList<>();
        List<Long> want = new ArrayList<>();
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), draw::add, want::add);
        assertTrue(want.isEmpty());
        int[] perLevel = new int[5];
        for (long key : draw) {
            perLevel[LodKey.level(key)]++;
        }
        assertTrue(perLevel[0] > 0 && perLevel[4] > 0, java.util.Arrays.toString(perLevel));
        // The camera's own column is drawn at level 0.
        assertTrue(draw.contains(LodKey.pack(0, 0, -1, 0)));
        // No drawn section contains another one.
        Set<Long> drawn = new HashSet<>(draw);
        for (long key : draw) {
            long k = key;
            while (LodKey.level(k) < 4) {
                k = LodKey.parent(k);
                assertTrue(!drawn.contains(k), LodKey.toString(key) + " inside " + LodKey.toString(k));
            }
        }
    }

    @Test
    void parentCoversChildrenThatAreNotReady() {
        LodSelector selector = new LodSelector(5, 2.0);
        long child = LodKey.pack(0, 0, -1, 0);
        List<Long> draw = new ArrayList<>();
        List<Long> want = new ArrayList<>();
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of(child)), draw::add, want::add);
        assertEquals(List.of(child), want);
        assertTrue(draw.contains(LodKey.parent(child)));
        assertTrue(!draw.contains(child));
    }

    @Test
    void aSectionTooCoarseForItsDistanceDoesNotStandInForItsChildren() {
        // Level 0 wanted 70 blocks below the camera; levels 0 to 2 over it not meshed yet. The level-3
        // section, 3 levels coarser, would draw 8-block voxels there (ADR-150): it splits anyway.
        LodSelector selector = new LodSelector(5, 2.0);
        long l0 = LodKey.pack(0, 0, -1, 0);
        long l1 = LodKey.parent(l0);
        long l2 = LodKey.parent(l1);
        long l3 = LodKey.parent(l2);
        List<Long> draw = new ArrayList<>();
        List<Long> want = new ArrayList<>();
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of(l0, l1, l2)), draw::add, want::add);
        assertTrue(!draw.contains(l3), "the level-3 section stands in for nothing");
        assertTrue(!draw.contains(l2) && !draw.contains(l1) && !draw.contains(l0));
        assertTrue(want.contains(l2) && want.contains(l1), "the missing levels are asked for at once");
        // Its ready siblings of level 2 draw their own detail meanwhile.
        assertTrue(draw.contains(LodKey.pack(1, 2, -1, 0)), "a sibling's level-1 section, 146 blocks away");
        assertTrue(selector.tooCoarse() >= 1);
        // Two levels coarser stands in, as before: level 2 over a level-0 child alone not meshed.
        LodSelector near = new LodSelector(5, 2.0);
        draw.clear();
        near.select(0, 70, 0, -64, 320, 4000, terrain(Set.of(l0, l1)), draw::add, want::add);
        assertTrue(draw.contains(l2), "a level-2 section stands in two levels above level 0");
        assertEquals(0, near.tooCoarse());
    }

    @Test
    void theNearestHoleInViewPastTheFloorIsKept() {
        // A level-3 section 768 blocks east not meshed any more, a child not either, its parent split
        // before: nothing draws there.
        long far = LodKey.pack(3, 3, -1, 0);
        long child = LodKey.pack(2, 6, -1, 0);
        LodSelector selector = new LodSelector(5, 2.0);
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), k -> { }, k -> { });
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of(far, child)), k -> { }, k -> { });
        double hole = selector.nearestHole();
        assertTrue(hole >= 768 && hole < 800, "the hole 768 blocks away: " + hole);
        // Everything ready: no hole.
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), k -> { }, k -> { });
        assertEquals(Double.POSITIVE_INFINITY, selector.nearestHole());
        // Under the floor (the game's own chunks), or out of view: not counted.
        selector.setHoleFloor(2000);
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), k -> { }, k -> { });
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of(far, child)), k -> { }, k -> { });
        assertEquals(Double.POSITIVE_INFINITY, selector.nearestHole());
        selector.setHoleFloor(0);
        // Sections the game draws whole itself are no hole (ADR-164): meshed last, they show nothing.
        selector.setDrawnByGame(key -> key == far || key == child);
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), k -> { }, k -> { });
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of(far, child)), k -> { }, k -> { });
        assertEquals(Double.POSITIVE_INFINITY, selector.nearestHole());
        selector.setDrawnByGame(key -> false);
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), k -> { }, k -> { });
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of(far, child)), k -> { }, k -> { });
        assertTrue(selector.nearestHole() >= 768, "drawn by the LODs again: the hole is back");
        selector.setDrawnByGame(null);
        selector.setOutsideView(key -> LodKey.x(key) < 0, 2.0);
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), k -> { }, k -> { });
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of(far, child)), k -> { }, k -> { });
        assertEquals(Double.POSITIVE_INFINITY, selector.nearestHole());
        // Nothing known yet anywhere: a hole at the floor while pending sections count, none otherwise.
        LodSelector.Sections unknown = new LodSelector.Sections() {
            @Override
            public boolean exists(long key) {
                return false;
            }

            @Override
            public boolean ready(long key) {
                return false;
            }

            @Override
            public boolean pending(long key) {
                return true;
            }
        };
        LodSelector fresh = new LodSelector(5, 2.0);
        fresh.setHoleFloor(64);
        fresh.select(0, 70, 0, -64, 320, 4000, unknown, k -> { }, k -> { });
        assertEquals(Double.POSITIVE_INFINITY, fresh.nearestHole());
        fresh.setPendingHoles(true);
        fresh.select(0, 70, 0, -64, 320, 4000, unknown, k -> { }, k -> { });
        assertEquals(64, fresh.nearestHole(), 1e-9);
    }

    @Test
    void anUnmeshedSectionWhoseChildrenAreReadyDoesNotHoldItsParentCoarse() {
        // A level-1 section never meshed (the view drew level 0 there), its level-0 children ready:
        // the level-2 parent splits through it instead of flashing coarse (ADR-093).
        LodSelector selector = new LodSelector(5, 2.0);
        long middle = LodKey.pack(1, 0, -1, 0);
        List<Long> draw = new ArrayList<>();
        List<Long> want = new ArrayList<>();
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of(middle)), draw::add, want::add);
        assertTrue(draw.contains(LodKey.pack(0, 0, -1, 0)));
        assertTrue(!draw.contains(LodKey.parent(middle)));
        assertTrue(want.contains(middle));
        assertEquals(0, selector.fallbacks());
        assertTrue(selector.fallbackReasons().isEmpty());
        // Its children not ready either, in a fresh view: the parent covers them, with the reason.
        LodSelector fresh = new LodSelector(5, 2.0);
        draw.clear();
        fresh.select(0, 70, 0, -64, 320, 4000, terrain(Set.of(middle, LodKey.pack(0, 0, -1, 0))), draw::add,
                want::add);
        assertTrue(draw.contains(LodKey.parent(middle)));
        assertEquals(1, fresh.fallbackReasons().size());
    }

    @Test
    void descendingParentKeepsDescendingWhenAChildIsNotReady() {
        LodSelector selector = new LodSelector(5, 2.0);
        long child = LodKey.pack(0, 0, -1, 0);
        List<Long> draw = new ArrayList<>();
        List<Long> want = new ArrayList<>();
        // First selection: everything ready, the parent descends.
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), draw::add, want::add);
        assertTrue(draw.contains(child));
        // A child becomes not ready (new or remeshed): the parent stays split,
        // its ready siblings stay drawn, the child is asked for, no coarse flash.
        draw.clear();
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of(child)), draw::add, want::add);
        assertTrue(!draw.contains(LodKey.parent(child)));
        assertTrue(!draw.contains(child));
        assertTrue(want.contains(child));
        assertTrue(draw.contains(LodKey.pack(0, 1, -1, 0)));
        assertEquals(0, selector.fallbacks());
    }

    @Test
    void aParentNotMeshedYetDrawsItsChildrenMeanwhile() {
        // A level-3 section 768 blocks east draws itself (its split distance is 2 * 256); its parent
        // splits (within 2 * 512). Not meshed yet, its ready children stand in.
        LodSelector selector = new LodSelector(5, 2.0);
        long far = LodKey.pack(3, 3, -1, 0);
        List<Long> draw = new ArrayList<>();
        List<Long> want = new ArrayList<>();
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), draw::add, want::add);
        assertTrue(draw.contains(far));
        draw.clear();
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of(far)), draw::add, want::add);
        assertTrue(want.contains(far));
        assertTrue(!draw.contains(far));
        assertTrue(draw.contains(LodKey.pack(2, 6, -1, 0)));
        assertTrue(draw.contains(LodKey.pack(2, 7, -1, 1)));
        assertEquals(1, selector.finerFallbacks());
        // A child not ready either: nothing finer to show, the section is only asked for.
        draw.clear();
        want.clear();
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of(far, LodKey.pack(2, 6, -1, 0))), draw::add,
                want::add);
        assertTrue(want.contains(far));
        assertTrue(draw.stream().noneMatch(k -> LodKey.level(k) == 2 && LodKey.x(k) >> 1 == 3 && LodKey.z(k) >> 1 == 0));
        assertEquals(0, selector.finerFallbacks());
    }

    @Test
    void descendingParentFallsBackWhenItShowsWhatANewChildLacks() {
        LodSelector selector = new LodSelector(5, 2.0);
        long child = LodKey.pack(0, 0, -1, 0);
        long parent = LodKey.parent(child);
        List<Long> draw = new ArrayList<>();
        List<Long> want = new ArrayList<>();
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), draw::add, want::add);
        assertTrue(draw.contains(child));
        // The child is new terrain streamed in, and the parent's mesh already draws its octant:
        // the parent covers it until the child is meshed, no hole meanwhile.
        int octant = (LodKey.x(child) & 1) | (LodKey.z(child) & 1) << 1 | (LodKey.y(child) & 1) << 2;
        LodSelector.Sections sections = new LodSelector.Sections() {
            final LodSelector.Sections base = terrain(Set.of(child));

            @Override
            public boolean exists(long key) {
                return base.exists(key);
            }

            @Override
            public boolean ready(long key) {
                return base.ready(key);
            }

            @Override
            public int octants(long key) {
                return key == parent ? 1 << octant : 0;
            }
        };
        draw.clear();
        want.clear();
        selector.select(0, 70, 0, -64, 320, 4000, sections, draw::add, want::add);
        assertTrue(draw.contains(parent));
        assertTrue(!draw.contains(child));
        assertTrue(!draw.contains(LodKey.pack(0, 1, -1, 0)), "the parent's siblings fall back with it");
        assertTrue(want.contains(child));
        assertEquals(1, selector.fallbacks());
        // Once meshed, the parent splits again.
        draw.clear();
        selector.select(0, 70, 0, -64, 320, 4000, terrain(Set.of()), draw::add, want::add);
        assertTrue(draw.contains(child));
        assertTrue(!draw.contains(parent));
    }
}
