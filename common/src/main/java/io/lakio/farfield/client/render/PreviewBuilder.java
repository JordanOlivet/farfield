package io.lakio.farfield.client.render;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.mesh.BinaryGreedyMesher;
import io.lakio.farfield.core.mesh.MaterialClassifier;
import io.lakio.farfield.core.preview.CaveVoxels;
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.preview.PreviewVoxels;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.RenderSettings;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * Turns the preview's keys into sections, built from the stored tiles on the
 * mesher threads ({@link PreviewVoxels}, under a ceiling {@link
 * CaveVoxels}), real chunks left out by their masks. Which sections are drawn is {@link PreviewLayer}'s.
 */
final class PreviewBuilder {

    private static final int[][] STEP = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};

    /** Per mesher thread, a far section's coarse tiles by place, cleared per build: a new map each was garbage. */
    private static final ThreadLocal<it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<PreviewTile>> SEEN =
            ThreadLocal.withInitial(it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap::new);

    /** Per mesher thread: whether its last {@link #build(LodWorld, long)} read a place with no tile (ADR-155). */
    private static final ThreadLocal<boolean[]> PARTIAL = ThreadLocal.withInitial(() -> new boolean[1]);

    private final PreviewMasks masks;
    private volatile double borderMinX = -Double.MAX_VALUE;
    private volatile double borderMaxX = Double.MAX_VALUE;
    private volatile double borderMinZ = -Double.MAX_VALUE;
    private volatile double borderMaxZ = Double.MAX_VALUE;
    private volatile int minY;
    /** The world's tree blocks, asked per id by the mesher threads; made again for another world. */
    private volatile TreeMaterials treeMaterials;

    PreviewBuilder(PreviewMasks masks) {
        this.masks = masks;
    }

    /** The world's lowest block, set before each selection. */
    void setBottom(int levelMinY) {
        minY = levelMinY;
    }

    /** The world border, set before each selection: past it nothing is pending (ADR-153). */
    void setBorder(double minX, double maxX, double minZ, double maxZ) {
        borderMinX = minX;
        borderMaxX = maxX;
        borderMinZ = minZ;
        borderMaxZ = maxZ;
    }

    /** Whether a square of {@code size} blocks from (x, z) reaches inside the world border. */
    boolean insideBorder(double x, double z, double size) {
        return x < borderMaxX && x + size > borderMinX && z < borderMaxZ && z + size > borderMinZ;
    }

    /** The section of a preview key, real chunks left empty; null when empty. Mesher threads. */
    LodSection build(LodWorld w, long key) throws IOException {
        PARTIAL.get()[0] = false;
        return build(w, key, -1, 0);
    }

    /**
     * Whether this thread's last {@link #build(LodWorld, long)} read a place
     * inside the world border where no tile is built yet, or not all of it:
     * its mesh has a gap there, and its next mesh brings coverage, not only
     * finer data (ADR-155). Read right after the build.
     */
    boolean builtPartial() {
        return PARTIAL.get()[0];
    }

    /** A place a section's build found without all its data: noted unless past the border, where none comes. */
    private void missing(int tileX, int tileZ) {
        double x = tileX * (double) PreviewTile.BLOCKS;
        double z = tileZ * (double) PreviewTile.BLOCKS;
        if (insideBorder(x, z, PreviewTile.BLOCKS)) {
            PARTIAL.get()[0] = true;
        }
    }

    /** The finest tile level a section of a draw level reads: any near by, as coarse as its voxels far away. */
    private static int finest(int level) {
        return level > PreviewLayer.TILE_LEVEL ? level - 2 : 0;
    }

    /**
     * Whether the tile at a section's corner holds caves (ADR-204). Every tile of its dimension does, but
     * in a client's copy of a dimension whose ceiling came or went: it keeps the old ones far from the player.
     */
    private static boolean holdsCaves(PreviewStore store, int level, long key) {
        int size = LodSection.SIZE << level;
        long source = store.coarseSource(finest(level), LodKey.x(key) * size, LodKey.z(key) * size);
        PreviewTile.Summary summary = source < 0 ? null : store.summary(source);
        return summary != null && summary.caves() != null;
    }

    /** A section of caves, each quarter of a tile under it looked up once. */
    private LodSection buildCaves(LodWorld w, long key, int layerAxis, int layerIndex) {
        PreviewStore store = w.preview();
        int level = PreviewLayer.drawLevel(key);
        int finest = finest(level);
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<PreviewTile> seen = SEEN.get();
        seen.clear();
        int quarterShift = Integer.numberOfTrailingZeros(PreviewStore.blocks(finest) / 2);
        CaveVoxels.Source source = (bx, bz) -> {
            long quarter = (long) (bx >> quarterShift) << 32 | ((bz >> quarterShift) & 0xFFFFFFFFL);
            PreviewTile known = seen.get(quarter);
            if (known != null || seen.containsKey(quarter)) {
                return known;
            }
            long stored = store.coarseSource(finest, bx, bz);
            try {
                PreviewTile tile = stored < 0 ? null : store.read(stored);
                if (tile == null && layerAxis < 0) {
                    missing(Math.floorDiv(bx, PreviewTile.BLOCKS), Math.floorDiv(bz, PreviewTile.BLOCKS));
                }
                seen.put(quarter, tile);
                return tile;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
        return CaveVoxels.build(level, LodKey.x(key), LodKey.y(key), LodKey.z(key), source, masks.maskOf(w), w.air(),
                layerAxis, layerIndex);
    }

    private LodSection build(LodWorld w, long key, int layerAxis, int layerIndex) throws IOException {
        PreviewStore store = w.preview();
        int level = PreviewLayer.drawLevel(key);
        if (store.holdsCaves() && holdsCaves(store, level, key)) {
            return buildCaves(w, key, layerAxis, layerIndex);
        }
        if (level > PreviewLayer.TILE_LEVEL) {
            // The coarse tile over each place as stored, of level - 2 or coarser (E.3b).
            // Each place looked up once per section (ADR-141): read per column and its neighbors, the boxed keys
            // of the store's maps made a fifth of the client's garbage in flight, and a young GC every second.
            // Looked up once per quarter of a level-(level - 2) tile, not per level-0 place: every place in
            // such a quarter has the same source, since a coarser tile's quarter holds it whole. Per place,
            // a section of level 9 and up looked up a tile per column (1,156 lookups for a few tiles).
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<PreviewTile> seen = SEEN.get();
            seen.clear();
            int quarterShift = level - 3;
            PreviewVoxels.Tiles coarse = (x, z) -> {
                long quarter = (long) (x >> quarterShift) << 32 | ((z >> quarterShift) & 0xFFFFFFFFL);
                PreviewTile known = seen.get(quarter);
                if (known != null) {
                    return known;
                }
                if (seen.containsKey(quarter)) {
                    if (layerAxis < 0) {
                        missing(x, z);
                    }
                    return null;
                }
                long source = store.coarseSource(level - 2, x * PreviewTile.BLOCKS, z * PreviewTile.BLOCKS);
                try {
                    PreviewTile t = source < 0 ? null : store.read(source);
                    if (t == null && layerAxis < 0) {
                        missing(x, z);
                    }
                    seen.put(quarter, t);
                    return t;
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            };
            return PreviewVoxels.buildFar(level, LodKey.x(key), LodKey.y(key), LodKey.z(key), coarse, masks.maskOf(w),
                    w.air(), minY, maskGround(w), maskFluid(w), layerAxis, layerIndex);
        }
        PreviewVoxels.Tiles tiles = (x, z) -> {
            try {
                PreviewTile t = store.read(x, z);
                if (layerAxis < 0 && (t == null || (t.quarters() & 0xF) != 0xF)) {
                    missing(x, z);
                }
                return t;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
        return PreviewVoxels.build(PreviewLayer.drawLevel(key), LodKey.x(key), LodKey.y(key), LodKey.z(key), tiles, masks.maskOf(w),
                w.air(), minY, maskGround(w), maskFluid(w), layerAxis, layerIndex, w.materials(),
                RenderSettings.previewLight(), shown(w));
    }

    /** The kinds of features the player chose to see (plan item D.3). */
    private PreviewVoxels.Shown shown(LodWorld w) {
        int features = RenderSettings.previewFeatures();
        if (features == io.lakio.farfield.core.config.RenderConfig.ALL_FEATURES) {
            return PreviewVoxels.Shown.ALL;
        }
        TreeMaterials trees = treeMaterials;
        if (trees == null || trees.world() != w) {
            trees = new TreeMaterials(w);
            treeMaterials = trees;
        }
        return new PreviewVoxels.Shown((features & io.lakio.farfield.core.config.RenderConfig.FEATURE_TREES) != 0,
                (features & io.lakio.farfield.core.config.RenderConfig.FEATURE_PLANTS) != 0,
                (features & io.lakio.farfield.core.config.RenderConfig.FEATURE_OTHERS) != 0, trees.tree(),
                trees.cover());
    }

    /** "trees on, plants off, others on", for the log. */
    static String featuresText(int features) {
        return "trees " + ((features & io.lakio.farfield.core.config.RenderConfig.FEATURE_TREES) != 0 ? "on" : "off")
                + ", plants " + ((features & io.lakio.farfield.core.config.RenderConfig.FEATURE_PLANTS) != 0 ? "on" : "off")
                + ", others " + ((features & io.lakio.farfield.core.config.RenderConfig.FEATURE_OTHERS) != 0 ? "on" : "off");
    }

    /** The material ids of real columns, whose quads {@code SectionMesher} drops. */
    static int maskGround(LodWorld w) {
        return w.blockStates().id(PreviewVoxels.MASK_GROUND_KEY);
    }

    static int maskFluid(LodWorld w) {
        return w.blockStates().id(PreviewVoxels.MASK_FLUID_KEY);
    }

    /**
     * The solid border layers of a preview section's six neighbors, built
     * one layer each, for translucent faces (water spanning sections shows
     * no inner walls). Mesher threads.
     */
    int[][] solidNeighbors(LodWorld w, long key, MaterialClassifier classes, int[][] planes, byte[][] light)
            throws IOException {
        int[][] solid = new int[6][];
        for (int d = 0; d < 6; d++) {
            int y = LodKey.y(key) + STEP[d][1];
            if (y < LodKey.Y_MIN || y > LodKey.Y_MAX) {
                continue;
            }
            long neighbor = LodKey.pack(LodKey.level(key), LodKey.x(key) + STEP[d][0], y, LodKey.z(key) + STEP[d][2]);
            // The neighbor in the + direction touches with its layer 0, the other with layer 31.
            LodSection layer = build(w, neighbor, d >> 1, (d & 1) != 0 ? 0 : LodSection.SIZE - 1);
            if (layer != null) {
                solid[d] = BinaryGreedyMesher.borderPlane(layer, d, classes, true, planes[d]);
                // The preview's water keeps its highest block's light, as the mips do (ADR-071).
                light[d] = BinaryGreedyMesher.borderLight(layer, d, null, classes, 1 << PreviewLayer.drawLevel(key));
            }
        }
        return solid;
    }
}
