package io.lakio.farfield.server;

import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.core.preview.PreviewTile;

import java.util.function.BooleanSupplier;

/**
 * The ground's surface read from the noise router's density: each column of
 * a tile searched on its own from vanilla's preliminary surface (ADR-133),
 * the underside of floating ground (ADR-159), and the search from a
 * neighbor's height it replaced, the heights spike's reference. A generator
 * with its own terrain answers instead ({@link GeneratorTerrain}, ADR-199).
 */
final class SurfaceSearch {

    private static final int UNKNOWN = NoisePreview.UNKNOWN;

    private SurfaceSearch() {
    }

    /** Vanilla's threshold on the density without jaggedness for the preliminary surface ({@code NoiseChunk}). */
    private static final double PRELIMINARY_THRESHOLD = 0.390625;
    /** Blocks above a found surface checked for more ground ({@link #surfaceFromEstimate}). */
    private static final int[] SURFACE_PROBES = {4, 8, 16, 24, 32};
    /** Cells below the estimate the search from it starts at. */
    private static final int ESTIMATE_MARGIN_CELLS = 2;

    /**
     * Vanilla's preliminary surface level at (x, z) ({@code
     * NoiseChunk.computePreliminarySurfaceLevel}): the highest y of the cell
     * grid from the top of the world where the density without jaggedness
     * exceeds {@link #PRELIMINARY_THRESHOLD}. From {@code hint} (a near
     * column's result) up or down, since that density has no caves; from the
     * top without one. {@link #NO_ESTIMATE} when nothing exceeds it (vanilla
     * has none then): the search for the surface starts from the top, and
     * the ground there floats (ADR-159). The End's density without
     * jaggedness (its islands less 0.703125) never exceeds it; from the
     * bottom of the world, every End column came out empty (ADR-158).
     */
    static int preliminary(PreviewDimension d, int x, int z, int hint) {
        PointDensity f = d.columnInitial.get();
        //? if >=1.21.11 {
        /*// The router's own preliminary surface: its search stops at the world's floor (-64 in the
        // Overworld) and the End's is zero, so a height at or under the floor is none, as before.
        int found = net.minecraft.util.Mth.floor(f.at(x, 0, z));
        return found <= d.noise.minY() ? NO_ESTIMATE : found;
        *///?} else {
        return preliminaryFromDensity(d, f, x, z, hint);
        //?}
    }

    /** {@link #preliminary} from the density without jaggedness, as vanilla up to 1.21.10. */
    private static int preliminaryFromDensity(PreviewDimension d, PointDensity f, int x, int z, int hint) {
        int minY = d.noise.minY();
        int step = Mc.cellHeight(d.noise);
        int top = minY + d.noise.height();
        if (hint != UNKNOWN && hint >= minY && hint <= top) {
            int y = hint;
            if (above(f, x, y, z)) {
                while (y + step <= top && above(f, x, y + step, z)) {
                    y += step;
                }
                return y;
            }
            for (y -= step; y >= minY; y -= step) {
                if (above(f, x, y, z)) {
                    return y;
                }
            }
            return NO_ESTIMATE;
        }
        for (int y = top; y >= minY; y -= step) {
            if (above(f, x, y, z)) {
                return y;
            }
        }
        return NO_ESTIMATE;
    }

    /** {@link #preliminary} where nothing exceeds the threshold, as vanilla's own. */
    private static final int NO_ESTIMATE = Integer.MAX_VALUE;

    /**
     * The lowest solid block of the ground under {@code surface} (its first
     * free block) at (x, z), on the density without caves: the underside of
     * floating ground (ADR-159). {@code surface} itself where there is no
     * ground.
     */
    private static int underside(PreviewDimension d, int x, int z, int surface) {
        int minY = d.noise.minY();
        if (surface <= minY) {
            return surface;
        }
        PointDensity density = d.columnUncut.get();
        int step = Mc.cellHeight(d.noise);
        int solid = surface - 1;
        while (solid - step >= minY && solid(density, x, solid - step, z)) {
            solid -= step;
        }
        int free = solid - step; // below the world counts as free
        while (solid - free > 1) {
            int mid = (solid + free) >>> 1;
            if (mid >= minY && solid(density, x, mid, z)) {
                solid = mid;
            } else {
                free = mid;
            }
        }
        return solid;
    }

    private static boolean above(PointDensity f, int x, int y, int z) {
        return f.at(x, y, z) > PRELIMINARY_THRESHOLD;
    }

    /**
     * The first free block above the ground at (x, z), searched on its own on
     * {@code density} (the density without caves, ADR-133): from
     * {@code estimate} lowered by {@link #ESTIMATE_MARGIN_CELLS} cells (vanilla's
     * preliminary surface lies below the real one, ADR-037), down while free
     * to the first solid cell, then {@link #climb}. With {@code check}, the
     * full density at the result: where it is free there (a cave opening at
     * the surface) the search goes on down on the full density, then climbs
     * on it again, below the first result.
     */
    static int surfaceFromEstimate(PreviewDimension d, PointDensity density, boolean check, int x, int z,
                                   int estimate) {
        int minY = d.noise.minY();
        int step = Mc.cellHeight(d.noise);
        int top = minY + d.noise.height() - 1;
        if (estimate == NO_ESTIMATE) {
            estimate = top + 1; // the search from the top (ADR-158)
        }
        int lo = Math.min(top, Math.max(minY, minY + Math.floorDiv(estimate - minY, step) * step
                - ESTIMATE_MARGIN_CELLS * step));
        while (lo >= minY && !solid(density, x, lo, z)) {
            lo -= step;
        }
        int h = lo < minY ? minY : climb(density, x, z, lo, step, top);
        if (check && h > minY && h <= top && !d.solid(x, h - 1, z)) {
            PointDensity full = d.columnDensity.get();
            int ceiling = h - 1;
            int down = ceiling - step;
            while (down >= minY && !solid(full, x, down, z)) {
                down -= step;
            }
            h = down < minY ? minY : climb(full, x, z, down, step, ceiling);
        }
        return h;
    }

    /**
     * From {@code lo}, solid, up by {@code step} while solid, bisected to the
     * first free block; then, where one of {@link #SURFACE_PROBES} above it is
     * solid (a ledge over a gap, a noodle cave under the surface), on from
     * there. Never above {@code top}.
     */
    private static int climb(PointDensity density, int x, int z, int lo, int step, int top) {
        while (true) {
            int hi = lo + step;
            while (hi <= top && solid(density, x, hi, z)) {
                lo = hi;
                hi += step;
            }
            int h = hi > top ? bisect(density, x, z, lo, top + 1) : bisect(density, x, z, lo, hi);
            int next = Integer.MIN_VALUE;
            for (int probe : SURFACE_PROBES) {
                if (h + probe <= top && solid(density, x, h + probe, z)) {
                    next = h + probe;
                    break;
                }
            }
            if (next == Integer.MIN_VALUE) {
                return h;
            }
            lo = next;
        }
    }

    private static boolean solid(PointDensity f, int x, int y, int z) {
        return f.at(x, y, z) > 0;
    }

    /** {@link #bisect(PreviewDimension, int, int, int, int)} on another density. */
    private static int bisect(PointDensity f, int x, int z, int lo, int hi) {
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (solid(f, x, mid, z)) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return lo + 1;
    }

    /** Whether sample (i, k) lies in a built quarter of {@code built} (bits 0 to 3): it is kept. */
    static boolean kept(int built, int i, int k) {
        int half = PreviewTile.QUARTER_SAMPLES;
        for (int qz = k < half ? 0 : 1; qz <= (k <= half ? 0 : 1); qz++) {
            for (int qx = i < half ? 0 : 1; qx <= (i <= half ? 0 : 1); qx++) {
                if ((built >> (qz * 2 + qx) & 1) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The surface of a tile's samples [i0, i1] x [k0, k1], {@code spacing}
     * blocks apart from its corner (x0, z0), each column searched on its own
     * from vanilla's preliminary surface ({@link #surfaceAt}, ADR-133); the
     * samples of the quarters in {@code built} are kept. A generator with
     * its own terrain answers instead, {@code asked} ({@link GeneratorTerrain},
     * ADR-199). False when the preview {@code stopped} meanwhile.
     */
    static boolean heights(PreviewDimension d, AskedGenerator asked, PreviewTile tile, int x0, int z0, int spacing,
                           int i0, int i1, int k0, int k1, int built, BooleanSupplier stopped) {
        int rowEstimate = UNKNOWN;
        for (int k = k0; k <= k1; k++) {
            // The estimate, smooth and without caves, is searched from a near one: the row's first from the
            // row above's, the others from the previous sample's.
            int estimate = rowEstimate;
            for (int i = i0; i <= i1; i++) {
                if (stopped.getAsBoolean()) {
                    return false;
                }
                if (kept(built, i, k)) {
                    continue;
                }
                int x = x0 + i * spacing;
                int z = z0 + k * spacing;
                if (asked.terrain() != null) {
                    int ground = asked.terrain().height(x, z);
                    tile.setHeight(i, k, ground);
                    tile.setUnderside(i, k, asked.terrain().underside(x, z, ground));
                    continue;
                }
                estimate = preliminary(d, x, z, estimate);
                if (i == i0 || rowEstimate == UNKNOWN) {
                    rowEstimate = estimate;
                }
                int h = surfaceFromEstimate(d, d.columnUncut.get(), true, x, z, estimate);
                tile.setHeight(i, k, h);
                // Without vanilla's estimate the ground floats (the End): its underside too (ADR-159).
                tile.setUnderside(i, k, estimate == NO_ESTIMATE ? underside(d, x, z, h) : PreviewTile.SOLID_DOWN);
            }
        }
        return true;
    }

    /**
     * The surface at (x, z) on its own, as {@link #heights} lays it: the generator's answer when it has its
     * own terrain, else {@link #surfaceFromEstimate} with the estimate searched from the top.
     */
    static int surfaceAt(PreviewDimension d, int x, int z) {
        return d.terrain != null ? d.terrain.height(x, z)
                : surfaceFromEstimate(d, d.columnUncut.get(), true, x, z, preliminary(d, x, z, UNKNOWN));
    }

    /**
     * The first free block above the ground at (x, z): from {@code seed}
     * (a neighbor's surface) up or down by cell height to the first change,
     * then bisected to the block. A result with solid ground right above it
     * (a cave, an overhang) is searched again from the top of the world.
     * The tiles' search until ADR-133, which replaced it (it falls into
     * caves); kept as the heights spike's reference.
     */
    static int surface(PreviewDimension d, int x, int z, int seed) {
        int minY = d.noise.minY();
        int top = minY + d.noise.height() - 1;
        int step = Mc.cellHeight(d.noise);
        if (seed != UNKNOWN && seed > minY && seed <= top) {
            int h;
            if (d.solid(x, seed - 1, z)) {
                int lo = seed - 1;
                int hi = lo + step;
                while (hi <= top && d.solid(x, hi, z)) {
                    lo = hi;
                    hi += step;
                }
                h = hi > top ? top + 1 : bisect(d, x, z, lo, hi);
            } else {
                int hi = seed - 1;
                int lo = hi - step;
                while (lo >= minY && !d.solid(x, lo, z)) {
                    hi = lo;
                    lo -= step;
                }
                h = lo < minY ? minY : bisect(d, x, z, lo, hi);
            }
            if (h > top || !d.solid(x, h + step, z) && !d.solid(x, h + 2 * step, z)) {
                return h;
            }
        }
        for (int y = top; y >= minY; y -= step) {
            if (d.solid(x, y, z)) {
                return bisect(d, x, z, y, Math.min(y + step, top + 1));
            }
        }
        return minY;
    }

    /** With {@code lo} solid and {@code hi} free: the first free block above the solid run, between them. */
    private static int bisect(PreviewDimension d, int x, int z, int lo, int hi) {
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (d.solid(x, mid, z)) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return lo + 1;
    }
}
