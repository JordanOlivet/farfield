package io.lakio.farfield.core.preview;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What a {@link PreviewTile} holds of a dimension under a ceiling, in place
 * of its heights (ADR-204): the density on the corners of a grid of boxes,
 * solid where the value between eight corners is above zero; per box the
 * surface passes through, the blocks of its floor and of its ceiling; the
 * biomes by chunk and by {@link #SLICE} blocks of height.
 *
 * <p>Samples lie as the height tile's, {@link PreviewTile#GRID} blocks apart
 * at level 0, twice as far each level up. Their heights, the layers, are
 * uneven on purpose: a tile past the real caves holds its floor and its roof
 * as two pairs of layers a block apart, and reads like any other.
 */
public final class CaveTile {

    /** The most a stored value is, either side of zero: 15 steps in all. */
    public static final int MOST = 7;
    /** Blocks of height one biome stands for. */
    public static final int SLICE = 16;
    /** Most different {@link Ground}s a tile holds: an index rides in a byte, 0 is none. */
    public static final int MAX_GROUNDS = 255;
    /** Most layers of a tile: a dimension of 4,064 blocks at the closest vertical step of a generator, 4 blocks. */
    static final int MAX_LAYERS = 1017;

    /**
     * The blocks of a surface box: the floor's top block, the ones just
     * under it, and the ceiling's lowest block.
     */
    public record Ground(int floor, int filler, int ceiling) {
    }

    private static final int SAMPLES = PreviewTile.SAMPLES;
    private static final int CELLS = PreviewTile.CELLS;
    private static final int CHUNKS = PreviewTile.CHUNKS;

    /** The layers' heights in blocks, rising: the world's lowest block first, its first block past the top last. */
    final int[] layers;
    /** By {@code (k * SAMPLES + i) * layers.length + j}. */
    final byte[] values;
    /** Per box, {@code (cz * CELLS + cx) * boxes() + j}: 0, or one more than an index in {@link #grounds}. */
    final byte[] boxes;
    final List<Ground> grounds = new ArrayList<>();
    /** Per slice of a chunk, {@code (cz * CHUNKS + cx) * slices() + slice}; -1 for unknown. */
    final int[] biomes;

    /** A tile with every block free, its layers at these heights (two at least, rising). */
    public CaveTile(int[] layerHeights) {
        if (layerHeights.length < 2 || layerHeights.length > MAX_LAYERS) {
            throw new IllegalArgumentException(layerHeights.length + " layers");
        }
        for (int j = 1; j < layerHeights.length; j++) {
            if (layerHeights[j] <= layerHeights[j - 1]) {
                throw new IllegalArgumentException("layers must rise: " + Arrays.toString(layerHeights));
            }
        }
        layers = layerHeights.clone();
        values = new byte[SAMPLES * SAMPLES * layers.length];
        boxes = new byte[CELLS * CELLS * boxes()];
        biomes = new int[CHUNKS * CHUNKS * slices()];
        Arrays.fill(biomes, -1);
    }

    /** Layers {@code step} blocks apart over {@code height} blocks from {@code minY}. */
    public static int[] evenLayers(int minY, int height, int step) {
        int[] out = new int[height / step + 1];
        for (int j = 0; j < out.length; j++) {
            out[j] = minY + j * step;
        }
        return out;
    }

    public int layers() {
        return layers.length;
    }

    public int layer(int j) {
        return layers[j];
    }

    /** Boxes of a column: one between each two layers. */
    public int boxes() {
        return layers.length - 1;
    }

    public int bottom() {
        return layers[0];
    }

    /** The first block past the top layer: free, as everything above. */
    public int top() {
        return layers[layers.length - 1];
    }

    int slices() {
        return (top() - bottom() + SLICE - 1) / SLICE;
    }

    /** Whether the other tile's layers are this one's: quarters of both fit together. */
    public boolean sameLayers(CaveTile other) {
        return Arrays.equals(layers, other.layers);
    }

    /**
     * A density as stored: {@code scaled} rounded, {@link #MOST} at most
     * either side. A density above zero never rounds to zero, which is free.
     */
    public static int stored(double scaled) {
        long rounded = scaled > 0 ? Math.max(1, Math.round(scaled)) : Math.min(0, Math.round(scaled));
        return (int) Math.max(-MOST, Math.min(MOST, rounded));
    }

    /** Sets the value of sample (i, k) at layer j ({@link #stored}). */
    public void setValue(int i, int k, int j, int value) {
        values[(k * SAMPLES + i) * layers.length + j] = (byte) value;
    }

    public int value(int i, int k, int j) {
        return values[(k * SAMPLES + i) * layers.length + j];
    }

    /** The box a height lies in, 0 to {@code boxes() - 1}; the nearest one past the ends. */
    public int box(int y) {
        int at = Arrays.binarySearch(layers, y);
        return Math.max(0, Math.min(boxes() - 1, at >= 0 ? at : -at - 2));
    }

    /**
     * Whether a surface passes through box j of cell (cx, cz): its corners
     * are not all solid nor all free. The world's top counts as free above
     * the last box.
     */
    public boolean surface(int cx, int cz, int j) {
        int at = (cz * SAMPLES + cx) * layers.length + j;
        int solid = 0;
        int solidTop = 0;
        for (int c = 0; c < 4; c++) {
            int column = at + ((c & 1) + (c >> 1) * SAMPLES) * layers.length;
            solid += values[column] > 0 ? 1 : 0;
            solidTop += values[column + 1] > 0 ? 1 : 0;
        }
        int all = solid + solidTop;
        return all != 0 && (all != 8 || j == boxes() - 1);
    }

    /**
     * Whether the block at (bx, y, bz) is solid, bx and bz in blocks from
     * the corner of a tile of this {@code level}. As the game places its own
     * blocks between the samples of its density.
     */
    public boolean solid(int level, int bx, int y, int bz) {
        if (y < bottom() || y >= top()) {
            return false;
        }
        float[] column = new float[layers.length];
        column(level, bx, bz, column);
        int j = box(y);
        return column[j] + (column[j + 1] - column[j]) * (y - layers[j]) / (layers[j + 1] - layers[j]) > 0;
    }

    /** The values of the layers over block column (bx, bz), into {@code out}. */
    public void column(int level, int bx, int bz, float[] out) {
        int spacing = PreviewTile.GRID << level;
        int i = bx / spacing;
        int k = bz / spacing;
        float fx = (float) (bx % spacing) / spacing;
        float fz = (float) (bz % spacing) / spacing;
        int a = (k * SAMPLES + i) * layers.length;
        int b = a + layers.length;
        int c = a + SAMPLES * layers.length;
        int d = c + layers.length;
        for (int j = 0; j < layers.length; j++) {
            float north = values[a + j] + fx * (values[b + j] - values[a + j]);
            float south = values[c + j] + fx * (values[d + j] - values[c + j]);
            out[j] = north + fz * (south - north);
        }
    }

    /**
     * Sets the blocks of a box; kept only where a {@link #surface} passes. A
     * ground past the {@link #MAX_GROUNDS} first ones is the nearest known:
     * the same floor when there is one.
     */
    public void setGround(int cx, int cz, int j, Ground ground) {
        boxes[(cz * CELLS + cx) * boxes() + j] = surface(cx, cz, j) ? (byte) (index(ground) + 1) : 0;
    }

    private int index(Ground ground) {
        int known = grounds.indexOf(ground);
        if (known >= 0) {
            return known;
        }
        if (grounds.size() < MAX_GROUNDS) {
            grounds.add(ground);
            return grounds.size() - 1;
        }
        for (int i = 0; i < grounds.size(); i++) {
            if (grounds.get(i).floor() == ground.floor()) {
                return i;
            }
        }
        return 0;
    }

    /** The blocks of a box, null where none is set. */
    public Ground ground(int cx, int cz, int j) {
        int index = boxes[(cz * CELLS + cx) * boxes() + j] & 0xFF;
        return index == 0 ? null : grounds.get(index - 1);
    }

    /** The ground of the first box at {@code j} or past it in direction {@code step} (1 up, -1 down), or null. */
    Ground groundFrom(int cx, int cz, int j, int step) {
        for (int at = j; at >= 0 && at < boxes(); at += step) {
            Ground ground = ground(cx, cz, at);
            if (ground != null) {
                return ground;
            }
        }
        return null;
    }

    /** Sets the biome of a chunk over the {@link #SLICE} blocks from {@code bottom() + slice * SLICE}. */
    public void setBiome(int chunkX, int chunkZ, int slice, int biome) {
        biomes[(chunkZ * CHUNKS + chunkX) * slices() + slice] = biome;
    }

    /** The biome of a chunk at a height, the nearest one past the ends. */
    public int biome(int chunkX, int chunkZ, int y) {
        int slice = Math.max(0, Math.min(slices() - 1, Math.floorDiv(y - bottom(), SLICE)));
        return biomes[(chunkZ * CHUNKS + chunkX) * slices() + slice];
    }

    /** Copies quarter {@code q} of a tile with the {@link #sameLayers}, the samples on its edges included. */
    public void copyQuarter(CaveTile from, int q) {
        if (!sameLayers(from)) {
            throw new IllegalArgumentException("the quarters' layers differ");
        }
        int half = PreviewTile.QUARTER_SAMPLES;
        int x0 = (q & 1) * half;
        int z0 = (q >> 1) * half;
        for (int k = z0; k <= z0 + half; k++) {
            int at = (k * SAMPLES + x0) * layers.length;
            System.arraycopy(from.values, at, values, at, (half + 1) * layers.length);
        }
        for (int cz = z0; cz < z0 + half; cz++) {
            for (int cx = x0; cx < x0 + half; cx++) {
                for (int j = 0; j < boxes(); j++) {
                    Ground ground = from.ground(cx, cz, j);
                    boxes[(cz * CELLS + cx) * boxes() + j] = ground == null ? 0 : (byte) (index(ground) + 1);
                }
            }
        }
        for (int cz = z0 / 4; cz < (z0 + half) / 4; cz++) {
            int at = (cz * CHUNKS + x0 / 4) * slices();
            System.arraycopy(from.biomes, at, biomes, at, half / 4 * slices());
        }
    }

    /** See {@link PreviewTile#remapIds}. */
    void remapIds(int[] materials, int[] biomeIds) {
        grounds.replaceAll(g -> new Ground(PreviewTileIds.mapId(materials, g.floor()),
                PreviewTileIds.mapId(materials, g.filler()), PreviewTileIds.mapId(materials, g.ceiling())));
        for (int i = 0; i < biomes.length; i++) {
            biomes[i] = PreviewTileIds.mapId(biomeIds, biomes[i]);
        }
    }
}
