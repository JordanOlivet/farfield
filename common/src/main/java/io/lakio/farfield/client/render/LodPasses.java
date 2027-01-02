package io.lakio.farfield.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.compat.GlCompat;
import io.lakio.farfield.core.config.RenderConfig;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.RenderSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import static org.lwjgl.opengl.GL46C.*;

/**
 * Draws the frame's LOD commands: the depth pre-pass, the shaded opaque
 * pass, the plants, then the translucent faces, at the game's translucent
 * stage under a shader pack. Holds the programs, the shared index buffer
 * and the LODs' depth range. Render thread.
 */
final class LodPasses {

    /**
     * The largest far / near ratio of the LODs' depth range (ADR-140): the
     * near plane moves out past 8 blocks only for draw distances past about
     * 4 million blocks.
     */
    private static final float DEPTH_RATIO = 1 << 20;

    private final QuadBuffer quads;
    private final ResidentSections resident;
    private final SectionOcclusion occlusion;
    private final LookUploads looks;
    private final BiomeBlends blends;
    private final PreviewHandOver handOver;
    private final CompiledSections compiled;
    private final SelectionThread selectionThread;
    private final SectionSelection selection;
    private final FarCulling culling;
    private final DrawCommands commands;
    private final PackPrograms pack;
    private final LodFog fog;
    private final GpuTimers timers;
    /** One pass, discards in the shaded shader (the depth pre-pass switched off). */
    private LodShader plain;
    /** Opaque depth pre-pass: only the hand-off and cutout discards. */
    private LodShader depthOnly;
    /** Shaded passes after the pre-pass, with early depth tests. */
    private LodShader earlyZ;
    /** Opaque depth pre-pass of sections that cannot discard: no discard, so early depth tests. */
    private LodShader depthSolid;
    /**
     * The plants' pass: holes cut before any shading, the tint once per vertex.
     * Its own program, so the other passes keep a shader without that code
     * (in theirs it cost the opaque pass 126 us).
     */
    private LodShader plants;
    /** The shared index buffer of {@link DrawCommands#INDEXED_QUADS} quads. */
    private GlBuffer quadIndices;
    private int vao;
    /** The LODs' depth range of this frame, set at {@link #beginLevel} (ADR-140). */
    private float depthNear = 8f;
    private float depthFar = 2f * RenderConfig.DEFAULT_DRAW_DISTANCE;
    private final Matrix4f viewProj = new Matrix4f();
    private final float[] matrix = new float[16];
    /** The LOD depth kept for other mods, once one asked (ADR-173). */
    private final LodDepthShare depthShare = new LodDepthShare();
    /** The translucent LODs of this frame wait for the game's translucent stage (under a pack). */
    private boolean translucentPending;
    /** Their program, and whether they wait for the pack's deferred passes to have run (DH's water). */
    private LodShader translucentShader;
    private boolean translucentAfterDeferred;
    private Vec3 translucentCam;
    private long translucentOffset;
    private int translucentCount;
    /** Where the translucent LODs last drew under a pack: 0 not yet, 1 before deferred, 2 the fallback. */
    private int translucentStage;
    /** The ambient occlusion state last logged: -1 none yet, 0 off, 1 on. */
    private int loggedOcclusion = -1;

    LodPasses(QuadBuffer quads, ResidentSections resident, SectionOcclusion occlusion, LookUploads looks, BiomeBlends blends,
              PreviewHandOver handOver, CompiledSections compiled, SelectionThread selectionThread,
              SectionSelection selection, FarCulling culling, DrawCommands commands, PackPrograms pack, LodFog fog,
              GpuTimers timers) {
        this.quads = quads;
        this.resident = resident;
        this.occlusion = occlusion;
        this.looks = looks;
        this.blends = blends;
        this.handOver = handOver;
        this.compiled = compiled;
        this.selectionThread = selectionThread;
        this.selection = selection;
        this.culling = culling;
        this.commands = commands;
        this.pack = pack;
        this.fog = fog;
        this.timers = timers;
    }

    /** Builds the programs; throws when one does not build. */
    void createPrograms() {
        plain = new LodShader("");
        depthOnly = new LodShader("#define DEPTH_ONLY\n");
        earlyZ = new LodShader("#define EARLY_Z\n");
        depthSolid = new LodShader("#define DEPTH_ONLY\n#define SOLID\n");
        plants = new LodShader("#define PLANTS\n");
    }

    void createIndices() {
        vao = glCreateVertexArrays();
        int[] indices = new int[DrawCommands.INDEXED_QUADS * 6];
        for (int q = 0; q < DrawCommands.INDEXED_QUADS; q++) {
            // Corners: 0 (0, 0), 1 (1, 0), 2 (0, 1), 3 (1, 1) along the face's (U, V).
            int v = q * 4;
            int i = q * 6;
            indices[i] = v;
            indices[i + 1] = v + 1;
            indices[i + 2] = v + 3;
            indices[i + 3] = v;
            indices[i + 4] = v + 3;
            indices[i + 5] = v + 2;
        }
        quadIndices = new GlBuffer((long) indices.length * 4);
        quadIndices.upload(0, indices);
        glVertexArrayElementBuffer(vao, quadIndices.id());
    }

    /**
     * At the start of the level's frame: the shader pack's LOD state for it
     * (ADR-113), set even when no LOD draws, and the LODs' depth range.
     */
    void beginLevel(Matrix4f viewRotation, Matrix4f projection, boolean enabled) {
        translucentPending = false;
        depthShare.beginFrame();
        // The depth range follows the drawn extent (ADR-140): a fixed far plane at twice the maximum
        // (67 million blocks) against a near plane of 8 lost the packs' inverse projection in float,
        // and Photon drew black squares over the LODs at every distance.
        depthFar = (float) Math.max(1024, 2 * selection.drawnExtent());
        // The near plane at half the nearest drawn geometry (ADR-141): the LODs' depth is cleared before the
        // game's terrain draws, so nothing nearer needs it; seen from 2 million blocks up, a near plane of 64
        // left the preview's surfaces fighting over a few thousand blocks of depth (a grey cast over it).
        depthNear = (float) Math.max(Math.max(8, selection.drawnNearest() * 0.5),
                Math.min(depthFar / DEPTH_RATIO, coveredDepth(projection)));
        if (pack.link() != null && enabled) {
            try {
                // The farthest LOD geometry, not the selection's radius: square sections cross it, and
                // packs put their LOD far plane there (Photon's combined_far = 16 * vxRenderDistance), so
                // geometry past it came out as fog.
                pack.link().frame(projection, viewRotation, depthNear, depthFar, (int) Math.ceil(selection.drawnExtent()));
            } catch (RuntimeException e) {
                pack.failed(e);
            }
        }
    }

    /** At the end of the level's frame ({@link LodRenderer#endOfLevel}). */
    void endOfLevel() {
        depthShare.endOfLevel();
    }

    /**
     * The least view depth of anything the game's own terrain does not
     * cover: the LODs show from one chunk inside the game's render distance
     * (its sections give way where the game draws), and a point that far
     * away lies, at a corner of the screen, at that distance times the
     * cosine of the view's half diagonal. The ratio's near plane (64 to 67
     * blocks at the largest draw distance) cut the LODs nearer than itself:
     * with a game view of 7 chunks or less they showed holes at the bottom
     * and sides of the screen, the inside of the terrain behind them
     * (2026-11-15, found at 4 chunks). At 12 chunks this is past the
     * ratio's plane, which then stands as before.
     */
    private static float coveredDepth(Matrix4f projection) {
        int renderDistance = Minecraft.getInstance().options.getEffectiveRenderDistance();
        double tanX = 1 / Math.abs(projection.m00());
        double tanY = 1 / Math.abs(projection.m11());
        double cos = 1 / Math.sqrt(1 + tanX * tanX + tanY * tanY);
        return (float) Math.max(8, (renderDistance - 1) * 16 * cos * 0.9);
    }

    /**
     * Vanilla's lightmap texture (updated by the game renderer before the
     * level renders): binding it as the light layer stores its id in shader
     * texture slot 2, as the terrain shaders expect.
     */
    private static int lightmap(Minecraft mc) {
        return GlCompat.lightmapTexture(mc);
    }

    /** Binds a program variant and sets its uniforms for this frame ({@link #viewProj} set). */
    private void use(LodShader s, Vec3 cam, Minecraft mc, boolean translucent, LodWorld world) {
        int blockX = (int) Math.floor(cam.x);
        int blockY = (int) Math.floor(cam.y);
        int blockZ = (int) Math.floor(cam.z);
        GlStateManager._glUseProgram(s.program.id());
        if (s.pack) {
            pack.link().bind(s.program.id());
        }
        glUniformMatrix4fv(s.viewProj, false, viewProj.get(matrix));
        glUniform3i(s.cameraBlock, blockX, blockY, blockZ);
        glUniform3f(s.cameraFrac, (float) (cam.x - blockX), (float) (cam.y - blockY), (float) (cam.z - blockZ));
        glUniform2f(s.depthRange, depthNear, depthFar);
        glUniform1i(s.renderDistance, mc.options.getEffectiveRenderDistance());
        compiled.use(s, selectionThread.locked());
        handOver.use(s);
        glUniform1i(s.lightmap, LodShader.LIGHTMAP_UNIT);
        fog.use(s);
        s.setWater(translucent, mc.level, world);
        s.setShade(mc.level);
        glUniform1i(s.debugLevels, RenderSettings.debugLevels() ? 1 : 0);
        // Vanilla's Smooth Lighting option, as the game's terrain (ADR-116); the debug switch on top.
        boolean smoothLighting = mc.options.ambientOcclusion().get();
        int occlusion = smoothLighting && RenderSettings.ambientOcclusion() ? 1 : 0;
        if (occlusion != loggedOcclusion) {
            loggedOcclusion = occlusion;
            Farfield.LOG.info("LOD ambient occlusion {} (Smooth Lighting {}, debug switch {})",
                    occlusion == 1 ? "on" : "off", smoothLighting ? "on" : "off",
                    RenderSettings.ambientOcclusion() ? "on" : "off");
        }
        glUniform1i(s.ambientOcclusion, occlusion);
        looks.use(s);
        glUniform1i(s.gameDepth, LodShader.GAME_DEPTH_UNIT);
    }

    /**
     * At the game's translucent stage: under a shader pack, the translucent
     * LODs this frame's draw left.
     */
    void renderTranslucent(boolean beforeDeferred, LodWorld world) {
        // DH's water draws after the pack's deferred passes, as Iris draws Distant Horizons' (ADR-119).
        if (translucentPending && !(beforeDeferred && translucentAfterDeferred)) {
            translucentPending = false;
            if (translucentStage != (beforeDeferred ? 1 : 2)) {
                translucentStage = beforeDeferred ? 1 : 2;
                Farfield.LOG.info("Shader pack LODs: translucent LODs drawn {}", beforeDeferred
                        ? "before the pack's deferred passes" : translucentAfterDeferred
                        ? "at the game's translucent stage, after the pack's deferred passes (DH contract)"
                        : "at the game's translucent stage (Iris's hook missing)");
            }
            try {
                drawPackTranslucent(Minecraft.getInstance(), world);
            } catch (RuntimeException e) {
                pack.failed(e);
            }
        }
    }

    private void drawPackTranslucent(Minecraft mc, LodWorld world) {
        if (!pack.link().beginTranslucent()) {
            return;
        }
        int previousUnit = GlCompat.activeTexture();
        GlStateManager._activeTexture(GL_TEXTURE0 + LodShader.ATLAS_UNIT);
        GlStateManager._bindTexture(looks.atlas());
        GlStateManager._activeTexture(GL_TEXTURE0 + LodShader.LIGHTMAP_UNIT);
        GlStateManager._bindTexture(lightmap(mc));
        GlStateManager._activeTexture(previousUnit);
        org.lwjgl.opengl.GL45C.glBindTextureUnit(LodShader.GAME_DEPTH_UNIT, pack.link().gameDepthTexture());
        boolean dh = translucentShader == pack.dhTranslucent;

        GlStateManager._glBindVertexArray(vao);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, quads.id());
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 1, resident.recordsBufferId());
        looks.bind();
        occlusion.bind();
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 5, compiled.bufferId());
        blends.bind();
        handOver.bind();
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 9, pack.idsBufferId());
        glBindBuffer(GL_DRAW_INDIRECT_BUFFER, commands.bufferId());
        GlStateManager._enableDepthTest();
        GlStateManager._depthFunc(GL_LEQUAL);
        // The pack reads the nearest LOD surface, translucent ones included.
        GlStateManager._depthMask(true);
        if (dh) {
            GlStateManager._disableCull(); // as Iris draws DH's water
        } else {
            GlStateManager._enableCull();
        }
        GlStateManager._colorMask(true, true, true, true);
        boolean timed = timers.beginPackTranslucent();
        use(translucentShader, translucentCam, mc, true, world);
        glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, translucentOffset, translucentCount, 0);
        if (dh) {
            GlStateManager._enableCull();
        }
        timers.endPackTranslucent(timed);

        glBindBuffer(GL_DRAW_INDIRECT_BUFFER, 0);
        GlStateManager._glBindVertexArray(0);
        GlCompat.endRawDraw();
        GlStateManager._glUseProgram(0);
        org.lwjgl.opengl.GL45C.glBindTextureUnit(LodShader.GAME_DEPTH_UNIT, 0);
        pack.link().endTranslucent();
    }

    void draw(Vec3 cam, Matrix4f viewRotation, Matrix4f projection, Minecraft mc, LodWorld world) {
        int solidDraws = commands.count(DrawCommands.SOLID);
        int discardDraws = commands.count(DrawCommands.DISCARD);
        int translucentDraws = commands.count(DrawCommands.TRANSLUCENT);
        int plantDraws = commands.count(DrawCommands.PLANTS);
        commands.upload();

        viewProj.set(projection).mul(viewRotation);

        // Under a shader pack, its own target and program code, or nothing (ADR-113).
        int packMode;
        try {
            packMode = pack.link() == null ? ShaderPackLink.VANILLA : pack.link().begin();
        } catch (RuntimeException e) {
            pack.failed(e);
            return;
        }
        if (packMode == ShaderPackLink.NONE) {
            return;
        }
        boolean packed = packMode == ShaderPackLink.VOXY;
        boolean dh = packMode == ShaderPackLink.DH;
        if (packed && !pack.packShaders() || dh && !pack.dhShaders()) {
            pack.link().end();
            return;
        }
        if (packed || dh) {
            pack.updateIds(world);
        }

        boolean timed = timers.begin();

        int previousUnit = GlCompat.activeTexture();
        GlStateManager._activeTexture(GL_TEXTURE0 + LodShader.ATLAS_UNIT);
        GlStateManager._bindTexture(looks.atlas());
        GlStateManager._activeTexture(GL_TEXTURE0 + LodShader.LIGHTMAP_UNIT);
        GlStateManager._bindTexture(lightmap(mc));
        GlStateManager._activeTexture(previousUnit);

        GlStateManager._glBindVertexArray(vao);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, quads.id());
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 1, resident.recordsBufferId());
        looks.bind();
        occlusion.bind();
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 5, compiled.bufferId());
        blends.bind();
        handOver.bind();
        if (packed || dh) {
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 9, pack.idsBufferId());
        }
        glBindBuffer(GL_DRAW_INDIRECT_BUFFER, commands.bufferId());
        // The LODs' own depth convention, whatever the game's (26.2 reverses it, ADR-171); a pack
        // gives them a depth target of their own.
        GlCompat.beginLodDepth(!packed && !dh);
        GlStateManager._enableDepthTest();
        GlStateManager._depthFunc(GL_LEQUAL);
        GlStateManager._depthMask(true);
        GlStateManager._disableBlend();
        GlStateManager._enableCull(); // lod.vert winds every face counter-clockwise from outside

        // Depth pre-pass: the shaded passes then run the full fragment shader
        // (ambient occlusion, biome blending, textures) once per pixel instead
        // of once per overlapping face; its discards would otherwise switch
        // off the early depth test. Sections that cannot discard go first,
        // with a shader without discard, so the pre-pass keeps early tests
        // for them and the others mostly land behind depth already written.
        // Under DH's contract the pack's own vertex shader places the faces: a
        // pre-pass of ours would not match its depth to the bit (GL_EQUAL).
        boolean prepass = RenderSettings.depthPrepass() && !dh;
        LodShader shaded = dh ? pack.dhOpaque : packed ? (prepass ? pack.shaded : pack.plain) : (prepass ? earlyZ : plain);
        int opaqueDraws = solidDraws + discardDraws;
        boolean culled = culling.active();
        if (prepass && (opaqueDraws > 0 || culled)) {
            GlStateManager._colorMask(false, false, false, false);
            if (solidDraws > 0 || culled) {
                use(packed && pack.depthSolid != null ? pack.depthSolid : depthSolid, cam, mc, false, world);
                if (solidDraws > 0) {
                    glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, 0, solidDraws, 0);
                }
                culling.draw(0, commands.bufferId());
            }
            if (discardDraws > 0 || culled) {
                use(packed && pack.depthOnly != null ? pack.depthOnly : depthOnly, cam, mc, false, world);
                if (discardDraws > 0) {
                    glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, commands.offset(DrawCommands.DISCARD),
                            discardDraws, 0);
                }
                culling.draw(1, commands.bufferId());
            }
            GlStateManager._colorMask(true, true, true, true);
        }
        timers.stamp(timed, 1);
        if (opaqueDraws > 0 || culled) {
            use(shaded, cam, mc, false, world);
            if (prepass) {
                GlStateManager._depthFunc(GL_EQUAL);
                GlStateManager._depthMask(false);
            }
            if (opaqueDraws > 0) {
                glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, 0, opaqueDraws, 0);
            }
            culling.draw(0, commands.bufferId());
            culling.draw(1, commands.bufferId());
            GlStateManager._depthFunc(GL_LEQUAL);
            GlStateManager._depthMask(true);
        }
        timers.stamp(timed, 2);
        // Under DH's contract plants are left out: without their texture to cut, each would be a solid rectangle.
        if ((plantDraws > 0 || culled && RenderSettings.drawPlants()) && !dh) {
            // Plants: once, depth-tested against the opaque faces and writing their own,
            // holes cut out; the pre-pass would draw their thin quads twice.
            use(packed ? pack.plants : plants, cam, mc, false, world);
            if (plantDraws > 0) {
                glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, commands.offset(DrawCommands.PLANTS), plantDraws, 0);
            }
            culling.draw(2, commands.bufferId());
        }
        timers.stamp(timed, 3);
        // Under a shader pack, translucent LODs wait for voxy_translucent (C.1b).
        if (translucentDraws > 0 && RenderSettings.drawTranslucent() && !packed && !dh) {
            use(shaded, cam, mc, true, world);
            GlStateManager._enableBlend();
            GlStateManager._blendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager._depthMask(false);
            glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, commands.offset(DrawCommands.TRANSLUCENT), translucentDraws, 0);
            GlStateManager._depthMask(true);
            GlStateManager._blendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager._disableBlend();
        }

        timers.end(timed);
        glBindBuffer(GL_DRAW_INDIRECT_BUFFER, 0);
        GlStateManager._glBindVertexArray(0);
        GlCompat.endLodDepth();
        GlCompat.endRawDraw();
        GlStateManager._glUseProgram(0);
        if (packed || dh) {
            // The LODs drew into their own depth texture: the game's depth is untouched.
            pack.link().end();
            // Translucent LODs at the game's translucent stage: Voxy's before the pack's deferred passes, DH's after.
            translucentShader = dh ? pack.dhTranslucent : pack.translucent;
            translucentAfterDeferred = dh;
            translucentPending = translucentDraws > 0 && RenderSettings.drawTranslucent() && translucentShader != null;
            translucentCam = cam;
            translucentOffset = commands.offset(DrawCommands.TRANSLUCENT);
            translucentCount = translucentDraws;
            return;
        }
        // The LODs' depth for the mods that asked (clouds, sky), before it goes (ADR-173).
        depthShare.capture(projection, viewRotation, depthNear, depthFar, selection.geometryExtent());
        // Vanilla terrain draws next with its own depth range: start it clean.
        GlCompat.clearMainDepth();
    }
}
