package io.lakio.farfield.server;

import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.BlockKeys;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;

/** The biomes of a preview tile: at its chunks' surface, at the sea's top, and the icebergs those raise (ADR-054). */
final class TileBiomes {

    private TileBiomes() {
    }

    /**
     * Raises the samples [i0, i1] x [k0, k1] ({@code spacing} blocks apart;
     * those of built quarters kept) under the sea of a frozen ocean to the
     * icebergs vanilla's surface rule builds there; returns which samples
     * rose, {@code k * SAMPLES + i}.
     */
    static boolean[] icebergs(PreviewDimension d, AskedGenerator asked, PreviewTile tile, int x0, int z0, int spacing,
                              Holder<Biome>[] seaBiomes, int i0, int i1, int k0, int k1, int built) {
        boolean[] raised = new boolean[PreviewTile.SAMPLES * PreviewTile.SAMPLES];
        if (d.fluid == null || !d.fluid.is(Blocks.WATER)) {
            return raised;
        }
        for (int k = k0; k <= k1; k++) {
            for (int i = i0; i <= i1; i++) {
                if (tile.sample(i, k) > d.seaLevel || SurfaceSearch.kept(built, i, k)) {
                    continue;
                }
                int x = x0 + i * spacing;
                int z = z0 + k * spacing;
                Holder<Biome> biome = sea(d, asked, seaBiomes, x0, z0, i, k, spacing);
                if (!biome.is(Biomes.FROZEN_OCEAN) && !biome.is(Biomes.DEEP_FROZEN_OCEAN)) {
                    continue;
                }
                int top = d.iceberg(biome.value(), x, z);
                if (top != NoisePreview.UNKNOWN && top > tile.sample(i, k)) {
                    tile.setHeight(i, k, top);
                    raised[k * PreviewTile.SAMPLES + i] = true;
                }
            }
        }
        return raised;
    }

    /**
     * The biome at the sea's top at sample (i, k) of a tile, {@code spacing}
     * blocks apart, computed once: a sample and the cell it starts share it.
     */
    static Holder<Biome> sea(PreviewDimension d, AskedGenerator asked, Holder<Biome>[] seaBiomes, int x0, int z0,
                             int i, int k, int spacing) {
        int index = k * PreviewTile.SAMPLES + i;
        Holder<Biome> biome = seaBiomes[index];
        if (biome == null) {
            biome = Mc.noiseBiome(asked.biomes(), QuartPos.fromBlock(x0 + i * spacing),
                    QuartPos.fromBlock(d.seaLevel - 1), QuartPos.fromBlock(z0 + k * spacing), d.columnSampler.get());
            seaBiomes[index] = biome;
        }
        return biome;
    }

    /** Whether cell (cx, cz) touches a raised sample. */
    static boolean iceberg(boolean[] raised, int cx, int cz) {
        for (int k = cz; k <= Math.min(cz + 1, PreviewTile.SAMPLES - 1); k++) {
            for (int i = cx; i <= Math.min(cx + 1, PreviewTile.SAMPLES - 1); i++) {
                if (raised[k * PreviewTile.SAMPLES + i]) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The biome at the surface of the center of chunks [cx0, cx1) x [cz0,
     * cz1) (chunks {@code 16 << level} blocks wide), stored in the tile and
     * returned; null for the other chunks.
     */
    @SuppressWarnings("unchecked")
    static Holder<Biome>[] chunks(PreviewDimension d, AskedGenerator asked, PreviewTile tile, int x0, int z0, int level,
                                  LodWorld world, int cx0, int cx1, int cz0, int cz1) {
        Holder<Biome>[] out = new Holder[PreviewTile.CHUNKS * PreviewTile.CHUNKS];
        for (int cz = Math.max(0, cz0); cz < Math.min(PreviewTile.CHUNKS, cz1); cz++) {
            for (int cx = Math.max(0, cx0); cx < Math.min(PreviewTile.CHUNKS, cx1); cx++) {
                int x = x0 + ((cx * 16 + 8) << level);
                int z = z0 + ((cz * 16 + 8) << level);
                int y = tile.sample(cx * 4 + 2, cz * 4 + 2);
                Holder<Biome> biome = Mc.noiseBiome(asked.biomes(), QuartPos.fromBlock(x),
                        QuartPos.fromBlock(y), QuartPos.fromBlock(z), d.columnSampler.get());
                out[cz * PreviewTile.CHUNKS + cx] = biome;
                tile.setBiome(cx, cz, world.biomes().id(BlockKeys.key(biome)));
            }
        }
        return out;
    }
}
