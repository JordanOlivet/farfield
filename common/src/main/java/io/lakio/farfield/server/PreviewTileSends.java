package io.lakio.farfield.server;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.config.ServerConfig;
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.stream.StreamProtocol;
import io.lakio.farfield.core.world.LodWorld;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

/** The preview's tiles {@link StreamServer} sends, and the word that one was built. */
final class PreviewTileSends {

    private final ServerConfig config;
    private final Executor readers;
    private final Map<UUID, StreamServer.Player> players;
    /** Worlds whose preview store tells this server about new tiles. */
    private final Set<LodWorld> heard = ConcurrentHashMap.newKeySet();
    private final AtomicLong sent = new AtomicLong();

    PreviewTileSends(ServerConfig config, Executor readers, Map<UUID, StreamServer.Player> players) {
        this.config = config;
        this.readers = readers;
        this.players = players;
    }

    /** Tells the players of a world about its new tiles, from now on. */
    void listen(LodWorld world) {
        if (config.preview() && heard.add(world)) {
            world.preview().addTileListener(tile -> tileWritten(world, tile));
        }
    }

    /** Tiles sent since the last call. */
    long takeSent() {
        return sent.getAndSet(0);
    }

    /** Answers a player's request, in the background. Server thread. */
    void fetch(StreamServer.Player p, StreamProtocol.TileFetch fetch) {
        if (!config.preview()) {
            return;
        }
        double px = p.player.getX();
        double pz = p.player.getZ();
        readers.execute(() -> {
            for (int i = 0; i < fetch.tiles().length; i++) {
                long tile = fetch.tiles()[i];
                if (p.session != fetch.session()) {
                    return;
                }
                int level = PreviewStore.level(tile);
                int tx = PreviewStore.tileX(tile);
                int tz = PreviewStore.tileZ(tile);
                byte[] file = null;
                int why = StreamProtocol.TILE_ABSENT;
                if (level <= PreviewTile.MAX_LEVEL && tileInRange(tile, px, pz)) {
                    try {
                        file = p.world.preview().readFile(level, tx, tz);
                        why = StreamProtocol.TILE_GONE;
                    } catch (IOException e) {
                        Farfield.LOG.warn("LOD streaming: reading level-{} preview tile {} {} failed", level, tx, tz,
                                e);
                    }
                }
                if (file == null) {
                    p.out.add(new StreamProtocol.Answer(why, fetch.session(), tile).encode());
                    continue;
                }
                long version = PreviewStore.version(file);
                if (version == fetch.haves()[i]) {
                    p.out.add(new StreamProtocol.Answer(StreamProtocol.TILE_UNCHANGED, fetch.session(), tile).encode());
                    continue;
                }
                synchronized (p) {
                    if (p.session != fetch.session()) {
                        return;
                    }
                    // A tile names biomes and plants by the store's ids: their keys go first.
                    StreamServer.sendKeys(p, fetch.session());
                    for (StreamProtocol.Tile part : StreamProtocol.Tile.split(fetch.session(), tile, version, file)) {
                        p.out.add(part.encode());
                    }
                }
                sent.incrementAndGet();
            }
        });
    }

    /** A tile was built (its key, any level): the players near it ask for it again. Any thread. */
    private void tileWritten(LodWorld world, long tile) {
        for (StreamServer.Player p : players.values()) {
            int session = p.session;
            if (session >= 0 && p.world == world && tileInRange(tile, p.player.getX(), p.player.getZ())) {
                p.out.add(new StreamProtocol.Answer(StreamProtocol.TILE_CHANGED, session, tile).encode());
            }
        }
    }

    /** Whether a tile (its key, any level) comes within the streaming radius of a player. */
    private boolean tileInRange(long tile, double px, double pz) {
        int size = PreviewStore.blocks(PreviewStore.level(tile));
        double x0 = (double) PreviewStore.tileX(tile) * size;
        double z0 = (double) PreviewStore.tileZ(tile) * size;
        double dx = Math.max(0, Math.max(x0 - px, px - (x0 + size)));
        double dz = Math.max(0, Math.max(z0 - pz, pz - (z0 + size)));
        double r = config.radiusBlocks();
        return dx * dx + dz * dz <= r * r;
    }
}
