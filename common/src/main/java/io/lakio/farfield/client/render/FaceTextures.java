package io.lakio.farfield.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.render.AtlasCurve;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.opengl.GL46C.*;

/**
 * Baked 16x16 face textures of LOD materials (ADR-010, near levels), in one
 * sRGB atlas with five mip levels built per tile, so sampling with nearest
 * filtering never bleeds into a neighbor tile. Identical tiles are stored
 * once. A CPU copy of every level is kept: the atlas grows by doubling its
 * height and uploading everything again, and new tiles upload the rows they
 * touch. Render thread only.
 */
final class FaceTextures {

    static final int TILE = 16;
    static final int LEVELS = 5;
    /** Bytes of a tile's levels one after the other ({@link #allLevels}): 16, 8, 4, 2 and 1 pixels a side. */
    static final int ALL_LEVELS = (256 + 64 + 16 + 4 + 1) * 4;
    /** Tile indices are stored + 1 in 16 bits by {@link MaterialColors}. */
    static final int MAX_TILES = 0xFFFF - 1;
    private static final int WIDTH = 2048;
    private static final int TILES_PER_ROW = WIDTH / TILE;
    private static final int INITIAL_ROWS = 16;
    private static final int MAX_ROWS = MAX_TILES / TILES_PER_ROW + 1;
    private static final float[] LINEAR = new float[256];
    private static final byte[] SRGB = new byte[4096];

    static {
        for (int i = 0; i < 256; i++) {
            LINEAR[i] = (float) Math.pow(i / 255.0, 2.2);
        }
        for (int i = 0; i < SRGB.length; i++) {
            SRGB[i] = (byte) Math.round(Math.pow(i / (SRGB.length - 1.0), 1 / 2.2) * 255);
        }
    }

    private final Map<Key, Integer> tiles = new HashMap<>();
    /** Mips made ahead for the tiles of a cache of looks ({@link #prepare}), by the tile's bytes. */
    private final Map<Key, byte[][]> prepared = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger preparing = new java.util.concurrent.atomic.AtomicInteger();
    /** Each tile's RGBA8 bytes as added, by its index: the atlas holds them by another curve. */
    private final List<byte[]> bases = new ArrayList<>();
    private int count;
    private int rows;
    /** Per mip level, RGBA8 of the whole atlas (width >> level by rows * TILE >> level), by {@link AtlasCurve}. */
    private byte[][] levels = new byte[0][];
    private int texture;
    private int textureRows;
    private final BitSet dirtyRows = new BitSet();
    /** The next tile kept for a moving texture, in a row of their own: they alone are uploaded at each tick. */
    private int nextMoving;
    private boolean full;

    private record Key(byte[] rgba) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Arrays.equals(rgba, k.rgba);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(rgba);
        }
    }

    /** Forgets every tile (resource reload, other world); the texture is kept and overwritten. */
    void reset() {
        tiles.clear();
        bases.clear();
        count = 0;
        nextMoving = 0;
        dirtyRows.clear();
    }

    int count() {
        return count;
    }

    /**
     * Adds a tile, or finds the same one.
     *
     * @param rgb   linear RGB per pixel ({@code TILE * TILE * 3}, row-major,
     *              row = V), not premultiplied
     * @param alpha coverage per pixel ({@code TILE * TILE})
     * @return the tile index, or -1 when the atlas is full
     */
    int add(float[] rgb, float[] alpha) {
        byte[] base = encode(rgb, alpha);
        Key key = new Key(base);
        Integer known = tiles.get(key);
        if (known != null) {
            return known;
        }
        return insert(key, base, mips(rgb, alpha));
    }

    /**
     * Adds a tile from its RGBA8 bytes ({@link #tile}), as a cache of looks
     * holds it (ADR-078), or finds the same one; -1 when the atlas is full.
     * A known tile costs a lookup; a new one takes its mips from {@link
     * #prepare} when they are ready, else builds them.
     */
    int addEncoded(byte[] base) {
        Key key = new Key(base);
        Integer known = tiles.get(key);
        if (known != null) {
            return known;
        }
        byte[][] mips = prepared.remove(key);
        return insert(key, base, mips != null ? mips : mipsOf(base));
    }

    /**
     * Builds the mips of the tiles of a cache of looks on a thread of its
     * own, ahead of {@link #addEncoded}: on the render thread under a frame
     * budget, 45,064 cached looks took 22 s to go into the atlas at a join
     * of the user's pack (2026-11-16). The mips are a function of the tile's
     * bytes alone, the same as {@link #addEncoded} builds. Render thread.
     */
    void prepare(Iterable<byte[]> bases) {
        int generation = preparing.incrementAndGet();
        Thread t = new Thread(() -> {
            for (byte[] base : bases) {
                if (preparing.get() != generation) {
                    return; // another world's cache
                }
                if (base != null) {
                    prepared.computeIfAbsent(new Key(base), k -> mipsOf(base));
                }
            }
        }, "farfield-looks-mips");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** Drops the mips made ahead and not used (every look built). Render thread. */
    void dropPrepared() {
        preparing.incrementAndGet();
        prepared.clear();
    }

    /** The RGBA8 bytes of a tile ({@code TILE * TILE * 4}), as {@link #addEncoded} takes them. */
    byte[] tile(int index) {
        return bases.get(index).clone();
    }

    /** The mips of a tile given as RGBA8 bytes, as {@link #addEncoded} has always built them. Any thread. */
    private static byte[][] mipsOf(byte[] base) {
        float[] rgb = new float[TILE * TILE * 3];
        float[] alpha = new float[TILE * TILE];
        for (int i = 0; i < TILE * TILE; i++) {
            rgb[i * 3] = linear(base[i * 4]);
            rgb[i * 3 + 1] = linear(base[i * 4 + 1]);
            rgb[i * 3 + 2] = linear(base[i * 4 + 2]);
            alpha[i] = (base[i * 4 + 3] & 0xFF) / 255f;
        }
        return mips(rgb, alpha);
    }

    /**
     * Levels 1 to {@link #LEVELS} - 1 of a tile (index 0 unused):
     * alpha-weighted box filter in linear space. Any thread.
     */
    private static byte[][] mips(float[] rgb, float[] alpha) {
        byte[][] out = new byte[LEVELS][];
        float[] r = rgb;
        float[] a = alpha;
        for (int level = 1, size = TILE / 2; level < LEVELS; level++, size /= 2) {
            float[] nr = new float[size * size * 3];
            float[] na = new float[size * size];
            int src = size * 2;
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    float sa = 0;
                    float sr = 0;
                    float sg = 0;
                    float sb = 0;
                    for (int dy = 0; dy < 2; dy++) {
                        for (int dx = 0; dx < 2; dx++) {
                            int i = (y * 2 + dy) * src + x * 2 + dx;
                            float w = a[i];
                            sa += w;
                            sr += r[i * 3] * w;
                            sg += r[i * 3 + 1] * w;
                            sb += r[i * 3 + 2] * w;
                        }
                    }
                    int o = y * size + x;
                    na[o] = sa / 4;
                    if (sa > 0) {
                        nr[o * 3] = sr / sa;
                        nr[o * 3 + 1] = sg / sa;
                        nr[o * 3 + 2] = sb / sa;
                    }
                }
            }
            out[level] = mip(nr, na, size);
            r = nr;
            a = na;
        }
        return out;
    }

    private int insert(Key key, byte[] base, byte[][] mips) {
        if (count >= MAX_TILES) {
            return -1;
        }
        int index = count;
        int row = index / TILES_PER_ROW;
        room(row);
        int column = index % TILES_PER_ROW;
        write(0, column, row, stored(base), 0, TILE);
        for (int level = 1, size = TILE / 2; level < LEVELS; level++, size /= 2) {
            write(level, column, row, mips[level], 0, size);
        }
        tiles.put(key, index);
        bases.add(base);
        count++;
        dirtyRows.set(row);
        return index;
    }

    /**
     * Adds a tile whose pixels {@link #show} sets, never shared with a still
     * one that looks the same; -1 when the atlas is full.
     */
    int addMoving() {
        if (nextMoving % TILES_PER_ROW == 0) {
            int first = (count + TILES_PER_ROW - 1) / TILES_PER_ROW * TILES_PER_ROW;
            if (first + TILES_PER_ROW > MAX_TILES) {
                return -1;
            }
            nextMoving = first;
            count = first + TILES_PER_ROW;
            while (bases.size() < count) {
                bases.add(null);
            }
            room(first / TILES_PER_ROW);
        }
        return nextMoving++;
    }

    /** Sets the pixels of a moving tile, from {@link #allLevels}. */
    void show(int index, byte[] all) {
        int row = index / TILES_PER_ROW;
        int from = 0;
        for (int level = 0, size = TILE; level < LEVELS; level++, size /= 2) {
            write(level, index % TILES_PER_ROW, row, all, from, size);
            from += size * size * 4;
        }
        dirtyRows.set(row);
    }

    /** A tile's levels as the atlas holds them, one after the other. */
    static byte[] allLevels(byte[] base) {
        byte[] out = Arrays.copyOf(stored(base), ALL_LEVELS);
        byte[][] mips = mipsOf(base);
        int from = base.length;
        for (int level = 1; level < LEVELS; level++) {
            System.arraycopy(mips[level], 0, out, from, mips[level].length);
            from += mips[level].length;
        }
        return out;
    }

    private static byte[] stored(byte[] base) {
        byte[] stored = base.clone();
        for (int i = 0; i < stored.length; i++) {
            if ((i & 3) != 3) {
                stored[i] = AtlasCurve.ofByte(stored[i]);
            }
        }
        return stored;
    }

    private void room(int row) {
        if (row >= rows) {
            grow(Math.max(row + 1, rows == 0 ? INITIAL_ROWS : rows * 2));
        }
    }

    private void grow(int newRows) {
        newRows = Math.min(newRows, MAX_ROWS);
        byte[][] next = new byte[LEVELS][];
        for (int level = 0; level < LEVELS; level++) {
            int w = WIDTH >> level;
            int h = (newRows * TILE) >> level;
            next[level] = levels.length == 0 ? new byte[w * h * 4] : Arrays.copyOf(levels[level], w * h * 4);
        }
        levels = next;
        rows = newRows;
        full = true;
    }

    private void write(int level, int column, int row, byte[] tile, int from, int size) {
        byte[] dst = levels[level];
        int stride = (WIDTH >> level) * 4;
        int x = column * size;
        int y = row * size;
        for (int ty = 0; ty < size; ty++) {
            System.arraycopy(tile, from + ty * size * 4, dst, (y + ty) * stride + x * 4, size * 4);
        }
    }

    static byte[] encode(float[] rgb, float[] alpha) {
        byte[] out = new byte[TILE * TILE * 4];
        for (int i = 0; i < TILE * TILE; i++) {
            out[i * 4] = srgb(rgb[i * 3]);
            out[i * 4 + 1] = srgb(rgb[i * 3 + 1]);
            out[i * 4 + 2] = srgb(rgb[i * 3 + 2]);
            out[i * 4 + 3] = (byte) Math.round(Math.max(0, Math.min(1, alpha[i])) * 255);
        }
        return out;
    }

    /** As {@link #encode}, for the atlas alone. */
    private static byte[] mip(float[] rgb, float[] alpha, int size) {
        byte[] out = new byte[size * size * 4];
        for (int i = 0; i < size * size; i++) {
            out[i * 4] = AtlasCurve.ofLinear(rgb[i * 3]);
            out[i * 4 + 1] = AtlasCurve.ofLinear(rgb[i * 3 + 1]);
            out[i * 4 + 2] = AtlasCurve.ofLinear(rgb[i * 3 + 2]);
            out[i * 4 + 3] = (byte) Math.round(Math.max(0, Math.min(1, alpha[i])) * 255);
        }
        return out;
    }

    private static byte srgb(float linear) {
        return SRGB[Math.round(Math.max(0, Math.min(1, linear)) * (SRGB.length - 1))];
    }

    static float linear(int srgbByte) {
        return LINEAR[srgbByte & 0xFF];
    }

    /** Uploads new tiles (or the whole atlas after it grew); returns the GL texture, 0 if none yet. */
    int upload() {
        if (rows == 0) {
            return texture;
        }
        if (texture == 0 || textureRows != rows) {
            if (texture != 0) {
                GlStateManager._deleteTexture(texture);
            }
            texture = glCreateTextures(GL_TEXTURE_2D);
            glTextureStorage2D(texture, LEVELS, GL_SRGB8_ALPHA8, WIDTH, rows * TILE);
            glTextureParameteri(texture, GL_TEXTURE_MIN_FILTER, GL_NEAREST_MIPMAP_LINEAR);
            glTextureParameteri(texture, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            glTextureParameteri(texture, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTextureParameteri(texture, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glTextureParameteri(texture, GL_TEXTURE_MAX_LEVEL, LEVELS - 1);
            textureRows = rows;
            full = true;
            Farfield.LOG.info("LOD face texture atlas: {}x{} ({} tiles)", WIDTH, rows * TILE, count);
        }
        if (full) {
            dirtyRows.set(0, rows);
        } else if (dirtyRows.isEmpty()) {
            return texture;
        }
        GlStateManager._pixelStore(GL_UNPACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL_UNPACK_SKIP_ROWS, 0);
        GlStateManager._pixelStore(GL_UNPACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL_UNPACK_ALIGNMENT, 4);
        for (int first = dirtyRows.nextSetBit(0); first >= 0; ) {
            int end = dirtyRows.nextClearBit(first);
            uploadRows(first, end - 1);
            first = dirtyRows.nextSetBit(end);
        }
        full = false;
        dirtyRows.clear();
        return texture;
    }

    private void uploadRows(int first, int last) {
        for (int level = 0; level < LEVELS; level++) {
            int w = WIDTH >> level;
            int size = TILE >> level;
            int y = first * size;
            int h = (last - first + 1) * size;
            ByteBuffer buffer = MemoryUtil.memAlloc(w * h * 4);
            try {
                buffer.put(levels[level], y * w * 4, w * h * 4).flip();
                glTextureSubImage2D(texture, level, 0, y, w, h, GL_RGBA, GL_UNSIGNED_BYTE, buffer);
            } finally {
                MemoryUtil.memFree(buffer);
            }
        }
    }

    int width() {
        return WIDTH;
    }

    int height() {
        return textureRows * TILE;
    }
}
