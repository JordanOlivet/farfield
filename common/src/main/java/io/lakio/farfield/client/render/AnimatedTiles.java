package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.anvil.KeyRegistry;
import io.lakio.farfield.core.mesh.MaterialClassifier;
import io.lakio.farfield.core.render.AnimationTimeline;
import io.lakio.farfield.lod.RenderSettings;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.level.biome.Biome;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The face textures that move as the game's do (R-55). A look is baked and
 * cached with its typical frame; once a mesh holds a material whose texture is
 * animated, the look is baked again by each of its frames, a few a frame of the
 * game, and its faces take tiles of their own whose pixels follow the
 * animation. Until then, and where the atlas is full, they stay still, as does
 * a look a mod colors anew (ADR-194). A look with several animations follows the
 * first. Render thread.
 */
final class AnimatedTiles {
    /** Time a frame may take to bake the textures' frames. */
    private static final long BUDGET_NANOS = 1_000_000L;
    /** An untinted and a tinted tile a face. */
    private static final int PARTS = 12;

    private final FaceTextures textures;
    private final MaterialLooks looks;
    private final SpriteFrames sprites = new SpriteFrames();
    private final MaterialColors baker = new MaterialColors(sprites, this::take);
    private final int[] scratch = new int[MaterialColors.STRIDE];
    private final List<byte[]> taken = new ArrayList<>();
    /** The materials met or kept still, each looked at once. */
    private final BitSet seen = new BitSet();
    private final BitSet still = new BitSet();
    private final IntArrayFIFOQueue met = new IntArrayFIFOQueue();
    /** The tile that moves in place of a still one; the still one itself where its frames are all alike. */
    private final Map<Still, Integer> tiles = new HashMap<>();
    private final List<Playing> playing = new ArrayList<>();
    private final byte[] faded = new byte[FaceTextures.ALL_LEVELS];
    private Bake bake;
    private int shownTick;
    private int logged;
    private long bakeNanos;

    /** A still tile of a look whose animated sprite is this one. */
    private record Still(TextureAtlasSprite sprite, int tile) {
    }

    /** A look being baked by each frame: {@code parts[i]}, every level of its tiles, by the frame {@code frames[i]}. */
    private static final class Bake {
        int id;
        TextureAtlasSprite sprite;
        AnimationTimeline timeline;
        int[] frames;
        byte[][][] parts;
        int done;
    }

    private static final class Playing {
        int tile;
        AnimationTimeline timeline;
        /** Each step's pixels, the same array for steps of the same frame. */
        byte[][] steps;
        int step = -1;
        float fade;
    }

    AnimatedTiles(FaceTextures textures, MaterialLooks looks) {
        this.textures = textures;
        this.looks = looks;
    }

    void reset() {
        sprites.reset();
        seen.clear();
        still.clear();
        met.clear();
        tiles.clear();
        playing.clear();
        bake = null;
        logged = 0;
        bakeNanos = 0;
    }

    /** A mesh that has come holds these materials. */
    void met(int[] materials) {
        for (int m : materials) {
            if (!seen.get(m)) {
                seen.set(m);
                met.enqueue(m);
            }
        }
    }

    /** A mod gave a look another color: it was baked again, and stays still from now on. */
    void keepStill(int material) {
        seen.set(material);
        still.set(material);
        if (bake != null && bake.id == material) {
            bake = null;
        }
    }

    /** Bakes some of the frames that wait. */
    void bake(KeyRegistry registry, MaterialClassifier classes, BiomeTints tints, Biome probeBiome) {
        if (bake == null && met.isEmpty()) {
            return;
        }
        long start = System.nanoTime();
        long now = start;
        while (now - start < BUDGET_NANOS) {
            if (bake == null) {
                if (met.isEmpty()) {
                    break;
                }
                int id = met.dequeueInt();
                if (!looks.built(id)) {
                    met.enqueue(id);
                    break; // its look comes first
                }
                if (!still.get(id)) {
                    bake = start(id, registry, classes, tints, probeBiome);
                }
            } else {
                sprites.set(bake.sprite, bake.frames[bake.done]);
                bake.parts[bake.done++] = parts(bake, registry, classes, tints, probeBiome);
                if (bake.done == bake.frames.length) {
                    finish(bake);
                    bake = null;
                    sprites.reset(); // the looks that move are few: their pixels are not kept
                }
            }
            now = System.nanoTime();
        }
        bakeNanos += now - start;
        if (bake == null && met.isEmpty() && playing.size() != logged) {
            logged = playing.size();
            if (RenderSettings.performanceLogs()) {
                long bytes = 0;
                for (Playing p : playing) {
                    bytes += Arrays.stream(p.timeline.frames()).distinct().count() * FaceTextures.ALL_LEVELS;
                }
                Farfield.LOG.info("LOD animations: {} tiles move, {} KB of frames, baked in {} ms", logged, bytes / 1024,
                        bakeNanos / 1_000_000);
            }
        }
    }

    /** Null when the look has nothing that moves, or only tiles that move already. */
    private Bake start(int id, KeyRegistry registry, MaterialClassifier classes, BiomeTints tints, Biome probeBiome) {
        sprites.scan();
        taken.clear();
        baker.build(scratch, registry.key(id), 0, MaterialLooks.meshClass(classes, id), tints, probeBiome);
        TextureAtlasSprite sprite = sprites.animated();
        if (sprite == null || point(id, sprite)) {
            return null;
        }
        Bake b = new Bake();
        b.id = id;
        b.sprite = sprite;
        b.timeline = SpriteFrames.timeline(sprite);
        b.frames = Arrays.stream(b.timeline.frames()).distinct().toArray();
        b.parts = new byte[b.frames.length][][];
        return b;
    }

    /** Every level of the tiles that do not move yet, baked by the frame set; null for the others. */
    private byte[][] parts(Bake b, KeyRegistry registry, MaterialClassifier classes, BiomeTints tints, Biome probeBiome) {
        taken.clear();
        baker.build(scratch, registry.key(b.id), 0, MaterialLooks.meshClass(classes, b.id), tints, probeBiome);
        byte[][] out = new byte[PARTS][];
        for (int p = 0; p < PARTS; p++) {
            int tile = tile(scratch, 0, p);
            int shown = tile(looks.colors(), b.id * MaterialColors.STRIDE, p);
            if (tile < 0 || shown < 0 || tiles.containsKey(new Still(b.sprite, shown))) {
                continue;
            }
            for (int q = 0; q < p && out[p] == null; q++) {
                if (out[q] != null && tile(looks.colors(), b.id * MaterialColors.STRIDE, q) == shown) {
                    out[p] = out[q]; // faces that share a tile share its frames
                }
            }
            if (out[p] == null) {
                out[p] = FaceTextures.allLevels(taken.get(tile));
            }
        }
        return out;
    }

    private int take(float[] rgb, float[] alpha) {
        taken.add(FaceTextures.encode(rgb, alpha));
        return taken.size() - 1;
    }

    private static int tile(int[] colors, int off, int part) {
        int word = colors[off + part / 2 * 3 + 2];
        return ((part & 1) == 0 ? word & 0xFFFF : word >>> 16) - 1;
    }

    private void finish(Bake b) {
        int off = b.id * MaterialColors.STRIDE;
        for (int p = 0; p < PARTS; p++) {
            int tile = tile(looks.colors(), off, p);
            Still still = new Still(b.sprite, tile);
            if (tile >= 0 && !tiles.containsKey(still)) {
                tiles.put(still, play(b, p, tile));
            }
        }
        point(b.id, b.sprite);
    }

    /** The new tile that plays a part, or the still one. */
    private int play(Bake b, int part, int still) {
        boolean moves = false;
        for (byte[][] frame : b.parts) {
            if (frame[part] == null) {
                return still;
            }
            moves |= !Arrays.equals(frame[part], b.parts[0][part]);
        }
        int tile = moves ? textures.addMoving() : -1;
        if (tile < 0) {
            return still;
        }
        Playing playing = new Playing();
        playing.tile = tile;
        playing.timeline = b.timeline;
        playing.steps = new byte[b.timeline.frames().length][];
        for (int s = 0; s < playing.steps.length; s++) {
            for (int f = 0; f < b.frames.length; f++) {
                if (b.frames[f] == b.timeline.frames()[s]) {
                    playing.steps[s] = b.parts[f][part];
                }
            }
        }
        this.playing.add(playing);
        show(playing, AnimationClock.ticks());
        return tile;
    }

    /** Points a look at its moving tiles; false when one is not baked yet. */
    private boolean point(int id, TextureAtlasSprite sprite) {
        int off = id * MaterialColors.STRIDE;
        int[] words = new int[PARTS / 2];
        for (int p = 0; p < PARTS; p++) {
            int still = tile(looks.colors(), off, p);
            if (still >= 0) {
                Integer tile = tiles.get(new Still(sprite, still));
                if (tile == null) {
                    return false;
                }
                words[p / 2] |= (p & 1) == 0 ? tile + 1 : tile + 1 << 16;
            }
        }
        looks.pointTiles(id, words);
        return true;
    }

    /** Shows the frames of the game's tick, once a tick. */
    void play() {
        int tick = AnimationClock.ticks();
        if (tick == shownTick) {
            return;
        }
        shownTick = tick;
        for (int i = 0; i < playing.size(); i++) {
            show(playing.get(i), tick);
        }
    }

    private void show(Playing p, int tick) {
        int step = p.timeline.step(tick);
        float fade = p.timeline.fade(tick);
        if (step == p.step && fade == p.fade) {
            return;
        }
        p.step = step;
        p.fade = fade;
        byte[] from = p.steps[step];
        byte[] to = p.steps[p.timeline.next(step)];
        if (fade == 0 || from == to) {
            textures.show(p.tile, from);
            return;
        }
        int share = Math.round(fade * 256);
        for (int i = 0; i < faded.length; i++) {
            faded[i] = (byte) ((from[i] & 0xFF) * (256 - share) + (to[i] & 0xFF) * share >> 8);
        }
        textures.show(p.tile, faded);
    }
}
