package io.lakio.farfield.server;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.core.preview.CaveShape;
import io.lakio.farfield.core.preview.CaveTile;
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.util.ByteWriter;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.BlockKeys;
import io.lakio.farfield.lod.LodLevel;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

/**
 * The measure an operator runs on a tile of a dimension under a ceiling
 * ({@code /farfield spike caves}, ADR-204): its time a stage and its size,
 * then how far it is from the plain density, from the generator's own
 * columns and, at level 0, from real chunks. Nothing is stored.
 */
final class CaveSpike {

    /** Columns compared with the generator's. */
    private static final int COLUMNS = 1024;
    /** Chunks a side compared with the tile, which generates them. */
    private static final int REAL_CHUNKS = 4;

    private CaveSpike() {
    }

    static int start(CommandContext<CommandSourceStack> c) {
        CommandSourceStack source = c.getSource();
        ServerLevel level = source.getLevel();
        int tileLevel = IntegerArgumentType.getInteger(c, "level");
        int x = IntegerArgumentType.getInteger(c, "x");
        int z = IntegerArgumentType.getInteger(c, "z");
        LodWorld world = LodServer.world(level.dimension());
        if (world == null || !level.dimensionType().hasCeiling()
                || !(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator generator)) {
            source.sendFailure(Component.literal("No LODs here, no ceiling, or no noise generator."));
            return 0;
        }
        Thread t = new Thread(() -> {
            try {
                PreviewDimension d = new PreviewDimension(level, generator);
                d.enter(world);
                run(d, tileLevel, x, z);
                say("done");
            } catch (IOException | RuntimeException e) {
                Farfield.LOG.warn("Cave spike failed", e);
            }
        }, "farfield-cave-spike");
        t.setDaemon(true);
        t.start();
        source.sendSuccess(() -> Component.literal("Cave spike started, its answer goes to the log"), true);
        return 1;
    }

    private static void say(String format, Object... args) {
        Farfield.LOG.info("Cave spike: {}", String.format(Locale.ROOT, format, args));
    }

    private static void run(PreviewDimension d, int tileLevel, int x, int z) throws IOException {
        int size = PreviewStore.blocks(tileLevel);
        int tileX = Math.floorDiv(x, size);
        int tileZ = Math.floorDiv(z, size);
        d.caves();
        PreviewTile tile = new PreviewTile();
        tile.setLevel(tileLevel);
        tile.setQuarters(0);
        CaveBuilder builder = new CaveBuilder(() -> false);
        long start = System.nanoTime();
        for (int q = 0; q < 4; q++) {
            builder.build(d, tileLevel, tileX, tileZ, q, tile, System.nanoTime());
        }
        StringBuilder stages = new StringBuilder();
        for (int i = 0; i < TileBuilder.STAGES.length; i++) {
            stages.append(' ').append(TileBuilder.STAGES[i]).append(' ').append(d.stageNanos.getAndSet(i, 0) / 1_000_000);
        }
        long ms = (System.nanoTime() - start) / 1_000_000;
        ByteWriter bytes = new ByteWriter(1 << 20);
        tile.encode(bytes);
        say("%s, level %d, tile %d %d: %d ms (%s), %d bytes before compression", d.key.location(), tileLevel, tileX,
                tileZ, ms, stages.toString().trim(), bytes.length());
        if (tileLevel >= CaveShape.FLAT_FROM) {
            return;
        }
        sides(d, tile, tileX * size, tileZ * size);
        columns(d, tile, tileX * size, tileZ * size, size);
        if (tileLevel == 0) {
            real(d, tile, tileX * size, tileZ * size);
        }
    }

    /** The samples the fast reading put on the other side of the surface than the plain one. */
    private static void sides(PreviewDimension d, PreviewTile tile, int x0, int z0) {
        CaveTile cave = tile.cave();
        PointDensity plain = d.columnDensity.get();
        int spacing = PreviewTile.GRID << tile.level();
        int other = 0;
        int differ = 0;
        long start = System.nanoTime();
        for (int k = 0; k < PreviewTile.SAMPLES; k++) {
            for (int i = 0; i < PreviewTile.SAMPLES; i++) {
                for (int j = 0; j < cave.layers(); j++) {
                    int value = d.caves().shape.stored(plain.at(x0 + i * spacing, cave.layer(j), z0 + k * spacing));
                    other += value > 0 != cave.value(i, k, j) > 0 ? 1 : 0;
                    differ += value != cave.value(i, k, j) ? 1 : 0;
                }
            }
        }
        say("against the plain density, read in %d ms: %d samples on the other side, %d differ, of %d",
                (System.nanoTime() - start) / 1_000_000, other, differ,
                PreviewTile.SAMPLES * PreviewTile.SAMPLES * cave.layers());
    }

    /** The tile's blocks against the generator's columns, before carvers and features. */
    private static void columns(PreviewDimension d, PreviewTile tile, int x0, int z0, int size) {
        CaveTile cave = tile.cave();
        Random random = new Random(7);
        long wrong = 0;
        long far = 0;
        boolean[] truth = new boolean[cave.top() - cave.bottom()];
        for (int n = 0; n < COLUMNS; n++) {
            int bx = random.nextInt(size);
            int bz = random.nextInt(size);
            NoiseColumn column = d.generator.getBaseColumn(x0 + bx, z0 + bz, d.level,
                    d.level.getChunkSource().randomState());
            for (int y = 0; y < truth.length; y++) {
                truth[y] = ground(column.getBlock(cave.bottom() + y));
            }
            for (int y = 0; y < truth.length; y++) {
                boolean got = cave.solid(tile.level(), bx, cave.bottom() + y, bz);
                if (got != truth[y]) {
                    wrong++;
                    far += near(truth, y, got) ? 0 : 1;
                }
            }
        }
        double total = (double) COLUMNS * truth.length / 100;
        say("against the generator's columns: %.3f %% of the blocks wrong, %.3f %% by more than 2 blocks", wrong / total,
                far / total);
    }

    private static boolean ground(BlockState state) {
        return !state.isAir() && state.getFluidState().isEmpty();
    }

    /** Whether the column holds {@code value} within two blocks of {@code y}. */
    private static boolean near(boolean[] column, int y, boolean value) {
        for (int at = Math.max(0, y - 2); at <= Math.min(column.length - 1, y + 2); at++) {
            if (column[at] == value) {
                return true;
            }
        }
        return false;
    }

    /** The blocks and floors of the tile's first chunks against the real ones, carved and decorated. */
    private static void real(PreviewDimension d, PreviewTile tile, int x0, int z0) {
        CaveTile cave = tile.cave();
        int wrong = 0;
        int blocks = 0;
        int[] floors = new int[2];
        int[] ceilings = new int[2];
        Map<String, Integer> others = new TreeMap<>();
        for (int c = 0; c < REAL_CHUNKS * REAL_CHUNKS; c++) {
            LevelChunk chunk = d.level.getChunk((x0 >> 4) + c % REAL_CHUNKS, (z0 >> 4) + c / REAL_CHUNKS);
            for (int p = 0; p < 256; p++) {
                int bx = c % REAL_CHUNKS * 16 + (p & 15);
                int bz = c / REAL_CHUNKS * 16 + (p >> 4);
                boolean center = (bx & 3) == 2 && (bz & 3) == 2;
                for (int y = cave.bottom(); y < cave.top(); y++) {
                    boolean solid = cave.solid(0, bx, y, bz);
                    BlockState state = chunk.getBlockState(new BlockPos(x0 + bx, y, z0 + bz));
                    blocks++;
                    wrong += solid != ground(state) ? 1 : 0;
                    if (!center || !solid || !ground(state)) {
                        continue;
                    }
                    CaveTile.Ground ground = cave.ground(bx >> 2, bz >> 2, cave.box(y));
                    if (ground != null && !cave.solid(0, bx, y + 1, bz)) {
                        compare(d, ground.floor(), state, floors, "floor ", others);
                    } else if (ground != null && y > cave.bottom() && !cave.solid(0, bx, y - 1, bz)) {
                        compare(d, ground.ceiling(), state, ceilings, "ceiling ", others);
                    }
                }
            }
        }
        say("against %d real chunks: %.2f %% of the blocks wrong; the floor's block right at %d of %d, the ceiling's at"
                        + " %d of %d; the others, tile then real: %s", REAL_CHUNKS * REAL_CHUNKS, wrong * 100.0 / blocks,
                floors[0], floors[1], ceilings[0], ceilings[1], others.entrySet().stream()
                        .sorted((a, b) -> b.getValue() - a.getValue()).limit(12).toList());
    }

    private static void compare(PreviewDimension d, int material, BlockState real, int[] counts, String kind,
                                Map<String, Integer> others) {
        String tile = d.world.blockStates().key(material);
        String key = BlockKeys.key(real);
        counts[1]++;
        if (key.equals(tile)) {
            counts[0]++;
        } else {
            others.merge((kind + tile + " " + key).replace("minecraft:", ""), 1, Integer::sum);
        }
    }
}
