package io.lakio.farfield.forge;

import io.lakio.farfield.client.StreamSessions;
import io.lakio.farfield.core.stream.StreamProtocol;
import io.lakio.farfield.net.StreamPayload;
import io.lakio.farfield.platform.services.INetwork;
import io.lakio.farfield.server.StreamServer;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.event.EventNetworkChannel;
import org.apache.commons.lang3.tuple.Pair;

import java.nio.charset.StandardCharsets;
import java.util.function.Predicate;

/**
 * LOD streaming on Forge 47 (ADR-068): one raw channel, the payload as the
 * bytes Fabric sends for the same Minecraft version, so a Fabric client
 * streams from a Forge server and the reverse (a {@code SimpleChannel} puts a
 * discriminator byte first, which the other loader does not). Optional both
 * ways: any version of the other side is accepted, Farfield or not, so
 * players and servers without Farfield still connect; the stream protocol's
 * own hello declines another version (ADR-070). The bytes are read on the
 * network thread, the message handled on the game thread.
 */
public final class ForgeNetwork implements INetwork {

    private static final String VERSION = Integer.toString(StreamProtocol.VERSION);

    private static final Predicate<String> ACCEPTED = v -> true;

    private static final EventNetworkChannel CHANNEL = NetworkRegistry.newEventChannel(
            StreamPayload.ID, () -> VERSION, ACCEPTED, ACCEPTED);

    /** The channel on which a side lists the channels it reads ({@code minecraft:register}). */
    public static final ResourceLocation REGISTER = new ResourceLocation("minecraft", "register");

    /**
     * The connection whose server listed Farfield's channel, as read by
     * {@link #onRegister}: Forge 47 keeps only the names followed by a zero
     * byte, and Fabric ends its list without one, so Forge drops the last
     * name of a Fabric server's list, Farfield's when it is the only one.
     */
    private static volatile Connection listedBy;

    /** The server's list of channels arrived (network thread): names separated by zero bytes. */
    public static void onRegister(Connection connection, FriendlyByteBuf buf) {
        byte[] bytes = new byte[buf.readableBytes()];
        buf.readBytes(bytes);
        String wanted = StreamPayload.ID.toString();
        for (String name : new String(bytes, StandardCharsets.UTF_8).split("\0")) {
            if (wanted.equals(name)) {
                listedBy = connection;
                return;
            }
        }
    }

    static void register() {
        // A server receives its players' messages.
        CHANNEL.addListener((NetworkEvent.ClientCustomPayloadEvent event) -> {
            NetworkEvent.Context context = event.getSource().get();
            ServerPlayer sender = context.getSender();
            FriendlyByteBuf buf = event.getPayload();
            if (sender != null && buf != null) {
                StreamPayload payload = StreamPayload.read(buf);
                context.enqueueWork(() -> StreamServer.receive(sender, payload.data()));
            }
            context.setPacketHandled(true);
        });
        // A client receives its server's.
        CHANNEL.addListener((NetworkEvent.ServerCustomPayloadEvent event) -> {
            NetworkEvent.Context context = event.getSource().get();
            FriendlyByteBuf buf = event.getPayload();
            if (buf != null) {
                StreamPayload payload = StreamPayload.read(buf);
                context.enqueueWork(() -> StreamSessions.receive(payload.data()));
            }
            context.setPacketHandled(true);
        });
    }

    @Override
    public void sendToPlayer(ServerPlayer player, byte[] message) {
        player.connection.send(packet(NetworkDirection.PLAY_TO_CLIENT, message));
    }

    @Override
    public void sendToServer(byte[] message) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) {
            connection.send(packet(NetworkDirection.PLAY_TO_SERVER, message));
        }
    }

    @Override
    public boolean serverStreams() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && (CHANNEL.isRemotePresent(connection.getConnection())
                || listedBy == connection.getConnection());
    }

    private static Packet<?> packet(NetworkDirection direction, byte[] message) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer(message.length + 5));
        new StreamPayload(message).write(buf);
        return direction.<Packet<?>>buildPacket(Pair.of(buf, 0), StreamPayload.ID).getThis();
    }
}
