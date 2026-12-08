package io.lakio.farfield.core.select;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;

import java.util.function.LongConsumer;
import java.util.function.LongPredicate;

/**
 * Chooses which LOD sections to draw around a camera: an octree descent
 * from the coarsest level, splitting a section into its eight children when
 * the camera is closer than {@code detail} times its size. A renderer gets
 * a screen-space criterion from {@code detail = focal length in pixels /
 * (32 * voxel pixels)}: a section splits when its voxels would exceed that
 * many pixels at its nearest point.
 *
 * <p>Coverage while meshes stream in: a section descends only when all its
 * existing children are ready to draw; otherwise it draws itself (if ready)
 * and asks for the missing children. A section that already descended in the
 * previous selection keeps descending when a child is not ready (a child
 * being remeshed keeps its old mesh, so it is ready), unless its own mesh
 * draws something in that child's octant: then the child is new terrain the
 * parent already shows (a server's mirror fetches the coarse levels first,
 * ADR-074), and descending would leave a hole until the child is fetched and
 * meshed. When the parent shows nothing there, descending keeps the area fine
 * instead of flashing it to the coarse level. The other way, a section far
 * enough to draw itself but not meshed yet draws its children meanwhile when
 * they all are (ADR-076). Sections absent from the store are air and
 * skipped. A section across the edge of a world that wraps around ({@link
 * Sections#crossing}) is never drawn: its children stand for it.
 */
public final class LodSelector {

    /** Whether a section above level 0 has children and all its existing children are ready. */
    private static boolean childrenReady(long key, Sections sections) {
        int level = LodKey.level(key);
        if (level == 0) {
            return false;
        }
        int x = LodKey.x(key) * 2;
        int y = LodKey.y(key) * 2;
        int z = LodKey.z(key) * 2;
        boolean any = false;
        for (int i = 0; i < 8; i++) {
            long child = LodKey.pack(level - 1, x + (i & 1), y + (i >> 2), z + ((i >> 1) & 1));
            if (sections.exists(child)) {
                if (!sections.ready(child)) {
                    return false;
                }
                any = true;
            }
        }
        return any;
    }

    private final int levels;
    private double detail;
    /** Sections outside the view split at {@link #outsideDetail} at most; null: every section at {@link #detail}. */
    private LongPredicate inView;
    /**
     * Sections the game draws whole itself: never a hole (ADR-164). The
     * renderer meshes them last (they show nothing), and the reveal's disc
     * waited for them (20 s after a join on the user's pack, 2026-11-16).
     */
    private LongPredicate drawnByGame;
    private double outsideDetail = Double.MAX_VALUE;
    private int fallbacks;
    private int finerFallbacks;
    private int tooCoarse;
    /** Holes nearer than this horizontally are not counted: the game's own chunks draw there (ADR-153). */
    private double holeFloor;
    private double nearestHole = Double.POSITIVE_INFINITY;
    /** The nearest hole's key and whether it was a section not known yet, for the logs. */
    private long nearestHoleKey;
    private boolean nearestHolePending;
    /** Whether sections not known yet count as holes ({@link Sections#pending}); off outside a reveal. */
    private boolean pendingHoles;
    /**
     * A section stands in for children not meshed yet only when its voxels are
     * at most this many levels coarser than what its distance wants (ADR-150);
     * a coarser one descends anyway: its ready children draw, nothing where
     * they are not. Level-14 sections over a new world's spawn drew blocks of
     * thousands of blocks around the player, and level-3 ones at a generation
     * front coarse patches over the preview's finer terrain.
     */
    public static final int MAX_FALLBACK_LEVELS = 2;
    /** Why sections were drawn coarser than wanted in the last selection, a few of them (ADR-093). */
    private final java.util.List<String> fallbackReasons = new java.util.ArrayList<>();
    private static final int FALLBACK_REASONS = 4;
    /** A diagnostic lock: no section drawn finer than this level, or -1 for the usual split. */
    private int forcedLevel = -1;
    /** Sections that descended in the previous selection, and in the current one. */
    // Primitive sets (ADR-143): a LodKey's Long hash put many keys of a selection in one bin of a HashSet,
    // which turned into trees, a tenth of a selection's time at a large distance.
    private io.lakio.farfield.core.util.LongSet descended = new io.lakio.farfield.core.util.LongSet();
    private io.lakio.farfield.core.util.LongSet descending = new io.lakio.farfield.core.util.LongSet();
    /** The height of the selection running, for the sections that split whatever the store holds. */
    private int selectedMinY;
    private int selectedMaxY;

    /**
     * @param levels number of levels (0 to {@code levels - 1})
     * @param detail split distance in section sizes: a level-L section
     *               ({@code 32 << L} blocks) splits when closer than
     *               {@code detail * (32 << L)} blocks
     */
    public LodSelector(int levels, double detail) {
        this.levels = levels;
        this.detail = detail;
    }

    public double detail() {
        return detail;
    }

    /** Sets the split distance in section sizes (see the constructor). */
    public void setDetail(double detail) {
        this.detail = detail;
    }

    /**
     * Sections {@code inView} rejects split at {@code detail} at most: a
     * zoomed view (a spyglass) raises the detail of what it shows, not of
     * everything around (ADR-063). Null for every section at the same detail.
     */
    public void setOutsideView(LongPredicate inView, double detail) {
        this.inView = inView;
        this.outsideDetail = detail;
    }

    /**
     * Locks the selection at one level (a diagnostic, {@code /farfield debug
     * level}): no section splits finer than it, so what the usual split draws
     * at that level far away stays at it up close; farther, coarser levels
     * as usual, over the whole distance. -1 unlocks.
     */
    public void setForcedLevel(int level) {
        forcedLevel = level < 0 ? -1 : Math.min(level, levels - 1);
    }

    public int forcedLevel() {
        return forcedLevel;
    }

    /** Sections the last selection drew coarser than wanted, waiting for a child mesh. */
    /**
     * A few sections the last selection drew coarser than wanted, each with
     * the children that kept it from splitting and why.
     */
    public java.util.List<String> fallbackReasons() {
        return fallbackReasons;
    }

    public int fallbacks() {
        return fallbacks;
    }

    /** Sections the last selection drew as their children, waiting for their own mesh. */
    public int finerFallbacks() {
        return finerFallbacks;
    }

    /** Sections the game draws whole itself, never counted as holes (ADR-164); null for none. */
    public void setDrawnByGame(LongPredicate drawn) {
        drawnByGame = drawn;
    }

    /** Holes nearer than {@code blocks} horizontally are not counted (the game's own chunks, ADR-153). */
    public void setHoleFloor(double blocks) {
        holeFloor = blocks;
    }

    /** Whether sections not known yet count as holes (ADR-153): asked only while a renderer reveals its disc. */
    public void setPendingHoles(boolean on) {
        pendingHoles = on;
    }

    /**
     * The distance of the nearest section in view the last selection drew
     * nothing for (ADR-153): it exists, is not meshed, and neither a coarser
     * section nor its children stand in. Positive infinity for none.
     */
    public double nearestHole() {
        return nearestHole;
    }

    /** What the nearest hole was, for the logs: its key and why ("not known yet", "not meshed"). */
    public String nearestHoleWhy() {
        return nearestHole == Double.POSITIVE_INFINITY ? "none"
                : LodKey.toString(nearestHoleKey) + (nearestHolePending ? " not known yet" : " not meshed");
    }

    /** Sections the last selection split although children were not meshed: too coarse to stand in (ADR-150). */
    public int tooCoarse() {
        return tooCoarse;
    }

    /** What the store and the mesh cache know about sections. */
    public interface Sections {
        /** True if the store has the section (it holds non-air voxels). */
        boolean exists(long key);

        /** True if the section's mesh is on the GPU. */
        boolean ready(long key);

        /**
         * True if whether the section exists is not known yet (its data has
         * not come: a preview tile not built, a server's region index not
         * received): something may show there soon (ADR-153).
         */
        default boolean pending(long key) {
            return false;
        }

        /**
         * The octants of a ready section its mesh draws something in, one bit
         * per child ({@code x | z << 1 | y << 2}); 0 when not known.
         */
        default int octants(long key) {
            return 0;
        }

        /**
         * True if the section lies across the edge of a world that wraps
         * around (roadmap R-23): it is not one section of the store, so it is
         * never drawn and always split, down to the level whose sections fit
         * the world.
         */
        default boolean crossing(long key) {
            return false;
        }
    }

    /**
     * @param minY      lowest block Y of the dimension
     * @param maxY      highest block Y (exclusive)
     * @param maxDistance horizontal draw distance in blocks
     * @param draw      receives the sections to draw
     * @param want      receives the sections whose mesh is needed
     */
    public void select(double camX, double camY, double camZ, int minY, int maxY, double maxDistance,
                       Sections sections, LongConsumer draw, LongConsumer want) {
        fallbacks = 0;
        finerFallbacks = 0;
        tooCoarse = 0;
        nearestHole = Double.POSITIVE_INFINITY;
        fallbackReasons.clear();
        descending.clear();
        selectedMinY = minY;
        selectedMaxY = maxY;
        int top = levels - 1;
        int size = LodSection.SIZE << top;
        int x0 = Math.floorDiv((int) Math.floor(camX - maxDistance), size);
        int x1 = Math.floorDiv((int) Math.floor(camX + maxDistance), size);
        int z0 = Math.floorDiv((int) Math.floor(camZ - maxDistance), size);
        int z1 = Math.floorDiv((int) Math.floor(camZ + maxDistance), size);
        int y0 = Math.floorDiv(minY, size);
        int y1 = Math.floorDiv(maxY - 1, size);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    visit(LodKey.pack(top, x, y, z), camX, camY, camZ, maxDistance, sections, draw, want);
                }
            }
        }
        io.lakio.farfield.core.util.LongSet previous = descended;
        descended = descending;
        descending = previous;
    }

    private void visit(long key, double camX, double camY, double camZ, double maxDistance, Sections sections,
                       LongConsumer draw, LongConsumer want) {
        if (sections.crossing(key)) {
            visitCrossing(key, camX, camY, camZ, maxDistance, sections, draw, want);
            return;
        }
        if (!sections.exists(key)) {
            if (pendingHoles && sections.pending(key)) {
                pendingHole(key, camX, camY, camZ, maxDistance);
            }
            return;
        }
        int level = LodKey.level(key);
        int size = LodSection.SIZE << level;
        double minX = (double) LodKey.x(key) * size;
        double minY = (double) LodKey.y(key) * size;
        double minZ = (double) LodKey.z(key) * size;
        double dx = Math.max(0, Math.max(minX - camX, camX - (minX + size)));
        double dz = Math.max(0, Math.max(minZ - camZ, camZ - (minZ + size)));
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal > maxDistance) {
            return;
        }
        double dy = Math.max(0, Math.max(minY - camY, camY - (minY + size)));
        double distance = Math.sqrt(horizontal * horizontal + dy * dy);
        double split = inView != null && outsideDetail < detail && !inView.test(key) ? outsideDetail : detail;
        int notReady = 0;
        long firstNotReady = 0;
        if (level > Math.max(0, forcedLevel) && distance < split * size) {
            int x = LodKey.x(key) * 2;
            int y = LodKey.y(key) * 2;
            int z = LodKey.z(key) * 2;
            for (int i = 0; i < 8; i++) {
                long child = LodKey.pack(level - 1, x + (i & 1), y + (i >> 2), z + ((i >> 1) & 1));
                if (sections.exists(child) && !sections.ready(child)) {
                    want.accept(child);
                    // A child not meshed whose own children all are lets the descent through: they
                    // draw for it, finer, instead of this whole section flashing coarse (ADR-093).
                    if (!childrenReady(child, sections)) {
                        if (notReady == 0) {
                            firstNotReady = child;
                        }
                        notReady |= 1 << i;
                    }
                }
            }
            // Too coarse to stand in for them (ADR-150): its ready children draw, a hole where they are not.
            boolean coarse = notReady != 0 && distance * (1 << MAX_FALLBACK_LEVELS) < split * size;
            tooCoarse += coarse ? 1 : 0;
            // A parent not ready draws nothing anywhere: its ready children are better than a hole.
            if (notReady == 0 || coarse || descended.contains(key)
                    && (!sections.ready(key) || (notReady & sections.octants(key)) == 0)) {
                descending.add(key);
                for (int i = 0; i < 8; i++) {
                    visit(LodKey.pack(level - 1, x + (i & 1), y + (i >> 2), z + ((i >> 1) & 1)),
                            camX, camY, camZ, maxDistance, sections, draw, want);
                }
                return;
            }
        }
        if (sections.ready(key)) {
            if (level > 0 && distance < split * size) {
                fallbacks++;
                if (fallbackReasons.size() < FALLBACK_REASONS && notReady != 0) {
                    fallbackReasons.add(LodKey.toString(key) + " for " + Integer.bitCount(notReady)
                            + " children not meshed (" + LodKey.toString(firstNotReady) + (Integer.bitCount(notReady) > 1
                            ? ", ..." : "") + "), " + (descended.contains(key)
                            ? "split before, its mesh draws their octants" : "not split in the last selection"));
                }
            }
            draw.accept(key);
            return;
        }
        want.accept(key);
        // Not meshed yet, while its children are: they draw meanwhile, finer than wanted. On a
        // server's mirror the children arrive first (ADR-075), so moving away from terrain seen
        // up close found its parent never meshed, and the area vanished until it was.
        if (level > Math.max(0, forcedLevel)) {
            int x = LodKey.x(key) * 2;
            int y = LodKey.y(key) * 2;
            int z = LodKey.z(key) * 2;
            boolean any = false;
            boolean all = true;
            for (int i = 0; i < 8 && all; i++) {
                long child = LodKey.pack(level - 1, x + (i & 1), y + (i >> 2), z + ((i >> 1) & 1));
                if (sections.exists(child)) {
                    all = sections.ready(child);
                    any = true;
                }
            }
            if (any && all) {
                finerFallbacks++;
                for (int i = 0; i < 8; i++) {
                    long child = LodKey.pack(level - 1, x + (i & 1), y + (i >> 2), z + ((i >> 1) & 1));
                    if (sections.exists(child)) {
                        draw.accept(child);
                    }
                }
                return;
            }
        }
        // Nothing drawn there: a hole, the edge of the disc the renderer reveals (ADR-153).
        hole(key, size, horizontal, distance, false);
    }

    /**
     * A section across the edge of a world that wraps around: its children are
     * visited in its place, those within the distance and the dimension's
     * height (the store is not asked, so nothing else bounds the descent).
     */
    private void visitCrossing(long key, double camX, double camY, double camZ, double maxDistance,
                               Sections sections, LongConsumer draw, LongConsumer want) {
        int level = LodKey.level(key);
        int size = LodSection.SIZE << level;
        double minX = (double) LodKey.x(key) * size;
        double minY = (double) LodKey.y(key) * size;
        double minZ = (double) LodKey.z(key) * size;
        double dx = Math.max(0, Math.max(minX - camX, camX - (minX + size)));
        double dz = Math.max(0, Math.max(minZ - camZ, camZ - (minZ + size)));
        if (level == 0 || dx * dx + dz * dz > maxDistance * maxDistance || minY >= selectedMaxY
                || minY + size <= selectedMinY) {
            return;
        }
        int x = LodKey.x(key) * 2;
        int y = LodKey.y(key) * 2;
        int z = LodKey.z(key) * 2;
        for (int i = 0; i < 8; i++) {
            visit(LodKey.pack(level - 1, x + (i & 1), y + (i >> 2), z + ((i >> 1) & 1)),
                    camX, camY, camZ, maxDistance, sections, draw, want);
        }
    }

    /**
     * A hole at {@code distance}: kept when it is the nearest so far, in view,
     * and reaches past the floor; one over the floor counts at the floor.
     */
    private void hole(long key, int size, double horizontal, double distance, boolean pending) {
        if (horizontal + size * 1.5 < holeFloor || Math.max(distance, holeFloor) >= nearestHole
                || inView != null && !inView.test(key) || drawnByGame != null && drawnByGame.test(key)) {
            return;
        }
        nearestHole = Math.max(distance, holeFloor);
        nearestHoleKey = key;
        nearestHolePending = pending;
    }

    /** A section not known yet, as a hole (ADR-153). */
    private void pendingHole(long key, double camX, double camY, double camZ, double maxDistance) {
        int size = LodSection.SIZE << LodKey.level(key);
        double minX = (double) LodKey.x(key) * size;
        double minY = (double) LodKey.y(key) * size;
        double minZ = (double) LodKey.z(key) * size;
        double dx = Math.max(0, Math.max(minX - camX, camX - (minX + size)));
        double dz = Math.max(0, Math.max(minZ - camZ, camZ - (minZ + size)));
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal > maxDistance) {
            return;
        }
        double dy = Math.max(0, Math.max(minY - camY, camY - (minY + size)));
        hole(key, size, horizontal, Math.sqrt(horizontal * horizontal + dy * dy), true);
    }
}
