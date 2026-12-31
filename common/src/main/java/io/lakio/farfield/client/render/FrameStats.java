package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.lod.RenderSettings;

import java.util.Arrays;

/**
 * Times the steps of the LOD frames on the render thread, and logs the stat
 * lines every 10 seconds (with the performance logs on). Render thread.
 */
final class FrameStats {

    /** Time between two stat lines. */
    private static final long STATS_INTERVAL_NANOS = 10_000_000_000L;
    private static final long LONG_FRAME_NANOS = 50_000_000L;
    /** The steps of a frame, timed for {@link #worstFrame} (ADR-141). */
    private static final String[] PHASES = {"blends", "rewrites", "uploads", "colors", "compiled", "selection", "wanted",
            "commands", "eviction", "draw"};
    /** All but the last, the draw. */
    private static final int TIMED_PHASES = 9;

    private final SectionSource source;
    private final ResidentSections resident;
    private final QuadBuffer quads;
    private final MeshRequests requests;
    private final MeshSwaps swaps;
    private final MeshUploads uploads;
    private final PreviewHandOver handOver;
    private final HoleDetector holes;
    private final SelectionThread selectionThread;
    private final WantedMeshes wants;
    private final SectionSelection selection;
    private final FarCulling culling;
    private final DrawCommands commands;
    private final GpuTimers timers;
    private final long[] phase = new long[TIMED_PHASES];
    /** The meshes uploaded and the buffers' growth time as this frame began. */
    private int uploadedBefore;
    private long growBefore;
    private long previousFrameStart;
    private long nextStats;
    // Since the last stat line.
    private long frameNanos;
    private long timedFrames;
    /** The longest LOD frame on the render thread, the longest time between two frames, since the last stat line. */
    private long maxFrameNanos;
    private long maxFrameGapNanos;
    /** Frames that came more than {@link #LONG_FRAME_NANOS} after the one before, since the last stat line. */
    private int longFrames;
    /** Each step's time summed over the frames since the last stat line, for its mean (ADR-146). */
    private final long[] stepNanos = new long[TIMED_PHASES + 1];
    /** The steps of the longest LOD frame since the last stat line. */
    private String worstFrame = "";

    FrameStats(SectionSource source, ResidentSections resident, QuadBuffer quads, MeshRequests requests, MeshSwaps swaps,
               MeshUploads uploads, PreviewHandOver handOver, HoleDetector holes, SelectionThread selectionThread,
               WantedMeshes wants, SectionSelection selection, FarCulling culling, DrawCommands commands,
               GpuTimers timers) {
        this.source = source;
        this.resident = resident;
        this.quads = quads;
        this.requests = requests;
        this.swaps = swaps;
        this.uploads = uploads;
        this.handOver = handOver;
        this.holes = holes;
        this.selectionThread = selectionThread;
        this.wants = wants;
        this.selection = selection;
        this.culling = culling;
        this.commands = commands;
        this.timers = timers;
    }

    void beginFrame() {
        timers.read();
        uploadedBefore = uploads.meshesUploaded;
        growBefore = GlBuffer.growNanos;
    }

    /** The end of a step, by its place in {@link #PHASES}; the last one ends with the frame. */
    void endStep(int step) {
        phase[step] = System.nanoTime();
    }

    /** The end of a frame that drew {@code count} sections: its times, then the stat lines when they are due. */
    void endFrame(long frameStart, int count) {
        long took = System.nanoTime() - frameStart;
        frameNanos += took;
        long stepStart = frameStart;
        for (int i = 0; i < PHASES.length; i++) {
            long end = i < phase.length ? phase[i] : frameStart + took;
            stepNanos[i] += end - stepStart;
            stepStart = end;
        }
        if (took > maxFrameNanos) {
            // The steps of the longest frame (ADR-141): what a stutter spent its time on.
            long before = frameStart;
            StringBuilder steps = new StringBuilder();
            for (int i = 0; i < PHASES.length; i++) {
                long end = i < phase.length ? phase[i] : frameStart + took;
                steps.append(i == 0 ? "" : ", ").append(PHASES[i]).append(' ').append((end - before) / 1000);
                before = end;
            }
            worstFrame = steps.append(" us; ").append(uploads.meshesUploaded - uploadedBefore).append(" meshes uploaded")
                    .append(", buffers grown ").append((GlBuffer.growNanos - growBefore) / 1000).append(" us, quads sent ")
                    .append(quads.takeSendNanos() / 1000).append(" us, blends ").append(uploads.uploadBlendNanos / 1000).append(" us")
                    .append(selection.frameTimes()).toString();
        }
        maxFrameNanos = Math.max(maxFrameNanos, took);
        // The whole frame, the game's own work included: the stutters a mean hides (ADR-141).
        if (previousFrameStart != 0) {
            maxFrameGapNanos = Math.max(maxFrameGapNanos, frameStart - previousFrameStart);
            if (frameStart - previousFrameStart > LONG_FRAME_NANOS) {
                longFrames++;
            }
        }
        previousFrameStart = frameStart;
        timedFrames++;
        if (frameStart > nextStats) {
            logStats(count);
        }
    }

    /** Each step's mean time a frame, in microseconds, since the last stat line (ADR-146). */
    private String stepMeans(long frames) {
        StringBuilder out = new StringBuilder("(");
        for (int i = 0; i < PHASES.length; i++) {
            out.append(i == 0 ? "" : ", ").append(PHASES[i]).append(' ').append(stepNanos[i] / 1000 / Math.max(1, frames));
        }
        return out.append(" us)").toString();
    }

    private void logStats(int count) {
        nextStats = System.nanoTime() + STATS_INTERVAL_NANOS;
        requests.logStats(source.takeCounts());
        long[] ringCounts = quads.takeRingCounts();
        long[] handOvers = handOver.takeCounts();
        long orderedLater = wants.takeOrderedLater();
        long selectNanosMax = selectionThread.takeLongestNanos();
        long[] swapCounts = swaps.takeCounts();
        if (RenderSettings.performanceLogs()) {
            Farfield.LOG.info("LOD renderer: {} sections drawn, {} resident, {} MB of {} MB quads used, {} meshing,"
                            + " {} meshes uploaded and {} freed, {} selections since last line; per frame {} us on the"
                            + " render thread and {} us on the GPU (depth pre-pass {}, opaque {}, plants {}, translucent {}),"
                            + " {} of {} quads sent (face directions), {} of them plants, {} sections may discard, {} left"
                            + " to the game, over {}"
                            + " frames; detail {}; at most {} coarse fallbacks, {} finer fallbacks and {} outdated"
                            + " sections drawn per selection; the longest LOD frame {} us ({}), the longest frame {} ms, {}"
                            + " frames over 50 ms; the longest preview selection {} ms on its thread; steps per frame {};"
                            + " {} sections culled on the GPU, {} on the CPU {}; {} quads in the GPU's sections before"
                            + " its tests; {} orders put a section the game draws last; {} MB of quads through the upload ring,"
                            + " {} meshes sent directly",
                    count, resident.size(),
                    quads.used() * 8 >> 20, quads.capacity() * 8 >> 20, requests.size(), uploads.meshesUploaded, uploads.meshesEvicted,
                    selection.selections, frameNanos / 1000 / Math.max(1, timedFrames),
                    timers.totalMicros(),
                    RenderSettings.depthPrepass() ? timers.passMicros(0) + " us" : "off",
                    timers.passMicros(1),
                    RenderSettings.drawPlants() ? timers.passMicros(2) : "off",
                    timers.passMicros(3),
                    commands.quadsSubmitted / Math.max(1, timedFrames), commands.quadsInView / Math.max(1, timedFrames),
                    commands.plantQuadsSubmitted / Math.max(1, timedFrames),
                    commands.discardSections / Math.max(1, timedFrames), commands.leftToGame / Math.max(1, timedFrames), timedFrames,
                    String.format("%.1f", selectionThread.detail()), selection.maxFallbacks, selection.maxFinerFallbacks, selection.maxOutdatedDrawn,
                    maxFrameNanos / 1000, worstFrame, maxFrameGapNanos / 1_000_000, longFrames,
                    selectNanosMax / 1_000_000, stepMeans(timedFrames), culling.candidates(), culling.cpuList().size(), culling.cpuReasons(),
                    commands.gpuQuadsCandidate / Math.max(1, timedFrames), orderedLater, ringCounts[0] >> 20, ringCounts[1]);
        }
        holes.logStats(swapCounts, handOvers);
        selection.logFallbacks();
        selection.resetCounts();
        commands.resetCounts();
        frameNanos = 0;
        maxFrameNanos = 0;
        Arrays.fill(stepNanos, 0);
        maxFrameGapNanos = 0;
        longFrames = 0;
        timedFrames = 0;
        timers.reset();
        uploads.meshesUploaded = 0;
        uploads.meshesEvicted = 0;
    }
}
