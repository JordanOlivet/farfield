package io.lakio.farfield.client.render;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.mesh.Quad;
import io.lakio.farfield.core.select.MeshJobs;
import it.unimi.dsi.fastutil.longs.LongArrayList;

import java.util.function.ObjLongConsumer;

/**
 * Puts the meshes done on the GPU within the frame's time, and frees those
 * the selection no longer uses. Render thread.
 */
final class MeshUploads {

    private static final long UPLOAD_BUDGET_QUADS = 1 << 20;
    /**
     * Time a frame may spend uploading meshes, the first always going in
     * (ADR-144): with only the quad budget, 64 to 112 meshes of the first
     * view went in one frame, 41 to 116 ms.
     */
    private static final long UPLOAD_BUDGET_NANOS = 3_000_000L;
    /** A resident mesh the selection has not used for this long is freed. */
    private static final long EVICT_AFTER_NANOS = 10_000_000_000L;
    /** Sections freed by one eviction call; the rest go on the next frames (ADR-143). */
    private static final int EVICT_PER_FRAME = 512;

    private final QuadBuffer quads;
    private final ResidentSections resident;
    private final SectionOcclusion occlusion;
    private final BiomeBlends blends;
    private final DrawnSections drawn;
    private final PreviewHandOver handOver;
    private final StaleSections stale;
    private final SelectionTrigger reselect;
    private final ViewFill fill;
    private final MeshRequests requests;
    private final MaterialLooks looks;
    private final MeshSwaps swaps;
    private final ObjLongConsumer<MeshResult> putIn = this::upload;
    /** The keys of one eviction call. */
    private final LongArrayList evicted = new LongArrayList();
    /** The time of the last selection applied whole: what it drew has a later last use. */
    private long appliedSelectionTime;
    /** Time spent blending the biomes of new meshes this frame ({@link #beginFrame}). */
    long uploadBlendNanos;
    // Since the last stat line.
    int meshesUploaded;
    int meshesEvicted;

    MeshUploads(QuadBuffer quads, ResidentSections resident, SectionOcclusion occlusion, BiomeBlends blends,
                DrawnSections drawn, PreviewHandOver handOver, StaleSections stale, SelectionTrigger reselect,
                ViewFill fill, MeshRequests requests, MeshSwaps swaps, MaterialLooks looks) {
        this.quads = quads;
        this.resident = resident;
        this.occlusion = occlusion;
        this.blends = blends;
        this.drawn = drawn;
        this.handOver = handOver;
        this.stale = stale;
        this.reselect = reselect;
        this.fill = fill;
        this.requests = requests;
        this.looks = looks;
        this.swaps = swaps;
    }

    void beginFrame() {
        uploadBlendNanos = 0;
    }

    /** After a stat line. */
    void resetCounts() {
        meshesUploaded = 0;
        meshesEvicted = 0;
    }

    /** A selection was applied whole, begun at {@code time}: what it drew has a later last use. */
    void selectionApplied(long time) {
        appliedSelectionTime = time;
    }

    void uploadMeshes() {
        long budget = UPLOAD_BUDGET_QUADS;
        long deadline = System.nanoTime() + UPLOAD_BUDGET_NANOS;
        MeshResult m;
        while (budget > 0 && (m = requests.poll()) != null) {
            if (swaps.defer(m)) {
                if (System.nanoTime() > deadline) {
                    break; // a swap's quads count in the frame's time too
                }
                continue;
            }
            budget -= upload(m, -1);
            if (System.nanoTime() > deadline) {
                break; // the rest on the next frames
            }
        }
        swaps.flush(System.nanoTime(), putIn);
    }

    /**
     * Uploads one mesh; returns the quads it uploaded. {@code staged} is
     * where its quads already are (a swap's, ADR-148), -1 when not sent yet.
     * Render thread.
     */
    private long upload(MeshResult m, long staged) {
        // Written while its first mesh was being built: that mesh may hold the old data.
        boolean rewrittenMeanwhile = requests.takeRewritten(m.key());
        if (!requests.current(m)) {
            if (staged >= 0) {
                quads.release(staged, m.quads().length);
            }
            return 0;
        }
        if (stale.contains(m.key())) {
            reselect.ask(); // changed while in flight: ordered again with the others
            requests.outdatedOnArrival();
        }
        fill.meshArrived();
        // Room for the quads first: a section kept empty for want of room was taken
        // as ready and never meshed again (holes for minutes after a spyglass).
        long start = staged;
        if (m.quads().length > 0 && staged < 0) {
            start = allocateQuads(m.quads().length);
            if (start < 0) {
                if (resident.containsKey(m.key())) {
                    stale.mark(m.key(), MeshJobs.OTHER); // keeps its old mesh, meshed again later
                }
                return 0;
            }
        }
        Resident r = resident.get(m.key());
        boolean fresh = r == null;
        if (FrameProbe.enabled()) {
            FrameProbe.note(DrawnSections.probeName(m.key()) + (fresh ? "new" : "") + (drawn.contains(m.key()) ? "d" : "") + "q" + m.quads().length);
        }
        if (rewrittenMeanwhile) {
            stale.mark(m.key(), MeshJobs.WRITTEN_WHILE_MESHING);
            reselect.ask();
        }
        if (r == null) {
            r = resident.add(m.key());
            reselect.ask(); // a parent may now descend
        } else if (r.quadCount > 0) {
            quads.release(r.start, r.quadCount);
        }
        if (!fresh && !r.drawnOnce) {
            requests.replacedUndrawn();
        }
        r.drawnOnce = false;
        r.quadCount = m.quads().length;
        r.opaqueCount = m.groups()[Quad.DIRECTIONS];
        r.groups = m.groups();
        r.cutout = m.cutout();
        r.borderFaces = m.borderFaces();
        r.octants = m.octants();
        if (!PreviewLayer.isPreview(m.key())) {
            resident.setOctants(m.key(), m.octants());
            handOver.note(m.key(), r.columns, m.columns());
        }
        r.columns = m.columns();
        long[] oldBorders = r.borders;
        r.borders = m.borders();
        if (!fresh && m.borders() != null) {
            // Its new data changed what a neighbor reads there (or it had none before): that
            // neighbor is meshed again.
            restaleNeighbors(m.key(), oldBorders, m.borders());
        }
        r.maxMaterial = m.maxMaterial();
        r.materials = m.materials();
        looks.drawn(r.materials);
        r.looksVersion = -1;
        stale.meshed(m.key(), m.provisional());
        occlusion.upload(r, m.occupancy());
        if (m.biomeColumns() != null) {
            blends.upload(r, m.biomeColumns());
        }
        meshesUploaded++;
        if (r.quadCount > 0) {
            r.start = start;
            if (staged < 0) {
                quads.send(start, m.quads());
            }
        }
        resident.write(m.key(), r);
        occlusion.linkNeighbors(m.key(), r);
        long blend = System.nanoTime();
        blends.meshed(m.key(), r, fresh);
        uploadBlendNanos += System.nanoTime() - blend;
        return r.quadCount;
    }

    /**
     * Marks the resident neighbors whose view of {@code key} changed between
     * two meshes of it; {@code before} null when the earlier mesh had no data.
     */
    private void restaleNeighbors(long key, long[] before, long[] after) {
        for (int d = 0; d < 6; d++) {
            if (before != null && before[d] == after[d]) {
                continue;
            }
            int y = LodKey.y(key) + SectionMesher.STEP[d][1];
            if (y < LodKey.Y_MIN || y > LodKey.Y_MAX) {
                continue;
            }
            long neighbor = LodKey.pack(LodKey.level(key), LodKey.x(key) + SectionMesher.STEP[d][0], y, LodKey.z(key) + SectionMesher.STEP[d][2]);
            Resident r = resident.get(neighbor);
            // The neighbor sees this section in the opposite direction.
            if (r != null && (r.groups[Resident.PLANT_GROUP] > r.opaqueCount || (r.borderFaces >> (d ^ 1) & 1) != 0)) {
                stale.mark(neighbor, MeshJobs.BORDER_CHANGED);
                reselect.ask();
            }
        }
    }

    /**
     * Room for {@code count} quads: the arena, grown up to {@link RememberedSizes#MAX_QUADS},
     * then freed of the sections the last selection did not use; -1 when even
     * that is not enough (the result waits and is meshed again later).
     */
    private long allocateQuads(int count) {
        long start = quads.allocate(count);
        if (start < 0 && quads.grow(count)) {
            start = quads.allocate(count);
        }
        if (start < 0) {
            evictNotSelected();
            start = quads.allocate(count);
        }
        return start;
    }

    /** Frees every resident section the last selection did not use. */
    private void evictNotSelected() {
        evicted.clear();
        for (int slot = 0; slot < resident.slotCount(); slot++) {
            if (resident.lastUsed(slot) < appliedSelectionTime && !resident.relied(resident.keyAt(slot))) {
                evict(resident.keyAt(slot));
            }
        }
        for (int i = 0, n = evicted.size(); i < n; i++) {
            occlusion.unlinkNeighbors(evicted.getLong(i));
        }
        if (!evicted.isEmpty()) {
            reselect.ask();
        }
    }

    /** Frees a resident section, its key added to {@link #evicted} (the neighbors unlinked after). */
    private void evict(long key) {
        Resident r = resident.remove(key);
        if (r == null) {
            return;
        }
        evicted.add(key);
        stale.evicted(key);
        if (r.quadCount > 0) {
            quads.release(r.start, r.quadCount);
        }
        meshesEvicted++;
    }

    /**
     * Frees resident sections unused for {@link #EVICT_AFTER_NANOS}, at most
     * {@link #EVICT_PER_FRAME} a call (ADR-143): after a teleport tens of
     * thousands went at once, each freed in the quad buffer and unlinked from
     * its neighbors, a frame of 25 to 50 ms. Returns whether some were left.
     */
    boolean evictUnused(long now) {
        evicted.clear();
        boolean more = false;
        for (int slot = 0; slot < resident.slotCount(); slot++) {
            // A free slot's MAX_VALUE gives a negative difference.
            if (now - resident.lastUsed(slot) <= EVICT_AFTER_NANOS || resident.relied(resident.keyAt(slot))) {
                continue;
            }
            if (evicted.size() >= EVICT_PER_FRAME) {
                more = true;
                break;
            }
            evict(resident.keyAt(slot));
            reselect.ask();
        }
        for (int i = 0, n = evicted.size(); i < n; i++) {
            occlusion.unlinkNeighbors(evicted.getLong(i));
        }
        return more;
    }
}
