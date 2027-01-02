package io.lakio.farfield.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import io.lakio.farfield.core.render.AnimationFrames;
import io.lakio.farfield.mixin.client.SpriteContentsAccessor;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** One frame of a sprite in linear RGB (not premultiplied) and alpha, for {@link MaterialColors}. */
record SpritePixels(int width, int height, float[] rgb, float[] alpha) {

    /**
     * The pixels of a sprite. An animated one holds its frames side by side in
     * the image: the one nearest to their mean color is read, since it
     * stands for them where nothing moves and the first can be the extreme (lava's is its brightest).
     */
    static SpritePixels load(TextureAtlasSprite sprite) {
        return load(sprite, -1);
    }

    /** The pixels of one frame of a sprite, the typical one for -1. */
    static SpritePixels load(TextureAtlasSprite sprite, int frame) {
        SpriteContents contents = sprite.contents();
        NativeImage image = ((SpriteContentsAccessor) (Object) contents).farfield$originalImage();
        int w = Math.min(contents.width(), image.getWidth());
        int h = Math.min(contents.height(), image.getHeight());
        if (w == 0 || h == 0) {
            return new SpritePixels(0, 0, new float[0], new float[0]);
        }
        int columns = image.getWidth() / w;
        int frames = columns * (image.getHeight() / h);
        if (frame >= 0 || frames == 1) {
            int f = Math.max(0, Math.min(frames - 1, frame));
            return read(image, f % columns * w, f / columns * h, w, h);
        }
        float[] means = new float[frames * 3];
        float[] mean = new float[3];
        for (int f = 0; f < frames; f++) {
            read(image, f % columns * w, f / columns * h, w, h).mean(mean);
            System.arraycopy(mean, 0, means, f * 3, 3);
        }
        int f = AnimationFrames.typical(means);
        return read(image, f % columns * w, f / columns * h, w, h);
    }

    private static SpritePixels read(NativeImage image, int x0, int y0, int w, int h) {
        float[] rgb = new float[w * h * 3];
        float[] alpha = new float[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                //? if >=1.21.11 {
                /*int p = net.minecraft.util.ARGB.toABGR(image.getPixel(x0 + x, y0 + y)); // ABGR
                *///?} else {
                int p = image.getPixelRGBA(x0 + x, y0 + y); // ABGR
                //?}
                int i = y * w + x;
                rgb[i * 3] = FaceTextures.linear(p);
                rgb[i * 3 + 1] = FaceTextures.linear(p >> 8);
                rgb[i * 3 + 2] = FaceTextures.linear(p >> 16);
                alpha[i] = (p >>> 24) / 255f;
            }
        }
        return new SpritePixels(w, h, rgb, alpha);
    }

    /** Alpha-weighted mean of the whole sprite. */
    private void mean(float[] out) {
        float a = 0;
        out[0] = out[1] = out[2] = 0;
        for (int i = 0; i < alpha.length; i++) {
            for (int c = 0; c < 3; c++) {
                out[c] += rgb[i * 3 + c] * alpha[i];
            }
            a += alpha[i];
        }
        for (int c = 0; c < 3 && a > 0; c++) {
            out[c] /= a;
        }
    }

    /** Alpha-weighted mean of a box of sprite pixels around (s, t) in 0..1 of the sprite. */
    void sample(float fs, float ft, int box, float[] out) {
        int cx = (int) Math.floor(fs * width - box / 2f + 0.5f);
        int cy = (int) Math.floor(ft * height - box / 2f + 0.5f);
        float r = 0;
        float g = 0;
        float b = 0;
        float a = 0;
        for (int dy = 0; dy < box; dy++) {
            int y = Math.max(0, Math.min(height - 1, cy + dy));
            for (int dx = 0; dx < box; dx++) {
                int x = Math.max(0, Math.min(width - 1, cx + dx));
                int i = y * width + x;
                float w = alpha[i];
                r += rgb[i * 3] * w;
                g += rgb[i * 3 + 1] * w;
                b += rgb[i * 3 + 2] * w;
                a += w;
            }
        }
        out[3] = a / (box * box);
        if (a > 0) {
            out[0] = r / a;
            out[1] = g / a;
            out[2] = b / a;
        } else {
            out[0] = out[1] = out[2] = 0;
        }
    }
}
