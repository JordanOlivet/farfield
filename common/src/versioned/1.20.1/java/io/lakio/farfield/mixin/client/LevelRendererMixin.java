package io.lakio.farfield.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.lakio.farfield.client.render.FrameProbe;
import io.lakio.farfield.client.render.LodRenderer;
import io.lakio.farfield.client.render.TerrainFog;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the LODs after the sky and before the first terrain layer, and
 * marks the end of the level for the frame probe (ADR-099).
 * Minecraft 1.20.1: {@code renderLevel} takes the pose stack (the camera's
 * rotation, which 1.20.5 on passes as the frustum matrix) and the partial
 * tick, and draws the terrain layers through {@code renderChunkLayer}.
 * Optional, so a mod that rewrites {@code renderLevel} cannot crash the game:
 * without it the "LOD renderer ready" line never appears.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {

    @Inject(method = "renderLevel",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;renderChunkLayer(Lnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack;DDDLorg/joml/Matrix4f;)V",
                    ordinal = 0),
            require = 0)
    private void farfield$renderLods(PoseStack poseStack, float partialTick, long finishNanoTime,
                                     boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer,
                                     LightTexture lightTexture, Matrix4f projectionMatrix, CallbackInfo ci) {
        LodRenderer.render(camera, poseStack.last().pose(), projectionMatrix);
    }

    /**
     * The fog hand-off (ADR-183): once the game's call to its terrain fog setup has returned, so after
     * every mod's change to that fog, a mod that cancels the setup included. Another mod's fog is asked about
     * through the same call (ADR-196). See {@link TerrainFog}.
     * The same method sets the sky's fog up first: only the terrain's is handed off.
     */
    @WrapOperation(method = "renderLevel",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/FogRenderer;setupFog(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/FogRenderer$FogMode;FZF)V"),
            require = 0)
    private void farfield$terrainFog(Camera camera, FogRenderer.FogMode fogMode, float farPlaneDistance,
                                     boolean shouldCreateFog, float partialTick, Operation<Void> original) {
        original.call(camera, fogMode, farPlaneDistance, shouldCreateFog, partialTick);
        if (fogMode == FogRenderer.FogMode.FOG_TERRAIN) {
            float asked = TerrainFog.afterSetup(camera, farPlaneDistance, shouldCreateFog);
            if (asked > 0) {
                // Another mod's fog (ADR-196): the setup at the LOD fog distance, then at the far plane again.
                original.call(camera, fogMode, asked, shouldCreateFog, partialTick);
                TerrainFog.answered();
                original.call(camera, fogMode, farPlaneDistance, shouldCreateFog, partialTick);
                TerrainFog.afterAnswer(camera, farPlaneDistance, shouldCreateFog);
            }
        }
    }

    /** The shader pack's LOD depth and matrices for this frame (ADR-113), before any pass reads them. */
    @Inject(method = "renderLevel", at = @At("HEAD"), require = 0)
    private void farfield$beginLevel(PoseStack poseStack, float partialTick, long finishNanoTime,
                                     boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer,
                                     LightTexture lightTexture, Matrix4f projectionMatrix, CallbackInfo ci) {
        LodRenderer.beginLevel(poseStack.last().pose(), projectionMatrix);
    }

    /**
     * The translucent LODs under a shader pack (ADR-113), a fallback: Iris's
     * {@code beginTranslucents} draws them first, before the pack's deferred
     * passes ({@code IrisRenderingPipelineMixin}); this runs only when that
     * mixin did not apply. One of the two calls runs per frame (Fabulous or not).
     */
    @Inject(method = "renderLevel",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/RenderType;translucent()Lnet/minecraft/client/renderer/RenderType;"),
            require = 0)
    private void farfield$renderTranslucentLods(PoseStack poseStack, float partialTick, long finishNanoTime,
                                                boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer,
                                                LightTexture lightTexture, Matrix4f projectionMatrix, CallbackInfo ci) {
        LodRenderer.renderTranslucent(false);
    }

    /** The terrain renderer drops every section: the compiled grid tests each column whole again. */
    @Inject(method = "allChanged", at = @At("HEAD"), require = 0)
    private void farfield$terrainReloaded(CallbackInfo ci) {
        LodRenderer.terrainReloaded();
    }

    @Inject(method = "setLevel", at = @At("HEAD"), require = 0)
    private void farfield$levelChanged(net.minecraft.client.multiplayer.ClientLevel level, CallbackInfo ci) {
        LodRenderer.terrainReloaded();
    }

    @Inject(method = "renderLevel", at = @At("RETURN"), require = 0)
    private void farfield$endOfLevel(PoseStack poseStack, float partialTick, long finishNanoTime,
                                     boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer,
                                     LightTexture lightTexture, Matrix4f projectionMatrix, CallbackInfo ci) {
        LodRenderer.endOfLevel();
        FrameProbe.endOfLevel();
    }
}
