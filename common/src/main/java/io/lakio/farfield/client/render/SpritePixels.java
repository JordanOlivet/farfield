package io.lakio.farfield.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import io.lakio.farfield.mixin.client.SpriteContentsAccessor;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** Frame 0 of a sprite in linear RGB (not premultiplied) and alpha, for {@link MaterialColors}. */
record SpritePixels(int width, int height, float[] rgb, float[] alpha) {

    /** Frame 0 of a sprite (animated sprites hold their frames side by side in the image). */
    static SpritePixels load(TextureAtlasSprite sprite) {
        SpriteContents contents = sprite.contents();
        NativeImage image = ((SpriteContentsAccessor) (Object) contents).farfield$originalImage();
        int w = Math.min(contents.width(), image.getWidth());
        int h = Math.min(contents.height(), image.getHeight());
        float[] rgb = new float[w * h * 3];
        float[] alpha = new float[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                //? if >=1.21.11 {
                /*int p = net.minecraft.util.ARGB.toABGR(image.getPixel(x, y)); // ABGR
                *///?} else {
                int p = image.getPixelRGBA(x, y); // ABGR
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
