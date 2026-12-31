package io.lakio.farfield.server;

import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.BlockKeys;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The blocks a preview tile shows in each of its cells (4 blocks a side at
 * level 0): the top and the filler, the icebergs, the frozen sea, and the
 * guess from the biome and the slope where the generator's surface rules do
 * not run (ADR-101).
 */
final class TileCells {

    /** A rise of this many blocks between two samples (4 blocks apart) shows bare stone. */
    static final int CLIFF_RISE = 8;
    /** Blocks above the sea from which an iceberg's top shows snow (vanilla: 18 to 27, random). */
    private static final int ICEBERG_SNOW = 22;

    private TileCells() {
    }

    /** Whether cell (cx, cz) lies in a built quarter of {@code built}. */
    private static boolean cellKept(int built, int cx, int cz) {
        int half = PreviewTile.QUARTER_SAMPLES;
        return (built >> ((cz < half ? 0 : 2) + (cx < half ? 0 : 1)) & 1) != 0;
    }

    /**
     * Sets a tile's cells [c0x, c1x) x [c0z, c1z] (those of built quarters
     * kept) from its samples and biomes: the top and filler blocks (from the
     * surface rules when {@code rules} is given, else the biome's measured
     * ground when {@code profiles} is given and knows it, else guessed), the
     * icebergs, the frozen sea; then the tile's ground, sea and ice. Returns
     * the cells icebergs took.
     */
    static boolean[] cells(PreviewDimension d, AskedGenerator asked, PreviewTile tile, int x0, int z0, int spacing,
                                   Materials m, Holder<Biome>[] chunkBiomes, boolean[] icebergs, Holder<Biome>[] seaBiomes,
                                   PreviewProfiles profiles, CoarseGround rules, int c0x, int c1x, int c0z, int c1z, int built) {
        boolean[] icebergCells = new boolean[PreviewTile.CELLS * PreviewTile.CELLS];
        int cliff = CLIFF_RISE * spacing / PreviewTile.GRID;
        for (int cz = c0z; cz < c1z; cz++) {
            for (int cx = c0x; cx < c1x; cx++) {
                if (cellKept(built, cx, cz)) {
                    continue;
                }
                int h = Math.max(Math.max(tile.sample(cx, cz), tile.sample(cx + 1, cz)),
                        Math.max(tile.sample(cx, cz + 1), tile.sample(cx + 1, cz + 1)));
                int low = Math.min(Math.min(tile.sample(cx, cz), tile.sample(cx + 1, cz)),
                        Math.min(tile.sample(cx, cz + 1), tile.sample(cx + 1, cz + 1)));
                Holder<Biome> biome = chunkBiomes[(cz >> 2) * PreviewTile.CHUNKS + (cx >> 2)];
                int x = x0 + cx * spacing;
                int z = z0 + cz * spacing;
                boolean steep = h - low >= cliff;
                BlockState[] ruled = rules == null ? null : rules.cell(cx, cz, h, low);
                long measured = ruled != null ? (long) m.cachedId(ruled[0]) << 32 | (m.cachedId(ruled[1]) & 0xFFFFFFFFL)
                        : profiles == null ? -1 : profiles.ground(tile.biome(cx >> 2, cz >> 2),
                        d.fluid != null && h <= d.seaLevel ? PreviewProfiles.UNDER_SEA
                                : steep ? PreviewProfiles.STEEP : PreviewProfiles.FLAT);
                if (measured >= 0) {
                    int top = (int) (measured >>> 32);
                    int filler = (int) measured;
                    // Snow over the rules' top on cold land, as a level-0 tile's cells have it.
                    if (ruled != null ? rules.snow() : h > d.seaLevel && d.snows
                            && Mc.coldEnoughToSnow(biome.value(), new BlockPos(x + spacing / 2, h, z + spacing / 2), d.seaLevel)) {
                        filler = top;
                        top = m.snow;
                    }
                    m.set(top, filler);
                } else {
                    m.surface(biome, x, h, z, steep);
                }
                if (h > d.seaLevel && TileBiomes.iceberg(icebergs, cx, cz)) {
                    // Vanilla caps the highest icebergs with a few blocks of snow from sea + 18 to 27.
                    m.set(h - 1 > d.generator.getSeaLevel() + ICEBERG_SNOW ? m.snow : m.packedIce, m.packedIce);
                    icebergCells[cz * PreviewTile.CELLS + cx] = true;
                }
                tile.setCell(cx, cz, m.top, m.filler);
                // Vanilla's freeze_top_layer: the sea's top block turns to ice where the
                // biome there is too cold to rain (frozen oceans: a noise leaves open water).
                // The cell's own biome at the sea's top, as vanilla, not the chunk's: one
                // chunk-wide biome left whole chunks of open water in a frozen sea.
                if (m.ice >= 0 && low < d.seaLevel) {
                    Holder<Biome> surface = TileBiomes.sea(d, asked, seaBiomes, x0, z0, cx, cz, spacing);
                    tile.setFrozen(cx, cz, !Mc.warmEnoughToRain(surface.value(),
                            new BlockPos(x + spacing / 2, d.seaLevel - 1, z + spacing / 2), d.seaLevel));
                }
            }
        }
        tile.setBelow(m.below);
        tile.setWater(m.water, d.seaLevel);
        tile.setIce(m.ice);
        tile.setIceberg(m.packedIce);
        tile.setPlantGround(m.grass);
        return icebergCells;
    }

    /** Material ids of one world for the surface guesses; {@link #surface} sets {@link #top} and {@link #filler}. */
    static final class Materials {
        final LodWorld world;
        final PreviewDimension d;
        final int below;
        final int water;
        final int grass;
        final int snow;
        final int packedIce;
        /** A snow layer, on tree tops. */
        final int snowLayer;
        /** Ice over a frozen water sea; -1 for other fluids. */
        final int ice;
        int top;
        int filler;

        Materials(LodWorld world, PreviewDimension d) {
            this.world = world;
            this.d = d;
            below = id(d.defaultBlock);
            water = d.fluid == null ? -1 : id(d.fluid);
            ice = d.fluid != null && d.fluid.is(Blocks.WATER) ? id(Blocks.ICE.defaultBlockState()) : -1;
            grass = id(Blocks.GRASS_BLOCK.defaultBlockState());
            snow = id(Blocks.SNOW_BLOCK.defaultBlockState());
            packedIce = id(Blocks.PACKED_ICE.defaultBlockState());
            snowLayer = id(Blocks.SNOW.defaultBlockState());
        }

        /** Walls and roof of a village style ({@link PreviewVillages}). */
        int[] village(int style) {
            return switch (style) {
                case PreviewVillages.DESERT -> new int[]{id(Blocks.SMOOTH_SANDSTONE.defaultBlockState()),
                        id(Blocks.CUT_SANDSTONE.defaultBlockState())};
                case PreviewVillages.SAVANNA -> new int[]{id(Blocks.ACACIA_PLANKS.defaultBlockState()),
                        id(Blocks.ACACIA_LOG.defaultBlockState())};
                case PreviewVillages.TAIGA -> new int[]{id(Blocks.SPRUCE_PLANKS.defaultBlockState()),
                        id(Blocks.DARK_OAK_PLANKS.defaultBlockState())};
                case PreviewVillages.SNOWY -> new int[]{id(Blocks.SPRUCE_PLANKS.defaultBlockState()), snow};
                default -> new int[]{id(Blocks.OAK_PLANKS.defaultBlockState()),
                        id(Blocks.SPRUCE_PLANKS.defaultBlockState())};
            };
        }

        int id(BlockState state) {
            return world.blockStates().id(BlockKeys.key(state));
        }

        private void set(int topMaterial, int fillerMaterial) {
            top = topMaterial;
            filler = fillerMaterial;
        }

        /**
         * The blocks seen on top of a cell and just under it, guessed from its
         * biome and slope ({@link #guess}); the generator's surface rules replace
         * them where they run (ADR-101).
         */
        void surface(Holder<Biome> biome, int x, int surfaceY, int z, boolean steep) {
            BlockState[] g = guess(biome, x, surfaceY, z, steep, d.seaLevel, d.fluid != null, d.end, d.defaultBlock);
            set(cachedId(g[0]), cachedId(g[1]));
        }

        private final java.util.Map<BlockState, Integer> ids = new java.util.IdentityHashMap<>();

        private int cachedId(BlockState state) {
            return ids.computeIfAbsent(state, this::id);
        }
    }

    /**
     * The top block of a column and the one under it, guessed from its biome
     * and slope: the preview's ground before ADR-101, and still where the
     * generator's surface rules cannot run. {top, filler}.
     */
    static BlockState[] guess(Holder<Biome> biome, int x, int surfaceY, int z, boolean steep, int seaLevel,
                              boolean sea, boolean end, BlockState below) {
        if (end) {
            return new BlockState[]{below, below};
        }
        if (surfaceY < seaLevel && sea) {
            BlockState floor = biome.value().getBaseTemperature() < 0.15f ? Blocks.GRAVEL.defaultBlockState()
                    : Blocks.SAND.defaultBlockState();
            return new BlockState[]{floor, floor};
        }
        if (biome.is(BiomeTags.IS_BADLANDS)) {
            return new BlockState[]{steep ? Blocks.TERRACOTTA.defaultBlockState() : Blocks.RED_SAND.defaultBlockState(),
                    Blocks.TERRACOTTA.defaultBlockState()};
        }
        if (biome.is(Biomes.DESERT) || biome.is(BiomeTags.IS_BEACH)) {
            return new BlockState[]{Blocks.SAND.defaultBlockState(), Blocks.SANDSTONE.defaultBlockState()};
        }
        if (steep || biome.is(Biomes.STONY_PEAKS) || biome.is(Biomes.STONY_SHORE)) {
            return new BlockState[]{Blocks.STONE.defaultBlockState(), Blocks.STONE.defaultBlockState()};
        }
        if (Mc.coldEnoughToSnow(biome.value(), new BlockPos(x, surfaceY, z), seaLevel)) {
            return new BlockState[]{Blocks.SNOW_BLOCK.defaultBlockState(), biome.is(BiomeTags.IS_MOUNTAIN)
                    ? Blocks.SNOW_BLOCK.defaultBlockState() : Blocks.DIRT.defaultBlockState()};
        }
        if (biome.is(Biomes.MUSHROOM_FIELDS)) {
            return new BlockState[]{Blocks.MYCELIUM.defaultBlockState(), Blocks.DIRT.defaultBlockState()};
        }
        return new BlockState[]{Blocks.GRASS_BLOCK.defaultBlockState(), Blocks.DIRT.defaultBlockState()};
    }

    /** Height a 4-block cell rises across its corners from which the guess calls it a cliff. */
    static int cliffRise() {
        return CLIFF_RISE;
    }
}
