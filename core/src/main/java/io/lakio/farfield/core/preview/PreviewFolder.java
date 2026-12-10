package io.lakio.farfield.core.preview;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The folder of a {@link PreviewStore} as a whole. A world that wraps around
 * has no preview (ADR-191): tiles built before Farfield knew it wraps, from
 * the plain noise, show terrain the world never has, so its store drops them
 * at open.
 */
public final class PreviewFolder {

    private PreviewFolder() {
    }

    /** Deletes the folder and everything in it; answers the number of files deleted, 0 when it is absent. */
    public static int delete(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return 0;
        }
        List<Path> paths;
        try (Stream<Path> walk = Files.walk(dir)) {
            paths = walk.sorted(Comparator.reverseOrder()).collect(Collectors.toList());
        }
        int files = 0;
        for (Path p : paths) {
            if (Files.isRegularFile(p)) {
                files++;
            }
            Files.delete(p);
        }
        return files;
    }
}
