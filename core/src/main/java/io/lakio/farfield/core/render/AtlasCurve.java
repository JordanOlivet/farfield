package io.lakio.farfield.core.render;

/**
 * The bytes the LODs' face atlas holds on the GPU. Colors are linear by a
 * plain 2.2 power everywhere in Farfield (baked looks, tints, shaders), so
 * that a tint multiplied in linear space gives what the game gets by
 * multiplying in sRGB. The GPU decodes an sRGB texture by the standard's own
 * curve, which leaves the power in the dark: a 41 written as it is came out as
 * 45, a 20 as 27. What is written here makes the GPU's decoding give the
 * power's value.
 */
public final class AtlasCurve {
    private static final int STEPS = 4096;
    private static final byte[] OF_LINEAR = new byte[STEPS];
    private static final byte[] OF_BYTE = new byte[256];

    static {
        for (int i = 0; i < STEPS; i++) {
            OF_LINEAR[i] = standard(i / (STEPS - 1.0));
        }
        for (int i = 0; i < 256; i++) {
            OF_BYTE[i] = standard(Math.pow(i / 255.0, 2.2));
        }
    }

    private AtlasCurve() {
    }

    private static byte standard(double linear) {
        double encoded = linear <= 0.0031308 ? linear * 12.92 : 1.055 * Math.pow(linear, 1 / 2.4) - 0.055;
        return (byte) Math.round(encoded * 255);
    }

    /** The atlas's byte for a linear value, 0 to 1. */
    public static byte ofLinear(float linear) {
        return OF_LINEAR[Math.round(Math.max(0, Math.min(1, linear)) * (STEPS - 1))];
    }

    /** The atlas's byte for a color byte encoded by the 2.2 power. */
    public static byte ofByte(byte color) {
        return OF_BYTE[color & 0xFF];
    }
}
