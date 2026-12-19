package io.lakio.farfield.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import io.lakio.farfield.client.render.TerrainFog;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hand-off with vanilla terrain (ADR-011), Minecraft 26.1 as 1.21.11 (ADR-165, ADR-171): once the game has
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
            target = "Lnet/minecraft/client/renderer/fog/FogRenderer;computeFogColor(Lnet/minecraft/client/Camera;FLnet/minecraft/client/multiplayer/ClientLevel;IFLorg/joml/Vector4f;)V"),
            index = 3, require = 0)
    private int farfield$colorChunks(int renderDistance) {
        return TerrainFog.colorChunks(renderDistance);
    }

    @Inject(method = "setupFog", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/fog/FogData;renderDistanceEnd:F",
            opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER), require = 0)
    private void farfield$lodFog(Camera camera, int renderDistance, DeltaTracker deltaTracker, float darkenWorldAmount,
                                 ClientLevel level, CallbackInfoReturnable<FogData> cir, @Local FogData data) {
        // Since 26.1 the fog's color is part of its data (ADR-171).
        TerrainFog.afterEnvironment(camera, data, deltaTracker.getGameTimeDeltaPartialTick(false), data.color);
    }

    /**
     * A mod that writes its fog once the game has filled the data, after the hook above (ADR-192). Its order
     * puts it after a hook at the return that asked to run before the others (Fog's, 900), and before the
     * hooks of the default order: Sodium copies the fog there for its terrain shader, and between hooks of
     * one order the mods' load order decides, which another mod (Iris) changes.
     */
    @Inject(method = "setupFog", at = @At("RETURN"), order = 950, require = 0)
    private void farfield$fogAfterMods(Camera camera, int renderDistance, DeltaTracker deltaTracker,
                                       float darkenWorldAmount, ClientLevel level,
                                       CallbackInfoReturnable<FogData> cir) {
        TerrainFog.afterSetupReturn(cir.getReturnValue());
    }

    /**
     * A mod that writes its fog at the setup's return in the default order, after the hooks above: it read
     * the distance the setup was given (ADR-197), and the LODs take its fog.
     */
    @Inject(method = "setupFog", at = @At("RETURN"), order = 1100, require = 0)
    private void farfield$fogAfterDefaultOrder(Camera camera, int renderDistance, DeltaTracker deltaTracker,
                                               float darkenWorldAmount, ClientLevel level,
                                               CallbackInfoReturnable<FogData> cir) {
        TerrainFog.afterModsReturn(cir.getReturnValue());
    }
}
