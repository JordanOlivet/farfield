package io.lakio.farfield.server;

import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.stream.StreamProtocol;
import io.lakio.farfield.platform.Services;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * The hellos {@link StreamServer} refuses at once instead of letting the
 * client wait for a welcome: a plain refusal, after which the client builds
 * its own LODs from the chunks it receives, or one that names a dimension
 * the server leaves alone, where it builds and draws nothing (ADR-190).
 * Game thread.
 */
final class StreamDeclines {

    private StreamDeclines() {
    }

    /** Refuses a hello while this server's streaming is off (session -1: not streamed here). */
    static void streamingOff(ServerPlayer sp, byte[] message) {
        if (StreamProtocol.type(message) == StreamProtocol.HELLO && !excluded(sp)) {
            Services.NETWORK.sendToPlayer(sp, StreamProtocol.Welcome.declined(0).encode());
        }
    }

    /**
     * Declines a hello this server will not welcome; true when declined. The
     * rest of a hello of another protocol version is not read: its shape may
     * be another.
     */
    static boolean declines(ServerPlayer sp, byte[] hello) {
        if (excluded(sp)) {
            return true;
        }
        int version = StreamProtocol.Hello.version(hello);
        if (version != StreamProtocol.VERSION) {
            Farfield.LOG.info("LOD streaming: {} speaks protocol {}, this server {}: not streamed",
                    Mc.playerName(sp), version, StreamProtocol.VERSION);
            Services.NETWORK.sendToPlayer(sp, StreamProtocol.Welcome.declined(StreamProtocol.VERSION).encode());
            return true;
        }
        return false;
    }

    /**
     * Refuses, naming it, the dimension the player is in when the server's
     * dimension_exclude lists it (R-20, ADR-190): the client then builds and
     * draws nothing there, whatever its own settings. Read before the
     * protocol version, since the refusal reads the same in every version.
     * The refusal names the player's dimension, not the hello's: a client
     * drops one of a dimension it already left.
     */
    private static boolean excluded(ServerPlayer sp) {
        ServerLevel level = (ServerLevel) sp.level();
        if (!LodServer.excluded(level)) {
            return false;
        }
        String dimension = level.dimension().location().toString();
        Farfield.LOG.info("LOD streaming: {} is in {}, listed in dimension_exclude: nothing built or drawn there",
                Mc.playerName(sp), dimension);
        Services.NETWORK.sendToPlayer(sp, StreamProtocol.Welcome.excluded(dimension).encode());
        return true;
    }
}
