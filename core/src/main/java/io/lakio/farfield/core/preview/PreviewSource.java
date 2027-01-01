package io.lakio.farfield.core.preview;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * What the tiles of a preview folder were built from (ADR-199), in a file
 * beside them. Tiles of another source show another terrain, so they are
 * dropped and built again; the tile format stays, so the worlds whose source
 * did not change keep theirs.
 */
public final class PreviewSource {

    /** The noise router: no file, as in every folder made before sources were recorded. */
    public static final String NOISE = "noise";
    /** The noise router of a dimension under a ceiling, whose tiles hold its caves (ADR-204). */
    public static final String CAVES = "caves";
    /** No preview is built: the generator does not tell its ground, or too slowly. */
    static final String NONE = "none";
    static final String FILE = "terrain-source.txt";

    private static final String SEA = " sea ";

    private PreviewSource() {
    }

    /**
     * The source of tiles a generator told itself, with its sea when it is
     * not at the level the generator says (ADR-201): the tiles built at that
     * level are of another source, those of every other generator stay.
     */
    public static String name(String generator, int saidSea, int sea) {
        return sea == saidSea ? generator : generator + SEA + sea;
    }

    /** Drops the store's tiles when they were built from another source, and records this one; returns whether the source changed. */
    public static boolean use(PreviewStore store, String source) throws IOException {
        if (recorded(store).equals(source)) {
            return false;
        }
        Path file = store.dir().resolve(FILE);
        // The tiles first: stopped in between, the next start drops the rest.
        store.clear();
        if (source.equals(NOISE)) {
            Files.deleteIfExists(file);
        } else {
            Files.writeString(file, source + "\n", StandardCharsets.UTF_8);
        }
        return true;
    }

    /**
     * Drops the tiles of a dimension that gets no preview, but for those its
     * generator {@code own} told itself, whatever its sea: the refusal may
     * be a slow start's, and they show its terrain. Returns whether the
     * source changed.
     */
    public static boolean refuse(PreviewStore store, String own) throws IOException {
        String recorded = recorded(store);
        return !recorded.equals(own) && !recorded.startsWith(own + SEA) && use(store, NONE);
    }

    private static String recorded(PreviewStore store) throws IOException {
        Path file = store.dir().resolve(FILE);
        return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8).strip() : NOISE;
    }
}
