package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.client.StreamClient;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.select.WantOrder;
import io.lakio.farfield.core.world.LodWorld;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/**
 * The sections to mesh, wanted by the last selection or stale, in the order
 * they are asked: nearest and in view first (ADR-056). Render thread.
 */
final class WantedMeshes {

    private final ResidentSections resident;
    private final DrawnSections drawn;
    private final StaleSections stale;
    private final ViewFrustum view;
    private final CompiledSections compiled;
    private final SectionSource source;
    private final MeshRequests requests;
    private final SectionRewrites rewrites;
    /**
     * How many times farther a refinement counts than coverage ({@link WantOrder#REFINE_RATIO}, ADR-155);
     * {@code -Dfarfield.refineRatio} sets another for a bench.
     */
    private final double refineRatio = Double.parseDouble(
            System.getProperty("farfield.refineRatio", Double.toString(WantOrder.REFINE_RATIO)));
    /** The wanted and stale sections of the last selection, nearest and in view first (ADR-056). */
    private final WantOrder wantOrder = new WantOrder();
    /** The next entry of {@link #wantOrder} to request. */
    private int wantCursor;
    /** Sections asked after all others since the last stat line ({@link #orderLater}). */
    private long orderedLater;

    WantedMeshes(ResidentSections resident, DrawnSections drawn, StaleSections stale, ViewFrustum view,
                 CompiledSections compiled, SectionSource source, MeshRequests requests, SectionRewrites rewrites) {
        this.resident = resident;
        this.drawn = drawn;
        this.stale = stale;
        this.view = view;
        this.compiled = compiled;
        this.source = source;
        this.requests = requests;
        this.rewrites = rewrites;
    }

    void clear() {
        wantOrder.clear();
        wantCursor = 0;
    }

    void logRatio() {
        if (refineRatio != WantOrder.REFINE_RATIO) {
            Farfield.LOG.info("LOD refinement ratio: {} (farfield.refineRatio)", refineRatio);
        }
    }

    /**
     * Orders what a selection wants with the stale sections, asked from the first again.
     *
     * @param showDistance a section shows from this many times its size away (the selection's detail)
     * @return the wanted sections in view
     */
    int order(LongArrayList wanted, Vec3 cam, double showDistance) {
        // The traversal walks the grid from one corner: ask for what is near and in view first,
        // or the meshes in flight go to far sections behind the camera (ADR-056).
        wantOrder.clear();
        int inView = 0;
        int renderDistance = Minecraft.getInstance().options.getEffectiveRenderDistance();
        for (int i = 0, n = wanted.size(); i < n; i++) {
            long key = wanted.getLong(i);
            boolean visible = view.inView(key, cam);
            inView += visible ? 1 : 0;
            double score = WantOrder.score(ViewFrustum.nearestDistance(key, cam), visible ? 1 : -1);
            wantOrder.add(key, orderLater(key, cam, renderDistance) ? WantOrder.later(score) : score);
        }
        long orderNow = System.nanoTime();
        stale.beginRest();
        LongIterator it = stale.iterator();
        while (it.hasNext()) {
            long key = it.nextLong();
            if (!resident.containsKey(key)) {
                it.remove();
                stale.dropCause(key);
            } else {
                // One order (ADR-155): a preview section drawn whole and meshed again for finer tiles is a
                // refinement, counted refineRatio times farther than coverage, so the finer detail follows
                // the coverage outward. ADR-152's fixed lag left the middle distances behind; ADR-153's
                // (every hole to the border first) held all the trees 30 s, then showed them at once. A real
                // section's new mesh (ADR-154: it draws chunks the preview leaves to it) and a preview section
                // meshed with a tile missing bring coverage: no ratio.
                // A real section still being written rests (ADR-156). A section not drawn (kept for the
                // selection to descend through, its children drawn) shows nothing new: its new mesh is a
                // refinement, ordered where a section of its size shows, not where it lies. The large
                // sections around the player lie at no distance, and their new meshes, one per finer tile
                // built under them, came before everything: half of a join's first 10 s.
                boolean preview = PreviewLayer.isPreview(key);
                if (!preview && stale.resting(key, orderNow)) {
                    continue;
                }
                boolean shown = drawn.contains(key);
                double distance = ViewFrustum.nearestDistance(key, cam);
                if (!shown) {
                    distance = Math.max(distance, showDistance * (LodSection.SIZE << PreviewLayer.drawLevel(key)));
                }
                double ratio = shown && (!preview || stale.partial(key)) ? 1 : refineRatio;
                double score = WantOrder.score(distance, view.inView(key, cam) ? 1 : -1, ratio);
                wantOrder.add(key, orderLater(key, cam, renderDistance) ? WantOrder.later(score) : score);
            }
        }
        wantOrder.sort();
        wantCursor = 0;
        return inView;
    }

    /**
     * Whether a wanted or stale section is asked after all others: the game
     * draws all its chunk sections, so its mesh would show nothing now. At
     * a join, the real sections under the player came first and were a
     * third of the first 20 s' meshes.
     */
    private boolean orderLater(long key, Vec3 cam, int renderDistance) {
        if (compiled.gameDrawsAll(key, cam, renderDistance)) {
            orderedLater++;
            return true;
        }
        return false;
    }

    /** Requests the meshes of {@link #wantOrder} in its order, while there is room in flight. */
    void request(LodWorld world, StreamClient stream) {
        while (wantCursor < wantOrder.size() && !requests.full()) {
            long key = wantOrder.key(wantCursor++);
            if (requests.contains(key)) {
                continue; // a stale section in flight stays stale: its data changed after the job read it
            }
            if (stream != null && stream.needsFetch(source.fold(key))) {
                // From the server first; an older copy in the mirror is drawn meanwhile.
                stream.want(source.fold(key));
                if (!stream.hasLocal(source.fold(key)) || resident.containsKey(key)) {
                    continue;
                }
            }
            if (stream != null && stream.storing(source.fold(key))) {
                // Its version is held, its data not stored yet: a mesh now reads the old data, then
                // waits stale for a second one, the preview held over it (ADR-086). Asked once stored.
                rewrites.waitForStore(key);
                continue;
            }
            if (stale.remove(key) || !resident.containsKey(key)) {
                requests.request(key, world);
            }
        }
    }

    /** Sections asked after all others since the last call ({@link #orderLater}). */
    long takeOrderedLater() {
        long count = orderedLater;
        orderedLater = 0;
        return count;
    }
}
