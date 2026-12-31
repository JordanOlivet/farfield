package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.client.StreamClient;
import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.config.RenderConfig;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.select.MeshJobs;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.RenderSettings;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * The selection drawn: takes the results of {@link SelectionThread}, and
 * applies one a slice a frame (ADR-148) to the sections drawn, the split
 * between the GPU and the CPU, the extents and the order of the meshes. The
 * last one applied whole is drawn meanwhile. Render thread.
 */
final class SectionSelection {

    /**
     * A selection's draw list is applied a slice a frame (ADR-148): resident
     * lookups, the GPU/CPU split and the extent took 3 to 12 ms a selection
     * in flight (25,000 sections, cache misses), a frame each time. The last
     * applied lists are drawn meanwhile.
     */
    private static final long APPLY_BUDGET_NANOS = 1_000_000L;
    private static final int FALLBACK_REASONS = 6;

    private final SectionSource source;
    private final ResidentSections resident;
    private final DrawnSections drawn;
    private final StaleSections stale;
    private final SelectionTrigger reselect;
    private final SelectionThread selectionThread;
    private final RevealDisc disc;
    private final FarCulling culling;
    private final WantedMeshes wants;
    private final MeshRequests requests;
    private final MeshUploads uploads;
    private final ViewFill fill;
    // Cached selection and per-frame scratch, reused to keep steady frames allocation-free.
    private final LongArrayList drawList = new LongArrayList();
    /** Sections whose mesh the last selection needs, in traversal order. */
    private final LongArrayList wanted = new LongArrayList();
    /** The sections of the selection being applied (ADR-148), {@link #drawn} once it is whole. */
    private LongOpenHashSet nextDrawn = new LongOpenHashSet();
    /** The noise preview setting the last selection ran with. */
    private boolean selectedPreview;
    private double lastSelectionDistance = -1;
    /**
     * The farthest drawn LOD geometry from the camera at the last selection,
     * in blocks (square sections cross the selection's radius): the packs'
     * LOD distance and the depth range follow it (ADR-140).
     */
    private double drawnExtent = RenderConfig.DEFAULT_DRAW_DISTANCE;
    /**
     * The farthest LOD geometry in the last applied draw list (preview sections included), in blocks
     * from the camera: unlike {@link #drawnExtent}, never the draw distance setting itself, which can
     * be far past anything drawn. Told to other mods (ADR-174).
     */
    private double geometryExtent;
    /**
     * The nearest drawn LOD geometry from the camera at the last selection,
     * in blocks, less the reselection step: the depth range's near plane
     * moves out to half of it (ADR-141).
     */
    private double drawnNearest;
    /** For the agent inbox (ADR-095): sections wanted in view by the last selection. */
    private int lastWantedInView;
    private boolean applying;
    private int applyCursor;
    private long applyTime;
    private double applyX;
    private double applyY;
    private double applyZ;
    private double applyExtentSq;
    private double applyNearestSq;
    private int applyOutdated;
    private long applyNanos;
    private int applyMinY;
    private int applyMaxY;
    /** This frame's end of a selection's apply, and its ordering and hand-off parts (worst-frame line). */
    private long finishNanos;
    private long finishOrderNanos;
    private long finishHandOffNanos;
    /** This frame's take of the preview's selection and its own selection (worst-frame line). */
    private long takeNanos;
    private long selectNanos;
    // Since the last stat line.
    int selections;
    /** Most sections a selection drew coarser than wanted since the last stat line. */
    int maxFallbacks;
    /** Most sections a selection drew as their children, waiting for their own mesh. */
    int maxFinerFallbacks;
    /** Most sections a selection drew from a copy older than the server's since the last stat line. */
    int maxOutdatedDrawn;
    /** Sections a selection split at most since the last report although too coarse to stand in (ADR-150). */
    private int maxTooCoarse;
    /** A few of those sections since the last stat line, with why (ADR-093). */
    private final List<String> fallbackReasons = new ArrayList<>();

    SectionSelection(SectionSource source, ResidentSections resident, DrawnSections drawn, StaleSections stale,
                     SelectionTrigger reselect, SelectionThread selectionThread, RevealDisc disc, FarCulling culling,
                     WantedMeshes wants, MeshRequests requests, MeshUploads uploads, ViewFill fill) {
        this.source = source;
        this.resident = resident;
        this.drawn = drawn;
        this.stale = stale;
        this.reselect = reselect;
        this.selectionThread = selectionThread;
        this.disc = disc;
        this.culling = culling;
        this.wants = wants;
        this.requests = requests;
        this.uploads = uploads;
        this.fill = fill;
    }

    double drawnExtent() {
        return drawnExtent;
    }

    double geometryExtent() {
        return geometryExtent;
    }

    double drawnNearest() {
        return drawnNearest;
    }

    /** Whether the last selection draws a section. */
    boolean draws(long key) {
        return drawList.contains(key);
    }

    /** Whether the last selection wants a section's mesh. */
    boolean wants(long key) {
        return wanted.contains(key);
    }

    int wantedInView() {
        return lastWantedInView;
    }

    void clear() {
        drawList.clear();
        wanted.clear();
        applying = false;
    }

    void beginFrame() {
        finishNanos = 0;
        finishOrderNanos = 0;
        takeNanos = 0;
        selectNanos = 0;
        finishHandOffNanos = 0;
    }

    /** The draw distance now, in blocks: another one, or the preview switched, asks for a selection. */
    void follow(double distance) {
        if (distance != lastSelectionDistance) {
            lastSelectionDistance = distance;
            reselect.ask();
        }
        if (source.previewShown() != selectedPreview) {
            reselect.ask();
        }
    }

    /** This frame's part: a slice of the selection being applied, or a new one when it is due. */
    void update(ClientLevel level, Vec3 cam, Vector3f look, long frameStart, LodWorld world, StreamClient stream) {
        long takeStart = System.nanoTime();
        if (selectionThread.take()) {
            reselect.ask(); // a new selection result: drawn with the next selection
        }
        takeNanos = System.nanoTime() - takeStart;
        if (applying) {
            continueApply(System.nanoTime() + APPLY_BUDGET_NANOS, stream);
        } else if (reselect.due(cam, look, frameStart)) {
            long selectStart = System.nanoTime();
            select(level, cam, look, frameStart, world, stream);
            selectNanos = System.nanoTime() - selectStart;
        }
    }

    private void select(ClientLevel level, Vec3 cam, Vector3f look, long now, LodWorld world, StreamClient stream) {
        long start = System.nanoTime();
        reselect.started(cam, look, now);
        selections++;
        if (FrameProbe.enabled()) {
            FrameProbe.note("select");
        }
        drawList.clear();
        wanted.clear();
        // The selection runs on its own thread (ADR-143, ADR-147): its last result is drawn, and the next
        // one starts with what the render thread knows now.
        selectedPreview = source.previewShown();
        selectionThread.take();
        if (selectionThread.idle()) {
            selectionThread.start(level, cam, world, stream, lastSelectionDistance, selectedPreview);
        }
        SelectionThread.Result p = selectionThread.result();
        disc.selected(p.askedAt, p.realHole, p.previewHole, p.holeWhy);
        drawList.addAll(p.realDraw);
        wanted.addAll(p.realWant);
        maxFallbacks = Math.max(maxFallbacks, p.fallbacks);
        maxTooCoarse = Math.max(maxTooCoarse, p.tooCoarse);
        for (String reason : p.reasons) {
            if (fallbackReasons.size() < FALLBACK_REASONS) {
                fallbackReasons.add(reason);
            }
        }
        maxFinerFallbacks = Math.max(maxFinerFallbacks, p.finerFallbacks);
        // The preview stays under a level lock, locked the same way: on a server most of the
        // far view is preview, and without it the lock left only the stored terrain nearby.
        if (selectedPreview && p.preview) {
            drawList.addAll(p.draw);
            wanted.addAll(p.want);
        }
        // What the selection relied on to descend stays resident: the evictions ask these sets (ADR-147);
        // marking each of their tens of thousands of sections at every selection cost the render thread.
        resident.relyOn(p.realRelied, p.relied);
        beginApply(cam, now);
        applyMinY = level.getMinBuildHeight();
        applyMaxY = level.getMaxBuildHeight();
        applyNanos = System.nanoTime() - start;
        continueApply(start + APPLY_BUDGET_NANOS, stream);
    }

    private void beginApply(Vec3 cam, long now) {
        culling.beginSplit(cam, selectionThread.locked());
        nextDrawn.clear();
        applying = true;
        applyCursor = 0;
        applyTime = now;
        applyX = cam.x;
        applyY = cam.y;
        applyZ = cam.z;
        applyExtentSq = 0;
        applyNearestSq = Double.MAX_VALUE;
        applyOutdated = 0;
        disc.beginApply();
    }

    /** Applies the selection's draw list until {@code deadline}, then whole: the lists swapped in. */
    private void continueApply(long deadline, StreamClient stream) {
        long start = System.nanoTime();
        int n = drawList.size();
        int i = applyCursor;
        while (i < n) {
            long key = drawList.getLong(i++);
            int size = LodSection.SIZE << PreviewLayer.drawLevel(key);
            double x0 = LodKey.x(key) * (double) size - applyX;
            double y0 = LodKey.y(key) * (double) size - applyY;
            double z0 = LodKey.z(key) * (double) size - applyZ;
            double fx = Math.max(Math.abs(x0), Math.abs(x0 + size));
            double fy = Math.max(Math.abs(y0), Math.abs(y0 + size));
            double fz = Math.max(Math.abs(z0), Math.abs(z0 + size));
            // In 3D (ADR-141): far above the ground, the horizontal extent alone put the far plane short.
            applyExtentSq = Math.max(applyExtentSq, fx * fx + fy * fy + fz * fz);
            double nx = Math.max(0, Math.max(x0, -(x0 + size)));
            double ny = Math.max(0, Math.max(y0, -(y0 + size)));
            double nz = Math.max(0, Math.max(z0, -(z0 + size)));
            double nearSq = nx * nx + ny * ny + nz * nz;
            applyNearestSq = Math.min(applyNearestSq, nearSq);
            Resident r = resident.get(key);
            if (r != null) {
                resident.used(r, applyTime);
                if (r.quadCount > 0) {
                    disc.drawnAt(nearSq);
                }
            }
            if (disc.shows(nearSq)) {
                if (r != null) {
                    r.drawnOnce = true;
                }
                nextDrawn.add(key);
                culling.split(key, r, size);
            }
            // A drawn copy older than the server's: fetched with the meshes this selection wants, not
            // after the whole background queue; the preview already hides itself for the newer data,
            // so the old copy can leave a hole where the new chunks are (ADR-074).
            if (stream != null && !PreviewLayer.isPreview(key) && stream.needsFetch(source.fold(key))) {
                stale.mark(key, MeshJobs.SERVER_NEWER);
                applyOutdated++;
            }
            if ((i & 255) == 0 && System.nanoTime() > deadline) {
                break;
            }
        }
        applyCursor = i;
        applyNanos += System.nanoTime() - start;
        if (i >= n) {
            finishApply(stream);
        }
    }

    private void finishApply(StreamClient stream) {
        long start = System.nanoTime();
        applying = false;
        maxOutdatedDrawn = Math.max(maxOutdatedDrawn, applyOutdated);
        LongOpenHashSet drawnBefore = drawn.replace(nextDrawn, applyMinY, applyMaxY);
        nextDrawn = drawnBefore;
        culling.endSplit();
        // The camera moves up to the reselection distance before the next selection.
        drawnExtent = Math.min(ViewFrustum.MAX_DISTANCE * 4, Math.max(lastSelectionDistance, Math.sqrt(applyExtentSq))
                + Math.sqrt(SelectionTrigger.RESELECT_DISTANCE_SQ));
        geometryExtent = applyExtentSq == 0 ? 0
                : Math.min(drawnExtent, Math.sqrt(applyExtentSq) + Math.sqrt(SelectionTrigger.RESELECT_DISTANCE_SQ));
        drawnNearest = applyNearestSq == Double.MAX_VALUE ? 0
                : Math.max(0, Math.sqrt(applyNearestSq) - Math.sqrt(SelectionTrigger.RESELECT_DISTANCE_SQ));
        if (FrameProbe.enabled()) {
            LongIterator added = drawn.iterator();
            while (added.hasNext()) {
                long k = added.nextLong();
                if (!drawnBefore.contains(k)) {
                    FrameProbe.note("+" + DrawnSections.probeName(k));
                }
            }
            LongIterator removed = drawnBefore.iterator();
            while (removed.hasNext()) {
                long k = removed.nextLong();
                if (!drawn.contains(k)) {
                    FrameProbe.note("-" + DrawnSections.probeName(k));
                }
            }
        }
        Vec3 cam = new Vec3(applyX, applyY, applyZ);
        long now = applyTime;
        long orderStart = System.nanoTime();
        int inView = wants.order(wanted, cam, selectionThread.detail());
        finishOrderNanos = System.nanoTime() - orderStart;
        lastWantedInView = inView;
        if (stream != null) {
            stream.newSelection();
            stream.setDetail(selectionThread.detail()); // the server pushes each level where it is drawn
        }
        fill.selected(now, inView, requests.size() == 0);
        uploads.selectionApplied(applyTime);
        long handOffStart = System.nanoTime();
        finishHandOffNanos = 0;
        disc.findHandOffHole(cam);
        finishHandOffNanos = System.nanoTime() - handOffStart;
        disc.update(applyTime);
        finishNanos = System.nanoTime() - start;
        applyNanos += System.nanoTime() - start;
        reselect.took(applyNanos);
    }

    /** This frame's times, for the line of the longest frame. */
    String frameTimes() {
        return ", preview selection taken " + takeNanos / 1000 + " us, selected " + selectNanos / 1000 + " us"
                + ", selection applied " + finishNanos / 1000 + " us (ordered " + finishOrderNanos / 1000
                + ", hand-off " + finishHandOffNanos / 1000 + ")";
    }

    void logFallbacks() {
        if (RenderSettings.performanceLogs() && (!fallbackReasons.isEmpty() || maxTooCoarse > 0)) {
            Farfield.LOG.info("LOD coarse fallbacks, a few: {}; at most {} sections a selection too coarse to stand"
                    + " in, split anyway", String.join("; ", fallbackReasons), maxTooCoarse);
        }
    }

    void resetCounts() {
        fallbackReasons.clear();
        maxFallbacks = 0;
        maxTooCoarse = 0;
        maxFinerFallbacks = 0;
        maxOutdatedDrawn = 0;
        selections = 0;
    }
}
