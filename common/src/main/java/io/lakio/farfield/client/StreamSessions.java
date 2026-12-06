package io.lakio.farfield.client;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.core.world.RemoteWorldId;
import io.lakio.farfield.lod.RenderSettings;
import io.lakio.farfield.platform.Services;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.nio.file.Path;

/**
 * The client's current stream session ({@link StreamClient}, ADR-068): one
 * at most, for the dimension the player is in, opened and closed with the
 * client tick. Client thread only.
 */
public final class StreamSessions {

    private static StreamClient instance;

    /**
     * The game is closing: no session opens again. Forge 47 announces the
     * shutdown before the last client tick, which would reopen the session
     * and a mirror nothing closes.
     */
    private static volatile boolean stopping;

    private StreamSessions() {
    }

    /** A message from the server, for the current session; dropped without one. */
    public static void receive(byte[] message) {
        StreamClient c = instance;
        if (c != null) {
            c.receive(message);
        }
    }

    /**
     * End of every client tick: opens the session of the current dimension on
     * a server that streams, closes it when the player leaves or changes
     * dimension, and sends the wanted requests.
     */
    public static void tick(Minecraft mc) {
        if (stopping) {
            return;
        }
        ClientLevel level = mc.level;
        boolean remote = level != null && !mc.hasSingleplayerServer() && mc.getConnection() != null
                && Services.NETWORK.serverStreams() && !RenderSettings.excludesDimension(level.dimension());
        StreamClient c = instance;
        if (c != null && (!remote || c.dimension != level.dimension())) {
            instance = null;
            c.close();
            c = null;
        }
        if (!remote) {
            return;
        }
        if (c == null) {
            c = open(mc, level);
            instance = c;
            if (c == null) {
                return;
            }
        }
        c.update(mc);
    }

    /**
     * Whether this client's LODs come from the server (no client-mode
     * building): the server has the channel and did not decline. True from
     * the join on, before the session opens, so client mode never starts.
     */
    public static boolean streaming(Minecraft mc) {
        StreamClient c = instance;
        return !mc.hasSingleplayerServer() && mc.getConnection() != null && Services.NETWORK.serverStreams()
                && (c == null || !c.declined);
    }

    /**
     * The mirror the renderer draws for {@code dimension}, or null when it
     * does not stream; only once the server welcomed the session, which may
     * empty the mirror first (another store).
     */
    public static LodWorld world(ResourceKey<Level> dimension) {
        StreamClient c = instance;
        return c != null && c.ready() && c.dimension == dimension ? c.mirror : null;
    }

    /** The client streaming {@code world} (its mirror), or null. */
    public static StreamClient of(LodWorld world) {
        StreamClient c = instance;
        return c != null && world != null && c.mirror == world && c.ready() ? c : null;
    }

    /** Sections and tiles asked of the server or waiting to be (agent inbox, ADR-095); 0 when not streaming. */
    public static int pending() {
        StreamClient c = instance;
        return c == null ? 0 : c.pending();
    }

    /** The game is closing. */
    public static void onClientStopping() {
        stopping = true;
        StreamClient c = instance;
        instance = null;
        if (c != null) {
            c.close();
        }
    }

    private static StreamClient open(Minecraft mc, ClientLevel level) {
        Path dir = LodWorldProvider.remoteStore(mc, level).getParent().resolve("stream")
                .resolve(RemoteWorldId.dimensionFolder(level.dimension().location().toString()));
        StreamClient c = new StreamClient(level.dimension(), dir);
        try {
            c.openMirror();
        } catch (IOException | RuntimeException e) {
            Farfield.LOG.error("LOD streaming: cannot open the mirror in {}", dir, e);
            return null;
        }
        return c;
    }
}
