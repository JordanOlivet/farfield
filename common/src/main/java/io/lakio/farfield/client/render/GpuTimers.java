package io.lakio.farfield.client.render;

import io.lakio.farfield.lod.RenderSettings;

import static org.lwjgl.opengl.GL46C.*;

/**
 * The GPU time of the LOD passes, for the stat line: timestamps around each
 * pass, read a few frames later without waiting. Timestamps rather than a
 * time-elapsed query: the game may have one open. Render thread.
 */
final class GpuTimers {

    private static final int TIMER_SLOTS = 4;
    /** GPU timestamps per frame: start, then after the pre-pass, opaque, plant and translucent passes. */
    private static final int TIMESTAMPS = 5;

    /** Per slot: before the passes, after the depth pre-pass, after the opaque pass, at the end. */
    private final int[] timerQueries = new int[TIMER_SLOTS * TIMESTAMPS];
    private final boolean[] timerPending = new boolean[TIMER_SLOTS];
    private int timerSlot;
    /**
     * Per slot: before and after the translucent LODs under a shader pack,
     * drawn later in the frame (Iris's translucent stage), so outside the
     * span of {@link #timerQueries}; added to the translucent pass's time.
     */
    private final int[] packTranslucentQueries = new int[TIMER_SLOTS * 2];
    private final boolean[] packTranslucentPending = new boolean[TIMER_SLOTS];
    private int packTranslucentSlot;
    /** GPU time of the depth pre-pass, the opaque pass and the translucent pass. */
    private final long[] gpuPassNanos = new long[TIMESTAMPS - 1];
    private long gpuFrames;

    void create() {
        glGenQueries(timerQueries);
        glGenQueries(packTranslucentQueries);
    }

    /** Reads the GPU timestamps of earlier frames that are ready, without waiting. */
    void read() {
        for (int slot = 0; slot < TIMER_SLOTS; slot++) {
            int base = slot * TIMESTAMPS;
            if (!timerPending[slot]
                    || glGetQueryObjecti(timerQueries[base + TIMESTAMPS - 1], GL_QUERY_RESULT_AVAILABLE) == GL_FALSE) {
                continue;
            }
            long previous = glGetQueryObjectui64(timerQueries[base], GL_QUERY_RESULT);
            for (int i = 1; i < TIMESTAMPS; i++) {
                long t = glGetQueryObjectui64(timerQueries[base + i], GL_QUERY_RESULT);
                gpuPassNanos[i - 1] += t - previous;
                previous = t;
            }
            gpuFrames++;
            timerPending[slot] = false;
        }
        for (int slot = 0; slot < TIMER_SLOTS; slot++) {
            if (!packTranslucentPending[slot]
                    || glGetQueryObjecti(packTranslucentQueries[slot * 2 + 1], GL_QUERY_RESULT_AVAILABLE) == GL_FALSE) {
                continue;
            }
            gpuPassNanos[3] += glGetQueryObjectui64(packTranslucentQueries[slot * 2 + 1], GL_QUERY_RESULT)
                    - glGetQueryObjectui64(packTranslucentQueries[slot * 2], GL_QUERY_RESULT);
            packTranslucentPending[slot] = false;
        }
    }

    /** Before the passes; whether this frame is timed: only for the stat line, with a slot free. */
    boolean begin() {
        boolean timed = RenderSettings.performanceLogs() && !timerPending[timerSlot];
        stamp(timed, 0);
        return timed;
    }

    /** After pass {@code pass} (1: depth pre-pass, 2: opaque, 3: plants, 4: translucent) of a timed frame. */
    void stamp(boolean timed, int pass) {
        if (timed) {
            glQueryCounter(timerQueries[timerSlot * TIMESTAMPS + pass], GL_TIMESTAMP);
        }
    }

    /** After the last pass. */
    void end(boolean timed) {
        stamp(timed, TIMESTAMPS - 1);
        if (timed) {
            timerPending[timerSlot] = true;
            timerSlot = (timerSlot + 1) % TIMER_SLOTS;
        }
    }

    /** Before the translucent LODs under a shader pack; whether they are timed. */
    boolean beginPackTranslucent() {
        boolean timed = RenderSettings.performanceLogs() && !packTranslucentPending[packTranslucentSlot];
        if (timed) {
            glQueryCounter(packTranslucentQueries[packTranslucentSlot * 2], GL_TIMESTAMP);
        }
        return timed;
    }

    void endPackTranslucent(boolean timed) {
        if (timed) {
            glQueryCounter(packTranslucentQueries[packTranslucentSlot * 2 + 1], GL_TIMESTAMP);
            packTranslucentPending[packTranslucentSlot] = true;
            packTranslucentSlot = (packTranslucentSlot + 1) % TIMER_SLOTS;
        }
    }

    /** A pass's mean time a frame since {@link #reset}, in microseconds: 0 the depth pre-pass, to 3 the translucent one. */
    long passMicros(int pass) {
        return gpuPassNanos[pass] / 1000 / Math.max(1, gpuFrames);
    }

    /** All the passes' mean time a frame since {@link #reset}, in microseconds. */
    long totalMicros() {
        return (gpuPassNanos[0] + gpuPassNanos[1] + gpuPassNanos[2] + gpuPassNanos[3]) / 1000 / Math.max(1, gpuFrames);
    }

    void reset() {
        java.util.Arrays.fill(gpuPassNanos, 0);
        gpuFrames = 0;
    }
}
