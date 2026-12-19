package io.lakio.farfield.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import io.lakio.farfield.client.render.TerrainFog;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Vector4f;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hand-off with vanilla terrain (ADR-011), Minecraft 1.21.11 (ADR-165): once the game has
 * filled the frame's fog (the ambience's, then the render distance's), the
 * fog moves out while LODs are drawn. The rules are in {@link TerrainFog}
 * (ADR-034, ADR-033, ADR-181, ADR-184), which changes the {@link FogData}
 * itself: Sodium reads that object for its own terrain shader (ADR-170).
 * A boss bar's fog, as thick, is not created while LODs are drawn
 * ({@code BossHealthOverlayMixin}, ADR-179). Optional: without it the seam
 * keeps its fog ring.
 */
@Mixin(FogRenderer.class)
public abstract class FogRendererMixin {

    /**
     * The render distance the setup reads: while the fog moves out with the LODs, the LOD fog's end
     * (ADR-197). Every mod's change to the fog in this call reads it, at the setup's return too.
     */
    @ModifyVariable(method = "setupFog", at = @At("HEAD"), argsOnly = true, require = 0)
    private int farfield$lodFogChunks(int renderDistance, Camera camera, int gameRenderDistance,
                                      DeltaTracker deltaTracker) {
        return TerrainFog.setupChunks(camera, renderDistance, deltaTracker.getGameTimeDeltaPartialTick(false));
    }

    /** The fog's color, from the game's own render distance (ADR-197). */
    @ModifyArg(method = "setupFog", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/fog/FogRenderer;computeFogColor(Lnet/minecraft/client/Camera;FLnet/minecraft/client/multiplayer/ClientLevel;IF)Lorg/joml/Vector4f;"),
            index = 3, require = 0)
    private int farfield$colorChunks(int renderDistance) {
        return TerrainFog.colorChunks(renderDistance);
    }

    @Inject(method = "setupFog", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/fog/FogData;renderDistanceEnd:F",
            opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER), require = 0)
    private void farfield$lodFog(Camera camera, int renderDistance, DeltaTracker deltaTracker, float darkenWorldAmount,
                                 ClientLevel level, CallbackInfoReturnable<Vector4f> cir, @Local FogData data,
                                 @Local Vector4f color) {
        TerrainFog.afterEnvironment(camera, data, deltaTracker.getGameTimeDeltaPartialTick(false), color);
    }
}
