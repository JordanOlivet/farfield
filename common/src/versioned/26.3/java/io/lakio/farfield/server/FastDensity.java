package io.lakio.farfield.server;

import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;

/**
 * Minecraft 26.3 (ADR-171): the world compiles its density functions, equal
 * parts computed once, so the caves' tiles (ADR-204) read them as they are.
 */
final class FastDensity {

    private final PointDensity density;

    FastDensity(RandomState state, DensityFunction f) {
        density = ColumnDensity.points(state, f)[0];
    }

    /** The density at a block. */
    double at(int x, int y, int z, double most) {
        return density.at(x, y, z);
    }
}
