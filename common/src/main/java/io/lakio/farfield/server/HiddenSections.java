package io.lakio.farfield.server;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.storage.SectionStore;
import io.lakio.farfield.core.stream.CaveIndex;
import io.lakio.farfield.core.stream.SurfaceIndex;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.BlockKeys;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The sections a server keeps to itself, those under the surface (ADR-013,
 * {@link SurfaceIndex}), or in solid rock under a ceiling ({@link CaveIndex}), for {@link StreamServer}: a region's for its index,
 * one alone for a request or a push. What was found is kept until the
 * sections it was read from change. Thread-safe.
 */
final class HiddenSections {

    /**
     * Sections under the surface per world and region (ADR-013), with the
     * region's fingerprint (its versions) they were computed for.
     */
    private final Map<LodWorld, Map<Long, Hidden>> hidden = new ConcurrentHashMap<>();

    private record Hidden(long fingerprint, java.util.Set<Long> keys) {
    }

    /**
     * Per world, the floor of each level-0 column a region's surface read, with
     * the fingerprint of its sections' versions: a region written again reads
     * only its changed columns ({@link SurfaceIndex#hidden(long[], long[],
     * SurfaceIndex.Sections, io.lakio.farfield.core.mesh.MaterialClassifier,
     * java.util.function.IntPredicate, Map)}). Under a ceiling, what {@link
     * CaveIndex} keeps per section.
     */
    private final Map<LodWorld, Map<Long, long[]>> regionFloors = new ConcurrentHashMap<>();
    /**
     * The floor of each level-0 section column a push checked (ADR-013's
     * surface), per world; a write in the column drops it. Under a ceiling,
     * the openings of each section, dropped by its own write.
     */
    private final Map<LodWorld, Map<Long, Integer>> floors = new ConcurrentHashMap<>();

    /** The worlds under a ceiling, with their lowest section. */
    private final Map<LodWorld, Integer> ceilings = new ConcurrentHashMap<>();

    /** Learns whether {@code world} lies under a ceiling, before anything else is asked of it. */
    void follow(LodWorld world, Level level) {
        if (level.dimensionType().hasCeiling()
                && ceilings.put(world, Math.floorDiv(level.getMinBuildHeight(), LodSection.SIZE)) == null) {
            Farfield.LOG.info("LOD streaming of {}: under a ceiling, sections in solid rock are kept back (ADR-204)",
                    level.dimension().location());
        }
    }

    /** A section of {@code world} was written. Any thread. */
    void written(LodWorld world, long key) {
        if (LodKey.level(key) == 0) {
            Map<Long, Integer> f = floors.get(world);
            if (f != null) {
                f.remove(ceilings.containsKey(world) ? key : LodKey.pack(0, LodKey.x(key), 0, LodKey.z(key)));
            }
        }
    }

    /**
     * The sections of a region under the surface ({@link SurfaceIndex}),
     * computed once per state of the region (its keys and versions).
     */
    java.util.Set<Long> hiddenKeys(LodWorld world, int level, int rx, int rz, List<Long> keys,
                                   List<Long> versions) {
        // Order-independent: the index lists keys in no fixed order.
        long sum = 0;
        for (int i = 0; i < keys.size(); i++) {
            sum += keys.get(i) * 0x9E3779B97F4A7C15L ^ versions.get(i);
        }
        long fingerprint = sum ^ keys.size();
        long region = LodKey.pack(level, rx, 0, rz);
        Map<Long, Hidden> regions = hidden.computeIfAbsent(world, w -> new ConcurrentHashMap<>());
        Hidden cached = regions.get(region);
        if (cached != null && cached.fingerprint() == fingerprint) {
            return cached.keys();
        }
        long[] array = keys.stream().mapToLong(Long::longValue).toArray();
        long[] versionArray = versions.stream().mapToLong(Long::longValue).toArray();
        Map<Long, long[]> kept = regionFloors.computeIfAbsent(world, w -> new ConcurrentHashMap<>());
        if (kept.size() > 1 << 18) {
            kept.clear(); // a long flight: read again on demand
        }
        java.util.Set<Long> under;
        try {
            Integer bottom = ceilings.get(world);
            under = java.util.Set.copyOf(bottom == null
                    ? SurfaceIndex.hidden(array, versionArray, world::read, world.materials(), m -> leaves(world, m), kept)
                    : CaveIndex.hidden(array, versionArray, world::read, world.materials(), m -> leaves(world, m), kept,
                            bottom));
        } catch (IOException | RuntimeException e) {
            Farfield.LOG.warn("LOD streaming: surface of region {} {} {} failed, sending all", level, rx, rz, e);
            under = java.util.Set.of();
        }
        regions.put(region, new Hidden(fingerprint, under));
        return under;
    }

    /** Whether a material of {@code world} is leaves: the LODs draw them with holes, the view passes. */
    private static boolean leaves(LodWorld world, int material) {
        String key = world.blockStates().key(material);
        net.minecraft.world.level.block.state.BlockState state = key == null ? null : BlockKeys.state(key);
        return state != null && state.is(net.minecraft.tags.BlockTags.LEAVES);
    }

    /**
     * Whether a section lies under the surface, so a direct request for a
     * section the index left out is refused too; when the region cannot be
     * read, refused.
     */
    boolean underSurface(LodWorld world, long key) {
        int level = LodKey.level(key);
        int rx = LodKey.x(key) >> SectionStore.REGION_SHIFT;
        int rz = LodKey.z(key) >> SectionStore.REGION_SHIFT;
        List<Long> keys = new ArrayList<>();
        List<Long> versions = new ArrayList<>();
        try {
            world.forEachVersion(level, rx, rz, (k, v) -> {
                keys.add(k);
                versions.add(v);
            });
        } catch (IOException e) {
            return true;
        }
        return hiddenKeys(world, level, rx, rz, keys, versions).contains(key);
    }

    /**
     * Whether a level-0 section lies under the surface (the index's rule,
     * {@link SurfaceIndex#hidden(long, java.util.function.LongToIntFunction)}),
     * from the floors of its column and of the eight around, without reading
     * the whole region; under a ceiling, from it and its six neighbors.
     */
    boolean hiddenForPush(Level level, LodWorld world, long key) throws IOException {
        if (LodKey.level(key) != 0) {
            return false;
        }
        Map<Long, Integer> f = floors.computeIfAbsent(world, w -> new ConcurrentHashMap<>());
        if (f.size() > 1 << 18) {
            f.clear(); // a long flight: read again on demand
        }
        int y0 = Math.floorDiv(level.getMinBuildHeight(), LodSection.SIZE);
        int y1 = Math.floorDiv(level.getMaxBuildHeight() - 1, LodSection.SIZE);
        boolean caves = ceilings.containsKey(world);
        IOException[] failed = new IOException[1];
        java.util.function.LongToIntFunction read = at -> {
            Integer known = f.get(at);
            if (known != null) {
                return known;
            }
            try {
                int found = caves ? openings(world, at, y0) : columnFloor(world, at, y0, y1);
                f.put(at, found);
                return found;
            } catch (IOException e) {
                failed[0] = e;
                return Integer.MIN_VALUE;
            }
        };
        boolean hidden = caves ? CaveIndex.hidden(key, read) : SurfaceIndex.hidden(key, read);
        if (failed[0] != null) {
            throw failed[0];
        }
        return hidden;
    }

    /** A section's {@link CaveIndex#openings}; what lies under the world counts as solid. */
    private static int openings(LodWorld world, long key, int bottom) throws IOException {
        return LodKey.y(key) < bottom ? 0 : CaveIndex.openings(world.exists(key) ? world.read(key) : null,
                world.materials(), m -> leaves(world, m));
    }

    private static int columnFloor(LodWorld world, long column, int y0, int y1) throws IOException {
        List<Long> topDown = new ArrayList<>();
        for (int y = y1; y >= y0; y--) {
            long key = LodKey.pack(0, LodKey.x(column), y, LodKey.z(column));
            if (world.exists(key)) {
                topDown.add(key);
            }
        }
        if (topDown.isEmpty()) {
            return Integer.MIN_VALUE;
        }
        return SurfaceIndex.columnFloor(topDown, world::read, world.materials(), m -> leaves(world, m));
    }
}
