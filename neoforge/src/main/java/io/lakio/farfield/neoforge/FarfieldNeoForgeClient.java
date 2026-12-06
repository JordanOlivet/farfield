package io.lakio.farfield.neoforge;

import io.lakio.farfield.client.FarfieldSettingsScreen;
import io.lakio.farfield.client.FarfieldClientCommands;
import io.lakio.farfield.client.FlightRecorder;
import io.lakio.farfield.client.LodClient;
import io.lakio.farfield.client.StreamSessions;
import io.lakio.farfield.client.SettingsKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;

/** Client-only setup, kept out of {@link FarfieldNeoForge} so a dedicated server never loads screen classes. */
final class FarfieldNeoForgeClient {

    private FarfieldNeoForgeClient() {
    }

    static void init(IEventBus modBus, ModContainer container) {
        // The Mods screen's "Config" button opens the settings screen.
        container.registerExtensionPoint(IConfigScreenFactory.class,
                (IConfigScreenFactory) (mod, parent) -> new FarfieldSettingsScreen(parent));
        modBus.addListener((RegisterKeyMappingsEvent e) -> e.register(SettingsKey.KEY));
        // Since NeoForge 21.9 (or so) the payloads the server sends need a handler registered on the client.
        //? if >=1.21.11 {
        /*modBus.addListener((net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent e) ->
                e.register(io.lakio.farfield.net.StreamPayload.TYPE,
                        (payload, context) -> io.lakio.farfield.client.StreamSessions.receive(payload.data())));
        *///?}
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> SettingsKey.tick(Minecraft.getInstance()));
        // Client mode (ADR-022): LODs built from the chunks a remote server sends.
        NeoForge.EVENT_BUS.addListener((ChunkEvent.Load e) -> {
            if (e.getLevel() instanceof ClientLevel level && e.getChunk() instanceof LevelChunk chunk) {
                LodClient.onChunkLoad(level, chunk);
            }
        });
        NeoForge.EVENT_BUS.addListener((ChunkEvent.Unload e) -> {
            if (e.getLevel() instanceof ClientLevel level && e.getChunk() instanceof LevelChunk chunk) {
                LodClient.onChunkUnload(level, chunk);
            }
        });
        // Streaming (ADR-068): LODs from a server with Farfield; before client mode, which it replaces.
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> StreamSessions.tick(Minecraft.getInstance()));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> LodClient.tick(Minecraft.getInstance()));
        // Flight recording for replays (ADR-099).
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> FlightRecorder.tick(Minecraft.getInstance()));
        NeoForge.EVENT_BUS.addListener((GameShuttingDownEvent e) -> {
            StreamSessions.onClientStopping();
            LodClient.onClientStopping();
        });
        NeoForge.EVENT_BUS.addListener((RegisterClientCommandsEvent e) -> FarfieldClientCommands.register(
                e.getDispatcher(), (source, line) -> source.sendSuccess(() -> line, false)));
    }
}
