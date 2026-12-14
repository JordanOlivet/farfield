package io.lakio.farfield.client.render;

import io.lakio.farfield.core.anvil.KeyRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Registry;
import net.minecraft.world.level.biome.Biome;

import java.util.Map;
import java.util.WeakHashMap;

import static org.lwjgl.opengl.GL46C.GL_SHADER_STORAGE_BUFFER;
import static org.lwjgl.opengl.GL46C.glBindBufferBase;
import static org.lwjgl.opengl.GL46C.glUniform1i;

/**
 * The biome tints on the GPU ({@link BiomeTints}): their buffer, its upload
 * when the table changes, its binding for a draw, and the uniforms the
 * shaders' biome code reads. Render thread only.
 */
final class TintBuffers {

    /** The tints' binding in {@code biome_tint.glsl}. */
    private static final int TINTS_BINDING = 3;

    private GlBuffer tints;
    /** Uniform locations per program, looked up once: {@code u_biomeBlend}. */
    private final Map<GlProgram, int[]> locations = new WeakHashMap<>();

    /** At the renderer's setup, with its other buffers. */
    void create() {
        tints = new GlBuffer(256L * BiomeTints.KINDS * 4);
    }

    /**
     * Rebuilds or reads the tints again ({@link BiomeTints#update}) and uploads
     * them when they changed.
     *
     * @return true when they changed: the sections' blends hold the old ones
     */
    boolean update(BiomeTints biomeTints, KeyRegistry biomes, Registry<Biome> registry, Biome fallback) {
        if (!biomeTints.update(biomes, registry, fallback)) {
            return false;
        }
        long needed = (long) biomeTints.length() * 4;
        if (needed > tints.size()) {
            tints.grow(Math.max(needed, tints.size() * 2), 0);
        }
        tints.upload(0, java.util.Arrays.copyOf(biomeTints.table(), biomeTints.length()));
        return true;
    }

    /** Sets the biome uniforms of a program in use. */
    void use(GlProgram program) {
        int[] at = locations.computeIfAbsent(program, p -> new int[] {p.uniform("u_biomeBlend")});
        // Vanilla's Biome Blend option (0 off, else the radius in blocks), as the game's terrain.
        glUniform1i(at[0], Minecraft.getInstance().options.biomeBlendRadius().get());
    }

    /** Binds the buffers for a draw. */
    void bind() {
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, TINTS_BINDING, tints.id());
    }
}
