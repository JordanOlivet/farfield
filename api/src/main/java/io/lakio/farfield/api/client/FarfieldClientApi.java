package io.lakio.farfield.api.client;

import io.lakio.farfield.api.internal.ClientApiState;

/**
 * Farfield's client API: the far terrain Farfield draws, for other mods.
 *
 * <p>Call it only when Farfield is loaded (its mod id is {@code farfield}),
 * on the render thread. Compile against Farfield's jar without bundling it.
 *
 * <pre>{@code
 * // once, at client setup
 * FarfieldClientApi.requestLodDepth("mymod");
 * // each frame, after the level's terrain
 * LodFrame lods = FarfieldClientApi.lodFrame();
 * if (lods.active()) {
 *     lods.inverseViewProjection(matrix);
 *     // bind lods.depthTexture(), upload matrix, reach lods.viewDistance()
 * }
 * }</pre>
 */
public final class FarfieldClientApi {

    private FarfieldClientApi() {
    }

    /**
     * Asks Farfield to keep its LOD depth for this mod each frame. Farfield
     * shares its depth only once a mod asked (a copy of a screen-sized
     * texture per frame), and logs the mods that did.
     *
     * @param modId the asking mod's id, for the log
     */
    public static void requestLodDepth(String modId) {
        ClientApiState.request(modId);
    }

    /**
     * Asks Farfield to write its LOD depth into the game's own depth buffer
     * once the level is drawn, for a mod whose effect reads that buffer after
     * the level (haze, light shafts, ambient occlusion): where the game drew
     * nothing, the LODs then read as land in the game's own depth range,
     * instead of sky. Nothing else to do on the mod's side. Farfield does it
     * only once a mod asked (a screen-sized copy and pass per frame), and
     * logs the mods that did. Since Farfield 1.3.0.
     *
     * <p>The game's far plane stays where it is: LODs beyond it are written
     * just before it, so they read as land at about the far plane's
     * distance. A mod that needs their true distance reads {@link
     * #lodFrame()} instead.
     *
     * @param modId the asking mod's id, for the log
     */
    public static void requestGameDepth(String modId) {
        ClientApiState.requestGameDepth(modId);
    }

    /**
     * Gives Farfield a seasons mod's snow, so the LODs whiten as the game's
     * terrain does. Without a provider, Farfield guesses it from the game's
     * precipitation while a mod's seasonal colors are seen; a provider
     * replaces that guess at once. The last call wins. Since Farfield 1.4.0.
     *
     * @param modId    the providing mod's id, for the log
     * @param provider asked on the render thread, once a second per biome; not null
     */
    public static void provideSnow(String modId, SnowProvider provider) {
        ClientApiState.provideSnow(modId, provider);
    }

    /** This frame's LODs; never null, inactive when there is nothing to read. */
    public static LodFrame lodFrame() {
        return ClientApiState.frame();
    }
}
