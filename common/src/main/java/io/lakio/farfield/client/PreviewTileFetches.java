package io.lakio.farfield.client;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.preview.PreviewPyramid;
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.stream.FetchWindow;
import io.lakio.farfield.core.stream.KeyTranslation;
import io.lakio.farfield.core.stream.PreviewSign;
import io.lakio.farfield.core.stream.StreamProtocol;
import io.lakio.farfield.core.world.LodWorld;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The noise preview's tiles of a {@link StreamClient}: which ones the mirror
 * holds, which to ask the server for, nearest first within the radius, and
 * those received, stored by the mirror's writer. Client thread only.
 */
final class PreviewTileFetches {

    private static final long TILE_SCAN_NANOS = 250_000_000L;
    /** Tiles the writer could not store: fetched again. */
    private final ConcurrentLinkedQueue<Long> lostTiles = new ConcurrentLinkedQueue<>();
    /** Apart from the sections' window: a tile weighs about six sections (14 KB against 2.5). */
    private final FetchWindow tileWindow = new FetchWindow(1, StreamProtocol.TileFetch.MAX_TILES,
            StreamProtocol.TileFetch.MAX_TILES, StreamClient.WINDOW_SLACK_NANOS);
    /** Preview tiles: versions held (kept beside the mirror), answered this session, in flight, parts. */
    private final Long2LongOpenHashMap localTiles = new Long2LongOpenHashMap();
    private final LongOpenHashSet tilesAnswered = new LongOpenHashSet();
    private final Long2LongOpenHashMap tilesInFlight = new Long2LongOpenHashMap();
    private final Long2ObjectOpenHashMap<byte[][]> tileParts = new Long2ObjectOpenHashMap<>();
    private final PreviewSign sign = new PreviewSign();
    private long nextTileScan;
    /** Since the stat line. */
    private int tilesReceived;
    private final AtomicInteger tilesRemoved = new AtomicInteger();
    private final Executor writer;

    PreviewTileFetches(Executor writer) {
        this.writer = writer;
        localTiles.defaultReturnValue(-1);
    }

    /** The versions held, by tile, kept beside the mirror by its owner. */
    Long2LongOpenHashMap held() {
        return localTiles;
    }

    int inFlight() {
        return tilesInFlight.size();
    }

    int window() {
        return tileWindow.size();
    }

    /** Tiles received since the last call. */
    int takeReceived() {
        int received = tilesReceived;
        tilesReceived = 0;
        return received;
    }

    /** A new session: every tile is checked again. */
    void restart() {
        tilesAnswered.clear();
        tilesInFlight.clear();
        tileWindow.reset(StreamProtocol.TileFetch.MAX_TILES);
        tileParts.clear();
        sign.restart(System.nanoTime());
    }

    /** Whether the server builds a preview worth waiting for, as far as its answers tell. */
    boolean previewComes() {
        return sign.previewComes(System.nanoTime());
    }

    /** Drops the requests the server never answered: asked again later. */
    void dropLate(long now) {
        if (tilesInFlight.long2LongEntrySet().removeIf(e -> now - e.getLongValue() > StreamClient.REQUEST_TIMEOUT_NANOS)) {
            tileWindow.timedOut(now);
        }
    }

    /** Asks for the next tiles, when the window has room and the last scan is old enough. */
    void ask(Minecraft mc, long now, int session, int radius, int distance) {
        if (now > nextTileScan && tilesInFlight.size() < tileWindow.size()) {
            nextTileScan = now + TILE_SCAN_NANOS;
            int removed = tilesRemoved.getAndSet(0);
            if (removed > 0) {
                Farfield.LOG.info("LOD streaming: {} preview tiles removed, the server holds them no more", removed);
            }
            if (distance > 0) {
                askTiles(mc, now, session, radius, distance);
            }
        }
    }

    /** Forgets what the writer could not store, so it is fetched again. */
    void dropLost() {
        Long key;
        while ((key = lostTiles.poll()) != null) {
            localTiles.remove(key.longValue());
            tilesAnswered.remove(key.longValue());
        }
    }

    /**
     * Asks for the preview tiles within the radius not checked yet this
     * session: every level of the pyramid (ADR-126), in rings and a far
     * front as the server builds them ({@link PreviewPyramid#twoFronts},
     * ADR-127, ADR-139). Levels finer than the coarsest within their own range
     * only ({@link PreviewPyramid#range}, level 0 at the farthest features'
     * distance a server may set): the server answers that it holds none of
     * those it does not build.
     */
    private void askTiles(Minecraft mc, long now, int session, int radius, int distance) {
        var player = mc.player;
        if (player == null) {
            return;
        }
        double px = player.getX();
        double pz = player.getZ();
        // The server's four steps (ADR-152), by this client's detail.
        double ring = mc.options.getEffectiveRenderDistance() * 16.0 + PreviewPyramid.NEAR_RING_MARGIN;
        double detail = io.lakio.farfield.lod.RenderSettings.splitDetail();
        java.util.List<long[]> candidates = new java.util.ArrayList<>();
        for (int level = PreviewPyramid.LEVELS - 1; level >= 0; level--) {
            int tile = PreviewStore.blocks(level);
            double range = Math.min(radius, PreviewPyramid.range(level,
                    io.lakio.farfield.core.config.ServerConfig.MAX_FEATURES_DISTANCE, distance));
            int x0 = Math.floorDiv((int) Math.floor(px - range), tile);
            int x1 = Math.floorDiv((int) Math.floor(px + range), tile);
            int z0 = Math.floorDiv((int) Math.floor(pz - range), tile);
            int z1 = Math.floorDiv((int) Math.floor(pz + range), tile);
            for (int tz = z0; tz <= z1; tz++) {
                for (int tx = x0; tx <= x1; tx++) {
                    long key = PreviewStore.key(level, tx, tz);
                    if (tilesAnswered.contains(key) || tilesInFlight.containsKey(key)) {
                        continue;
                    }
                    double dx = Math.max(0, Math.max((double) tx * tile - px, px - ((double) tx + 1) * tile));
                    double dz = Math.max(0, Math.max((double) tz * tile - pz, pz - ((double) tz + 1) * tile));
                    double d = dx * dx + dz * dz;
                    if (d <= range * range) {
                        double fx = Math.max(Math.abs((double) tx * tile - px), Math.abs(((double) tx + 1) * tile - px));
                        double fz = Math.max(Math.abs((double) tz * tile - pz), Math.abs(((double) tz + 1) * tile - pz));
                        int step = PreviewPyramid.step(level, Math.sqrt(d), Math.sqrt(fx * fx + fz * fz), ring, detail);
                        if (step >= 0) {
                            candidates.add(new long[]{key, (long) PreviewPyramid.stepOrder(step, Math.sqrt(d))});
                        }
                    }
                }
            }
        }
        candidates.sort((a, b) -> Long.compare(a[1], b[1]));
        int n = Math.min(candidates.size(), tileWindow.size() - tilesInFlight.size());
        if (n <= 0) {
            return;
        }
        long[] tiles = new long[n];
        long[] haves = new long[n];
        for (int i = 0; i < n; i++) {
            tiles[i] = candidates.get(i)[0];
            haves[i] = localTiles.get(tiles[i]);
            tilesInFlight.put(tiles[i], now);
        }
        StreamClient.send(new StreamProtocol.TileFetch(session, tiles, haves).encode());
    }

    /** A tile, or a part of one; once whole, the writer stores it in {@code mirror} under the mirror's ids. */
    void tile(StreamProtocol.Tile part, LodWorld mirror, KeyTranslation blockKeys, KeyTranslation biomeKeys) {
        byte[] file;
        if (part.parts() == 1) {
            file = part.data();
        } else {
            byte[][] got = tileParts.computeIfAbsent(part.tile(), k -> new byte[part.parts()][]);
            if (got.length != part.parts()) {
                tileParts.remove(part.tile());
                return;
            }
            got[part.part()] = part.data();
            int length = 0;
            for (byte[] b : got) {
                if (b == null) {
                    return;
                }
                length += b.length;
            }
            tileParts.remove(part.tile());
            file = new byte[length];
            int at = 0;
            for (byte[] b : got) {
                System.arraycopy(b, 0, file, at, b.length);
                at += b.length;
            }
        }
        tileLanded(part.tile());
        tilesAnswered.add(part.tile());
        localTiles.put(part.tile(), part.version());
        tilesReceived++;
        sign.tileSeen();
        long key = part.tile();
        int[] blocks = blockKeys.map();
        int[] biomes = biomeKeys.map();
        byte[] received = file;
        writer.execute(() -> {
            try {
                PreviewTile tile = PreviewStore.decodeFile(received);
                tile.remapIds(blocks, biomes);
                mirror.preview().write(PreviewStore.level(key), PreviewStore.tileX(key), PreviewStore.tileZ(key), tile);
            } catch (IOException | RuntimeException e) {
                lostTiles.add(key);
                Farfield.LOG.warn("LOD streaming: could not store level-{} preview tile {} {}",
                        PreviewStore.level(key), PreviewStore.tileX(key), PreviewStore.tileZ(key), e);
            }
        });
    }

    /** An answer about a tile; one the server holds no more leaves {@code mirror} too. */
    void tileAnswer(StreamProtocol.Answer answer, LodWorld mirror) {
        if (answer.type() != StreamProtocol.TILE_ABSENT && answer.type() != StreamProtocol.TILE_GONE) {
            sign.tileSeen();
        }
        if (answer.type() == StreamProtocol.TILE_CHANGED) {
            tilesAnswered.remove(answer.key()); // asked again at the next scan
            return;
        }
        long key = answer.key();
        tileLanded(key);
        tilesAnswered.add(key);
        if (answer.type() != StreamProtocol.TILE_GONE) {
            return;
        }
        localTiles.remove(key);
        writer.execute(() -> {
            try {
                if (mirror.preview().remove(PreviewStore.level(key), PreviewStore.tileX(key), PreviewStore.tileZ(key))) {
                    tilesRemoved.incrementAndGet();
                }
            } catch (IOException e) {
                Farfield.LOG.warn("LOD streaming: could not delete level-{} preview tile {} {}, gone from the server",
                        PreviewStore.level(key), PreviewStore.tileX(key), PreviewStore.tileZ(key), e);
            }
        });
    }

    /** A tile request was answered: no longer in flight, its round trip sizes the tile window. */
    private void tileLanded(long tile) {
        if (tilesInFlight.containsKey(tile)) {
            long now = System.nanoTime();
            tileWindow.answered(now - tilesInFlight.remove(tile), now);
        }
    }
}
