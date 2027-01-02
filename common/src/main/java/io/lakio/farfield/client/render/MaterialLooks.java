package io.lakio.farfield.client.render;

import io.lakio.farfield.core.anvil.KeyRegistry;
import io.lakio.farfield.core.mesh.MaterialClassifier;
import io.lakio.farfield.core.storage.LooksCache;
import io.lakio.farfield.lod.BlockKeys;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;

/**
 * The looks of an LOD world's block states as the shader reads them, per
 * block-state id ({@link MaterialColors} bakes one and gives their layout).
 *
 * <p>Built on the render thread under a time budget per frame, which the
 * renderer raises while many are waiting (ADR-062); materials not built
 * yet read as tinted for the mesher threads ({@link #tinted}). The ids the
 * mesher met unbuilt go first ({@link #want}), then the others in id order
 * (ADR-078); a look found in the {@link LooksCache} is taken from it
 * instead of baked, and a baked one goes into it.
 */
final class MaterialLooks {

    private int[] colors = new int[0];
    /** Looks built, and the next id the in-order pass looks at. */
    private int count;
    private int next;
    /** Changes whenever a new look is built, not when one is baked again (its id stays built). */
    private int version;
    /** Published to the mesher threads; replaced, never modified. */
    private volatile boolean[] tinted = new boolean[0];
    /** Per id: a face has {@link MaterialColors#CUTOUT}; read by the mesher threads as {@link #tinted}. */
    private volatile boolean[] cutout = new boolean[0];
    /** Per id: its look is built; read by the mesher threads as {@link #tinted}. */
    private volatile boolean[] built = new boolean[0];
    /** Ids the mesher met without a look: built first. */
    private final java.util.concurrent.ConcurrentLinkedQueue<Integer> wanted =
            new java.util.concurrent.ConcurrentLinkedQueue<>();
    /** Ids built since {@link #drainBuilt}, for the upload. */
    private final it.unimi.dsi.fastutil.ints.IntArrayList justBuilt = new it.unimi.dsi.fastutil.ints.IntArrayList();
    private LooksCache cache;
    private int fromCache;
    private final ConstantTints constants = new ConstantTints();
    /** Built ids whose block color a mod changed: baked again, before the new ones. */
    private final it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue again = new it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue();

    private final FaceTextures textures;
    private final SpriteFrames sprites = new SpriteFrames();
    private final MaterialColors baker;
    private final AnimatedTiles animations;

    MaterialLooks(FaceTextures textures) {
        this.textures = textures;
        this.baker = new MaterialColors(sprites, textures::add);
        this.animations = new AnimatedTiles(textures, this);
    }

    /**
     * Builds the looks of new ids within the frame's budget, after baking
     * again those whose block color a mod changed ({@link ConstantTints}).
     *
     * @param probeBiome  the biome block colors are probed in (plains)
     * @param budgetNanos time this call may take
     * @return -1 if no look was built or baked again, else 0 or more (the count of looks built before)
     */
    int update(KeyRegistry registry, MaterialClassifier classes, BiomeTints tints, Biome probeBiome,
               long budgetNanos) {
        int size = registry.size();
        if (tints.following()) { // without a mod's tints, nothing is read again (ADR-194)
            for (int id : constants.changed(registry, this::built, probeBiome, System.nanoTime())) {
                again.enqueue(id);
            }
        }
        if (size == count && again.isEmpty()) {
            wanted.clear();
            return -1;
        }
        if (colors.length < size * MaterialColors.STRIDE) {
            colors = Arrays.copyOf(colors, Math.max(size, colors.length / MaterialColors.STRIDE * 2) * MaterialColors.STRIDE);
        }
        boolean[] flags = Arrays.copyOf(tinted, size);
        boolean[] holes = Arrays.copyOf(cutout, size);
        boolean[] done = Arrays.copyOf(built, size);
        long deadline = System.nanoTime() + budgetNanos;
        int before = count;
        int bakedAgain = 0;
        while (!again.isEmpty() && System.nanoTime() <= deadline) {
            int id = again.dequeueInt(); // stays built: resident meshes keep the flags they were made with
            boolean wasTinted = flags[id];
            buildOne(registry, classes, tints, probeBiome, id, flags, holes, false);
            flags[id] = wasTinted;
            justBuilt.add(id);
            animations.keepStill(id);
            bakedAgain++;
        }
        while (count < size && System.nanoTime() <= deadline) {
            // What the mesher met first (the sections it meshes, nearest first), then in id order.
            int id = -1;
            Integer w;
            while ((w = wanted.poll()) != null) {
                if (w >= 0 && w < size && !done[w]) {
                    id = w;
                    break;
                }
            }
            if (id < 0) {
                while (next < size && done[next]) {
                    next++;
                }
                if (next >= size) {
                    break;
                }
                id = next;
            }
            buildOne(registry, classes, tints, probeBiome, id, flags, holes, true);
            done[id] = true;
            count++;
            justBuilt.add(id);
        }
        if (count == before && bakedAgain == 0) {
            return -1;
        }
        if (count != before) {
            version++;
        }
        tinted = flags;
        cutout = holes;
        built = done;
        return before;
    }

    /**
     * @param cached whether the look is taken from the looks cache and put into it: not
     *               for one baked again, whose color changed since; a cached look baked in
     *               another season is baked again once followed ({@link ConstantTints})
     */
    private void buildOne(KeyRegistry registry, MaterialClassifier classes, BiomeTints tints, Biome probeBiome, int id,
                          boolean[] flags, boolean[] holes, boolean cached) {
        int meshClass = meshClass(classes, id);
        String key = registry.key(id);
        int off = id * MaterialColors.STRIDE;
        LooksCache.Look look = cache == null || !cached ? null : cache.get(key);
        if (look != null && apply(look, off)) {
            flags[id] = look.tinted();
            fromCache++;
        } else {
            flags[id] = baker.build(colors, key, off, meshClass, tints, probeBiome);
            if (cache != null && cached) {
                cache.put(key, capture(off, flags[id]));
            }
        }
        for (int d = 0; d < 6; d++) {
            holes[id] |= (colors[off + d * 3 + 1] & MaterialColors.CUTOUT) != 0;
        }
        colors[off + MaterialColors.HEIGHT] = Float.floatToIntBits(height(key, meshClass));
        int boxes = Math.min(classes.boxCount(id), MaterialColors.BOX_COUNT);
        for (int b = 0; b < MaterialColors.BOX_COUNT; b++) {
            colors[off + MaterialColors.BOXES + b] = b < boxes ? classes.box(id, b) : 0;
        }
    }

    static int meshClass(MaterialClassifier classes, int id) {
        // Kelp's material is its crossed quads; its water's faces take the water's (ADR-065).
        return classes.hasPlant(id) ? MaterialClassifier.PLANT : classes.classOf(id);
    }

    /** The animated textures' share of a frame; {@code allBuilt}: no look waits. */
    void animate(KeyRegistry registry, MaterialClassifier classes, BiomeTints tints, Biome probeBiome, boolean allBuilt) {
        if (allBuilt) {
            animations.bake(registry, classes, tints, probeBiome);
        }
        animations.play();
    }

    /** Sets the word of each face's tiles in a built look. */
    void pointTiles(int id, int[] words) {
        for (int d = 0; d < words.length; d++) {
            colors[id * MaterialColors.STRIDE + d * 3 + 2] = words[d];
        }
        justBuilt.add(id);
    }

    /** A baked look as the cache keeps it: its face words, with the tiles' bytes in place of their indices. */
    private LooksCache.Look capture(int off, boolean isTinted) {
        int[] words = Arrays.copyOfRange(colors, off, off + LooksCache.WORDS);
        byte[][] tiles = new byte[12][];
        for (int d = 0; d < 6; d++) {
            int w = words[d * 3 + 2];
            int untintedTile = (w & 0xFFFF) - 1;
            int tintedTile = (w >>> 16) - 1;
            tiles[d * 2] = untintedTile < 0 ? null : textures.tile(untintedTile);
            tiles[d * 2 + 1] = tintedTile < 0 ? null : textures.tile(tintedTile);
        }
        return new LooksCache.Look(isTinted, words, tiles);
    }

    /** Puts a cached look at {@code off}, its tiles into the atlas; false when the atlas is full. */
    private boolean apply(LooksCache.Look look, int off) {
        int[] words = look.words().clone();
        for (int d = 0; d < 6; d++) {
            int untintedTile = 0;
            int tintedTile = 0;
            if (look.tiles()[d * 2] != null) {
                untintedTile = textures.addEncoded(look.tiles()[d * 2]) + 1;
                if (untintedTile == 0) {
                    return false;
                }
            }
            if (look.tiles()[d * 2 + 1] != null) {
                tintedTile = textures.addEncoded(look.tiles()[d * 2 + 1]) + 1;
                if (tintedTile == 0) {
                    return false;
                }
            }
            words[d * 3 + 2] = untintedTile | tintedTile << 16;
        }
        System.arraycopy(words, 0, colors, off, words.length);
        return true;
    }

    /** A mesh that has come holds these materials: those that are animated move from now on. Render thread. */
    void drawn(int[] materials) {
        animations.met(materials);
    }

    /** The mesher met a material without its look: built before the others. Any thread. */
    void want(int material) {
        if (!built(material)) {
            wanted.add(material);
        }
    }

    /** Whether {@link #drainBuilt} has ids to give. Render thread. */
    boolean hasBuilt() {
        return !justBuilt.isEmpty();
    }

    /** The ids built since the last call, sorted. Render thread. */
    int[] drainBuilt() {
        int[] ids = justBuilt.toIntArray();
        justBuilt.clear();
        Arrays.sort(ids);
        return ids;
    }

    /** Changes whenever a new look is built, not when one is baked again (its id stays built). */
    int version() {
        return version;
    }

    /**
     * The cache looks are taken from and put into; null for none. Its
     * tiles' mips are made ahead on a thread of their own. Render thread.
     */
    void setCache(LooksCache cache) {
        this.cache = cache;
        if (cache != null && cache.size() > 0) {
            preparing = true;
            textures.prepare(() -> cache.looks().stream()
                    .flatMap(look -> java.util.Arrays.stream(look.tiles())).iterator());
        }
    }

    /** Every look is built: the mips made ahead and not used go. Render thread. */
    void looksDone() {
        if (preparing) {
            preparing = false;
            textures.dropPrepared();
        }
    }

    /** Mips of the cache's tiles are being made ahead ({@link #setCache}). */
    private boolean preparing;

    LooksCache cache() {
        return cache;
    }

    /** Looks taken from the cache since the last call. */
    int takeFromCache() {
        int n = fromCache;
        fromCache = 0;
        return n;
    }

    /**
     * Height of a block's top in blocks, drawn on the finest level: partial
     * blocks their shape's, fluids vanilla's surface (8/9, so the LOD sea
     * meets vanilla's without a slit at the edge), anything else 1.
     */
    private static float height(String key, int meshClass) {
        if (meshClass != MaterialClassifier.PARTIAL && meshClass != MaterialClassifier.TRANSLUCENT) {
            return 1f;
        }
        BlockState state = BlockKeys.state(key);
        if (state == null) {
            return 1f;
        }
        if (meshClass == MaterialClassifier.PARTIAL) {
            return BlockKeys.heightSixteenths(state) / 16f;
        }
        return BlockKeys.lookOf(state).getBlock() instanceof LiquidBlock ? 8f / 9f : 1f;
    }

    /** Forgets every look (resource reload, other world): they are built again. */
    void reset() {
        count = 0;
        next = 0;
        version++;
        sprites.reset();
        animations.reset();
        textures.reset();
        tinted = new boolean[0];
        cutout = new boolean[0];
        built = new boolean[0];
        wanted.clear();
        justBuilt.clear();
        constants.reset();
        again.clear();
    }

    /** Whether a material's quads must carry their biome; true for materials not built yet. Any thread. */
    boolean tinted(int material) {
        boolean[] t = tinted;
        return !built(material) || material >= t.length || t[material];
    }

    /** Whether a material's faces may have holes to cut out ({@link MaterialColors#CUTOUT}); true for materials not built yet. Any thread. */
    boolean cutout(int material) {
        boolean[] c = cutout;
        return !built(material) || material >= c.length || c[material];
    }

    /** Whether a material's look is built (its {@link #cutout} flag is final). Any thread. */
    boolean built(int material) {
        boolean[] b = built;
        return material < b.length && b[material];
    }

    int[] colors() {
        return colors;
    }

    int count() {
        return count;
    }
}
