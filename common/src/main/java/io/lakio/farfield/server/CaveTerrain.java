package io.lakio.farfield.server;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.core.preview.CaveShape;
import io.lakio.farfield.core.preview.CaveTile;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * The density of a dimension under a ceiling as its tiles read it (ADR-204):
 * its shape, measured once on a few columns, and the fast reading, used only
 * when it puts every block of those columns on the side the plain one does.
 */
final class CaveTerrain {

    /** A density read at a block, exact only between {@code -most} and {@code most}. */
    @FunctionalInterface
    interface Reading {
        double at(int x, int y, int z, double most);
    }

    final CaveShape shape;
    private final ThreadLocal<Reading> reading;

    private CaveTerrain(CaveShape shape, ThreadLocal<Reading> reading) {
        this.shape = shape;
        this.reading = reading;
    }

    /** Measures a dimension: a thousand or so densities, so on a preview thread. */
    static CaveTerrain of(ServerLevel level, NoiseBasedChunkGenerator generator) {
        RandomState state = level.getChunkSource().randomState();
        DensityFunction density = Mc.noiseRouter(state, generator).finalDensity();
        var noise = generator.generatorSettings().value().noiseSettings().clampToHeightAccessor(level);
        int[] layers = CaveTile.evenLayers(noise.minY(), noise.height(), Mc.cellHeight(noise));
        PointDensity plain = ColumnDensity.points(state, density)[0];
        double[][] columns = new double[GeneratorTerrain.PLACES][layers.length];
        long start = System.nanoTime();
        for (int i = 0; i < columns.length; i++) {
            for (int j = 0; j < layers.length; j++) {
                columns[i][j] = plain.at(x(i), layers[j], z(i));
            }
        }
        long plainNanos = System.nanoTime() - start;
        CaveShape shape = CaveShape.of(layers, columns);
        start = System.nanoTime();
        String why = differs(state, density, shape, columns);
        long fastNanos = System.nanoTime() - start;
        String name = level.dimension().location().toString();
        if (why != null) {
            Farfield.LOG.warn("Noise preview of {}: its density is read as it is, slower, the fast reading {}", name, why);
        }
        Farfield.LOG.info("Noise preview of {}: caves from block {} to {}, {} layers, floor at {} and roof at {} past the"
                + " real ones, {} (ADR-204)", name, layers[0], layers[layers.length - 1], layers.length, shape.floor(),
                shape.roof(), String.format(java.util.Locale.ROOT, "%d columns read in %.1f ms, %.1f ms fast", columns.length,
                        plainNanos / 1e6, fastNanos / 1e6));
        return new CaveTerrain(shape, ThreadLocal.withInitial(why == null ? () -> new FastDensity(state, density)::at : () -> {
            PointDensity own = ColumnDensity.points(state, density)[0];
            return (x, y, z, most) -> own.at(x, y, z);
        }));
    }

    /** A place on the grid of the finest tiles. */
    private static int x(int i) {
        return GeneratorTerrain.placeX(i) & ~3;
    }

    private static int z(int i) {
        return GeneratorTerrain.placeZ(i) & ~3;
    }

    /** What is wrong with the fast reading of the columns, null when each block lies on the side it should. */
    private static String differs(RandomState state, DensityFunction density, CaveShape shape, double[][] columns) {
        try {
            FastDensity fast = new FastDensity(state, density);
            for (int i = 0; i < columns.length; i++) {
                for (int j = 0; j < shape.layers().length; j++) {
                    int y = shape.layers()[j];
                    double value = fast.at(x(i), y, z(i), shape.most());
                    if (shape.stored(value) != shape.stored(columns[i][j])) {
                        return "gives " + value + " for " + columns[i][j] + " at " + x(i) + " " + y + " " + z(i);
                    }
                }
            }
            return null;
        } catch (RuntimeException e) {
            return "failed: " + e;
        }
    }

    /** This thread's reading. */
    Reading reading() {
        return reading.get();
    }
}
