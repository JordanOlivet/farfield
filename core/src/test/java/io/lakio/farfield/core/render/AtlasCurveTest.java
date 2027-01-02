package io.lakio.farfield.core.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AtlasCurveTest {

    /** What the screen shows of an atlas byte: the GPU's sRGB decoding, then the shader's 2.2 power. */
    private static double shown(byte stored) {
        double s = (stored & 0xFF) / 255.0;
        double linear = s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
        return Math.pow(linear, 1 / 2.2) * 255;
    }

    /** Netherrack's green, 41, came out as 45 on the LODs. */
    @Test
    void aColorComesOutOfTheAtlasAsItWentIn() {
        for (int color = 0; color < 256; color++) {
            // Near black one step of the atlas is several of the color's.
            double error = color < 12 ? 4.1 : 1;
            assertEquals(color, shown(AtlasCurve.ofByte((byte) color)), error, "color " + color);
            assertEquals(color, shown(AtlasCurve.ofLinear((float) Math.pow(color / 255.0, 2.2))), error,
                    "linear " + color);
        }
    }
}
