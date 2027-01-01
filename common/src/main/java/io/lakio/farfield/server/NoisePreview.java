package io.lakio.farfield.server;

import io.lakio.farfield.compat.Mc;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.config.RenderConfig;
import io.lakio.farfield.core.preview.PreviewPyramid;
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.LodLevel;
import io.lakio.farfield.lod.LodPipeline;
import io.lakio.farfield.lod.RenderSettings;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Noise preview of terrain not generated yet (ADR-038, ADR-039), built by
 * the integrated server: every {@link #UPDATE_TICKS} ticks, the tiles
 * (512 x 512 blocks) within {@link #RANGE} blocks of a player, nearest and
 * in front first, on low-priority threads (the preview threads setting),
 * then the tiles of the pregeneration tasks ({@link PreviewPregen}, ADR-123)
 * in the threads the players leave free. A tile holds the surface every 4
 * blocks from the noise router's final density (each search starts from
 * the neighbor sample's height, then bisects to the block), the biome per
 * chunk and the surface blocks per 4-block cell, guessed from the biome and
 * the slope, and whether the sea freezes over it (vanilla's rule); the houses of the villages to come ({@link PreviewVillages});
 * then the world's own features grown on that ground ({@link
 * PreviewFeatures}, ADR-079: every mod's trees, plants and rocks where the
 * game will put them), away from villages. The client turns tiles into
 * sections of every level.
 *
 * <p>Tiles come as a pyramid (ADR-126, {@link PreviewPyramid}): the coarsest
 * level first over the whole range, then each finer one, nearest and in
 * front first. A coarse tile has the same samples farther apart, its ground
 * and canopy from what the features grow in each biome ({@link
 * PreviewProfiles}; a biome not measured yet is sampled on a few chunks
 * first), no features. A level-0 tile, within the features' distance, is
 * written twice: its terrain with the surface rules' ground and a canopy,
 * then with the world's own features.
 *
 * <p>This class says which quarter is built, when and on which thread;
 * {@link TileBuilder} builds it, {@link TileCells} lays its blocks, {@link
 * PreviewFill} times the fill of a view and {@link PreviewSpikes} holds the
 * operator's measures.
 */
final class NoisePreview {

    /** Whether this Minecraft version has the preview: 26.3 has it once its port is done (ADR-171). */
    static boolean supported() {
        return true;
    }

    /** Every half second: at 2 s, the threads sat idle once the tiles in flight were done. */
    private static final int UPDATE_TICKS = 10;
    private static final int REPORT_TICKS = 1200;
    private static final int MAX_IN_FLIGHT = 8;
    /** The LOD range: the renderer draws nothing farther. */
    static final double RANGE = PreviewPyramid.MAX_RANGE;
    static final int UNKNOWN = Integer.MIN_VALUE;

    /** Sized by the preview threads setting ({@link RenderSettings#previewThreads}), checked every update. */
    private final java.util.concurrent.ThreadPoolExecutor pool =
            (java.util.concurrent.ThreadPoolExecutor) Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "farfield-noise-preview");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
    private final Map<ResourceKey<Level>, Optional<PreviewDimension>> dimensions = new ConcurrentHashMap<>();
    private volatile boolean stopped;
    private final TileBuilder builder = new TileBuilder(() -> stopped);
    private final PreviewSpikes spikes = new PreviewSpikes(this, builder, () -> stopped);
    private long ticks;
    /** Opened on the first update, once the server and its settings are there. */
    private PreviewPregen pregen;
    /** The server's preview threads setting last logged; -1 before the first update. */
    private int loggedServerThreads = -1;
    /** The features' distance last logged; -1 before the first schedule. */
    private volatile int loggedFeaturesDistance = -1;
    /** When the pipeline last took in new chunks; the preview keeps half its threads until {@link #YIELD_NANOS} after. */
    private long lastIngest;
    private static final long YIELD_NANOS = 5_000_000_000L;

    /** @param importing an LOD import runs or waits: the pregeneration holds past its near area (ADR-124) */
    void tick(MinecraftServer server, LodPipeline pipeline, boolean importing) {
        if (++ticks % UPDATE_TICKS != 0 || stopped || !RenderSettings.noisePreview()) {
            return;
        }
        // New chunks first: while the server takes in chunks a player generates, the preview keeps
        // half its threads, so their generation, light and ingest get the processor (ADR-084). One
        // thread there left a 16-core server mostly idle after a teleport (ADR-103).
        long now = System.nanoTime();
        if (pipeline.ingesting()) {
            lastIngest = now;
        }
        if (pregen == null) {
            pregen = PreviewPregen.open(server, StreamServer.settings());
        }
        pregen.setImporting(importing);
        boolean pregenOn = pregen.active(server);
        // The server's own setting first (ADR-129): a dedicated server has no preview setting of its own.
        int serverThreads = StreamServer.settings().previewThreads();
        int usual = serverThreads != io.lakio.farfield.core.config.ServerConfig.AUTO ? serverThreads
                : RenderSettings.effectiveThreads(RenderSettings.previewThreads());
        if (serverThreads != loggedServerThreads) {
            loggedServerThreads = serverThreads;
            Farfield.LOG.info("Noise preview threads around players: {} ({})", usual,
                    serverThreads == io.lakio.farfield.core.config.ServerConfig.AUTO ? "auto"
                            : "preview_threads=" + serverThreads + " in farfield-server.properties");
        }
        int pregenThreads = StreamServer.settings().pregenThreads();
        if (pregenOn && pregenThreads != io.lakio.farfield.core.config.ServerConfig.AUTO
                && server.getPlayerCount() == 0) {
            usual = pregenThreads; // nobody online: the pregeneration's own threads (ADR-126)
        }
        int threads = now - lastIngest < YIELD_NANOS ? io.lakio.farfield.core.config.RenderConfig.yieldingThreads(usual)
                : usual;
        RenderSettings.resize(pool, threads, "Noise preview");
        boolean report = ticks % REPORT_TICKS == 0;
        for (ServerLevel level : server.getAllLevels()) {
            List<ServerPlayer> players = level.players();
            String name = level.dimension().location().toString();
            boolean pregenHere = pregenOn && pregen.runningIn(name);
            if (players.isEmpty() && !pregenHere && !pregen.checks(name)) {
                continue;
            }
            LodLevel lod = pipeline.level(level);
            PreviewDimension dim = dimensions.computeIfAbsent(level.dimension(),
                    k -> PreviewDimension.open(level, lod == null ? null : lod.world())).orElse(null);
            if (dim == null || lod == null) {
                continue;
            }
            pregen.enter(dim, lod.world());
            schedule(dim, players, pregenHere);
            if (report) {
                report(dim);
                if (pregenHere) {
                    pregen.report(tile -> built(dim, tile), name);
                }
            }
        }
    }

    /** Whether a dimension was looked at and gets no preview. Any thread. */
    boolean refused(ResourceKey<Level> dimension) {
        Optional<PreviewDimension> known = dimensions.get(dimension);
        return known != null && known.isEmpty();
    }

    /** The preview of a dimension for a spike, opened when it was not; null when it gets none. */
    PreviewDimension opened(ServerLevel level, LodWorld lods) {
        return dimensions.computeIfAbsent(level.dimension(), k -> PreviewDimension.open(level, lods)).orElse(null);
    }

    PreviewSpikes spikes() {
        return spikes;
    }

    /** The pregeneration tasks; null before the server's first update. */
    PreviewPregen pregen() {
        return pregen;
    }

    /** Whether a tile of a dimension (by its key, any level) is built to its end; null when its preview is not open. */
    java.util.function.LongPredicate builtIn(String dimension) {
        for (Optional<PreviewDimension> d : dimensions.values()) {
            if (d.isPresent() && d.get().world != null && d.get().key.location().toString().equals(dimension)) {
                PreviewDimension dim = d.get();
                return tile -> built(dim, tile);
            }
        }
        return null;
    }

    /** Whether a tile (by its key, any level) is stored with every quarter built and complete. */
    private static boolean built(PreviewDimension d, long key) {
        return quarters(d, key) == PreviewTile.ALL_QUARTERS;
    }

    /**
     * The blocks a player's preview is built to (E.3b): the single player's
     * own draw distance (the client in this process), else
     * what its client's hint asks, at most the streaming radius. 0 where
     * nothing would be drawn (decision D.3 of {@code
     * docs/plans/every-dimension.md}). Without a hint, the default distance,
     * or none under a ceiling, where most clients draw none.
     */
    private static int distance(PreviewDimension d, ServerPlayer p) {
        if (!Mc.server(p).isDedicatedServer() && Mc.isSingleplayerOwner(Mc.server(p), p)) {
            return Math.min(PreviewPyramid.MAX_RANGE, RenderSettings.drawnDistance(d.key, d.ceiling));
        }
        int drawn = StreamServer.drawnDistance(p);
        if (drawn == StreamServer.NO_HINT) {
            drawn = d.ceiling ? 0 : Math.min(RenderConfig.DEFAULT_DRAW_DISTANCE, StreamServer.settings().radiusBlocks());
        }
        return Math.min(PreviewPyramid.MAX_RANGE, drawn);
    }

    /**
     * Whether a quarter (its corner, its side in blocks) lies wholly outside
     * the world border (E.3d): nothing past it is ever generated or drawn.
     */
    private static boolean outsideBorder(PreviewDimension d, double x0, double z0, int side) {
        var border = d.level.getWorldBorder();
        return x0 >= border.getMaxX() || z0 >= border.getMaxZ() || x0 + side <= border.getMinX()
                || z0 + side <= border.getMinZ();
    }

    /** A tile's quarters built and complete ({@link PreviewTile#quarters()}), 0 when not stored. */
    private static int quarters(PreviewDimension d, long key) {
        Integer quarters = d.done.get(key);
        if (quarters == null) {
            PreviewTile.Summary s = d.world.preview().summary(PreviewStore.level(key), PreviewStore.tileX(key),
                    PreviewStore.tileZ(key));
            quarters = s == null ? 0 : s.quarters();
            if (s != null) {
                d.done.put(key, quarters);
            }
        }
        return quarters;
    }

    /** Blocks a coarse quarter waiting for its canopy waits behind everything else. */
    private static final double REFINE_LAG = 8192;
    /**
     * Submits the quarters of the pyramid missing around the players
     * (ADR-126, ADR-127), in rings: by their distance alone (a pure circle:
     * counting those behind farther filled the view no sooner, ADR-127), a
     * finer level's {@link PreviewPyramid#LEVEL_LAG} blocks behind the coarser one, so a
     * coarse disc grows from the player and the detail follows it; in turn
     * with a far front, the coarsest level's quarters by distance, so it
     * reaches the border early (ADR-139); one quarter of a
     * tile at a time; up to
     * {@link #MAX_IN_FLIGHT} (or two per thread) at a time, the biomes'
     * samples given part of the threads first.
     */
    private void schedule(PreviewDimension d, List<ServerPlayer> players, boolean pregenHere) {
        int farthest = 0;
        List<long[]> candidates = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        // A dedicated server's setting; in single player the player's own (the settings screen).
        boolean dedicated = d.level.getServer().isDedicatedServer();
        int features = dedicated ? StreamServer.settings().previewFeaturesDistance()
                : RenderSettings.previewFeaturesDistance();
        if (features != loggedFeaturesDistance) {
            loggedFeaturesDistance = features;
            Farfield.LOG.info("Noise preview: the world's own features grown within {} blocks of players ({})",
                    features, dedicated ? "preview_features_distance in farfield-server.properties"
                            : "the single player setting");
        }
        for (ServerPlayer p : players) {
            Vec3 look = p.getLookAngle();
            double lookLength = Math.sqrt(look.x * look.x + look.z * look.z);
            int drawn = distance(d, p);
            if (drawn <= 0) {
                continue;
            }
            farthest = Math.max(farthest, drawn);
            // The four steps (ADR-152): the near ring past the chunks the game itself sends, the levels
            // by the player's own detail.
            double ring = Mc.server(p).getPlayerList().getViewDistance() * 16.0 + PreviewPyramid.NEAR_RING_MARGIN;
            double detail = !Mc.server(p).isDedicatedServer() && Mc.isSingleplayerOwner(Mc.server(p), p)
                    ? RenderSettings.splitDetail() : StreamServer.previewDetail(p);
            for (int level = PreviewPyramid.LEVELS - 1; level >= 0; level--) {
                if (level == 0 && features <= 0) {
                    continue;
                }
                int range = PreviewPyramid.range(level, features, drawn);
                int size = PreviewStore.blocks(level);
                int quarter = size / 2;
                int x0 = Math.floorDiv((int) Math.floor(p.getX() - range), quarter);
                int x1 = Math.floorDiv((int) Math.floor(p.getX() + range), quarter);
                int z0 = Math.floorDiv((int) Math.floor(p.getZ() - range), quarter);
                int z1 = Math.floorDiv((int) Math.floor(p.getZ() + range), quarter);
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) {
                        double dx = Math.max(0, Math.max(x * (double) quarter - p.getX(),
                                p.getX() - (x + 1) * (double) quarter));
                        double dz = Math.max(0, Math.max(z * (double) quarter - p.getZ(),
                                p.getZ() - (z + 1) * (double) quarter));
                        double distance = Math.sqrt(dx * dx + dz * dz);
                        if (distance > range || outsideBorder(d, x * (double) quarter, z * (double) quarter,
                                quarter)) {
                            continue;
                        }
                        long tile = PreviewStore.key(level, Math.floorDiv(x, 2), Math.floorDiv(z, 2));
                        int q = Math.floorMod(z, 2) * 2 + Math.floorMod(x, 2);
                        int quarters = quarters(d, tile);
                        boolean refine = (quarters >> q & 1) != 0;
                        if (refine && ((quarters >> (q + 4) & 1) != 0 || !ready(d, tile, q))
                                || !seen.add(tile | (long) q << 62)) {
                            continue;
                        }
                        double cx = (x + 0.5) * quarter - p.getX();
                        double cz = (z + 0.5) * quarter - p.getZ();
                        double centerDistance = Math.sqrt(cx * cx + cz * cz);
                        // Looking straight up or down, or standing in the quarter: no side is behind.
                        double facing = lookLength < 1e-3 || centerDistance < 1 ? 1
                                : (look.x * cx + look.z * cz) / (lookLength * centerDistance);
                        double fx = Math.max(Math.abs(x * (double) quarter - p.getX()),
                                Math.abs((x + 1) * (double) quarter - p.getX()));
                        double fz = Math.max(Math.abs(z * (double) quarter - p.getZ()),
                                Math.abs((z + 1) * (double) quarter - p.getZ()));
                        int step = PreviewPyramid.step(level, distance, Math.sqrt(fx * fx + fz * fz), ring, detail);
                        if (step < 0) {
                            seen.remove(tile | (long) q << 62); // another player's view may need it
                            continue;
                        }
                        double score = PreviewPyramid.stepOrder(step, distance) + (refine ? REFINE_LAG : 0);
                        candidates.add(new long[]{tile, (long) score, distance <= PreviewFill.NEAR ? 1 : 0,
                                facing >= PreviewFill.FRONT_COS ? 1 : 0, q, refine ? 1 : 0, (long) distance});
                    }
                }
            }
        }
        if (!players.isEmpty()) {
            d.range = farthest;
            d.left = candidates.size();
            PreviewFill.trackFill(d, players.get(0), candidates);
        }
        candidates.sort((a, b) -> Long.compare(a[1], b[1]));
        int threads = pool.getCorePoolSize();
        int limit = Math.max(MAX_IN_FLIGHT, 2 * threads);
        // The steps decide (ADR-152): every quarter takes any thread in their order. The coarsest level
        // reaches the border first (what the far front of ADR-139 did), the near ring comes next (what
        // the near disc of ADR-145 and the half threads of ADR-128 were for).
        int fineCap = limit;
        int coarseCap = limit;
        // The biomes' samples first, on part of the coarse share: the canopy of the coarse quarters waits for them.
        int sampleSlots = Math.max(1, threads / 2);
        int[] request;
        while (d.samplesInFlight.get() < sampleSlots && coarseUsed(d) < coarseCap && inFlight(d) < limit
                && (request = d.sampleQueue.poll()) != null) {
            d.samplesInFlight.incrementAndGet();
            int[] r = request;
            pool.execute(() -> builder.runSample(d, r));
        }
        // A task an operator forced while players are online keeps half the queue: the players'
        // tiles alone filled it, and the forced task built nothing (2026-11-09).
        int playerLimit = pregenHere && pregen.forcedIn(d.key.location().toString()) ? limit - Math.max(1, limit / 2)
                : limit;
        for (long[] c : candidates) {
            if (inFlight(d) >= playerLimit) {
                break;
            }
            submit(d, c[0], (int) c[4], fineCap, coarseCap);
        }
        // Then the pregeneration's tiles, its pyramid first, in what the players leave free.
        if (pregenHere && inFlight(d) < limit) {
            for (long tile : pregen.next(d.key.location().toString(), t -> built(d, t), d.inFlight,
                    limit - inFlight(d))) {
                submit(d, tile, -1, fineCap, coarseCap);
            }
        }
    }

    /** Quarters and samples in flight. */
    private static int inFlight(PreviewDimension d) {
        return d.coarseInFlight.get() + d.fineInFlight.get() + d.samplesInFlight.get();
    }

    /** What the coarse share holds in flight: coarse quarters and biome samples. */
    private static int coarseUsed(PreviewDimension d) {
        return d.coarseInFlight.get() + d.samplesInFlight.get();
    }

    /** Submits a quarter of a tile (-1: its next) within its level's share; one quarter of a tile at a time. */
    private void submit(PreviewDimension d, long tile, int q, int fineCap, int coarseCap) {
        boolean fine = PreviewStore.level(tile) == 0;
        if (fine ? d.fineInFlight.get() >= fineCap : coarseUsed(d) >= coarseCap) {
            return;
        }
        if (d.inFlight.add(tile)) {
            (fine ? d.fineInFlight : d.coarseInFlight).incrementAndGet();
            pool.execute(() -> build(d, tile, q));
        }
    }

    private void report(PreviewDimension d) {
        d.saveProfiles();
        int built = d.built.getAndSet(0);
        long nanos = d.builtNanos.getAndSet(0);
        if (built > 0) {
            StringBuilder stages = new StringBuilder();
            for (int i = 0; i < TileBuilder.STAGES.length; i++) {
                stages.append(i == 0 ? "" : ", ").append(TileBuilder.STAGES[i]).append(' ')
                        .append(d.stageNanos.getAndSet(i, 0) / 1_000_000 / built);
            }
            if (RenderSettings.performanceLogs()) {
                Farfield.LOG.info("Noise preview of {}: {} quarters built in the last minute, {} of them coarse ({} ms"
                        + " each: {}; {} villages, {} features failed, {} left out for their cost, {} light sources,"
                        + " {} dug columns, {} biomes sampled, {} known), {} left within {} blocks",
                        d.key.location(), built, d.coarseBuilt.getAndSet(0), nanos / 1_000_000 / built, stages,
                        d.villagesBuilt.getAndSet(0), d.featureFailures.getAndSet(0), d.budget.excludedCount(),
                        d.lightSources.getAndSet(0), d.dugColumns.getAndSet(0), d.biomesSampled.getAndSet(0),
                        d.profiles().size(), d.left,
                        d.range);
            }
            d.reportedDone = false;
        } else if (d.left == 0 && d.range > 0 && !d.reportedDone) {
            if (RenderSettings.performanceLogs()) {
                Farfield.LOG.info("Noise preview of {}: every tile within {} blocks is built",
                        d.key.location(), d.range);
            }
            d.reportedDone = true;
        }
    }

    /** Builds and stores a quarter of a tile (by its key, any level), the next its tile needs when {@code q} is -1. */
    private void build(PreviewDimension d, long key, int q) {
        int level = PreviewStore.level(key);
        int tileX = PreviewStore.tileX(key);
        int tileZ = PreviewStore.tileZ(key);
        long start = System.nanoTime();
        try {
            int quarter = q >= 0 ? q : nextQuarter(d, key);
            if (quarter < 0) {
                return;
            }
            int quarters = level == 0 ? builder.buildFine(d, tileX, tileZ, quarter, null, null, start)
                    : builder.buildCoarse(d, level, tileX, tileZ, quarter, start);
            if (quarters >= 0) {
                d.done.put(key, quarters);
                d.built.incrementAndGet();
                d.coarseBuilt.addAndGet(level > 0 ? 1 : 0);
                d.builtNanos.addAndGet(System.nanoTime() - start);
            }
        } catch (IOException | RuntimeException e) {
            if (!stopped) {
                Farfield.LOG.warn("Noise preview of {}: level-{} tile {}, {} failed", d.key.location(), level, tileX,
                        tileZ, e);
            }
        } finally {
            d.inFlight.remove(key);
            d.finished(level);
        }
    }

    /** The first quarter of a tile to build: not built, or coarse and incomplete with its biomes measured now; -1 for none. */
    private static int nextQuarter(PreviewDimension d, long key) {
        int quarters = quarters(d, key);
        for (int q = 0; q < 4; q++) {
            if ((quarters >> q & 1) == 0 || (quarters >> (q + 4) & 1) == 0 && ready(d, key, q)) {
                return q;
            }
        }
        return -1;
    }

    /** Whether an incomplete coarse quarter may be built again: none of its biomes waits for a sample. */
    private static boolean ready(PreviewDimension d, long key, int q) {
        int[] biomes = d.pending.get(key | (long) q << 62);
        if (biomes == null) {
            return true;
        }
        for (int b : biomes) {
            if (d.sampling.contains(b)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Stops building and waits for the running tiles, before the stores
     * close. The threads are not interrupted: one interrupted inside a read
     * of a mod jar (a structure template) closes that jar's channel for the
     * rest of the session (ClosedByInterruptException, seen on Cobblemon's
     * fossils at every stop). Running tiles end at their next stop check.
     */
    void stop() {
        stopped = true;
        pool.getQueue().clear();
        pool.shutdown();
        try {
            if (!pool.awaitTermination(10, TimeUnit.SECONDS)) {
                Farfield.LOG.warn("Noise preview threads still running after 10 s, interrupted");
                pool.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        for (Optional<PreviewDimension> d : dimensions.values()) {
            d.ifPresent(PreviewDimension::saveProfiles);
        }
    }
}
