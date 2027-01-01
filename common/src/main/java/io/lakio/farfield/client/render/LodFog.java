package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.compat.GameFog;
import io.lakio.farfield.core.config.RenderConfig;
import io.lakio.farfield.lod.RenderSettings;

import static org.lwjgl.opengl.GL46C.*;

/**
 * The LODs' fog and the draw distance that goes with it: nothing is drawn
 * past the fog. The game's own terrain fog is set by {@link TerrainFog},
 * which tells here what it did (ADR-033, ADR-034). Render thread.
 */
final class LodFog {

    private final SectionSource source;
    private final PackPrograms pack;
    private boolean pushedFog;
    private boolean followVanillaFog;
    private boolean thickFogDimension;
    private boolean bossFogLeftOut;

    LodFog(SectionSource source, PackPrograms pack) {
        this.source = source;
        this.pack = pack;
    }

    /** What the fog mixin did this frame ({@link LodRenderer#setFogState}). */
    void set(boolean pushed, boolean followVanilla, boolean thickDimension) {
        pushedFog = pushed;
        followVanillaFog = followVanilla;
        thickFogDimension = thickDimension;
        var level = net.minecraft.client.Minecraft.getInstance().level;
        RenderSettings.setThickFog(level == null ? null : level.dimension(), thickDimension);
    }

    /**
     * Logs when the boss fog starts to be left out ({@link LodRenderer#leavesOutBossFog}).
     *
     * @param leftOut whether it is this time, returned as it is
     */
    boolean leavesOutBossFog(boolean leftOut) {
        if (leftOut != bossFogLeftOut) {
            bossFogLeftOut = leftOut;
            if (leftOut) {
                Farfield.LOG.info("Boss fog left out while the LODs are drawn (ADR-179)");
            }
        }
        return leftOut;
    }

    /**
     * How far sections are selected: nothing is drawn or kept beyond the
     * fog, which hides it anyway (water and lava fog excepted: they come and
     * go, and would evict every mesh).
     */
    double selectionDistance() {
        int distance = thickFogDimension ? RenderSettings.thickFogDistance() : RenderSettings.drawDistance();
        if (distance == RenderConfig.FOG_OFF) {
            return RenderConfig.DEFAULT_DRAW_DISTANCE; // no fog: the 4,096 blocks of before E.3b
        }
        if (distance == RenderConfig.FOG_VANILLA) {
            return 0; // the game's thick fog is opaque within its render distance
        }
        return Math.min(ViewFrustum.MAX_DISTANCE, pack.capped(distance));
    }

    /** Sets the fog's uniforms for this frame. */
    void use(LodShader s) {
        float[] fogColor = GameFog.color();
        glUniform4f(s.fogColor, fogColor[0], fogColor[1], fogColor[2], 1f);
        if (pushedFog || followVanillaFog) {
            // The game's terrain fog, set up just before the LODs draw (moved out by
            // the fog mixin, or kept); its shape only when kept, as the LOD fog was a sphere.
            glUniform2f(s.fog, GameFog.start(), GameFog.end());
            glUniform1i(s.fogCylinder, followVanillaFog && GameFog.cylinder() ? 1 : 0);
        } else {
            // The fog mixin did not run or left a mod's fog alone: the LODs' own far fog.
            // None when the player hid it (ADR-140): far past anything drawn.
            int shown = thickFogDimension ? RenderSettings.thickFogDistance() : RenderSettings.fogDistance();
            float end = shown == RenderConfig.FOG_OFF ? 1e30f
                    : (float) source.reach(Math.max(RenderConfig.MIN_FOG_DISTANCE, selectionDistance()));
            glUniform2f(s.fog, end * 0.6f, end);
            glUniform1i(s.fogCylinder, 0);
        }
    }
}
