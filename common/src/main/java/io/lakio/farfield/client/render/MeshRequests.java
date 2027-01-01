package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.select.MeshJobs;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.RenderSettings;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongPredicate;

/**
 * The mesh jobs asked, in flight and done, on the mesher threads. Render
 * thread, but for the jobs themselves.
 */
final class MeshRequests {

    /** Mesh jobs in flight: 32 to 128 filled the view as fast (ADR-056). */
    static final int MAX_IN_FLIGHT = 64;
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private final SectionMesher sectionMesher;
    private final ResidentSections resident;
    private final StaleSections stale;
    private final ViewFill fill;
    private final ThreadPoolExecutor meshers;
    /** Counts the worlds: a mesh of an earlier one is dropped. */
    private final AtomicInteger generation = new AtomicInteger();
    /** The sections in flight. */
    private final LongOpenHashSet requested = new LongOpenHashSet();
    /** Whether a section waits for a new mesh, or has one being built. */
    final LongPredicate awaitsMesh;
    /** Sections written while their first mesh was being built: meshed again once it lands. */
    private final LongOpenHashSet rewrittenWhileMeshing = new LongOpenHashSet();
    private final ConcurrentLinkedQueue<MeshResult> done = new ConcurrentLinkedQueue<>();
    /** The mesh jobs asked since the last stat line. */
    private final MeshJobs windowJobs = new MeshJobs();
    /** Time the mesher threads spent per job, and in it reading sections, since the last stat line. */
    private final AtomicLong meshNanos = new AtomicLong();
    private final AtomicInteger meshJobs = new AtomicInteger();
    /**
     * Mesh jobs' processor time and their wait between request and start:
     * a job far longer than its processor time ran on a starved thread
     * (ADR-078, seen at 23 ms a job while a pack joins its world).
     */
    private final AtomicLong meshCpuNanos = new AtomicLong();
    private final AtomicLong meshWaitNanos = new AtomicLong();

    MeshRequests(SectionMesher sectionMesher, ResidentSections resident, StaleSections stale, ViewFill fill,
                 ThreadPoolExecutor meshers) {
        this.sectionMesher = sectionMesher;
        this.resident = resident;
        this.stale = stale;
        this.fill = fill;
        this.meshers = meshers;
        awaitsMesh = key -> stale.contains(key) || requested.contains(key);
    }

    /** The mesher threads, which build the preview's sections too ({@link PreviewBuilder}). */
    static ThreadPoolExecutor newPool() {
        return (ThreadPoolExecutor) Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "farfield-mesher");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
    }

    boolean contains(long key) {
        return requested.contains(key);
    }

    int size() {
        return requested.size();
    }

    boolean full() {
        return requested.size() >= MAX_IN_FLIGHT;
    }

    /** Another world: what is in flight is of the last one. */
    void clear() {
        generation.incrementAndGet();
        requested.clear();
        rewrittenWhileMeshing.clear();
        done.clear();
    }

    /** The next mesh done, no more in flight; null for none. */
    MeshResult poll() {
        MeshResult m = done.poll();
        if (m != null) {
            requested.remove(m.key());
        }
        return m;
    }

    /** Whether a mesh is of the world drawn now. */
    boolean current(MeshResult m) {
        return m.generation() == generation.get();
    }

    /** The store wrote a section that is not resident. */
    void written(long key) {
        if (requested.contains(key)) {
            // Its first mesh is being built and may have read the mirror before this write: a
            // pushed section's version is known before the mirror's writer stores it, so the
            // renderer meshed it empty and kept that mesh as current (holes, treeless land in
            // new terrain, ADR-085).
            rewrittenWhileMeshing.add(key);
        }
    }

    /** Whether a section was written while its first mesh was being built: said once. */
    boolean takeRewritten(long key) {
        return rewrittenWhileMeshing.remove(key);
    }

    /** A mesh came whose section changed while it was in flight. */
    void outdatedOnArrival() {
        windowJobs.outdatedOnArrival();
        fill.jobs.outdatedOnArrival();
    }

    /** A mesh came for a section whose last one was never drawn. */
    void replacedUndrawn() {
        windowJobs.replacedUndrawn();
        fill.jobs.replacedUndrawn();
    }

    void request(long key, LodWorld w) {
        if (full() || !requested.add(key)) {
            return;
        }
        boolean previewKey = PreviewLayer.isPreview(key);
        int cause = stale.takeCause(key);
        if (!resident.containsKey(key)) {
            cause = MeshJobs.FIRST;
        } else if (cause == MeshJobs.TILE_REFINED && stale.partial(key)) {
            cause = MeshJobs.TILE_COVERAGE;
        }
        windowJobs.asked(cause, previewKey, PreviewLayer.drawLevel(key));
        fill.jobs.asked(cause, previewKey, PreviewLayer.drawLevel(key));
        int gen = generation.get();
        long queued = System.nanoTime();
        meshers.execute(() -> {
            MeshResult result;
            long start = System.nanoTime();
            meshWaitNanos.addAndGet(start - queued);
            long cpuStart = cpuTime();
            try {
                result = sectionMesher.build(w, gen, key);
            } catch (IOException | RuntimeException e) {
                Farfield.LOG.debug("LOD mesh of {} failed", LodKey.toString(key), e);
                result = MeshResult.empty(gen, key);
            }
            meshNanos.addAndGet(System.nanoTime() - start);
            meshCpuNanos.addAndGet(cpuTime() - cpuStart);
            meshJobs.incrementAndGet();
            done.add(result);
        });
    }

    /** The calling thread's processor time in nanoseconds, 0 when the JVM does not measure it. */
    private static long cpuTime() {
        return THREADS.isCurrentThreadCpuTimeSupported() ? THREADS.getCurrentThreadCpuTime() : 0;
    }

    /** The stat lines of the jobs since the last ones; {@code cacheCounts} are {@link SectionSource#takeCounts}. */
    void logStats(long[] cacheCounts) {
        int jobs = meshJobs.getAndSet(0);
        long jobNanos = meshNanos.getAndSet(0);
        long readNanos = sectionMesher.takeReadNanos();
        long cpuNanos = meshCpuNanos.getAndSet(0);
        long waitNanos = meshWaitNanos.getAndSet(0);
        if (windowJobs.total() > 0 && RenderSettings.performanceLogs()) {
            Farfield.LOG.info("LOD mesh jobs: {}", windowJobs.text());
        }
        windowJobs.reset();
        if (jobs > 0) {
            if (RenderSettings.performanceLogs()) {
                Farfield.LOG.info("LOD meshing: {} jobs on {} threads, {} us per job ({} us on the processor), {} us"
                                + " of it reading sections, {} ms waiting to start on average, {} % of {} section"
                                + " reads from the cache", jobs, meshers.getCorePoolSize(), jobNanos / 1000 / jobs,
                        cpuNanos / 1000 / jobs, readNanos / 1000 / jobs, waitNanos / 1_000_000 / jobs,
                        cacheCounts[1] == 0 ? 0 : cacheCounts[0] * 100 / cacheCounts[1], cacheCounts[1]);
            }
        }
    }
}
