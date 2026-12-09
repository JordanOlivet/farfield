package io.lakio.farfield.core.world;

import io.lakio.farfield.core.lod.LodSection;

import java.util.function.LongConsumer;

/**
 * A world that wraps around on X, on Z or on both (a cylinder or a torus,
 * as the mod Exotic Worlds shapes them, roadmap R-23): walking off one edge
 * comes back from the other. Each looping axis has a range of blocks, the
 * world itself; any position outside it is a copy of one inside, its
 * folded position.
 *
 * <p>A world that loops on Z may also move along X at each lap: the block
 * at {@code (x, z + widthZ)} is the block at {@code (x + lapShiftX, z)}.
 *
 * <p>Positions are packed in a {@code long}, X in the high half and Z in
 * the low one ({@link #pack}, {@link #x}, {@link #z}), so the methods
 * allocate nothing. Immutable.
 */
public final class WorldWrap {

    /** What {@link #foldSection} answers for a section that is not one whole section once moved. */
    public static final long NOT_WHOLE = Long.MIN_VALUE;

    private final boolean loopsX;
    private final int minX;
    private final int widthX;
    private final boolean loopsZ;
    private final int minZ;
    private final int widthZ;
    private final int lapShiftX;

    private WorldWrap(boolean loopsX, int minX, int widthX, boolean loopsZ, int minZ, int widthZ, int lapShiftX) {
        if (!loopsX && !loopsZ) {
            throw new IllegalArgumentException("a world wrap loops on X, on Z or on both");
        }
        if ((loopsX && widthX <= 0) || (loopsZ && widthZ <= 0)) {
            throw new IllegalArgumentException("a looping axis needs a width above 0: " + widthX + ", " + widthZ);
        }
        this.loopsX = loopsX;
        this.minX = minX;
        this.widthX = widthX;
        this.loopsZ = loopsZ;
        this.minZ = minZ;
        this.widthZ = widthZ;
        this.lapShiftX = loopsZ ? lapShiftX : 0;
    }

    /**
     * A world with the given looping axes. The bounds of an axis that does
     * not loop are ignored, and so is the lap shift when Z does not loop.
     *
     * @param minX       the first block of the world along X
     * @param widthX     its width along X, in blocks
     * @param lapShiftX  how far X moves at each lap along Z, in blocks
     */
    public static WorldWrap of(boolean loopsX, int minX, int widthX, boolean loopsZ, int minZ, int widthZ,
            int lapShiftX) {
        return new WorldWrap(loopsX, minX, widthX, loopsZ, minZ, widthZ, lapShiftX);
    }

    public boolean loopsX() {
        return loopsX;
    }

    public boolean loopsZ() {
        return loopsZ;
    }

    public int widthX() {
        return widthX;
    }

    public int widthZ() {
        return widthZ;
    }

    public static long pack(int x, int z) {
        return (long) x << 32 | (z & 0xFFFFFFFFL);
    }

    public static int x(long packed) {
        return (int) (packed >> 32);
    }

    public static int z(long packed) {
        return (int) packed;
    }

    /** The position inside the world of the block at {@code (x, z)}. */
    public long fold(int x, int z) {
        long fx = x;
        long fz = z;
        if (loopsZ) {
            long laps = Math.floorDiv(fz - minZ, (long) widthZ);
            fz -= laps * widthZ;
            fx += laps * lapShiftX;
        }
        if (loopsX) {
            fx = minX + Math.floorMod(fx - minX, (long) widthX);
        }
        return pack((int) fx, (int) fz);
    }

    /**
     * The copy of the block at {@code (x, z)} nearest the block at
     * {@code (refX, refZ)}: where a player standing at the reference sees
     * that place.
     */
    public long nearestCopy(int x, int z, int refX, int refZ) {
        if (!loopsZ) {
            return pack((int) nearestX(x, refX), z);
        }
        long laps = Math.floorDiv((long) refZ - z + widthZ / 2, (long) widthZ);
        long bestX = nearestX(x - laps * lapShiftX, refX);
        long bestZ = z + laps * widthZ;
        long bestDistance = squared(bestX - refX, bestZ - refZ);
        // With a lap shift another lap along Z can bring X nearer, several laps away when X is the wider
        // loop: laps are tried outward from the nearest along Z until Z alone is farther than the best.
        for (long step = 1; ; step++) {
            boolean nearer = false;
            for (long k = laps - step; k <= laps + step; k += 2 * step) {
                long cz = z + k * widthZ;
                if (squared(0, cz - refZ) >= bestDistance) {
                    continue;
                }
                nearer = true;
                long cx = nearestX(x - k * lapShiftX, refX);
                long distance = squared(cx - refX, cz - refZ);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    bestX = cx;
                    bestZ = cz;
                }
            }
            if (!nearer) {
                return pack((int) bestX, (int) bestZ);
            }
        }
    }

    /**
     * The section of a detail level holding the folded copy of the section
     * {@code (sectionX, sectionZ)}, packed as {@link #pack}, or {@link
     * #NOT_WHOLE} when it is not one whole section once moved: it crosses an
     * edge of the world, or the move is not a whole number of sections (a
     * width or a lap shift that is not a multiple of the section's span).
     * Those sections are not drawn past the edge (plan exotic-worlds, D.3).
     */
    public long foldSection(int level, int sectionX, int sectionZ) {
        if (crossesEdge(level, sectionX, sectionZ)) {
            return NOT_WHOLE;
        }
        long span = span(level);
        long x0 = sectionX * span;
        long z0 = sectionZ * span;
        long fold = fold((int) x0, (int) z0);
        return movedSection(sectionX, sectionZ, x(fold) - x0, z(fold) - z0, span);
    }

    /**
     * Whether the section {@code (sectionX, sectionZ)} lies across an edge of
     * the world: part of it in one copy of the world, part in the next. Its
     * finer sections may each lie in one copy. A section inside one copy and
     * off the section grid there (a width or a lap shift its span does not
     * divide) does not cross an edge, and it is not drawn: its finer
     * sections are off the grid as well, down to the level whose span
     * divides that move, so the selection does not descend through it.
     */
    public boolean crossesEdge(int level, int sectionX, int sectionZ) {
        long span = span(level);
        long x0 = sectionX * span;
        long z0 = sectionZ * span;
        if (loopsZ) {
            long laps = Math.floorDiv(z0 - minZ, (long) widthZ);
            if (laps != Math.floorDiv(z0 + span - 1 - minZ, (long) widthZ)) {
                return true;
            }
            x0 += laps * lapShiftX;
        }
        return loopsX && Math.floorDiv(x0 - minX, (long) widthX) != Math.floorDiv(x0 + span - 1 - minX, (long) widthX);
    }

    /**
     * The copies of the section {@code (sectionX, sectionZ)} around the block
     * at {@code (refX, refZ)}: its nearest copy and those one lap from it on
     * each looping axis, each packed as {@link #pack}. Only the copies that
     * are one whole section inside one copy of the world are given.
     */
    public void sectionCopies(int level, int sectionX, int sectionZ, int refX, int refZ, LongConsumer copies) {
        long span = span(level);
        long half = span / 2;
        long cx = sectionX * span + half;
        long cz = sectionZ * span + half;
        long nearest = nearestCopy((int) cx, (int) cz, refX, refZ);
        for (int lapsZ = loopsZ ? -1 : 0; lapsZ <= (loopsZ ? 1 : 0); lapsZ++) {
            for (int lapsX = loopsX ? -1 : 0; lapsX <= (loopsX ? 1 : 0); lapsX++) {
                long dx = x(nearest) - cx + (long) lapsX * widthX - (long) lapsZ * lapShiftX;
                long dz = z(nearest) - cz + (long) lapsZ * widthZ;
                long copy = movedSection(sectionX, sectionZ, dx, dz, span);
                if (copy != NOT_WHOLE && foldSection(level, x(copy), z(copy)) != NOT_WHOLE) {
                    copies.accept(copy);
                }
            }
        }
    }

    /**
     * The squared distance in blocks from a point to the nearest copy of a
     * square of blocks, 0 inside it: {@code (x0, z0)} is the square's corner
     * of lowest coordinates. A null wrap is an endless world.
     */
    public static double boxDistanceSquared(WorldWrap wrap, double x0, double z0, double size, double px,
            double pz) {
        if (wrap == null) {
            return boxSquared(x0, z0, size, px, pz);
        }
        if (!wrap.loopsZ) {
            return wrap.boxAtLap(0, x0, z0, size, px, pz);
        }
        // The point's lap first, then laps outward until the square's distance along Z alone passes the best.
        double laps = Math.floor((pz - (z0 + size / 2)) / wrap.widthZ + 0.5);
        double best = wrap.boxAtLap(laps, x0, z0, size, px, pz);
        for (int step = 1; ; step++) {
            boolean nearer = false;
            for (double k = laps - step; k <= laps + step; k += 2 * step) {
                double cz = z0 + k * wrap.widthZ;
                double dz = Math.max(0, Math.max(cz - pz, pz - (cz + size)));
                if (dz * dz >= best) {
                    continue;
                }
                nearer = true;
                best = Math.min(best, wrap.boxAtLap(k, x0, z0, size, px, pz));
            }
            if (!nearer) {
                return best;
            }
        }
    }

    /** The squared distance from the point to the nearest copy along X of the square moved {@code laps} along Z. */
    private double boxAtLap(double laps, double x0, double z0, double size, double px, double pz) {
        double cz = z0 + laps * widthZ;
        double cx = x0 - laps * lapShiftX;
        if (!loopsX) {
            return boxSquared(cx, cz, size, px, pz);
        }
        double lapsX = Math.floor((px - (cx + size / 2)) / widthX + 0.5);
        double best = Double.MAX_VALUE;
        for (int a = -1; a <= 1; a++) {
            best = Math.min(best, boxSquared(cx + (lapsX + a) * widthX, cz, size, px, pz));
        }
        return best;
    }

    private static double boxSquared(double x0, double z0, double size, double px, double pz) {
        double dx = Math.max(0, Math.max(x0 - px, px - (x0 + size)));
        double dz = Math.max(0, Math.max(z0 - pz, pz - (z0 + size)));
        return dx * dx + dz * dz;
    }

    /** How far a view may reach, in blocks, and show each place of the world once at most: half the narrowest loop. */
    public int viewBlocks() {
        return Math.min(loopsX ? widthX : Integer.MAX_VALUE, loopsZ ? widthZ : Integer.MAX_VALUE) / 2;
    }

    private long nearestX(long x, long refX) {
        if (!loopsX) {
            return x;
        }
        long laps = Math.floorDiv(refX - x + widthX / 2, (long) widthX);
        return x + laps * widthX;
    }

    private static long squared(long dx, long dz) {
        return dx * dx + dz * dz;
    }

    private static long span(int level) {
        return (long) LodSection.SIZE << level;
    }

    private static long movedSection(int sectionX, int sectionZ, long dx, long dz, long span) {
        if (dx % span != 0 || dz % span != 0) {
            return NOT_WHOLE;
        }
        return pack((int) (sectionX + dx / span), (int) (sectionZ + dz / span));
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder(loopsX && loopsZ ? "torus" : "cylinder");
        if (loopsX) {
            text.append(", X from ").append(minX).append(" over ").append(widthX).append(" blocks");
        }
        if (loopsZ) {
            text.append(", Z from ").append(minZ).append(" over ").append(widthZ).append(" blocks");
        }
        if (lapShiftX != 0) {
            text.append(", X moves ").append(lapShiftX).append(" blocks a lap along Z");
        }
        return text.toString();
    }
}
