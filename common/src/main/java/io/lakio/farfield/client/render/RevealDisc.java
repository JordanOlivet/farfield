package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.lod.RenderSettings;
import it.unimi.dsi.fastutil.longs.LongIterator;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/**
 * The disc revealed after a join or a teleport (ADR-153): sections farther
 * than {@link #revealRadius} are not drawn, and the radius grows to the
 * nearest hole in view, so what shows is always one disc around the
 * player, never far terrain past a gap. Ends once no hole is left for
 * {@link #REVEAL_CLEAR_NANOS}, or after {@link #REVEAL_MAX_NANOS}. Render
 * thread.
 */
final class RevealDisc {

    private static final long REVEAL_CLEAR_NANOS = 3_000_000_000L;
    private static final long REVEAL_MAX_NANOS = 60_000_000_000L;
    private static final int[] DISC_CHECKS = {1, 2, 5, 10, 20, 30, 45, 60};
    /** The coarsest level of a real section whose missing chunk columns the disc looks for (ADR-154). */
    private static final int HAND_OFF_HOLE_LEVEL = 3;

    private final ResidentSections resident;
    private final DrawnSections drawn;
    private final StaleSections stale;
    private final ViewFrustum view;
    /** What the disc follows: a join or a teleport. */
    private String cause;
    private boolean revealing;
    private double revealRadius = Double.POSITIVE_INFINITY;
    private double revealFloor;
    private long revealSince;
    private long revealClearSince;
    /** The radius at each of {@link #DISC_CHECKS}, NaN before it; made at each disc's start. */
    private double[] discTimeline;
    private final String[] discWhy = new String[8];
    /** The hole of the selection being applied, the disc it is applied with, the farthest drawn section's distance. */
    private double applyHole = Double.NaN;
    private String applyHoleWhy = "";
    private double applyRadius = Double.POSITIVE_INFINITY;
    private double applyMaxDrawn;
    private int applyHidden;
    private String handOffWhy = "";

    RevealDisc(ResidentSections resident, DrawnSections drawn, StaleSections stale, ViewFrustum view) {
        this.resident = resident;
        this.drawn = drawn;
        this.stale = stale;
        this.view = view;
    }

    boolean revealing() {
        return revealing;
    }

    /** The holes of the selection about to be applied, asked at {@code askedAt}; NaN before one ran. */
    void selected(long askedAt, double realHole, double previewHole, String why) {
        // A selection asked before the disc started saw the camera before the teleport: its holes lie
        // around the old place, up to the whole distance away, and the disc only grows (ADR-160).
        applyHole = Double.isNaN(realHole) || Double.isNaN(previewHole)
                || revealing && askedAt < revealSince ? Double.NaN : Math.min(realHole, previewHole);
        applyHoleWhy = why;
    }

    void beginApply() {
        applyRadius = revealing ? revealRadius : Double.POSITIVE_INFINITY;
        applyMaxDrawn = 0;
        applyHidden = 0;
    }

    /** A section with quads is in the selection being applied, at this distance (squared blocks). */
    void drawnAt(double nearSq) {
        applyMaxDrawn = Math.max(applyMaxDrawn, nearSq);
    }

    /** Whether a section at this distance (squared blocks) shows with the selection being applied; counted when not. */
    boolean shows(double nearSq) {
        if (nearSq <= applyRadius * applyRadius) {
            return true;
        }
        applyHidden++; // past the disc revealed so far (ADR-153)
        return false;
    }

    /** Takes the hand-off's holes in, once the selection is applied. */
    void findHandOffHole(Vec3 cam) {
        if (revealing && !Double.isNaN(applyHole)) {
            double handOff = handOffHole(cam);
            if (handOff < applyHole) {
                applyHole = handOff;
                applyHoleWhy = handOffWhy;
            }
        }
    }

    /**
     * The nearest chunk column in view, past the game's own chunks, that a
     * drawn real section waiting for its new mesh does not draw and nothing
     * else drawn covers: the preview left it to the real terrain, whose mesh
     * is not in yet. The selectors see the section drawn, not the hole
     * (ADR-154). Counted at the game's chunks at least, as the selectors'
     * holes. Render thread, after the selection is applied.
     */
    private double handOffHole(Vec3 cam) {
        int renderDistance = Minecraft.getInstance().options.getEffectiveRenderDistance();
        int cx0 = (int) Math.floor(cam.x) >> 4;
        int cz0 = (int) Math.floor(cam.z) >> 4;
        double nearest = Double.POSITIVE_INFINITY;
        LongIterator it = stale.iterator();
        while (it.hasNext()) {
            long key = it.nextLong();
            int level = LodKey.level(key);
            if (PreviewLayer.isPreview(key) || level > HAND_OFF_HOLE_LEVEL || !drawn.contains(key)
                    || ViewFrustum.nearestDistance(key, cam) >= nearest || !view.inView(key, cam)) {
                continue;
            }
            Resident r = resident.get(key);
            int side = 2 << level;
            int baseX = LodKey.x(key) * side;
            int baseZ = LodKey.z(key) * side;
            for (int dz = 0; dz < side; dz++) {
                for (int dx = 0; dx < side; dx++) {
                    int cx = baseX + dx;
                    int cz = baseZ + dz;
                    if (Math.max(Math.abs(cx - cx0), Math.abs(cz - cz0)) <= renderDistance
                            || drawn.drawsColumn(r, level, cx, cz)) {
                        continue; // the game draws it, or the section's own mesh does
                    }
                    double ex = Math.max(0, Math.max(cx * 16.0 - cam.x, cam.x - (cx * 16.0 + 16)));
                    double ez = Math.max(0, Math.max(cz * 16.0 - cam.z, cam.z - (cz * 16.0 + 16)));
                    double d = Math.sqrt(ex * ex + ez * ez);
                    if (d < nearest && !drawn.columnDrawn(cx, cz)) {
                        nearest = d;
                        handOffWhy = "real " + LodKey.toString(key) + " not meshed again at chunk " + cx + " " + cz;
                    }
                }
            }
        }
        return nearest == Double.POSITIVE_INFINITY ? nearest : Math.max(nearest, renderDistance * 16.0);
    }

    /** Grows the revealed disc to the nearest hole of the selection just applied (ADR-153). */
    void update(long now) {
        if (!revealing || Double.isNaN(applyHole)) {
            return;
        }
        double drawnFar = Math.sqrt(applyMaxDrawn);
        if (applyHole < Double.POSITIVE_INFINITY) {
            revealRadius = Math.max(revealRadius, applyHole);
            revealClearSince = 0;
        } else {
            // No hole: everything drawn shows, and the disc ends once that lasts.
            revealRadius = Math.max(revealRadius, drawnFar);
            if (drawnFar > revealFloor && revealClearSince == 0) {
                revealClearSince = now;
            }
        }
        for (int i = 0; i < DISC_CHECKS.length; i++) {
            if (Double.isNaN(discTimeline[i]) && now - revealSince >= DISC_CHECKS[i] * 1_000_000_000L) {
                discTimeline[i] = revealRadius;
                discWhy[i] = applyHoleWhy;
            }
        }
        boolean whole = revealClearSince != 0 && now - revealClearSince >= REVEAL_CLEAR_NANOS;
        if (whole || now - revealSince >= REVEAL_MAX_NANOS) {
            end(now, whole);
        }
    }

    private void end(long now, boolean whole) {
        revealing = false;
        revealRadius = Double.POSITIVE_INFINITY;
        if (!RenderSettings.performanceLogs()) {
            return;
        }
        StringBuilder timeline = new StringBuilder();
        for (int i = 0; i < DISC_CHECKS.length && !Double.isNaN(discTimeline[i]); i++) {
            timeline.append(i == 0 ? "" : ", ").append(DISC_CHECKS[i]).append(" s ").append((long) discTimeline[i])
                    .append(" (").append(discWhy[i]).append(')');
        }
        Farfield.LOG.info("LOD disc after {}: radius at {} blocks; {} at {} s, {} sections past it at the last selection",
                cause, timeline.length() == 0 ? "-" : timeline, whole ? "no hole left in view" : "cut",
                String.format(java.util.Locale.ROOT, "%.1f", (now - revealSince) / 1e9), applyHidden);
    }

    /** Starts the disc again from the game's own chunks (ADR-153), after a join or a teleport. */
    void start(long now, String newCause) {
        if (revealing) {
            end(now, false); // before the cause changes: an unfinished disc logs under its own
        }
        cause = newCause;
        revealing = true;
        revealFloor = Minecraft.getInstance().options.getEffectiveRenderDistance() * 16.0;
        revealRadius = revealFloor;
        revealSince = now;
        revealClearSince = 0;
        discTimeline = new double[DISC_CHECKS.length];
        java.util.Arrays.fill(discTimeline, Double.NaN);
    }
}
