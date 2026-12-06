package io.lakio.farfield.client;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.stream.StreamProtocol;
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
import java.util.HashSet;
import java.util.Set;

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

    /**
     * The dimensions the server's dimension_exclude lists (R-20, ADR-190),
     * learnt from its refusals on {@link #excludedOn}: no session there, so
     * no client-mode building either, and nothing drawn.
     */
    private static final Set<ResourceKey<Level>> EXCLUDED_BY_SERVER = new HashSet<>();
    private static Object excludedOn;

    private StreamSessions() {
    }

    /** A message from the server, for the current session; dropped without one. */
    public static void receive(byte[] message) {
        StreamClient c = instance;
        if (c != null && !excludedByServer(c, message)) {
            c.receive(message);
        }
    }

    /**
     * Whether {@code message} is the server's refusal of a dimension it
     * leaves alone; remembered when it names the session's own dimension,
     * dropped when it names one the player already left.
     */
    private static boolean excludedByServer(StreamClient c, byte[] message) {
        if (StreamProtocol.type(message) != StreamProtocol.WELCOME) {
            return false;
        }
        StreamProtocol.Welcome welcome;
        try {
            welcome = StreamProtocol.Welcome.decode(message);
        } catch (RuntimeException e) {
            return false; // the session reads it again, and logs what is wrong with it
        }
        if (!welcome.excluded()) {
            return false;
        }
        if (welcome.dimension().equals(c.dimension.location().toString()) && EXCLUDED_BY_SERVER.add(c.dimension)) {
            Farfield.LOG.info("LOD streaming: the server leaves {} alone (its dimension_exclude): no LODs built or"
                    + " drawn there", welcome.dimension());
        }
        return true;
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
        if (mc.getConnection() != excludedOn) {
            EXCLUDED_BY_SERVER.clear(); // another server, or none: its list is not this one's
            excludedOn = mc.getConnection();
        }
        boolean remote = level != null && !mc.hasSingleplayerServer() && mc.getConnection() != null
                && Services.NETWORK.serverStreams() && !RenderSettings.excludesDimension(level.dimension())
                && !excludedByServer(level.dimension());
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
     * Whether the server's dimension_exclude lists {@code dimension}, as its
     * refusal said on this connection (ADR-190). Client mode asks too: after
     * a refusal of another kind (streaming off) it runs, and must still
     * leave this dimension alone.
     */
    public static boolean excludedByServer(ResourceKey<Level> dimension) {
        return EXCLUDED_BY_SERVER.contains(dimension);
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
