package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.compat.McClient;
import io.lakio.farfield.core.world.LodWorld;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

import static org.lwjgl.opengl.GL46C.glUniform1i;
import static org.lwjgl.opengl.GL46C.glUniform2f;

/** A variant of the LOD program and its uniform locations. */
final class LodShader {
    /** Texture unit of the face atlas; the game tracks units 0 to 11 and uses the low ones. */
    static final int ATLAS_UNIT = 10;
    /** Texture unit of vanilla's lightmap for the LOD shader. */
    static final int LIGHTMAP_UNIT = 11;
    /** Texture unit of the game's depth under a shader pack, outside the game's tracked units. */
    static final int GAME_DEPTH_UNIT = 12;

    /** Far under any world: no face stands just above it. Without a sky, a coast has no light to take. */
    private static final int NO_SEA = -1_000_000;

    /** The last sea told in the log, and its world. Render thread. */
    private static int toldSea = Integer.MIN_VALUE;
    private static java.lang.ref.WeakReference<LodWorld> toldWorld = new java.lang.ref.WeakReference<>(null);

    final GlProgram program;
    final int viewProj;
    final int cameraBlock;
    final int cameraFrac;
    final int depthRange;
    final int renderDistance;
    final int gridMin;
    final int gridSize;
    final int sodiumRule;
    final int sodiumGrow;
    final int hiddenMin;
    final int lightmap;
    final int fogColor;
    final int fog;
    final int fogCylinder;
    final int translucent;
    final int seaLevel;
    final int flatShade;
    final int debugLevels;
    final int ambientOcclusion;
    final int atlas;
    final int atlasSize;
    final int textureEnd;
    final int gameDepth;
    /** Linked with a shader pack's code: binds the pack's uniforms too (ADR-113). */
    final boolean pack;

    LodShader(String defines) {
        this(defines, null, null, null);
    }

    LodShader(String defines, String packVertex, String packUnit, String packName) {
        this(new GlProgram("lod.vert", "lod.frag", defines, packVertex, packUnit, packName),
                packUnit != null || packVertex != null);
    }

    LodShader(GlProgram program, boolean pack) {
        this.program = program;
        this.pack = pack;
        viewProj = program.uniform("u_viewProj");
        cameraBlock = program.uniform("u_cameraBlock");
        cameraFrac = program.uniform("u_cameraFrac");
        depthRange = program.uniform("u_depthRange");
        renderDistance = program.uniform("u_renderDistance");
        gridMin = program.uniform("u_gridMin");
        gridSize = program.uniform("u_gridSize");
        sodiumRule = program.uniform("u_sodiumRule");
        sodiumGrow = program.uniform("u_sodiumGrow");
        hiddenMin = program.uniform("u_hiddenMin");
        lightmap = program.uniform("u_lightmap");
        fogColor = program.uniform("u_fogColor");
        fog = program.uniform("u_fog");
        fogCylinder = program.uniform("u_fogCylinder");
        translucent = program.uniform("u_translucent");
        seaLevel = program.uniform("u_seaLevel");
        flatShade = program.uniform("u_flatShade");
        debugLevels = program.uniform("u_debugLevels");
        ambientOcclusion = program.uniform("u_ambientOcclusion");
        atlas = program.uniform("u_atlas");
        atlasSize = program.uniform("u_atlasSize");
        textureEnd = program.uniform("u_textureEnd");
        gameDepth = program.uniform("u_gameDepth");
    }

    /**
     * Sets the pass and the first free block above the dimension's sea, where
     * coarse water stands. The preview's tiles tell it: up to 1.21.1 a client
     * knows no other sea than 63, and a mod's generator may lay its own
     * elsewhere than it says (ADR-201).
     */
    void setWater(boolean translucentPass, Level level, LodWorld world) {
        glUniform1i(translucent, translucentPass ? 1 : 0);
        glUniform1i(seaLevel, level.dimensionType().hasSkyLight() ? seaLevel(level, world) : NO_SEA);
    }

    /** Sets the shade of the faces down and up, which the Nether's light evens out. */
    void setShade(ClientLevel level) {
        glUniform2f(flatShade, McClient.shade(level, Direction.DOWN), McClient.shade(level, Direction.UP));
    }

    private static int seaLevel(Level level, LodWorld world) {
        int said = level.getSeaLevel();
        int sea = world == null ? Integer.MIN_VALUE : world.preview().seaLevel();
        if (sea == Integer.MIN_VALUE || sea == said) {
            return said;
        }
        if (sea != toldSea || !toldWorld.refersTo(world)) {
            toldSea = sea;
            toldWorld = new java.lang.ref.WeakReference<>(world);
            Farfield.LOG.info("LOD sea of {} drawn at {}, as its preview holds it, not at the game's {} (ADR-201)",
                    level.dimension().location(), sea, said);
        }
        return sea;
    }
}
