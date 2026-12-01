package io.lakio.farfield.client.render;

//? if <1.21.11 {
import com.mojang.blaze3d.systems.RenderSystem;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.config.RenderConfig;
import io.lakio.farfield.lod.RenderSettings;
import net.minecraft.client.Camera;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
//?}

/**
 * Hand-off with vanilla terrain (ADR-011), Minecraft 1.20.1 and 1.21.1: while
 * LODs are drawn, the normal terrain fog (which fades near terrain into the
 * sky just before the LODs start, leaving a ring) moves out to the player's
 * fog distance (ADR-034). Thick dimension fog (the Nether) moves out to its
 * own distance, unless set to vanilla; then, and in water, lava or powder
 * snow, the LODs take the game's fog (ADR-033). A boss bar's fog, which the
 * game sets up as thick fog, is not created while LODs are drawn
 * ({@code BossHealthOverlayMixin}, ADR-179). Blindness and darkness are left
 * alone. Vanilla's normal branch ends the fog exactly at the far plane, its
 * thick branch at {@code min(far, 192) / 2}.
 *
 * <p>It runs once the game's call to its fog setup has returned
 * ({@code LevelRendererMixin}, ADR-183), so after every mod's change to that
 * fog: one made at the end of the setup (ADR-181), and one that sets a fog
 * of its own at its start and cancels the rest, which a hook inside the
 * setup never saw. A mod's fog that still ends in the last tenth before the
 * far plane hides the edge of the game's terrain, as the game's does, and
 * moves out the same way; one that ends closer is a thicker air the mod wants
 * (a storm, a swamp), and the LODs take it as it is.
 *
 * <p>1.21.11 and later change the fog's data inside the game's setup
 * ({@code FogRendererMixin} there).
 */
public final class TerrainFog {

    private TerrainFog() {
    }

    //? if <1.21.11 {
    /** A mod's fog ending at least this far, as a share of the far plane, is the edge's fog. */
    private static final float EDGE_FOG = 0.9F;

    private static final int MOVED_OUT = 1;
    private static final int MOD_THICK = 2;
    private static final int THICK_KEPT = 4;
    private static final int FLUID = 8;
    private static final int LEFT_ALONE = 16;
    /** The outcomes already logged: each one once a session, with the fog it met. */
    private static int logged;

    /**
     * @param farPlaneDistance the distance the game gave its terrain fog setup
     * @param shouldCreateFog  the game asked for thick fog (the dimension's, a boss bar's)
     */
    public static void afterSetup(Camera camera, float farPlaneDistance, boolean shouldCreateFog) {
        float start = RenderSystem.getShaderFogStart();
        float end = RenderSystem.getShaderFogEnd();
        boolean fluid = camera.getFluidInCamera() != FogType.NONE;
        boolean thick = !fluid && shouldCreateFog
                && start == farPlaneDistance * 0.05F
                && end == Math.min(farPlaneDistance, 192.0F) * 0.5F;
        boolean effect = camera.getEntity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS));
        // The game's own normal fog, or a mod's: by the edge of the terrain, or closer (its own thick air).
        boolean open = !fluid && !shouldCreateFog && !effect;
        boolean normal = open && end >= farPlaneDistance * EDGE_FOG && end <= farPlaneDistance;
        boolean modThick = open && end < farPlaneDistance * EDGE_FOG;
        int distance = shouldCreateFog ? RenderSettings.thickFogDistance() : RenderSettings.fogDistance();
        boolean pushOut = (normal || (thick && distance != RenderConfig.FOG_VANILLA))
                && LodRenderer.drawsBeyondVanilla();
        if (pushOut) {
            LodRenderer.pushFog(distance, farPlaneDistance, normal);
            RenderSystem.setShaderFogStart(LodRenderer.pushedFogStart());
            RenderSystem.setShaderFogEnd(LodRenderer.pushedFogEnd());
        }
        LodRenderer.setFogState(pushOut, fluid || modThick || (thick && !pushOut), shouldCreateFog);
        int outcome = pushOut ? MOVED_OUT : modThick ? MOD_THICK : thick ? THICK_KEPT : fluid ? FLUID : LEFT_ALONE;
        if ((logged & outcome) == 0 && LodRenderer.drawsBeyondVanilla()) {
            logged |= outcome;
            Farfield.LOG.info("Terrain fog {}: the game's fog was {} to {} blocks, its far plane {} blocks{}",
                    pushOut ? "moved out to the LOD fog distance"
                            : modThick ? "kept, thicker than the game's own, and taken by the LODs"
                            : thick ? "kept, the dimension's thick fog, and taken by the LODs"
                            : fluid ? "kept in a fluid and taken by the LODs"
                            : "left alone",
                    start, end, farPlaneDistance,
                    shouldCreateFog ? ", thick fog asked" : effect ? ", blindness or darkness" : "");
        }
    }
    //?}
}
