package io.lakio.farfield.server;

import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.core.preview.CaveTile;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.lod.BlockKeys;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The biomes of a cave tile, and the blocks of its floors and ceilings from
 * the generator's surface rules (ADR-204), run at the center of each cell
 * ({@link SurfaceColumns}), at each box a surface passes through.
 *
 * <p>A biome is sampled every {@link CaveTile#SLICE} blocks of height at a
 * chunk's center. Where they are all the same there, as in the Nether, each
 * of the chunk's cells has one sample of its own for the rules; elsewhere one
 * a slice the rules ask about.
 */
final class CaveGround {

    /** Blocks of stone counted from a surface: the rules tell thin ledges and ceilings apart. */
    private static final int DEPTH = 16;

    private final PreviewDimension d;
    private final CaveTile cave;
    private final int level;
    private final int x0;
    private final int z0;
    private final int spacing;
    private final int sea;
    private final SurfaceColumns rules;
    private final float[] column;
    private final Map<BlockState, Integer> materials = new IdentityHashMap<>();
    /** The biomes of the cell the rules are at, by slice, or by the first one alone. */
    private final Holder<Biome>[] cellBiomes;
    private boolean oneBiome;
    private int cellX;
    private int cellZ;

    @SuppressWarnings("unchecked")
    CaveGround(PreviewDimension d, CaveTile cave, int level, int x0, int z0) {
        this.d = d;
        this.cave = cave;
        this.level = level;
        this.x0 = x0;
        this.z0 = z0;
        spacing = PreviewTile.GRID << level;
        sea = d.fluid != null ? d.seaLevel : Integer.MIN_VALUE;
        column = new float[cave.layers()];
        cellBiomes = new Holder[slice(cave.top() - 1) + 1];
        rules = SurfaceColumns.create(d.level, d.generator,
                SurfaceInputs.surfaceNoise(d.level, d.generator, d.fluid, d.seaLevel, x0 >> 4, z0 >> 4), this::biome,
                d.fluid, d.seaLevel);
        if (rules != null) {
            int[] roof = new int[256];
            Arrays.fill(roof, cave.top());
            rules.chunk(roof);
        }
    }

    private int slice(int y) {
        return Math.max(0, Math.min(cave.top() - 1 - cave.bottom(), y - cave.bottom())) / CaveTile.SLICE;
    }

    private Holder<Biome> sample(int x, int y, int z) {
        return Mc.noiseBiome(d.biomes, QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z),
                d.columnSampler.get());
    }

    /** The biome the rules read at a block of the cell they are at. */
    private Holder<Biome> biome(BlockPos pos) {
        int slice = oneBiome ? 0 : slice(pos.getY());
        Holder<Biome> biome = cellBiomes[slice];
        if (biome == null) {
            biome = sample(cellX, cave.bottom() + slice * CaveTile.SLICE + CaveTile.SLICE / 2, cellZ);
            cellBiomes[slice] = biome;
        }
        return biome;
    }

    /** Samples the biomes of chunks [cx0, cx0 + n) x [cz0, cz0 + n); whether each has one biome over its height. */
    boolean[] biomes(int cx0, int cz0, int n) {
        boolean[] same = new boolean[PreviewTile.CHUNKS * PreviewTile.CHUNKS];
        Map<Holder<Biome>, Integer> ids = new IdentityHashMap<>();
        for (int cz = cz0; cz < cz0 + n; cz++) {
            for (int cx = cx0; cx < cx0 + n; cx++) {
                Holder<Biome> first = null;
                boolean one = true;
                for (int slice = 0; slice < cellBiomes.length; slice++) {
                    Holder<Biome> biome = sample(x0 + ((cx * 16 + 8) << level),
                            cave.bottom() + slice * CaveTile.SLICE + CaveTile.SLICE / 2, z0 + ((cz * 16 + 8) << level));
                    first = first == null ? biome : first;
                    one &= biome == first;
                    cave.setBiome(cx, cz, slice, ids.computeIfAbsent(biome, b -> d.world.biomes().id(BlockKeys.key(b))));
                }
                same[cz * PreviewTile.CHUNKS + cx] = one;
            }
        }
        return same;
    }

    /** Lays the ground of cells [cx0, cx0 + n) x [cz0, cz0 + n), whose samples are set. */
    void cells(int cx0, int cz0, int n, boolean[] sameBiome) throws ReflectiveOperationException {
        int rock = material(d.defaultBlock);
        CaveTile.Ground plain = new CaveTile.Ground(rock, rock, rock);
        for (int cz = cz0; cz < cz0 + n; cz++) {
            for (int cx = cx0; cx < cx0 + n; cx++) {
                int bx = cx * spacing + spacing / 2;
                int bz = cz * spacing + spacing / 2;
                oneBiome = sameBiome[(cz >> 2) * PreviewTile.CHUNKS + (cx >> 2)];
                Arrays.fill(cellBiomes, null);
                cellX = x0 + bx;
                cellZ = z0 + bz;
                cave.column(level, bx, bz, column);
                boolean started = false;
                for (int j = 0; j < cave.boxes(); j++) {
                    if (!cave.surface(cx, cz, j)) {
                        cave.setGround(cx, cz, j, plain);
                        continue;
                    }
                    if (rules == null) {
                        cave.setGround(cx, cz, j, plain);
                        continue;
                    }
                    if (!started) {
                        rules.startColumn(cellX, cellZ);
                        started = true;
                    }
                    cave.setGround(cx, cz, j, ground(j));
                }
            }
        }
    }

    /**
     * The blocks of box j: at the surface the cell's center has there, else,
     * where only its corners have one, as if one were half way up.
     */
    private CaveTile.Ground ground(int j) throws ReflectiveOperationException {
        boolean solid = column[j] > 0;
        int y = cave.layer(j) + 1;
        while (y < cave.layer(j + 1) && solid(y) == solid) {
            y++;
        }
        boolean crosses = y < cave.top() && solid(y) != solid || y == cave.top() && solid;
        int middle = (cave.layer(j) + cave.layer(j + 1)) / 2;
        int floor = crosses && solid ? y - 1 : middle;
        int ceiling = crosses && !solid ? y : middle;
        int under = depth(floor, -1);
        int top = rule(floor, 1, under);
        return new CaveTile.Ground(top, rule(floor - 1, 2, Math.max(1, under - 1)), rule(ceiling, depth(ceiling, 1), 1));
    }

    private boolean solid(int y) {
        if (y < cave.bottom() || y >= cave.top()) {
            return y < cave.bottom();
        }
        int j = cave.box(y);
        return column[j] + (column[j + 1] - column[j]) * (y - cave.layer(j)) / (cave.layer(j + 1) - cave.layer(j)) > 0;
    }

    /** Blocks of stone from y on in direction {@code step}, itself counted, {@link #DEPTH} at most. */
    private int depth(int y, int step) {
        int n = 1;
        while (n < DEPTH && solid(y + n * step)) {
            n++;
        }
        return n;
    }

    private int rule(int y, int above, int below) throws ReflectiveOperationException {
        BlockState state = rules.block(cellX, y, cellZ, above, below, y < sea ? sea : Integer.MIN_VALUE);
        // A rule may lay air or a fluid; the surface stands one block lower then, of the same stone.
        return material(state == null || !Heightmap.Types.OCEAN_FLOOR_WG.isOpaque().test(state) ? d.defaultBlock : state);
    }

    private int material(BlockState state) {
        return materials.computeIfAbsent(state, s -> d.world.blockStates().id(BlockKeys.key(s)));
    }
}
