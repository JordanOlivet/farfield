package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.client.StreamClient;
import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.select.MeshJobs;
import io.lakio.farfield.lod.RenderSettings;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * What changed under the resident meshes since the last frame: sections the
 * store wrote, preview tiles, the preview's settings. Marks the sections to
 * mesh again. Render thread.
 */
final class SectionRewrites {

    private final SectionSource source;
    private final PreviewLayer previewLayer;
    private final ResidentSections resident;
    private final DrawnSections drawn;
    private final StaleSections stale;
    private final SelectionTrigger reselect;
    private final MeshRequests requests;
    private final MeshSwaps swaps;
    /** Wanted sections skipped while the mirror stores their data; selected again once it is stored. */
    private final LongOpenHashSet waitingStore = new LongOpenHashSet();
    /** Preview tiles changed since the last frame, with the chunks whose sections must be meshed again. */
    private final Map<Long, int[]> changedTiles = new HashMap<>();
    /** The preview light setting the resident preview meshes were built with (ADR-117). */
    private boolean meshedPreviewLight = RenderSettings.previewLight();
    /** The kinds of features the resident preview meshes were built with (plan item D.3). */
    private int meshedPreviewFeatures = RenderSettings.previewFeatures();

    SectionRewrites(SectionSource source, PreviewLayer previewLayer, ResidentSections resident, DrawnSections drawn,
                    StaleSections stale, SelectionTrigger reselect, MeshRequests requests, MeshSwaps swaps) {
        this.source = source;
        this.previewLayer = previewLayer;
        this.resident = resident;
        this.drawn = drawn;
        this.stale = stale;
        this.reselect = reselect;
        this.requests = requests;
        this.swaps = swaps;
    }

    /** A wanted section whose data the mirror is storing: the selection runs again once it is stored. */
    void waitForStore(long key) {
        waitingStore.add(key);
    }

    void clear() {
        waitingStore.clear();
    }

    /**
     * Sections the store wrote: they exist now (the selection must run again,
     * it may descend further), and resident ones are meshed again; the old
     * mesh is drawn until the new one arrives. A section whose mesh is being
     * built waits for that job, which may have read the old data.
     */
    void apply(Vec3 cam, StreamClient stream) {
        int staleBefore = stale.size();
        if (!waitingStore.isEmpty()) {
            // Polled, not taken from the write's notice: that comes before the writer counts it done.
            LongIterator waiting = waitingStore.iterator();
            while (waiting.hasNext()) {
                if (stream == null || !stream.storing(source.fold(waiting.nextLong()))) {
                    waiting.remove();
                    reselect.ask();
                }
            }
        }
        Long key;
        long restNow = System.nanoTime();
        while ((key = source.pollWritten(cam.x, cam.z)) != null) {
            reselect.ask();
            if (resident.containsKey(key.longValue())) {
                stale.mark(key.longValue(), MeshJobs.REAL_WRITTEN);
                stale.rest(key.longValue(), restNow);
                previewLayer.masks().realWritten(key);
                // Its neighbors are meshed again once its own new mesh shows its borders changed
                // (MeshUploads.restaleNeighbors): most rewrites at the generation front leave them as they were.
                continue;
            }
            requests.written(key.longValue());
            previewLayer.masks().realWritten(key);
            // Translucent faces of the neighbors were culled against the old data, and faces on
            // the shared border took their light from it, or full light while it was missing
            // (white sea floors along section borders until the neighbor itself changed).
            long k = key;
            for (int d = 0; d < 6; d++) {
                int y = LodKey.y(k) + SectionMesher.STEP[d][1];
                if (y < LodKey.Y_MIN || y > LodKey.Y_MAX) {
                    continue;
                }
                long neighbor = LodKey.pack(LodKey.level(k), LodKey.x(k) + SectionMesher.STEP[d][0], y, LodKey.z(k) + SectionMesher.STEP[d][2]);
                Resident r = resident.get(neighbor);
                // The neighbor sees this section in the opposite direction.
                if (r != null && (r.groups[Resident.PLANT_GROUP] > r.opaqueCount || (r.borderFaces >> (d ^ 1) & 1) != 0)) {
                    stale.mark(neighbor, MeshJobs.WRITE_NEIGHBOR);
                }
            }
        }
        previewLayer.masks().applyHeld((x, z) -> drawn.realReady(x, z, requests.awaitsMesh), System.nanoTime());
        if (previewLayer.drainChanges(changedTiles)) {
            reselect.ask();
        }
        if (!changedTiles.isEmpty() || previewLayer.coarseChanged()) {
            long swap = swaps.begin();
            long now = System.nanoTime();
            previewLayer.prepareTouched(changedTiles);
            // The preview's residents only: the real ones were walked too, then left by the test.
            LongIterator keys = resident.previewKeys().iterator();
            while (keys.hasNext()) {
                long k = keys.nextLong();
                if (previewLayer.touched(k, changedTiles)) {
                    stale.mark(k, MeshJobs.TILE_REFINED);
                    if (drawn.contains(k)) {
                        swaps.join(swap, k, now); // their new meshes go in together (ADR-092)
                    }
                }
            }
            changedTiles.clear();
        }
        if (stale.size() != staleBefore) {
            reselect.ask(); // the selection orders stale sections with the wanted ones
        }
    }

    /** Meshes the preview again when its light or its features were switched. */
    void followPreviewSettings() {
        if (RenderSettings.previewLight() != meshedPreviewLight
                || RenderSettings.previewFeatures() != meshedPreviewFeatures) {
            // The preview's light and features are in its sections: mesh them again, the old meshes
            // drawn meanwhile.
            boolean light = RenderSettings.previewLight() != meshedPreviewLight;
            meshedPreviewLight = RenderSettings.previewLight();
            meshedPreviewFeatures = RenderSettings.previewFeatures();
            int n = 0;
            for (long key : resident.keySet()) {
                if (PreviewLayer.isPreview(key)) {
                    stale.mark(key, MeshJobs.OTHER);
                    n++;
                }
            }
            reselect.ask();
            if (light) {
                Farfield.LOG.info("LOD preview light switched {}: {} preview sections meshed again",
                        meshedPreviewLight ? "on" : "off", n);
            } else {
                Farfield.LOG.info("LOD preview features now {}: {} preview sections meshed again",
                        PreviewBuilder.featuresText(meshedPreviewFeatures), n);
            }
        }
    }
}
