package io.lakio.farfield.api;

/**
 * Entry point of the Farfield API.
 *
 * <p>Public since API version 1: {@link io.lakio.farfield.api.client.FarfieldClientApi}
 * shares the far terrain's depth with other mods (ADR-173), and since
 * Farfield 1.3.0 writes it into the game's depth buffer for them (ADR-181,
 * an addition: the version below did not move), and since Farfield 1.4.0
 * takes a seasons mod's snow for the LODs (ADR-195, an addition too). The
 * {@code io.lakio.farfield.api.internal} package is not API.
 */
public final class FarfieldApi {

    /** Bumped on every incompatible change to this module. */
    public static final int API_VERSION = 1;

    private FarfieldApi() {
    }
}
