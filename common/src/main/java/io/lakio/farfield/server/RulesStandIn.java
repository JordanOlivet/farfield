package io.lakio.farfield.server;

import io.lakio.farfield.compat.Palettes;
import io.lakio.farfield.core.preview.PreviewTile;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.EnumSet;
import java.util.Set;

/**
 * The stand-in chunk the generator's surface rules run on in the preview:
 * the ground's heights in the dimension's default block, and nothing else.
 */
final class RulesStandIn {

    /**
     * Blocks of the dimension's default block under a stand-in's surface for
     * its surface rules: they run on that block only, and read the depth
     * of stone above and below; deeper, a block of no rule stands for stone.
     */
    static final int CRUST = 6;
    private static final BlockState UNDER_CRUST = Blocks.BEDROCK.defaultBlockState();
    /**
     * Blocks under its lowest surface a stand-in for the surface rules goes
     * down to. The rules walk every block of every column down to the chunk's
     * bottom (a third of a tile's time when that was the world's), and read
     * the stone under a block only to tell a ceiling a few blocks thick.
     */
    static final int RULES_DEPTH = 64;
    /** What the surface rules read. */
    private static final Set<Heightmap.Types> WORLD_GEN_HEIGHTMAPS =
            EnumSet.of(Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG);

    private RulesStandIn() {
    }

    /**
     * The column of each 4-block cell the surface rules run on: one per cell,
     * as the tile keeps one top per cell. The others hold a block no rule
     * matches, at their height, so the rules still read the slope.
     */
    static boolean ruled(int x, int z) {
        return (x & 3) == PreviewTile.GRID / 2 && (z & 3) == PreviewTile.GRID / 2;
    }

    /**
     * A stand-in chunk for the surface rules, at the noise status with its
     * heightmaps, as the game hands a chunk to them: at that status a block
     * set updates the two world generation heightmaps, which the rules read
     * (their start in a column, the slope) and {@link PreviewGround} after them.
     * At the carvers status those stayed as primed: the pillars the rules
     * raise in eroded badlands were never ruled and kept the ground's block
     * for top. Down to {@link #RULES_DEPTH} blocks under its lowest surface
     * only: the {@link #ruled} columns hold the dimension's default block for
     * {@link #CRUST} blocks under the surface and a block no rule matches
     * under it; the other columns hold that block at their top alone, for the
     * slope the rules read from the heightmap (they never match it, and walk
     * through air faster than through blocks). The sea over lower ground. No
     * biomes: the rules ask the preview's biome lookup.
     */
    static ProtoChunk chunk(ServerLevel level, Palettes palettes, BlockState fluid, int seaLevel, int chunkX,
                            int chunkZ, int[] heights, int lowest, BlockState below) {
        int bottom = Math.max(level.getMinBuildHeight(), Math.floorDiv(lowest - RULES_DEPTH, 16) * 16);
        var span = net.minecraft.world.level.LevelHeightAccessor.create(bottom, level.getMaxBuildHeight() - bottom);
        LevelChunkSection[] sections = new LevelChunkSection[span.getSectionsCount()];
        for (int i = 0; i < sections.length; i++) {
            sections[i] = palettes.emptySection();
        }
        int bits = net.minecraft.util.Mth.ceillog2(span.getHeight() + 1);
        var surfaceTops = new net.minecraft.util.SimpleBitStorage(bits, 256);
        var floorTops = new net.minecraft.util.SimpleBitStorage(bits, 256);
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int h = heights[z * 16 + x];
                if (ruled(x, z)) {
                    for (int y = bottom; y < h; y++) {
                        sections[(y - bottom) >> 4].setBlockState(x, y & 15, z, y < h - CRUST ? UNDER_CRUST : below, false);
                    }
                } else if (h > bottom) {
                    sections[(h - 1 - bottom) >> 4].setBlockState(x, (h - 1) & 15, z, UNDER_CRUST, false);
                }
                int surfaceTop = h;
                for (int y = Math.max(h, bottom); fluid != null && y < seaLevel; y++) {
                    sections[(y - bottom) >> 4].setBlockState(x, y & 15, z, fluid, false);
                    surfaceTop = seaLevel;
                }
                floorTops.set(z * 16 + x, Math.max(h, bottom) - bottom);
                surfaceTops.set(z * 16 + x, Math.max(surfaceTop, bottom) - bottom);
            }
        }
        ProtoChunk chunk = palettes.protoChunk(new ChunkPos(chunkX, chunkZ), sections, span);
        chunk.setPersistedStatus(ChunkStatus.NOISE);
        if (knownTops(fluid, below)) {
            // What priming would find, without its scan of every column: the columns were just laid.
            chunk.setHeightmap(Heightmap.Types.WORLD_SURFACE_WG, surfaceTops.getRaw());
            chunk.setHeightmap(Heightmap.Types.OCEAN_FLOOR_WG, floorTops.getRaw());
        } else {
            Heightmap.primeHeightmaps(chunk, WORLD_GEN_HEIGHTMAPS);
        }
        return chunk;
    }

    /**
     * Whether a rules stand-in's heightmaps follow from its heights: the
     * ground's blocks stop motion and the sea's fluid does not, as in every
     * dimension known; else they are primed from the blocks.
     */
    private static boolean knownTops(BlockState fluid, BlockState below) {
        var floor = Heightmap.Types.OCEAN_FLOOR_WG.isOpaque();
        return floor.test(below) && floor.test(UNDER_CRUST) && (fluid == null || !floor.test(fluid));
    }
}
