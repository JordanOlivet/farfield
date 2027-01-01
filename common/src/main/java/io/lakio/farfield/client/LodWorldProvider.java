package io.lakio.farfield.client;

import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.world.RemoteWorldId;
import io.lakio.farfield.core.world.RemoteWorldNames;
import io.lakio.farfield.mixin.BiomeManagerAccessor;
import io.lakio.farfield.platform.Services;
import io.lakio.farfield.server.LodServer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Gives the renderer the {@link LodWorld} of the dimension the player is in,
 * whatever builds it (ADR-022): the integrated server in single player (and
 * for the host of a LAN game); on a server with Farfield, the mirror of the
 * server's store ({@link StreamClient}, ADR-068); on another remote server,
 * the client's own store ({@link LodClient}, client mode). Render thread only.
 */
public final class LodWorldProvider {

    private LodWorldProvider() {
    }

    /** The LOD world to draw for {@code level}, or null. */
    public static LodWorld current(Minecraft mc, ClientLevel level) {
        if (io.lakio.farfield.lod.RenderSettings.excludesDimension(level.dimension())
                || StreamSessions.excludedByServer(level.dimension())) {
            return null;
        }
        if (mc.hasSingleplayerServer()) {
            return LodServer.world(level.dimension());
        }
        LodWorld streamed = StreamSessions.world(level.dimension());
        return streamed != null ? streamed : LodClient.world(level.dimension());
    }

    /**
     * Whether a preview is built for {@code level}, so that what it does not
     * show yet is worth waiting for (ADR-207). A server with Farfield does not
     * say whether it previews this dimension: its first tile does.
     */
    public static boolean previewComes(Minecraft mc, ClientLevel level, LodWorld world) {
        if (mc.hasSingleplayerServer()) {
            return LodServer.previewComes(level.dimension());
        }
        return world != null && StreamSessions.of(world) != null && world.preview().size() > 0;
    }

    /**
     * Where the client keeps the LODs it builds on a server without Farfield:
     * {@code <game dir>/farfield/servers/<address>/<seed hash>/<dimension>},
     * or {@code .../servers/named/<name>/<dimension>} once the player named
     * the world ({@link RemoteWorldNames}).
     */
    public static Path remoteStore(Minecraft mc, ClientLevel level) {
        Identity id = identity(mc, level);
        Path world;
        try {
            world = RemoteWorldNames.load(id.serversDir()).worldDir(id.address(), id.seed());
        } catch (IOException e) {
            Farfield.LOG.warn("Cannot read the remote world names, using the automatic folder", e);
            world = id.serversDir().resolve(id.address()).resolve(id.seed());
        }
        return world.resolve(RemoteWorldId.dimensionFolder(level.dimension().location().toString()));
    }

    /** The automatic identity of the remote world {@code level} belongs to, as folder names. */
    public record Identity(Path serversDir, String address, String seed) {
    }

    public static Identity identity(Minecraft mc, ClientLevel level) {
        ServerData server = mc.getCurrentServer();
        long seed = ((BiomeManagerAccessor) level.getBiomeManager()).farfield$biomeZoomSeed();
        return new Identity(Services.PLATFORM.getGameDir().resolve("farfield").resolve("servers"),
                RemoteWorldId.addressFolder(server == null ? null : server.ip), RemoteWorldId.seedFolder(seed));
    }
}
