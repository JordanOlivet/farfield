package io.lakio.farfield.server;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.preview.CaveShape;
import io.lakio.farfield.core.preview.CaveTile;
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.lod.BlockKeys;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * Builds one quarter of a tile of a dimension under a ceiling (ADR-204), at
 * any level: its density, or from {@link CaveShape#FLAT_FROM} up the
 * dimension's floor and roof, then its biomes and its ground. Nothing grows
 * in it yet.
 */
final class CaveBuilder {

    /** Dimensions whose surface rules failed, told once. */
    private static final Set<String> TOLD = ConcurrentHashMap.newKeySet();

    private final BooleanSupplier stopped;

    CaveBuilder(BooleanSupplier stopped) {
        this.stopped = stopped;
    }

    /**
     * Builds quarter q and stores the tile, or builds it on {@code base},
     * unstored, when given. Returns the tile's quarters, or -1 when the
     * preview stopped meanwhile.
     */
    int build(PreviewDimension d, int level, int tileX, int tileZ, int q, PreviewTile base, long start)
            throws IOException {
        CaveShape shape = d.caves().shape;
        int[] layers = level < CaveShape.FLAT_FROM ? shape.layers() : shape.flatLayers();
        PreviewTile tile = base != null ? base : d.world.preview().load(level, tileX, tileZ);
        if (tile == null) {
            tile = new PreviewTile();
            tile.setLevel(level);
            tile.setQuarters(0);
        }
        CaveTile cave = new CaveTile(layers);
        if (tile.cave() == null || !tile.cave().sameLayers(cave)) {
            tile.setCave(cave);
            tile.setQuarters(0);
        }
        cave = tile.cave();
        tile.setBelow(id(d, d.defaultBlock));
        if (d.fluid != null) {
            tile.setWater(id(d, d.fluid), d.seaLevel);
            cave.setFluidLight(d.fluid.getLightEmission());
        }
        int half = PreviewTile.QUARTER_SAMPLES;
        int i0 = (q & 1) * half;
        int k0 = (q >> 1) * half;
        int x0 = tileX * PreviewStore.blocks(level);
        int z0 = tileZ * PreviewStore.blocks(level);
        if (!density(d, cave, level, x0, z0, i0, k0, half)) {
            return -1;
        }
        long t = TileBuilder.stage(d, TileBuilder.HEIGHTS, start);
        CaveGround ground = new CaveGround(d, cave, level, x0, z0);
        boolean[] sameBiome = ground.biomes(i0 / 4, k0 / 4, half / 4);
        t = TileBuilder.stage(d, TileBuilder.BIOMES, t);
        try {
            ground.cells(i0, k0, half, sameBiome);
        } catch (ReflectiveOperationException | RuntimeException e) { // a mod's rule
            String name = d.key.location().toString();
            if (TOLD.add(name)) {
                Farfield.LOG.warn("Noise preview of {}: the surface rules failed in its caves; what they had not laid"
                        + " yet stays plain rock", name, e);
            }
        }
        t = TileBuilder.stage(d, TileBuilder.GROUND, t);
        tile.setQuarter(q, true);
        if (stopped.getAsBoolean()) {
            return -1; // the stores close next
        }
        if (base == null) {
            d.world.preview().write(level, tileX, tileZ, tile, 1 << q);
        }
        TileBuilder.stage(d, TileBuilder.WRITE, t);
        return tile.quarters();
    }

    /** Sets the samples of a quarter; false when the preview stopped meanwhile. */
    private boolean density(PreviewDimension d, CaveTile cave, int level, int x0, int z0, int i0, int k0, int half) {
        CaveShape shape = d.caves().shape;
        CaveTerrain.Reading reading = d.caves().reading();
        int spacing = PreviewTile.GRID << level;
        for (int k = k0; k <= k0 + half; k++) {
            if (stopped.getAsBoolean()) {
                return false;
            }
            for (int i = i0; i <= i0 + half; i++) {
                for (int j = 0; j < cave.layers(); j++) {
                    int y = cave.layer(j);
                    cave.setValue(i, k, j, level < CaveShape.FLAT_FROM
                            ? shape.stored(reading.at(x0 + i * spacing, y, z0 + k * spacing, shape.most()))
                            : shape.flat(y));
                }
            }
        }
        return true;
    }

    private static int id(PreviewDimension d, net.minecraft.world.level.block.state.BlockState state) {
        return d.world.blockStates().id(BlockKeys.key(state));
    }
}
