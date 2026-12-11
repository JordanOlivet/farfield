package io.lakio.farfield.core.shader;

import java.util.List;
import java.util.function.Predicate;

/**
 * Whether the installed Iris has the API Farfield's shader pack hooks are
 * compiled against (ADR-113). Iris 1.12 rewrote its sampler and uniform API:
 * the hooks, applied there, call methods that no longer exist, and the game
 * crashed at the first frame with a shader pack. Found by classes as
 * resources, so the check works in a mixin config plugin, before any Iris
 * class loads.
 */
public final class IrisApiFit {

    /** Classes of the Iris API Farfield is compiled against, gone from Iris 1.12. */
    static final List<String> MARKERS = List.of(
            "net/irisshaders/iris/gl/uniform/LocationalUniformHolder.class");

    private IrisApiFit() {
    }

    /**
     * The first marker class the installed Iris lacks.
     *
     * @param present whether a class file exists, by its resource path
     * @return the missing resource path, or null when this Iris fits
     */
    public static String missing(Predicate<String> present) {
        for (String marker : MARKERS) {
            if (!present.test(marker)) {
                return marker;
            }
        }
        return null;
    }
}
