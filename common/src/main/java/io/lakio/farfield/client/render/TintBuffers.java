package io.lakio.farfield.client.render;

import io.lakio.farfield.core.anvil.KeyRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Registry;
import net.minecraft.world.level.biome.Biome;

import java.util.Map;
import java.util.WeakHashMap;

import static org.lwjgl.opengl.GL46C.GL_SHADER_STORAGE_BUFFER;
import static org.lwjgl.opengl.GL46C.glBindBufferBase;
import static org.lwjgl.opengl.GL46C.glUniform1i;

/**
 * The biome tints on the GPU ({@link BiomeTints}) and a seasons mod's snow
 * ({@link SeasonSnow}): their buffers, their upload when a table changes,
 * their binding for a draw, and the uniforms the shaders' biome code reads.
 * Render thread only.
 */
final class TintBuffers {

    /** The tints' binding in {@code biome_tint.glsl}. */
    private static final int TINTS_BINDING = 3;
    /** The snow's binding in {@code snow.glsl}. */
    private static final int SNOW_BINDING = 11;

    private GlBuffer tints;
    private GlBuffer snow;
    private final SeasonSnow seasonSnow = new SeasonSnow();
    /** Uniform locations per program, looked up once: {@code u_biomeBlend}, {@code u_snow}. */
    private final Map<GlProgram, int[]> locations = new WeakHashMap<>();

    /** At the renderer's setup, with its other buffers. */
    void create() {
        tints = new GlBuffer(256L * BiomeTints.KINDS * 4);
        snow = new GlBuffer(256L * 4);
    }

    /**
     * Rebuilds or reads the tints and the snow again ({@link BiomeTints#update},
     * {@link SeasonSnow#update}) and uploads what changed.
     *
     * @return true when the tints changed: the sections' blends hold the old ones
     */
    boolean update(BiomeTints biomeTints, KeyRegistry biomes, Registry<Biome> registry, Biome fallback,
                   ClientLevel level) {
        if (seasonSnow.update(biomeTints, biomes, registry, fallback, level)) {
            upload(snow, seasonSnow.table(), seasonSnow.length());
        }
        if (!biomeTints.update(biomes, registry, fallback)) {
            return false;
        }
        upload(tints, biomeTints.table(), biomeTints.length());
        return true;
    }

    private static void upload(GlBuffer buffer, int[] table, int length) {
        long needed = (long) length * 4;
        if (needed > buffer.size()) {
            buffer.grow(Math.max(needed, buffer.size() * 2), 0);
        }
        buffer.upload(0, java.util.Arrays.copyOf(table, length));
    }

    /** Sets the biome uniforms of a program in use. */
    void use(GlProgram program) {
        int[] at = locations.computeIfAbsent(program,
                p -> new int[] {p.uniform("u_biomeBlend"), p.uniform("u_snow")});
        // Vanilla's Biome Blend option (0 off, else the radius in blocks), as the game's terrain.
        glUniform1i(at[0], Minecraft.getInstance().options.biomeBlendRadius().get());
        if (seasonSnow.on()) { // without a seasons mod u_snow keeps its 0: the shader reads nothing
            glUniform1i(at[1], 1);
        }
    }

    /** Binds the buffers for a draw. */
    void bind() {
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, TINTS_BINDING, tints.id());
        if (seasonSnow.on()) {
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, SNOW_BINDING, snow.id());
        }
    }
}
