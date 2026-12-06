package io.lakio.farfield.client.sodium;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.render.SodiumSectionGrow;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.OptionalInt;

/**
 * Reads the grow of Sodium's render distance test from the bytecode of the
 * Sodium the game loaded (ADR-189), so the hand-off follows whatever version
 * is installed. Sodium's test cannot be called instead: Sodium 0.9 writes it
 * inline in its section graph walk.
 */
public final class SodiumDistanceRule {

    /** Sodium 0.6 on; Embeddium 1.0; Sodium 0.5 and Embeddium 0.3, in the old package. */
    private static final String[] CULLERS = {
            "net/caffeinemc/mods/sodium/client/render/chunk/occlusion/OcclusionCuller.class",
            "org/embeddedt/embeddium/impl/render/chunk/occlusion/OcclusionCuller.class",
            "me/jellysquid/mods/sodium/client/render/chunk/occlusion/OcclusionCuller.class",
    };

    private SodiumDistanceRule() {
    }

    /**
     * The blocks Sodium grows a section by in its distance test, or {@code
     * fallback}, with a warning, when its occlusion culler cannot be read.
     */
    public static int sectionGrow(int fallback) {
        ClassLoader loader = SodiumDistanceRule.class.getClassLoader();
        for (String path : CULLERS) {
            int[] bounds;
            try (InputStream in = loader.getResourceAsStream(path)) {
                if (in == null) {
                    continue;
                }
                bounds = SodiumSectionGrow.upperBounds(in.readAllBytes());
            } catch (IOException | RuntimeException | LinkageError e) {
                // A failed read, a class file ASM does not know (ASM 9.7 stops at Java 23), or no ASM.
                Farfield.LOG.warn("Sodium's distance test not read from {}: sections taken as grown by {} block",
                        path, fallback, e);
                return fallback;
            }
            OptionalInt grow = SodiumSectionGrow.fromUpperBounds(bounds);
            if (grow.isEmpty()) {
                Farfield.LOG.warn("Sodium's distance test not recognized in {} (upper bounds {}): sections taken as grown by {} block",
                        path, Arrays.toString(bounds), fallback);
                return fallback;
            }
            Farfield.LOG.info("Sodium's distance test read from {}: sections grown by {} block ({} calls)",
                    path, grow.getAsInt(), bounds.length);
            return grow.getAsInt();
        }
        Farfield.LOG.warn("Sodium's distance test not found ({}): sections taken as grown by {} block",
                Arrays.toString(CULLERS), fallback);
        return fallback;
    }
}
