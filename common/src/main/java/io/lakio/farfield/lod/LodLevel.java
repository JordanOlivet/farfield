package io.lakio.farfield.lod;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.compat.ExoticWorlds;
import io.lakio.farfield.core.preview.PreviewFolder;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.core.world.WorldWrap;
import net.minecraft.core.Holder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import io.lakio.farfield.core.preview.PreviewVoxels;
import net.minecraft.world.level.block.Blocks;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The LOD state of one level (server or client side) in a
 * {@link LodPipeline}: its {@link LodWorld}, block-state and biome id caches,
 * and the chunks waiting to be snapshotted.
 */
public final class LodLevel {

    final Level level;
    private final Path dir;
    private final LodWorld world;
    /** The world's wrap when it loops (Exotic Worlds, R-23), null for an endless world. */
    private final WorldWrap wrap;

    private final Map<BlockState, Integer> blockIds = new ConcurrentHashMap<>();
    private final Map<Holder<Biome>, Integer> biomeIds = new ConcurrentHashMap<>();

    /** Loaded chunks (packed {@link ChunkPos}): an import leaves them to the live path. */
    final Set<Long> loaded = ConcurrentHashMap.newKeySet();
    /**
     * A chunk to snapshot from a game tick on (after a load or its last block
     * change), with the chunk object itself: once the player moves away a
     * loaded chunk becomes a border chunk that {@code getChunkNow} no longer
     * returns, though it stays in memory until it unloads.
     */
    record Due(long tick, LevelChunk chunk, long since, boolean load) {

        /** A changed chunk: no load time to measure. */
        Due(long tick, LevelChunk chunk) {
            this(tick, chunk, 0, false);
        }
    }

    /** Loaded chunks ingested since the last report, and their summed and longest time since loading (ADR-084). */
    final AtomicLong loadedIngested = new AtomicLong();
    final AtomicLong loadNanos = new AtomicLong();
    final AtomicLong loadNanosMax = new AtomicLong();

    /** Chunk position -> when and what to snapshot. */
    final Map<Long, Due> due = new ConcurrentHashMap<>();
    /** Block changes seen in loaded chunks, and snapshots taken, for the logs. */
    final AtomicLong blockChanges = new AtomicLong();
    final AtomicLong snapshots = new AtomicLong();
    /** Snapshots taken when the chunk unloaded, and without complete light. */
    final AtomicLong snapshotsAtUnload = new AtomicLong();
    final AtomicLong snapshotsWithoutLight = new AtomicLong();
    /** Snapshots of chunks that {@code getChunkNow} did not return (border chunks), for the logs. */
    final AtomicLong snapshotsOfBorderChunks = new AtomicLong();
    /** Snapshots of chunks still waiting when the pipeline stopped. */
    final AtomicLong snapshotsAtStop = new AtomicLong();
    /** Snapshots submitted and not ingested yet: a closing store waits for them. */
    final AtomicInteger pending = new AtomicInteger();
    /** Counter at the last periodic log line. */
    long loggedSnapshots;

    private LodLevel(Level level, Path dir, LodWorld world, WorldWrap wrap) {
        this.level = level;
        this.dir = dir;
        this.world = world;
        this.wrap = wrap;
    }

    static LodLevel open(Level level, Path dir) throws IOException {
        WorldWrap wrap = ExoticWorlds.wrapOf(level);
        if (wrap != null) {
            // A world that wraps has no preview (ADR-191): tiles a version before it built from the
            // plain noise would be drawn and streamed as terrain the world does not have.
            // A failure leaves the store usable: the renderer and the stream never show a wrapped world's
            // preview, and the next open tries again.
            try {
                int deleted = PreviewFolder.delete(dir.resolve("preview"));
                if (deleted > 0) {
                    Farfield.LOG.info("LOD store of {}: {} noise preview files deleted, built before Farfield knew the world wraps around",
                            level.dimension().location(), deleted);
                }
            } catch (IOException e) {
                Farfield.LOG.warn("LOD store of {}: could not delete the noise preview of {}, built before Farfield knew the world wraps around; it is not drawn",
                        level.dimension().location(), dir.resolve("preview"), e);
            }
        }
        LodWorld world = LodWorld.open(dir, BlockKeys.RESOLVER);
        // Keys a client adds on its own (the preview's masks, the water of kelp): in the
        // store's table from the start, a streamed mirror gets them with the same ids
        // instead of appending its own, which made the tables disagree (ADR-068).
        world.blockStates().id(PreviewVoxels.MASK_GROUND_KEY);
        world.blockStates().id(PreviewVoxels.MASK_FLUID_KEY);
        world.blockStates().id(BlockKeys.key(Blocks.WATER.defaultBlockState()));
        return new LodLevel(level, dir, world, wrap);
    }

    public Level level() {
        return level;
    }

    public Path dir() {
        return dir;
    }

    /** The dimension this store belongs to. */
    public net.minecraft.resources.ResourceKey<Level> dimension() {
        return level.dimension();
    }

    public LodWorld world() {
        return world;
    }

    /** The world's wrap when it loops, null for an endless world. */
    public WorldWrap wrap() {
        return wrap;
    }

    /** True while the chunk is loaded in this level. */
    public boolean isLoaded(int chunkX, int chunkZ) {
        return loaded.contains(ChunkPos.asLong(chunkX, chunkZ));
    }

    public String name() {
        return level.dimension().location().toString();
    }

    int blockId(BlockState state) {
        Integer id = blockIds.get(state);
        if (id == null) {
            id = world.blockStates().id(BlockKeys.key(state));
            blockIds.put(state, id);
        }
        return id;
    }

    int biomeId(Holder<Biome> biome) {
        Integer id = biomeIds.get(biome);
        if (id == null) {
            id = world.biomes().id(BlockKeys.key(biome));
            biomeIds.put(biome, id);
        }
        return id;
    }
}
