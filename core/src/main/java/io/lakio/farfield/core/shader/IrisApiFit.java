package io.lakio.farfield.core.shader;

import java.util.function.Predicate;

/**
 * Whether the installed Iris has the API Farfield's shader pack hooks are
 * compiled against (ADR-113). Iris 1.12 rewrote its sampler and uniform API:
 * applied there, the hooks would call methods that no longer exist and crash
 * the game at the first frame with a shader pack. Found by a class as a
 * resource, so the check works in a mixin config plugin, before any Iris
 * class loads.
 */
public final class IrisApiFit {

    /** A class of the Iris API Farfield is compiled against, gone from Iris 1.12. */
    static final String MARKER = "net/irisshaders/iris/gl/uniform/LocationalUniformHolder.class";

    private IrisApiFit() {
    }

    /**
     * The marker class when the installed Iris lacks it.
     *
     * @param present whether a class file exists, by its resource path
     * @return the missing resource path, or null when this Iris fits
     */
    public static String missing(Predicate<String> present) {
        return present.test(MARKER) ? null : MARKER;
    }
}
