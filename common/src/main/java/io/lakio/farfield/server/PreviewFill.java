package io.lakio.farfield.server;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.preview.PreviewPyramid;
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.lod.RenderSettings;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * How long the preview takes to fill the view of a player who joined or
 * jumped: the fill line of the log. {@link NoisePreview} calls it at each
 * schedule, with the quarters still to build.
 */
final class PreviewFill {

    /** A player this far (squared blocks) from their place at the last update jumped: the fill line starts. */
    private static final double JUMP_SQ = 512 * 512;
    /** Tiles this near the player count as near for the fill line. */
    static final double NEAR = 1024;
    /** Tiles within 60 degrees of the view direction count as in front for the fill line. */
    static final double FRONT_COS = 0.5;
    private static final long FILL_GIVE_UP_NANOS = 300_000_000_000L;

    private PreviewFill() {
    }

    /**
     * Times how long the tiles near a player who joined or jumped take, then
     * those in front of the player, then all of them; logs once all are built (or
     * after {@link #FILL_GIVE_UP_NANOS}). The view direction is the one of
     * each update: turning moves what counts as in front.
     */
    static void trackFill(PreviewDimension d, ServerPlayer p, List<long[]> candidates) {
        long now = System.nanoTime();
        double jx = p.getX() - d.lastX;
        double jz = p.getZ() - d.lastZ;
        boolean joined = Double.isNaN(d.lastX);
        d.lastX = p.getX();
        d.lastZ = p.getZ();
        if (joined || jx * jx + jz * jz > JUMP_SQ) {
            if (d.fillStart != 0) {
                logFill(d, now, "cut by another jump");
            }
            d.fillStart = now;
            d.fillCause = joined ? "joining" : "a jump";
            d.fillTiles = candidates.size();
            d.nearDone = 0;
            d.frontDone = 0;
            d.coarseDone = 0;
            d.topDone = 0;
        }
        if (d.fillStart == 0) {
            return;
        }
        boolean near = false;
        boolean front = false;
        boolean coarse = false;
        boolean top = false;
        for (long[] c : candidates) {
            near |= c[2] != 0;
            front |= c[3] != 0;
            coarse |= PreviewStore.level(c[0]) > 0 && c[5] == 0;
            top |= PreviewStore.level(c[0]) == PreviewPyramid.LEVELS - 1;
        }
        d.nearDone = near || d.nearDone != 0 ? d.nearDone : now;
        d.frontDone = front || d.frontDone != 0 ? d.frontDone : now;
        d.coarseDone = coarse || d.coarseDone != 0 ? d.coarseDone : now;
        d.topDone = top || d.topDone != 0 ? d.topDone : now;
        if (candidates.isEmpty()) {
            logFill(d, now, "all built");
        } else if (now - d.fillStart > FILL_GIVE_UP_NANOS) {
            logFill(d, now, candidates.size() + " still missing");
        }
    }

    private static void logFill(PreviewDimension d, long now, String end) {
        if (RenderSettings.performanceLogs()) {
            Farfield.LOG.info("Noise preview fill after {}: {} quarters to build; coarsest level whole at {}, coarse"
                            + " disc whole at {}, within {} blocks done at {}, in front at {}, {} at {} s",
                    d.fillCause, d.fillTiles, seconds(d, d.topDone), seconds(d, d.coarseDone), (int) NEAR, seconds(d, d.nearDone), seconds(d, d.frontDone), end,
                    String.format("%.1f", (now - d.fillStart) / 1e9));
        }
        d.fillStart = 0;
    }

    private static String seconds(PreviewDimension d, long t) {
        return t == 0 ? "-" : String.format("%.1f s", (t - d.fillStart) / 1e9);
    }
}
