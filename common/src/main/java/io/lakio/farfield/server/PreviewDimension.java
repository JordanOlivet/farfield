package io.lakio.farfield.server;

import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.preview.PreviewPyramid;
import io.lakio.farfield.core.preview.PreviewSource;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.preview.TerrainSource;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.BlockKeys;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.RandomState;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** What one dimension's noise preview needs, and its progress ({@link NoisePreview}). */
final class PreviewDimension {

    /** The biome profiles' file, beside the tiles (ADR-130). */
    static final String PROFILES_FILE = "profiles.bin";
    /** The features the cost guard left out, beside the profiles (ADR-132). */
    static final String FEATURE_COSTS_FILE = "feature-costs.bin";

    final ResourceKey<Level> key;
    final ServerLevel level;
    final BiomeSource biomes;
    final Climate.Sampler sampler;
    final DensityFunction density;
    /** The generator, for the spike's exact heights. */
    final NoiseBasedChunkGenerator generator;
    /** {@link #density} with vanilla's per-column caches, one per preview thread (ADR-057). */
    final ThreadLocal<PointDensity> columnDensity;
    /**
     * {@link #sampler} with the same caches, shared by its six functions
     * (ADR-057), for a multi-noise biome source; any other source gets
     * {@link #sampler} itself (ADR-157).
     */
    final ThreadLocal<Climate.Sampler> columnSampler;
    /**
     * The surface search's densities (ADR-133): {@link #density} without
     * its cave branches ({@link UncutDensity}), how many were cut, and the
     * density without jaggedness vanilla's preliminary surface reads,
     * each with the per-column caches.
     */
    final int cutBranches;
    final ThreadLocal<PointDensity> columnUncut;
    final ThreadLocal<PointDensity> columnInitial;
    final NoiseSettings noise;
    /** The first free block above the sea, which a generator with its own terrain may lay elsewhere than it says (ADR-201). */
    final int seaLevel;
    final BlockState defaultBlock;
    /** The sea's fluid, null when the dimension has none (the End, a mod's sky world). */
    final BlockState fluid;
    /** Ground at or under it holds nothing on land: the sea's level, else the world's bottom (a void). */
    final int landAbove;
    /** Whether the settings name a fluid, laid or not: snow falls in such a dimension. */
    final boolean snows;
    /** The generator's own ground; null where the noise router tells it (ADR-199). */
    final GeneratorTerrain terrain;
    /** The world's generator, which the near tiles ask, and its copies for the far ones (ADR-202). */
    final AskedGenerator own;
    final GeneratorCopies copies;
    final boolean end;
    /** Its tiles hold caves, not heights (ADR-204). */
    final boolean ceiling;
    private CaveTerrain caves;
    /** Not the dimension's own lock, which the server's tick takes: measuring the caves may last. */
    private final Object cavesLock = new Object();
    final long seed;
    final PreviewVillages villages;
    /** Vanilla's frozen ocean icebergs ({@code SurfaceSystem.frozenOceanExtension}). */
    final NormalNoise icebergPillar;
    final NormalNoise icebergPillarRoof;
    final NormalNoise icebergSurface;
    final AtomicInteger villagesBuilt = new AtomicInteger();
    /** Features that threw in the stand-in world since the last report (ADR-079). */
    final AtomicInteger featureFailures = new AtomicInteger();
    /** Light sources the features left in the tiles built since the last report (ADR-117). */
    final AtomicInteger lightSources = new AtomicInteger();
    /** Block columns the features dug (lakes) in the tiles built since the last report (ADR-118). */
    final AtomicInteger dugColumns = new AtomicInteger();
    /** Where the last tile's feature time went (the spike's report). */
    volatile String lastFeatureTiming = "";
    volatile LodWorld world;
    /** The tiles went with their source and the pregeneration was not told yet. */
    private boolean sourceChanged;
    /** Tiles stored or built, by key: their quarters built and complete ({@link PreviewTile#quarters()}). */
    final Map<Long, Integer> done = new ConcurrentHashMap<>();
    /** Coarse quarters (tile key | quarter << 62) built without the canopy of these biomes, waiting for their sample. */
    final Map<Long, int[]> pending = new ConcurrentHashMap<>();
    /** Biomes whose sample is queued or running, and the queue: {biome, x, z}. */
    final Set<Integer> sampling = ConcurrentHashMap.newKeySet();
    final java.util.concurrent.ConcurrentLinkedQueue<int[]> sampleQueue =
            new java.util.concurrent.ConcurrentLinkedQueue<>();
    final AtomicInteger samplesInFlight = new AtomicInteger();
    /** Quarters in flight (queued or running) of the coarse levels and of level 0. */
    final AtomicInteger coarseInFlight = new AtomicInteger();
    final AtomicInteger fineInFlight = new AtomicInteger();
    /** The features' cost guard (ADR-131), shared by every tile and sample of the dimension. */
    final FeatureBudget budget = new FeatureBudget();
    /** Coarse tiles built and biomes sampled since the last report. */
    final AtomicInteger coarseBuilt = new AtomicInteger();
    final AtomicInteger biomesSampled = new AtomicInteger();
    private volatile PreviewProfiles profiles;
    final Set<Long> inFlight = ConcurrentHashMap.newKeySet();
    final AtomicInteger built = new AtomicInteger();
    final AtomicLong builtNanos = new AtomicLong();
    /** Time of each {@link TileBuilder#STAGES} of the tiles built since the last report. */
    final java.util.concurrent.atomic.AtomicLongArray stageNanos =
            new java.util.concurrent.atomic.AtomicLongArray(TileBuilder.STAGES.length);
    int left = -1;
    /** The farthest distance a player's preview was built to at the last schedule (E.3b), for the logs. */
    volatile int range = PreviewPyramid.MAX_RANGE;
    boolean reportedDone;
    /** Fill line: where the first player was at the last update, when they joined or jumped (0: not timed). */
    double lastX = Double.NaN;
    double lastZ;
    long fillStart;
    String fillCause;
    int fillTiles;
    long nearDone;
    long frontDone;
    /** When the coarse disc was whole: no coarse quarter left to build (its canopy aside). */
    long coarseDone;
    /** When the coarsest level was whole (ADR-139): the first image to the drawn distance, or the border. */
    long topDone;

    PreviewDimension(ServerLevel level, NoiseBasedChunkGenerator generator) {
        key = level.dimension();
        this.level = level;
        RandomState state = level.getChunkSource().randomState();
        biomes = generator.getBiomeSource();
        this.generator = generator;
        sampler = Mc.climateSampler(state);
        net.minecraft.world.level.levelgen.NoiseRouter router = Mc.noiseRouter(state, generator);
        density = router.finalDensity();
        // The cached copy only where the climate is what the biome source reads (ADR-157): Fabric's End
        // biome API asks the world's own sampler for the seed it set on it, and a copy has none.
        columnSampler = biomes instanceof MultiNoiseBiomeSource
                ? ThreadLocal.withInitial(() -> ColumnDensity.climate(state, sampler))
                : ThreadLocal.withInitial(() -> sampler);
        int[] cut = new int[1];
        DensityFunction uncut = UncutDensity.of(density, cut);
        cutBranches = cut[0];
        // Up to 1.21.10 the density without jaggedness, searched for the preliminary surface;
        // since, the router gives that surface's height itself (a 2D function).
        //? if >=1.21.11 {
        /*DensityFunction initial = router.preliminarySurfaceLevel();
        *///?} else {
        DensityFunction initial = router.initialDensityWithoutJaggedness();
        //?}
        // One set of caches per thread for the three: each computed the terrain's 2D functions on its
        // own, three times per column of the surface search. The climate sampler keeps its own: it reads
        // other columns (quart corners) in between, which would push the shared single entries out.
        ThreadLocal<PointDensity[]> columns =
                ThreadLocal.withInitial(() -> ColumnDensity.points(state, density, uncut, initial));
        columnDensity = ThreadLocal.withInitial(() -> columns.get()[0]);
        columnUncut = ThreadLocal.withInitial(() -> columns.get()[1]);
        columnInitial = ThreadLocal.withInitial(() -> columns.get()[2]);
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        noise = settings.noiseSettings();
        defaultBlock = settings.defaultBlock();
        GeneratorTerrain.Look look = GeneratorTerrain.look(level, generator);
        seaLevel = look.seaLevel();
        snows = GeneratorTerrain.snows(level);
        fluid = snows && look.sea() ? settings.defaultFluid() : null;
        terrain = look.source() == TerrainSource.GENERATOR ? new GeneratorTerrain(level, generator, look, snows) : null;
        own = new AskedGenerator(generator, biomes, terrain);
        copies = new GeneratorCopies(level, own, look, snows, sampler);
        int bottom = terrain != null ? level.getMinBuildHeight() : noise.minY(); // a void's height
        landAbove = fluid != null ? Math.max(seaLevel, bottom) : bottom;
        end = key == Level.END;
        ceiling = level.dimensionType().hasCeiling();
        seed = level.getSeed();
        villages = new PreviewVillages(level);
        icebergPillar = state.getOrCreateNoise(Noises.ICEBERG_PILLAR);
        icebergPillarRoof = state.getOrCreateNoise(Noises.ICEBERG_PILLAR_ROOF);
        icebergSurface = state.getOrCreateNoise(Noises.ICEBERG_SURFACE);
    }

    /**
     * The first free block above the iceberg vanilla's surface rule raises
     * from the sea at column (x, z) of a frozen ocean, or {@link NoisePreview#UNKNOWN}
     * without one ({@code SurfaceSystem.frozenOceanExtension}, without its
     * random holes).
     */
    int iceberg(Biome biome, int x, int z) {
        double d1 = Math.min(Math.abs(icebergSurface.getValue(x, 0.0, z) * 8.25),
                icebergPillar.getValue(x * 1.28, 0.0, z * 1.28) * 15.0);
        if (d1 <= 1.8) {
            return NoisePreview.UNKNOWN;
        }
        double roof = Math.abs(icebergPillarRoof.getValue(x * 1.17, 0.0, z * 1.17) * 1.5);
        double rise = Math.min(d1 * d1 * 1.2, Math.ceil(roof * 40.0) + 14.0);
        int said = generator.getSeaLevel(); // the game's rule knows no other
        if (Mc.meltsIcebergsSlightly(biome, new BlockPos(x, 63, z), said)) {
            rise -= 2.0;
        }
        return rise > 2.0 ? (int) (said + rise) : NoisePreview.UNKNOWN;
    }

    /** A quarter of {@code tileLevel} left the threads; the last coarse one lets the generator's copy go. */
    void finished(int tileLevel) {
        if (tileLevel == 0) {
            fineInFlight.decrementAndGet();
        } else if (coarseInFlight.decrementAndGet() == 0) {
            copies.drop();
        }
    }

    /** The caves' density, measured at the first call, on a preview thread; under a ceiling only. */
    CaveTerrain caves() {
        synchronized (cavesLock) {
            if (caves == null) {
                caves = CaveTerrain.of(level, generator);
            }
            return caves;
        }
    }

    boolean solid(int x, int y, int z) {
        return columnDensity.get().at(x, y, z) > 0;
    }

    Path profilesFile() {
        return world.preview().dir().resolve(PROFILES_FILE);
    }

    Path featureCostsFile() {
        return world.preview().dir().resolve(FEATURE_COSTS_FILE);
    }

    /**
     * What the profiles were measured with: the features the settings
     * leave out, the biomes the generator has and its own terrain. Another
     * stamp drops them.
     */
    String profilesStamp() {
        List<String> keys = new ArrayList<>();
        for (Holder<Biome> b : biomes.possibleBiomes()) {
            keys.add(BlockKeys.key(b));
        }
        java.util.Collections.sort(keys);
        io.lakio.farfield.core.config.ServerConfig settings = StreamServer.settings();
        return "exclude=" + settings.previewFeatureExclude() + ";features=" + settings.previewFeatures()
                + ";biomes=" + keys.size() + ":" + Integer.toHexString(String.join(",", keys).hashCode())
                + (terrain == null ? "" : ";terrain=" + GeneratorTerrain.sourceName(level, generator));
    }

    /** Saves the profiles when they changed; the key tables they refer to first. */
    void saveProfiles() {
        PreviewProfiles p = profiles;
        if (p == null || world == null) {
            return;
        }
        try {
            world.preview().persistKeys();
            String stamp = profilesStamp();
            if (p.save(profilesFile(), stamp)) {
                Farfield.LOG.debug("Noise preview of {}: {} biome profiles saved", key.location(), p.size());
            }
            var registry = level.registryAccess().registryOrThrow(
                    net.minecraft.core.registries.Registries.PLACED_FEATURE);
            budget.save(featureCostsFile(), stamp, f -> {
                var id = registry.getKey(f);
                return id == null ? "" : id.toString();
            });
        } catch (IOException | RuntimeException e) {
            Farfield.LOG.warn("Noise preview of {}: could not save {}", key.location(), PROFILES_FILE, e);
        }
    }

    /** What the features grow in each biome, made once the dimension's world is known. */
    PreviewProfiles profiles() {
        PreviewProfiles p = profiles;
        if (p == null) {
            synchronized (this) {
                if (profiles == null) {
                    LodWorld w = world;
                    Map<Integer, Boolean> snowy = new ConcurrentHashMap<>();
                    java.util.function.IntPredicate snow = id -> snowy.computeIfAbsent(id, k -> {
                        String key = w.blockStates().key(k);
                        BlockState state = key == null ? null : BlockKeys.state(key);
                        return state != null && (state.is(Blocks.SNOW) || state.is(Blocks.SNOW_BLOCK)
                                || state.is(Blocks.POWDER_SNOW));
                    });
                    PreviewProfiles made = new PreviewProfiles(snow,
                            w.blockStates().id(BlockKeys.key(Blocks.SNOW_BLOCK.defaultBlockState())), TileCells.CLIFF_RISE);
                    int read = made.load(profilesFile(), profilesStamp());
                    Farfield.LOG.info("Noise preview of {}: {}", key.location(), read > 0
                            ? read + " biome profiles read from " + PROFILES_FILE
                            : read == -1 ? PROFILES_FILE + " measured with other features or biomes, measured again"
                            : read == -2 ? PROFILES_FILE + " did not read, measured again"
                            : "no biome profiles yet, measured as tiles are built");
                    profiles = made;
                    int left = budget.load(featureCostsFile(), profilesStamp(), name -> {
                        var registry = level.registryAccess().registryOrThrow(
                                net.minecraft.core.registries.Registries.PLACED_FEATURE);
                        var id = net.minecraft.resources.ResourceLocation.tryParse(name);
                        return id == null ? null : Mc.value(registry, id);
                    });
                    if (left != 0) {
                        Farfield.LOG.info("Noise preview of {}: {}", key.location(), left > 0
                                ? left + " features left out for their cost read from " + FEATURE_COSTS_FILE
                                : FEATURE_COSTS_FILE + " of other settings or unreadable, measured again");
                    }
                }
                p = profiles;
            }
        }
        return p;
    }

    /** Why {@code level} gets no preview, in a few words for a log line or a reply; null when it gets one. */
    static String refusal(ServerLevel level) {
        if (LodServer.excluded(level)) {
            return "listed in dimension_exclude";
        }
        if (!(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator generator)) {
            return "no noise generator";
        }
        // A world that wraps around (Exotic Worlds, roadmap R-23, decision D.1): the mod folds its noise
        // only around the game's own generation, so the preview would draw terrain the world never has.
        io.lakio.farfield.core.world.WorldWrap wrap = io.lakio.farfield.compat.ExoticWorlds.wrapOf(level);
        if (wrap != null) {
            return "the world wraps around, " + wrap
                    + ": its terrain does not follow the plain noise the preview reads";
        }
        // A void dimension made from the noise generator: where its density is solid the game lays
        // its default block, air, so the terrain the preview would draw from that density never exists.
        if (generator.generatorSettings().value().defaultBlock().isAir()) {
            return "its noise lays air where its terrain would be";
        }
        GeneratorTerrain.Look look = GeneratorTerrain.look(level, generator);
        if (look.source() == TerrainSource.GENERATOR && level.dimensionType().hasCeiling()) {
            return "a ceiling, and " + look.why();
        }
        return look.source() == TerrainSource.NONE ? look.why() : null;
    }

    /**
     * Gives the dimension its LOD world. Tiles its folder holds from another
     * source of terrain are dropped first (ADR-199).
     */
    synchronized void enter(LodWorld lods) {
        if (world != lods) {
            sourceChanged |= useSource(level, lods, generator, terrain == null ? TerrainSource.NOISE
                    : TerrainSource.GENERATOR);
            world = lods;
        }
    }

    /** Whether the tiles went with their source since the last call, whoever entered the dimension first. */
    synchronized boolean takeSourceChanged() {
        boolean changed = sourceChanged;
        sourceChanged = false;
        return changed;
    }

    /** Drops a dimension's tiles when they came from another source of terrain; whether it changed. */
    private static boolean useSource(ServerLevel level, LodWorld lods, NoiseBasedChunkGenerator generator,
                                     TerrainSource source) {
        String own = generator.getClass().getName();
        int tiles = lods.preview().size();
        try {
            boolean changed = source == TerrainSource.NONE ? PreviewSource.refuse(lods.preview(), own)
                    : PreviewSource.use(lods.preview(), source == TerrainSource.NOISE
                    ? level.dimensionType().hasCeiling() ? PreviewSource.CAVES : PreviewSource.NOISE
                    : GeneratorTerrain.sourceName(level, generator));
            if (changed) {
                Farfield.LOG.info("Noise preview of {}: {} tiles of another terrain dropped, its source is now {} ({})",
                        level.dimension().location(), tiles, source, own);
            }
            return changed;
        } catch (IOException e) {
            Farfield.LOG.warn("Noise preview of {}: could not drop the tiles of another terrain",
                    level.dimension().location(), e);
            return true; // some may have gone: the tasks build what misses and skip the rest
        }
    }

    /** The preview of a dimension, empty when it gets none; {@code lods}, its LODs, null when not known yet. */
    static Optional<PreviewDimension> open(ServerLevel level, LodWorld lods) {
        String refusal = refusal(level);
        if (refusal != null) {
            Farfield.LOG.info("Noise preview of {}: not built ({})", level.dimension().location(), refusal);
            if (lods != null && level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator generator
                    && GeneratorTerrain.look(level, generator).source() == TerrainSource.NONE) {
                useSource(level, lods, generator, TerrainSource.NONE); // tiles an earlier version read from the noise
            }
            return Optional.empty();
        }
        NoiseBasedChunkGenerator generator = (NoiseBasedChunkGenerator) level.getChunkSource().getGenerator();
        Farfield.LOG.info("Noise preview of {}: building the terrain not generated yet, to each player's draw"
                + " distance (at most {} blocks)", level.dimension().location(), (int) NoisePreview.RANGE);
        PreviewDimension d = new PreviewDimension(level, generator);
        GeneratorTerrain.Look look = GeneratorTerrain.look(level, generator);
        if (d.ceiling) {
            Farfield.LOG.info("Noise preview of {}: caves, under a ceiling (ADR-204), {}", level.dimension().location(),
                    look.why());
        } else if (d.terrain != null) {
            Farfield.LOG.info("Noise preview of {}: heights asked of the generator, {}, {} (ADR-199)",
                    level.dimension().location(), look.why(), d.fluid != null
                            ? "sea at " + d.seaLevel + (d.seaLevel == generator.getSeaLevel() ? ""
                            : ", not at the " + generator.getSeaLevel() + " it says (ADR-201)") : "no sea");
        } else {
            Farfield.LOG.info("Noise preview of {}: surface searched on the density without {} cave branch{} (ADR-133), {}",
                    level.dimension().location(), d.cutBranches, d.cutBranches == 1 ? "" : "es", look.why());
        }
        return Optional.of(d);
    }
}
