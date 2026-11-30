package io.lakio.farfield.mixin.client;

import com.mojang.blaze3d.systems.RenderSystem;
import io.lakio.farfield.client.render.LodRenderer;
import io.lakio.farfield.core.config.RenderConfig;
import io.lakio.farfield.lod.RenderSettings;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hand-off with vanilla terrain (ADR-011): while LODs are drawn, the normal
 * terrain fog (which fades near terrain into the sky just before the LODs
 * start, leaving a ring) moves out to the player's fog distance (ADR-034).
 * Thick dimension fog (the Nether) moves out to its own distance, unless
 * set to vanilla; then, and in water, lava or powder snow, the LODs take
 * the game's fog (ADR-033). A boss bar's fog, which the game sets up as
 * thick fog, is not created while LODs are drawn
 * ({@code BossHealthOverlayMixin}, ADR-179).
 * Blindness and darkness are left alone. Vanilla's normal branch ends the fog
 * exactly at the far plane, its thick branch at {@code min(far, 192) / 2}.
 *
 * <p>It runs after the other mods' changes to the fog (its priority, ADR-181):
 * run before them, its fog was overwritten and the LODs took a fog that ends
 * at the edge of the game's terrain. A mod's fog that still ends in the last
 * tenth before the far plane hides that edge, as the game's does, and moves
 * out the same way; one that ends closer is a thicker air the mod wants (a
 * storm, a swamp), and the LODs take it as it is. Optional: without it the
 * seam keeps its fog ring.
 */
@Mixin(value = FogRenderer.class, priority = 1500)
public abstract class FogRendererMixin {

    /** A mod's fog ending at least this far, as a share of the far plane, is the edge's fog. */
    private static final float EDGE_FOG = 0.9F;

    @Inject(method = "setupFog", at = @At("TAIL"), require = 0)
    private static void farfield$lodFog(Camera camera, FogRenderer.FogMode fogMode, float farPlaneDistance,
                                        boolean shouldCreateFog, float partialTick, CallbackInfo ci) {
        if (fogMode != FogRenderer.FogMode.FOG_TERRAIN) {
            return;
        }
        boolean fluid = camera.getFluidInCamera() != FogType.NONE;
        boolean thick = !fluid && shouldCreateFog
                && RenderSystem.getShaderFogStart() == farPlaneDistance * 0.05F
                && RenderSystem.getShaderFogEnd() == Math.min(farPlaneDistance, 192.0F) * 0.5F;
        float end = RenderSystem.getShaderFogEnd();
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
    }
}
