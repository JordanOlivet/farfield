package io.lakio.farfield.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.compat.GlCompat;
import io.lakio.farfield.core.render.LodDepthMath;
import io.lakio.farfield.lod.RenderSettings;

import static org.lwjgl.opengl.GL46C.*;

/**
 * The LODs' depth written back into the game's depth buffer at the end of
 * the level (ADR-181), in the game's own depth range, where the game drew
 * nothing nearer: a mod's pass that reads the game's depth after the level
 * then sees land where the LODs are, not sky. The game's far plane does not
 * move, so the LODs beyond it are written just before it.
 */
final class LodDepthStamp {

    /**
     * How far from "nothing drawn" (the far plane's value) the farthest
     * depth written stays: a few steps of a 24-bit depth buffer.
     */
    private static final float FAR_MARGIN = 3e-7f;
    /** Frames a timestamp pair waits for its result before its slot is used again. */
    private static final int TIMER_SLOTS = 4;

    private final float[] row = new float[4];
    private final int[] timerQueries = new int[TIMER_SLOTS * 2];
    private final boolean[] timerPending = new boolean[TIMER_SLOTS];

    private GlProgram program;
    private int vao;
    private int uLodDepth;
    private int uLodRange;
    private int uGameDepthRow;
    private int uReversed;
    private int uFarthest;
    private boolean failed;
    private int timerSlot;
    private long gpuNanos;
    private long cpuNanos;
    private int timedFrames;
    private int frames;
    private long lastReport;

    /**
     * @param lodDepth   the LODs' depth of this frame, a texture the size of the main target
     * @param projection the game's projection of this frame, column-major
     * @param view       its view rotation
     * @param near       the LODs' own near plane
     * @param far        and far plane
     * @return whether the depth was written
     */
    boolean draw(int lodDepth, float[] projection, float[] view, float near, float far) {
        if (failed || !LodDepthMath.gameDepthRow(projection, view, row)) {
            return false;
        }
        if (program == null && !build()) {
            return false;
        }
        long start = System.nanoTime();
        boolean timed = RenderSettings.performanceLogs() && !timerPending[timerSlot];
        if (timed) {
            glQueryCounter(timerQueries[timerSlot * 2], GL_TIMESTAMP);
        }
        boolean reversed = GlCompat.gameReversedDepth();
        GlCompat.bindMainTarget();

        int previousUnit = GlCompat.activeTexture();
        GlStateManager._activeTexture(GL_TEXTURE0);
        GlStateManager._bindTexture(lodDepth);
        GlStateManager._glBindVertexArray(vao);
        GlStateManager._glUseProgram(program.id());
        glUniform1i(uLodDepth, 0);
        glUniform2f(uLodRange, 2f * near / (far - near), 2f * far * near / (far - near));
        glUniform4f(uGameDepthRow, row[0], row[1], row[2], row[3]);
        glUniform1i(uReversed, reversed ? 1 : 0);
        glUniform1f(uFarthest, reversed ? FAR_MARGIN : 1f - FAR_MARGIN);

        // Only where the game drew nothing nearer: its own terrain, clouds and entities keep their depth.
        GlStateManager._disableScissorTest();
        GlStateManager._enableDepthTest();
        GlStateManager._depthFunc(reversed ? GL_GREATER : GL_LESS);
        GlStateManager._depthMask(true);
        GlStateManager._colorMask(false, false, false, false);
        GlStateManager._disableBlend();
        glDrawArrays(GL_TRIANGLES, 0, 3);
        GlStateManager._colorMask(true, true, true, true);
        GlStateManager._depthFunc(GL_LEQUAL);

        GlStateManager._glBindVertexArray(0);
        GlCompat.endRawDraw();
        GlStateManager._glUseProgram(0);
        GlStateManager._activeTexture(previousUnit);
        if (timed) {
            glQueryCounter(timerQueries[timerSlot * 2 + 1], GL_TIMESTAMP);
            timerPending[timerSlot] = true;
            timerSlot = (timerSlot + 1) % TIMER_SLOTS;
        }
        cpuNanos += System.nanoTime() - start;
        frames++;
        report();
        return true;
    }

    private boolean build() {
        try {
            program = new GlProgram("depth_stamp.vert", "depth_stamp.frag");
        } catch (RuntimeException e) {
            failed = true;
            Farfield.LOG.warn("LOD depth not written into the game's depth: {}", e.getMessage());
            return false;
        }
        uLodDepth = program.uniform("uLodDepth");
        uLodRange = program.uniform("uLodRange");
        uGameDepthRow = program.uniform("uGameDepthRow");
        uReversed = program.uniform("uReversed");
        uFarthest = program.uniform("uFarthest");
        vao = glGenVertexArrays();
        glGenQueries(timerQueries);
        return true;
    }

    /** With the performance logs on, its cost every 10 s: the stat line's times are the LOD passes' alone. */
    private void report() {
        for (int slot = 0; slot < TIMER_SLOTS; slot++) {
            if (timerPending[slot]
                    && glGetQueryObjecti(timerQueries[slot * 2 + 1], GL_QUERY_RESULT_AVAILABLE) != GL_FALSE) {
                gpuNanos += glGetQueryObjectui64(timerQueries[slot * 2 + 1], GL_QUERY_RESULT)
                        - glGetQueryObjectui64(timerQueries[slot * 2], GL_QUERY_RESULT);
                timedFrames++;
                timerPending[slot] = false;
            }
        }
        long now = System.nanoTime();
        if (lastReport == 0) {
            lastReport = now;
        } else if (now - lastReport >= 10_000_000_000L) {
            if (RenderSettings.performanceLogs() && timedFrames > 0) {
                Farfield.LOG.info("LOD depth for other mods: per frame {} us on the render thread and {} us on the GPU"
                                + " ({} frames)", cpuNanos / frames / 1000, gpuNanos / timedFrames / 1000, frames);
            }
            lastReport = now;
            cpuNanos = 0;
            gpuNanos = 0;
            frames = 0;
            timedFrames = 0;
        }
    }
}
