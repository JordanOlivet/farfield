package io.lakio.farfield.core.stream;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.mesh.MaterialClassifier;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;
import java.util.function.LongToIntFunction;

/**
 * Which sections of a dimension under a ceiling a server keeps to itself
 * (ADR-204): {@link SurfaceIndex} looks down from the sky, and under a
 * ceiling everything is below the first ground it meets.
 *
 * <p>Solid is a full opaque block: stairs, fences or slabs hide no face beside
 * them, and the rock behind them shows.
 *
 * <p>A section is hidden when it is solid throughout and each of its six
 * neighbors is solid in the layer that touches it: the wall of a cave beside
 * a solid section is that section's own face, so it must be sent. A neighbor
 * that is not stored counts as open, and so does one of another region. Only
 * the finest level hides sections, for {@link SurfaceIndex}'s reason.
 */
public final class CaveIndex {

    /** Some voxel of the section lets the view through. */
    private static final int OPEN = 1 << 6;
    /** Bits 0 to 5: one of the layer at -x, +x, -y, +y, -z, +z does; a face's opposite is its index XOR 1. */
    private static final int ALL = OPEN | 0x3F;
    private static final int[][] STEP = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};

    private CaveIndex() {
    }

    /** What lets the view through in a section, for {@link #hidden(long, LongToIntFunction)}; null is all open. */
    public static int openings(LodSection section, MaterialClassifier classes, IntPredicate seeThrough) {
        if (section == null) {
            return ALL;
        }
        boolean[] solid = new boolean[section.paletteSize()];
        boolean anySolid = false;
        boolean anyOpen = false;
        for (int i = 0; i < solid.length; i++) {
            int material = section.paletteEntry(i);
            solid[i] = classes.classOf(material) == MaterialClassifier.OPAQUE && !seeThrough.test(material);
            anySolid |= solid[i];
            anyOpen |= !solid[i];
        }
        if (!anyOpen) {
            return 0;
        }
        if (!anySolid) {
            return ALL;
        }
        final int last = LodSection.SIZE - 1;
        int open = 0;
        for (int y = 0; y <= last && open != ALL; y++) {
            for (int z = 0; z <= last; z++) {
                for (int x = 0; x <= last; x++) {
                    if (!solid[section.paletteIndex(x, y, z)]) {
                        open |= OPEN | (x == 0 ? 1 : 0) | (x == last ? 2 : 0) | (y == 0 ? 4 : 0) | (y == last ? 8 : 0)
                                | (z == 0 ? 16 : 0) | (z == last ? 32 : 0);
                    }
                }
            }
        }
        return open;
    }

    /**
     * Whether a level-0 section is hidden, from the {@link #openings} of it
     * and of its neighbors, all of them open for a section not stored. One
     * on its region's edge stays: a region is read alone.
     */
    public static boolean hidden(long key, LongToIntFunction openingsOf) {
        if (LodKey.level(key) != 0 || SurfaceIndex.onRegionEdge(key) || openingsOf.applyAsInt(key) != 0) {
            return false;
        }
        for (int face = 0; face < STEP.length; face++) {
            int[] s = STEP[face];
            long neighbor = LodKey.pack(0, LodKey.x(key) + s[0], LodKey.y(key) + s[1], LodKey.z(key) + s[2]);
            if ((openingsOf.applyAsInt(neighbor) >> (face ^ 1) & 1) != 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * The hidden keys among one region's. {@code bottom} is the world's
     * lowest section: nobody looks up through the world's floor, so what
     * lies under it counts as solid. {@code kept} maps a section to its
     * version and openings, between calls.
     */
    public static List<Long> hidden(long[] keys, long[] versions, SurfaceIndex.Sections sections,
                                    MaterialClassifier classes, IntPredicate seeThrough, Map<Long, long[]> kept,
                                    int bottom) throws IOException {
        Map<Long, Integer> openings = new HashMap<>();
        for (int i = 0; i < keys.length; i++) {
            long key = keys[i];
            if (LodKey.level(key) != 0) {
                continue;
            }
            long[] known = kept.get(key);
            if (known == null || known[0] != versions[i]) {
                known = new long[]{versions[i], openings(sections.read(key), classes, seeThrough)};
                kept.put(key, known);
            }
            openings.put(key, (int) known[1]);
        }
        List<Long> hidden = new ArrayList<>();
        for (long key : keys) {
            if (hidden(key, k -> LodKey.y(k) < bottom ? 0 : openings.getOrDefault(k, ALL))) {
                hidden.add(key);
            }
        }
        return hidden;
    }
}
