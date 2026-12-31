package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.select.MeshJobs;
import io.lakio.farfield.lod.RenderSettings;
import net.minecraft.world.phys.Vec3;

/**
 * Times how long the view takes to fill in after a join or a teleport, for
 * the fill line, and starts the revealed disc then. Render thread.
 */
final class ViewFill {

    /**
     * Seconds after a join or a teleport at which the fill line samples the
     * sections missing in view.
     */
    private static final int[] FILL_CHECKS = {0, 1, 2, 5, 10, 20, 30, 45, 60};
    /** A camera jump this far between two frames (squared blocks) counts as a teleport for the fill line. */
    private static final double TELEPORT_DISTANCE_SQ = 256 * 256;
    /** How long after a join or a teleport the fill line waits at most before it is logged... */
    private static final long FILL_WINDOW_NANOS = 60_000_000_000L;
    /** ...and how long nothing may be missing in view, with no mesh in flight, to log it sooner. */
    private static final long FILL_SETTLED_NANOS = 5_000_000_000L;

    private final RevealDisc disc;
    /** The mesh jobs asked since the fill started. */
    final MeshJobs jobs = new MeshJobs();
    private double lastCamX;
    private double lastCamY;
    private double lastCamZ;
    /** Fill line: when the join or teleport happened (0: none being timed), and what it was. */
    private long fillStart;
    private String fillCause;
    /** Wanted sections in view at the first selection past each of {@link #FILL_CHECKS}, -1 before it. */
    private final int[] fillTimeline = new int[FILL_CHECKS.length];
    private int fillMeshes;
    /** Since when nothing is missing in view and no mesh is in flight (0: something is). */
    private long fillSettledSince;

    ViewFill(RevealDisc disc) {
        this.disc = disc;
    }

    /** The frame's camera: far from the last one, it teleported. */
    void camera(Vec3 cam, long frameStart) {
        double jx = cam.x - lastCamX;
        double jy = cam.y - lastCamY;
        double jz = cam.z - lastCamZ;
        if (jx * jx + jy * jy + jz * jz > TELEPORT_DISTANCE_SQ) {
            start(frameStart, "a teleport");
        }
        lastCamX = cam.x;
        lastCamY = cam.y;
        lastCamZ = cam.z;
    }

    /** Another world: its first frame is a join, not a teleport. */
    void forgetCamera() {
        lastCamX = Double.NaN;
    }

    void meshArrived() {
        fillMeshes++;
    }

    /** A selection was applied, with this many sections missing in view, and meshes in flight or not. */
    void selected(long now, int inView, boolean noneInFlight) {
        if (fillStart != 0) {
            for (int i = 0; i < FILL_CHECKS.length; i++) {
                if (fillTimeline[i] < 0 && now - fillStart >= FILL_CHECKS[i] * 1_000_000_000L) {
                    fillTimeline[i] = inView;
                }
            }
            if (inView > 0 || !noneInFlight) {
                fillSettledSince = 0;
            } else if (fillSettledSince == 0) {
                fillSettledSince = now;
            }
        }
    }

    /** Starts timing how long the view takes to fill in, for the fill line ({@link #log}). */
    void start(long now, String cause) {
        if (fillStart != 0) {
            log(now, true);
        }
        disc.start(now, cause);
        fillStart = now;
        fillCause = cause;
        java.util.Arrays.fill(fillTimeline, -1);
        fillMeshes = 0;
        fillSettledSince = 0;
        jobs.reset();
    }

    /**
     * Logs the sections missing in view at each of {@link #FILL_CHECKS} since
     * a join or a teleport, once the view stayed complete for
     * {@link #FILL_SETTLED_NANOS}, else after {@link #FILL_WINDOW_NANOS} (or at
     * the next join or teleport, {@code cut}). Preview tiles built later add
     * sections, so the count can rise again; the noise preview logs its own fill.
     */
    void log(long now, boolean cut) {
        boolean settled = fillSettledSince != 0 && now - fillSettledSince >= FILL_SETTLED_NANOS;
        if (fillStart == 0 || !cut && !settled && now - fillStart < FILL_WINDOW_NANOS) {
            return;
        }
        StringBuilder timeline = new StringBuilder();
        for (int i = 0; i < FILL_CHECKS.length && fillTimeline[i] >= 0; i++) {
            timeline.append(i == 0 ? "" : ", ").append(FILL_CHECKS[i]).append(" s ").append(fillTimeline[i]);
        }
        // Settled: nothing missing in view and no mesh in flight, out of view included.
        String settledAt = fillSettledSince == 0 ? "not settled"
                : String.format(java.util.Locale.ROOT, "settled at %.1f s", (fillSettledSince - fillStart) / 1e9);
        if (RenderSettings.performanceLogs()) {
            Farfield.LOG.info("LOD view fill after {}: sections missing in view at {}; view {}; {} meshes uploaded in {} s;"
                            + " mesh jobs: {}", fillCause, timeline, settledAt, fillMeshes,
                    (Math.min(now, fillStart + FILL_WINDOW_NANOS) - fillStart) / 1_000_000_000L, jobs.text());
        }
        fillStart = 0;
    }
}
