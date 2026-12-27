package io.lakio.farfield.client.render;

import net.minecraft.world.level.Level;

import static org.lwjgl.opengl.GL46C.glUniform1i;

/** A variant of the LOD program and its uniform locations. */
final class LodShader {
    /** Far under any world: no face stands just above it. Without a sky, a coast has no light to take. */
    private static final int NO_SEA = -1_000_000;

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
        debugLevels = program.uniform("u_debugLevels");
        ambientOcclusion = program.uniform("u_ambientOcclusion");
        atlas = program.uniform("u_atlas");
        atlasSize = program.uniform("u_atlasSize");
        textureEnd = program.uniform("u_textureEnd");
        gameDepth = program.uniform("u_gameDepth");
    }

    /**
     * Sets the pass and the first free block above the dimension's sea, where
     * coarse water stands. Up to 1.21.1 a client knows no other sea than 63.
     */
    void setWater(boolean translucentPass, Level level) {
        glUniform1i(translucent, translucentPass ? 1 : 0);
        glUniform1i(seaLevel, level.dimensionType().hasSkyLight() ? level.getSeaLevel() : NO_SEA);
    }
}
