package io.lakio.farfield.core.render;

/** Which frame of an animated texture stands for it where nothing moves: on the LODs. */
public final class AnimationFrames {
    private AnimationFrames() {
    }

    /**
     * The frame whose color is nearest to the mean of them all, the first of
     * equals. The first frame can be the extreme of its animation: lava's is
     * its brightest. One whole frame, not a blend: a blend of moving frames
     * is a blur.
     *
     * @param means the mean linear RGB of each frame, three values a frame
     */
    public static int typical(float[] means) {
        int frames = means.length / 3;
        double[] target = new double[3];
        for (int i = 0; i < frames * 3; i++) {
            target[i % 3] += means[i] / (double) frames;
        }
        int best = 0;
        double least = Double.MAX_VALUE;
        for (int f = 0; f < frames; f++) {
            double off = 0;
            for (int c = 0; c < 3; c++) {
                // As the eye sees it: linear steps are far larger in the dark.
                double d = Math.pow(means[f * 3 + c], 1 / 2.2) - Math.pow(target[c], 1 / 2.2);
                off += d * d;
            }
            if (off < least) {
                least = off;
                best = f;
            }
        }
        return best;
    }
}
