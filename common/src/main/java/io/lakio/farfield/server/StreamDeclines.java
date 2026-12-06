package io.lakio.farfield.server;

import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.stream.StreamProtocol;
import io.lakio.farfield.platform.Services;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * The hellos {@link StreamServer} declines at once, so the client builds its
 * own LODs from the chunks it receives instead of waiting for a welcome.
 * Game thread.
 */
final class StreamDeclines {

    private StreamDeclines() {
    }

    /** Declines a hello while this server's streaming is off (session -1: not streamed here). */
    static void streamingOff(ServerPlayer sp, byte[] message) {
        if (StreamProtocol.type(message) == StreamProtocol.HELLO) {
            Services.NETWORK.sendToPlayer(sp, StreamProtocol.Welcome.declined(0).encode());
        }
    }

    /**
     * Declines a hello this server will not welcome; true when declined. The
     * rest of a hello of another protocol version is not read: its shape may
     * be another.
     */
    static boolean declines(ServerPlayer sp, byte[] hello) {
        int version = StreamProtocol.Hello.version(hello);
        if (version != StreamProtocol.VERSION) {
            Farfield.LOG.info("LOD streaming: {} speaks protocol {}, this server {}: not streamed",
                    Mc.playerName(sp), version, StreamProtocol.VERSION);
            Services.NETWORK.sendToPlayer(sp, StreamProtocol.Welcome.declined(StreamProtocol.VERSION).encode());
            return true;
        }
        // A dimension listed in dimension_exclude (R-20): unanswered, the client would ask six times,
        // a minute, then blame another version. A hello of the dimension the player left is not
        // declined: the caller drops it.
        ServerLevel level = (ServerLevel) sp.level();
        if (LodServer.excluded(level)
                && level.dimension().location().toString().equals(StreamProtocol.Hello.decode(hello).dimension())) {
            Farfield.LOG.info("LOD streaming: {} is in {}, listed in dimension_exclude: not streamed",
                    Mc.playerName(sp), level.dimension().location());
            Services.NETWORK.sendToPlayer(sp, StreamProtocol.Welcome.declined(0).encode());
            return true;
        }
        return false;
    }
}
