package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.client.LodWorldProvider;
import io.lakio.farfield.client.StreamClient;
import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.select.LodSelector;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.RenderSettings;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.LongPredicate;

/**
 * The selection of the sections to draw and to mesh, real and preview, on a
 * thread of its own (ADR-143, ADR-147): the render thread starts one with
 * what it knows then, and takes its result once it is there. The selectors'
 * settings change only while none runs. Render thread, but for the job.
 */
final class SelectionThread {

    private final SectionSource source;
    private final PreviewLayer previewLayer;
    private final ResidentSections resident;
    private final ViewFrustum view;
    private final CompiledSections compiled;
    private final SelectionTrigger reselect;
    private final RevealDisc disc;
    private final LodSelector selector = new LodSelector(LodWorld.LEVELS, 4.0);
    /**
     * The preview's selection, on a thread of its own (ADR-143): at a large
     * distance it walked tens of thousands of preview sections, 5 to 25 ms of
     * the render thread at each selection. Its last result is drawn with each
     * selection of the real sections; a new one starts with them.
     */
    private final ExecutorService previewSelector =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "farfield-preview-selection");
                t.setDaemon(true);
                return t;
            });
    private Future<Result> previewJob;
    /** Bumped when a running preview selection's result no longer applies (another world, the preview off). */
    private int previewGeneration;
    private Result previewResult = new Result(0);
    /** The detail and level lock the next selection takes (set on its thread at its start, ADR-147). */
    private double wantedDetail = Double.NaN;
    private int wantedForcedLevel = -1;
    /** Detail of the options' field of view, unzoomed: sections outside the view split at it at most. */
    private double outsideDetail = Double.MAX_VALUE;
    private double pendingDetail = 1e-9;
    private double loggedDetail = 1e-9;
    private boolean previewFailureLogged;
    /** The longest preview selection on its thread since the last stat line (ADR-143). */
    private long previewSelectNanos;

    SelectionThread(SectionSource source, PreviewLayer previewLayer, ResidentSections resident, ViewFrustum view,
                    CompiledSections compiled, SelectionTrigger reselect, RevealDisc disc) {
        this.source = source;
        this.previewLayer = previewLayer;
        this.resident = resident;
        this.view = view;
        this.compiled = compiled;
        this.reselect = reselect;
        this.disc = disc;
    }

    /** A selection's result: preview keys to draw and to mesh, and those it relied on as ready. */
    static final class Result {
        final int generation;
        final LongArrayList draw = new LongArrayList();
        final LongArrayList want = new LongArrayList();
        final LongOpenHashSet relied = new LongOpenHashSet();
        /** The real sections' part (ADR-147): drawn, wanted, relied on, and the selector's fallbacks. */
        final LongArrayList realDraw = new LongArrayList();
        final LongArrayList realWant = new LongArrayList();
        final LongOpenHashSet realRelied = new LongOpenHashSet();
        int fallbacks;
        int finerFallbacks;
        int tooCoarse;
        /** The nearest hole in view of the real and the preview selection (ADR-153); NaN before a selection ran. */
        double realHole = Double.NaN;
        double previewHole = Double.NaN;
        String holeWhy = "";
        final List<String> reasons = new ArrayList<>();
        boolean preview;
        long nanos;
        /** When it was asked, with the camera then (nanoTime); 0 for none ran. */
        long askedAt;

        Result(int generation) {
            this.generation = generation;
        }

        private long fingerprint;
        private boolean fingerprinted;

        /** What tells two results apart: the keys drawn and wanted, in order; computed once. */
        long fingerprint() {
            if (fingerprinted) {
                return fingerprint;
            }
            fingerprinted = true;
            long h = draw.size() * 31L + want.size() + realDraw.size() * 961L + realWant.size() * 29791L;
            for (int i = 0, n = realDraw.size(); i < n; i++) {
                h = h * 0x9E3779B97F4A7C15L + realDraw.getLong(i);
            }
            for (int i = 0, n = realWant.size(); i < n; i++) {
                h = h * 0x9E3779B97F4A7C15L + realWant.getLong(i);
            }
            for (int i = 0, n = draw.size(); i < n; i++) {
                h = h * 0x9E3779B97F4A7C15L + draw.getLong(i);
            }
            for (int i = 0, n = want.size(); i < n; i++) {
                h = h * 0x9E3779B97F4A7C15L + want.getLong(i);
            }
            fingerprint = h;
            return h;
        }
    }

    /** The detail the last selection ran with, in section sizes. */
    double detail() {
        return selector.detail();
    }

    /** Whether the last selection ran with a level lock: not the setting, which the next one takes. */
    boolean locked() {
        return selector.forcedLevel() >= 0;
    }

    void followLevelLock() {
        if (RenderSettings.forcedLevel() != wantedForcedLevel) {
            wantedForcedLevel = RenderSettings.forcedLevel(); // the level lock, a diagnostic: the next selection takes it
            reselect.ask();
        }
    }

    /** Another world: a running selection's result is dropped, the last one too. */
    void clear() {
        previewGeneration++;
        previewJob = null;
        previewResult = new Result(previewGeneration);
    }

    /** Whether no selection runs. */
    boolean idle() {
        return previewJob == null;
    }

    /** The last result taken. */
    Result result() {
        return previewResult;
    }

    /** The longest selection since the last call. */
    long takeLongestNanos() {
        long nanos = previewSelectNanos;
        previewSelectNanos = 0;
        return nanos;
    }

    /**
     * Screen-space level of detail: a section of S blocks at distance D
     * covers about {@code S * focal / D} pixels, so its 32 voxels stay under
     * {@code voxelPixels} each while {@code D > S * focal / (32 * voxelPixels)}.
     */
    void updateDetail(Minecraft mc, Matrix4f projection) {
        // A spyglass narrows the projection, not the options' field of view: what lies
        // outside the narrow view keeps the detail of the usual one (ADR-063).
        double fov = Math.toRadians(Math.max(1, mc.options.fov().get()));
        double usualFocal = mc.getWindow().getHeight() / 2.0 / Math.tan(fov / 2);
        outsideDetail = Math.max(1, usualFocal / (LodSection.SIZE * RenderSettings.voxelPixels()));
        float focal = mc.getWindow().getHeight() * Math.abs(projection.m11()) / 2;
        if (!Float.isFinite(focal) || focal <= 0) {
            return; // degenerate projection (seen on the first frame): keep the last detail
        }
        // Never coarser than the options' field of view (ADR-145): sprinting and flying widen the
        // projection, and each start or stop of a sprint moved the detail by half (7.5 to 4.7 and back
        // in the user's pack), every section's level with it: 15,000 meshes again each 10 s in flight.
        // A spyglass, narrower, still raises it (ADR-063).
        focal = (float) Math.max(focal, usualFocal);
        double detail = Math.max(1, focal / (LodSection.SIZE * RenderSettings.voxelPixels()));
        // A value must hold for two frames: the first frame's projection can be off
        // (seen at 20 times the right detail), which would request level-0 meshes for nothing.
        if (Math.abs(detail - pendingDetail) > pendingDetail * 0.02) {
            pendingDetail = detail;
            return;
        }
        double current = Double.isNaN(wantedDetail) ? selector.detail() : wantedDetail;
        if (Math.abs(detail - current) > current * 0.02) {
            wantedDetail = detail; // the next selection takes it (ADR-147)
            reselect.ask();
            if (Math.abs(detail - loggedDetail) > loggedDetail * 0.1) {
                loggedDetail = detail;
                if (RenderSettings.performanceLogs()) {
                    Farfield.LOG.info("LOD detail: {} px per voxel, focal {} px (window height {}, projection m11 {}),"
                                    + " sections split within {} section sizes", RenderSettings.voxelPixels(), focal,
                            mc.getWindow().getHeight(), projection.m11(), String.format("%.1f", detail));
                }
            }
        }
    }

    /**
     * Starts a preview selection on its thread with what the render thread
     * knows now: the preview sections resident, the frustum, the camera and
     * the settings. Render thread, no preview selection running.
     */
    void start(ClientLevel level, Vec3 cam, LodWorld worldAt, StreamClient streamAt,
               double distance, boolean preview) {
        LongOpenHashSet ready = resident.previewKeys().clone(); // an array copy: walking the residents cost a millisecond
        LongOpenHashSet realReady = resident.realKeys().clone();
        Long2IntOpenHashMap octants = resident.realOctants().clone();
        FrustumIntersection viewThen = new FrustumIntersection(new Matrix4f(view.cullMatrix));
        double cx = cam.x;
        double cy = cam.y;
        double cz = cam.z;
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        int generation = previewGeneration;
        long askedAt = System.nanoTime();
        // The selectors' settings, set here while no selection runs (ADR-147).
        if (!Double.isNaN(wantedDetail)) {
            selector.setDetail(wantedDetail);
        }
        selector.setForcedLevel(wantedForcedLevel);
        LongPredicate viewed = key -> {
            int size = LodSection.SIZE << PreviewLayer.drawLevel(key);
            float x = (float) (LodKey.x(key) * (double) size - cx);
            float y = (float) (LodKey.y(key) * (double) size - cy);
            float z = (float) (LodKey.z(key) * (double) size - cz);
            return ViewFrustum.inFrustum(viewThen, x, y, z, size);
        };
        selector.setOutsideView(viewed, outsideDetail);
        previewLayer.setDetail(selector.detail());
        RenderSettings.setSplitDetail(selector.detail()); // the integrated server's preview order (ADR-152)
        previewLayer.setForcedLevel(wantedForcedLevel);
        previewLayer.setOutsideView(viewed, outsideDetail);
        int gameDistance = Minecraft.getInstance().options.getEffectiveRenderDistance();
        double holeFloor = gameDistance * 16.0;
        selector.setHoleFloor(holeFloor);
        // Meshed last, as the game draws them (F6): the disc does not wait for them (ADR-164).
        selector.setDrawnByGame(compiled.gameDrawsAllSnapshot(cam, gameDistance));
        previewLayer.setHoleFloor(holeFloor);
        selector.setPendingHoles(disc.revealing());
        // Where no preview ever comes, the disc would wait for it a whole minute (ADR-207).
        previewLayer.setPendingHoles(disc.revealing()
                && LodWorldProvider.previewComes(Minecraft.getInstance(), level, worldAt));
        var border = level.getWorldBorder();
        previewLayer.builder().setBorder(border.getMinX(), border.getMaxX(), border.getMinZ(), border.getMaxZ());
        previewJob = previewSelector.submit(() -> {
            long start = System.nanoTime();
            Result p = new Result(generation);
            p.askedAt = askedAt;
            p.preview = preview;
            source.beginSelection();
            selector.select(cx, cy, cz, minY, maxY, distance, source.new Selection(streamAt, worldAt) {
                @Override
                public boolean ready(long key) {
                    // A section the selection relies on to descend stays resident even when only its
                    // children are drawn: freed, its parent would fall back coarse until it is meshed again.
                    if (realReady.contains(key)) {
                        p.realRelied.add(key);
                        return true;
                    }
                    return false;
                }

                @Override
                public int octants(long key) {
                    return octants.get(key);
                }
            }, p.realDraw::add, p.realWant::add);
            p.fallbacks = selector.fallbacks();
            p.finerFallbacks = selector.finerFallbacks();
            p.tooCoarse = selector.tooCoarse();
            p.reasons.addAll(selector.fallbackReasons());
            p.realHole = selector.nearestHole();
            p.holeWhy = "real " + selector.nearestHoleWhy();
            if (!preview) {
                p.previewHole = Double.POSITIVE_INFINITY;
                p.nanos = System.nanoTime() - start;
                return p;
            }
            previewLayer.select(cx, cy, cz, minY, maxY, distance, key -> {
                if (ready.contains(key)) {
                    p.relied.add(key);
                    return true;
                }
                return false;
            }, p.draw::add, p.want::add);
            p.previewHole = previewLayer.nearestHole();
            if (p.previewHole < p.realHole) {
                p.holeWhy = "preview " + previewLayer.nearestHoleWhy();
            }
            p.nanos = System.nanoTime() - start;
            return p;
        });
    }

    /**
     * Takes the preview selection that ended, if any: drawn from the next
     * selection on. Whether its result differs from the last one. Render thread.
     */
    boolean take() {
        if (previewJob == null || !previewJob.isDone()) {
            return false;
        }
        Result p;
        try {
            p = previewJob.get();
        } catch (InterruptedException | ExecutionException
                 | CancellationException e) {
            previewJob = null;
            if (!previewFailureLogged) {
                previewFailureLogged = true;
                Farfield.LOG.warn("LOD preview selection failed, tried again at the next selection", e);
            }
            return false;
        }
        previewJob = null;
        if (p.generation != previewGeneration) {
            return false;
        }
        previewSelectNanos = Math.max(previewSelectNanos, p.nanos);
        boolean changed = p.fingerprint() != previewResult.fingerprint();
        previewResult = p;
        return changed;
    }
}
