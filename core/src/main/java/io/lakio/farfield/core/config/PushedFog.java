package io.lakio.farfield.core.config;

/**
 * The game's terrain fog moved out to the LOD fog distance (ADR-034): opaque
 * at the distance, never closer than the game's far plane, from 60 % of it.
 * Two numbers rather than a record: the renderer asks every frame.
 */
public final class PushedFog {

    private PushedFog() {
    }

    /**
     * Where the fog turns opaque, in blocks: at the distance, or nearer where
     * the world lets the view {@code reach} no farther (ADR-191: a world that
     * wraps around stops at half its loop, by whole sections, and the fog hides
     * that edge); never closer than the far plane.
     */
    public static float end(int distance, double reach, float farPlane) {
        return Math.max((float) Math.min(distance, reach), farPlane);
    }

    /**
     * Where the fog starts, in blocks: 60 % of its end; for the game's normal
     * fog never before vanilla's own fog start, so near terrain stays as clear
     * as without LODs.
     */
    public static float start(float end, float farPlane, boolean normal) {
        float start = end * 0.6f;
        if (normal) {
            start = Math.max(start, farPlane - Math.min(Math.max(farPlane / 10f, 4f), 64f));
        }
        return Math.min(start, end);
    }
}
