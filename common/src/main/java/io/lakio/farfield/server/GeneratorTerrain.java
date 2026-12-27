package io.lakio.farfield.server;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.preview.FloatingGround;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.preview.TerrainSource;
import io.lakio.farfield.core.util.OwnMethods;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;

/**
 * The ground of a generator that extends the game's noise generator but
 * fills its chunks its own way (ADR-199): the noise router says nothing of
 * it, so the preview asks the generator, through the methods of the game any
 * generator answers ({@code getBaseHeight}, {@code getBaseColumn}).
 *
 * <p>Such a generator is told by the terrain fill its class overrides,
 * found by the shape of its parameters, which holds under every mapping,
 * then by the heights it answers: those of the noise keep the noise's path.
 */
final class GeneratorTerrain {

    /** The places asked when a generator is looked at: a spiral, to 8 km of the world's origin. */
    private static final int PLACES = 64;
    private static final int PLACE_STEP = 128;
    private static final double GOLDEN_ANGLE = 2.399963229728653;
    /** Of them, those whose height is compared with the noise's (about 2.3 ms each, ADR-037). */
    private static final int COMPARED = 16;

    /**
     * What a look at a generator found.
     *
     * @param why     the reason, for a log line
     * @param columns the generator answers columns of its own: undersides are read from them
     * @param sea     it lays the sea of its settings
     */
    record Look(TerrainSource source, String why, boolean columns, boolean sea) {
    }

    /** Looked at once: the commands and the pregeneration ask again. */
    private static final Map<NoiseBasedChunkGenerator, Look> LOOKS = Collections.synchronizedMap(new WeakHashMap<>());

    private final NoiseBasedChunkGenerator generator;
    private final ServerLevel level;
    private final RandomState state;
    private final int minY;
    private final boolean columns;
    private final int sea;

    GeneratorTerrain(ServerLevel level, NoiseBasedChunkGenerator generator, Look look, boolean fluid) {
        this.generator = generator;
        this.level = level;
        state = level.getChunkSource().randomState();
        minY = level.getMinBuildHeight();
        columns = look.columns();
        sea = look.sea() && fluid ? generator.getSeaLevel() : minY;
    }

    /**
     * Whether snow lies on a dimension's cold ground: its settings name a
     * fluid, laid as a sea or not (a mod's sky world has snow and no sea).
     */
    static boolean snows(ServerLevel level) {
        return level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator noise
                && !noise.generatorSettings().value().defaultFluid().isAir();
    }

    static Look look(ServerLevel level, NoiseBasedChunkGenerator generator) {
        Look look = LOOKS.get(generator);
        if (look == null) {
            look = inspect(level, generator);
            LOOKS.put(generator, look);
        }
        return look;
    }

    private static Look inspect(ServerLevel level, NoiseBasedChunkGenerator generator) {
        String name = generator.getClass().getName();
        boolean ownHeight;
        boolean columns;
        try {
            if (!overrides(generator, GeneratorTerrain::isFill)) {
                return new Look(TerrainSource.NOISE, "the game's own terrain", false, true);
            }
            ownHeight = overrides(generator, GeneratorTerrain::isHeight);
            columns = overrides(generator, GeneratorTerrain::isColumn);
        } catch (LinkageError e) {
            // A method of its class names a class of a mod that is not there.
            Farfield.LOG.warn("Noise preview of {}: the methods of its generator {} cannot be read, taken for the"
                    + " game's own", level.dimension().location(), name, e);
            return new Look(TerrainSource.NOISE, "its generator " + name + " cannot be read", false, true);
        }
        if (!ownHeight) {
            return new Look(TerrainSource.choose(true, false, false, 0), "its generator " + name
                    + " fills its own terrain and does not tell its heights", false, true);
        }
        try {
            RandomState state = level.getChunkSource().randomState();
            boolean same = sameAsNoise(level, generator, state);
            double micros = same ? 0 : heightMicros(level, generator, state, columns);
            TerrainSource source = TerrainSource.choose(true, true, same, micros);
            String why = same ? "its generator " + name + " keeps the noise's heights"
                    : String.format(Locale.ROOT, "its generator %s fills its own terrain, %.1f us a height%s", name,
                    micros, source == TerrainSource.NONE ? ", too slow for a preview" : "");
            return new Look(source, why, columns,
                    source != TerrainSource.GENERATOR || laysSea(level, generator, state, columns));
        } catch (RuntimeException e) {
            Farfield.LOG.warn("Noise preview of {}: its generator {} failed to tell a height",
                    level.dimension().location(), name, e);
            return new Look(TerrainSource.NONE, "its generator " + name + " fills its own terrain and failed to tell"
                    + " its heights", false, true);
        }
    }

    private static int placeX(int i) {
        return (int) (PLACE_STEP * i * Math.cos(i * GOLDEN_ANGLE));
    }

    private static int placeZ(int i) {
        return (int) (PLACE_STEP * i * Math.sin(i * GOLDEN_ANGLE));
    }

    /** Whether the generator answers the heights the game's own would with its settings; the first other one settles it. */
    private static boolean sameAsNoise(ServerLevel level, NoiseBasedChunkGenerator generator, RandomState state) {
        NoiseBasedChunkGenerator plain = new NoiseBasedChunkGenerator(generator.getBiomeSource(),
                generator.generatorSettings());
        for (int i = 0; i < COMPARED; i++) {
            int x = placeX(i * PLACES / COMPARED);
            int z = placeZ(i * PLACES / COMPARED);
            if (generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, state)
                    != plain.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, state)) {
                return false;
            }
        }
        return true;
    }

    /**
     * The median time of a height in microseconds, with the column its underside is read from: the first
     * ones pay for the compiler and the generator's caches.
     */
    private static double heightMicros(ServerLevel level, NoiseBasedChunkGenerator generator, RandomState state,
                                       boolean columns) {
        long[] nanos = new long[PLACES];
        for (int i = 0; i < PLACES; i++) {
            long start = System.nanoTime();
            generator.getBaseHeight(placeX(i), placeZ(i), Heightmap.Types.OCEAN_FLOOR_WG, level, state);
            if (columns) {
                generator.getBaseColumn(placeX(i), placeZ(i), level, state);
            }
            nanos[i] = System.nanoTime() - start;
        }
        Arrays.sort(nanos);
        return nanos[PLACES / 2] / 1e3;
    }

    /** Whether a fluid covers some ground under the sea level; true too when no place asked has its ground there. */
    private static boolean laysSea(ServerLevel level, NoiseBasedChunkGenerator generator, RandomState state,
                                   boolean columns) {
        int seaLevel = generator.getSeaLevel();
        boolean low = false;
        for (int i = 0; i < PLACES; i++) {
            int x = placeX(i);
            int z = placeZ(i);
            if (generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, state) < seaLevel) {
                if (generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, state) >= seaLevel
                        || columns && !generator.getBaseColumn(x, z, level, state).getBlock(seaLevel - 1)
                        .getFluidState().isEmpty()) {
                    return true;
                }
                low = true;
            }
        }
        return !low;
    }

    /** The first free block above the ground at (x, z), the sea left out; the world's bottom without ground. */
    int height(int x, int z) {
        return Math.max(minY, generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, state));
    }

    /** The underside of the ground at (x, z) whose {@link #height} is {@code surface} ({@link FloatingGround}). */
    int underside(int x, int z, int surface) {
        if (surface <= minY) {
            return surface;
        }
        if (!columns) {
            return PreviewTile.SOLID_DOWN;
        }
        NoiseColumn column = generator.getBaseColumn(x, z, level, state);
        var ground = Heightmap.Types.OCEAN_FLOOR_WG.isOpaque();
        return FloatingGround.underside(y -> ground.test(column.getBlock(y)), surface, minY, sea);
    }

    private static boolean overrides(NoiseBasedChunkGenerator generator, java.util.function.Predicate<Method> shape) {
        return OwnMethods.overridden(generator.getClass(), NoiseBasedChunkGenerator.class, shape);
    }

    /** The terrain fill: a future of the chunk, the blender right before the random state (the biomes' has them swapped). */
    private static boolean isFill(Method m) {
        List<Class<?>> p = List.of(m.getParameterTypes());
        int blender = p.indexOf(Blender.class);
        return m.getReturnType() == CompletableFuture.class && p.contains(ChunkAccess.class) && blender >= 0
                && blender + 1 < p.size() && p.get(blender + 1) == RandomState.class;
    }

    private static boolean isHeight(Method m) {
        return m.getReturnType() == int.class && Arrays.equals(m.getParameterTypes(), new Class<?>[]{int.class,
                int.class, Heightmap.Types.class, LevelHeightAccessor.class, RandomState.class});
    }

    private static boolean isColumn(Method m) {
        return m.getReturnType() == NoiseColumn.class && Arrays.equals(m.getParameterTypes(), new Class<?>[]{int.class,
                int.class, LevelHeightAccessor.class, RandomState.class});
    }
}
