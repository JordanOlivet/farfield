package io.lakio.farfield.lod;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.config.RenderConfig;
import io.lakio.farfield.platform.Services;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * LOD drawing settings, set in the settings screen or by command:
 * {@code /farfield render on|off} to compare frame rates in the same session,
 * {@code /farfield detail <px>} for the level of detail,
 * {@code /farfield textures all|<blocks>} for the distance textures reach,
 * {@code /farfield debug levels on|off} to color each LOD level,
 * {@code /farfield preview on|off} for the noise preview. Saved in
 * {@code config/farfield-client.properties} on the physical client.
 * Side-neutral on purpose: the command lives on the (integrated) server, the
 * renderer on the client of the same process; a dedicated server only stores
 * the values and never writes the file.
 */
public final class RenderSettings {

    public static final float DEFAULT_VOXEL_PIXELS = RenderConfig.DEFAULT_VOXEL_PIXELS;
    public static final float MIN_VOXEL_PIXELS = RenderConfig.MIN_VOXEL_PIXELS;
    public static final float MAX_VOXEL_PIXELS = RenderConfig.MAX_VOXEL_PIXELS;
    public static final int ALL_DISTANCES = RenderConfig.ALL_DISTANCES;
    public static final int DEFAULT_TEXTURE_DISTANCE = RenderConfig.DEFAULT_TEXTURE_DISTANCE;
    public static final int MAX_TEXTURE_DISTANCE = RenderConfig.MAX_TEXTURE_DISTANCE;

    private static final String FILE_NAME = "farfield-client.properties";

    private static volatile boolean enabled = RenderConfig.DEFAULTS.enabled();
    /** The renderer's split detail, for the integrated server's preview order (ADR-152); 4 before the first. */
    private static volatile double splitDetail = 4.0;

    /** The renderer's split detail (ADR-152). */
    public static double splitDetail() {
        return splitDetail;
    }

    /** Set by the renderer when its detail changes. Render thread. */
    public static void setSplitDetail(double detail) {
        splitDetail = detail;
    }
    private static volatile float voxelPixels = RenderConfig.DEFAULTS.voxelPixels();
    private static volatile boolean debugLevels = RenderConfig.DEFAULTS.levelColors();
    private static volatile int textureDistance = RenderConfig.DEFAULTS.textureDistance();
    private static volatile int fogDistance = RenderConfig.DEFAULTS.fogDistance();
    private static volatile boolean fog = RenderConfig.DEFAULTS.fog();
    private static volatile int thickFogDistance = RenderConfig.DEFAULTS.thickFogDistance();
    private static volatile boolean noisePreview = RenderConfig.DEFAULTS.noisePreview();
    private static volatile boolean previewLight = RenderConfig.DEFAULTS.previewLight();
    private static volatile int previewFeatures = RenderConfig.DEFAULTS.previewFeatures();
    private static volatile boolean depthPrepass = true;
    private static volatile boolean drawPlants = true;
    private static volatile boolean ambientOcclusion = true;
    private static volatile boolean drawTranslucent = true;
    private static volatile int forcedLevel = -1;
    private static volatile int meshThreads = RenderConfig.DEFAULTS.meshThreads();
    private static volatile int previewThreads = RenderConfig.DEFAULTS.previewThreads();
    private static volatile int previewFeaturesDistance = RenderConfig.DEFAULTS.previewFeaturesDistance();
    private static volatile boolean performanceLogs = RenderConfig.DEFAULTS.performanceLogs();
    private static volatile int modDepth = RenderConfig.DEFAULTS.modDepth();
    private static volatile String dimensionExclude = RenderConfig.DEFAULTS.dimensionExclude();
    /** The answers of {@link #excludesDimension}: the renderer asks every frame. */
    private static final Map<ResourceKey<Level>, Boolean> EXCLUDED = new ConcurrentHashMap<>();
    /** Dedicated servers and dev runs, which have no client settings: {@code -Dfarfield.perfLogs=true}. */
    private static final boolean PERFORMANCE_LOGS_PROPERTY = Boolean.getBoolean("farfield.perfLogs");

    private RenderSettings() {
    }

    public static boolean enabled() {
        return enabled;
    }

    public static void set(boolean value) {
        enabled = value;
    }

    /**
     * The largest size, in pixels, an LOD voxel reaches on screen before its
     * section splits into the finer level: lower is finer and costs more
     * memory and GPU time.
     */
    public static float voxelPixels() {
        return voxelPixels;
    }

    public static void setVoxelPixels(float pixels) {
        voxelPixels = RenderConfig.clampVoxelPixels(pixels);
    }

    /**
     * Distance in blocks up to which LOD faces show their textures; they fade
     * into their mean colors over the last quarter. 0 turns textures off,
     * {@link #ALL_DISTANCES} puts them on every LOD.
     */
    public static int textureDistance() {
        return textureDistance;
    }

    public static void setTextureDistance(int blocks) {
        textureDistance = RenderConfig.clampTextureDistance(blocks);
    }

    /** Whether LOD faces are tinted by their level (red 0, orange 1, yellow 2, green 3, blue 4). */
    public static boolean debugLevels() {
        return debugLevels;
    }

    public static void setDebugLevels(boolean value) {
        debugLevels = value;
    }

    /**
     * A level no LOD section is drawn finer than, or -1 (a diagnostic,
     * {@code /farfield debug level}): defects of one level can be seen up close.
     * The noise preview stays drawn, locked the same way.
     * The game's terrain no longer hides the LODs meanwhile. Off at every
     * start, not saved.
     */
    public static int forcedLevel() {
        return forcedLevel;
    }

    public static void setForcedLevel(int level) {
        forcedLevel = level;
    }

    /**
     * Whether opaque LOD faces get a depth pre-pass, so the full fragment
     * shader runs once per pixel. A diagnostic switch for comparing GPU
     * times ({@code /farfield debug prepass}), on at every start, not saved.
     */
    public static boolean depthPrepass() {
        return depthPrepass;
    }

    public static void setDepthPrepass(boolean value) {
        depthPrepass = value;
    }

    /**
     * Whether the plants' crossed quads are drawn (ADR-059, ADR-065). A
     * diagnostic switch for comparing GPU times ({@code /farfield debug
     * plants}), on at every start, not saved.
     */
    public static boolean drawPlants() {
        return drawPlants;
    }

    public static void setDrawPlants(boolean value) {
        drawPlants = value;
    }

    /**
     * Whether opaque LOD faces get vanilla's smooth-lighting ambient
     * occlusion. A diagnostic switch for comparing GPU times
     * ({@code /farfield debug ao}), on at every start, not saved.
     */
    public static boolean ambientOcclusion() {
        return ambientOcclusion;
    }

    public static void setAmbientOcclusion(boolean value) {
        ambientOcclusion = value;
    }

    /**
     * Whether the translucent pass (water, ice, glass) is drawn. A diagnostic
     * switch for looking at sea floors through no water ({@code /farfield
     * debug water}), on at every start, not saved.
     */
    public static boolean drawTranslucent() {
        return drawTranslucent;
    }

    public static void setDrawTranslucent(boolean value) {
        drawTranslucent = value;
    }

    /** Threads that mesh LOD sections, as set: 1 to 8, or {@link RenderConfig#AUTO}. Applied live. */
    public static int meshThreads() {
        return meshThreads;
    }

    public static void setMeshThreads(int value) {
        meshThreads = RenderConfig.clampThreads(value);
    }

    /** Threads that build the noise preview, as set: 1 to 8, or {@link RenderConfig#AUTO}. Applied live. */
    public static int previewThreads() {
        return previewThreads;
    }

    /** Single player: the distance within which the preview grows the world's own features. */
    public static int previewFeaturesDistance() {
        return previewFeaturesDistance;
    }

    public static void setPreviewFeaturesDistance(int blocks) {
        previewFeaturesDistance = Math.max(0, Math.min(
                io.lakio.farfield.core.config.ServerConfig.MAX_FEATURES_DISTANCE, blocks));
    }

    public static void setPreviewThreads(int value) {
        previewThreads = RenderConfig.clampThreads(value);
    }

    /** The thread count a setting stands for on this machine ({@link RenderConfig#threads}). */
    public static int effectiveThreads(int setting) {
        return RenderConfig.threads(setting, Runtime.getRuntime().availableProcessors());
    }

    /**
     * Resizes a pool to {@code threads} (growing raises the maximum first,
     * shrinking lowers the core size first, as the executor requires); a
     * thread past the new size ends after its current task.
     */
    public static void resize(java.util.concurrent.ThreadPoolExecutor pool, int threads, String name) {
        if (pool.getCorePoolSize() == threads) {
            return;
        }
        if (threads > pool.getMaximumPoolSize()) {
            pool.setMaximumPoolSize(threads);
            pool.setCorePoolSize(threads);
        } else {
            pool.setCorePoolSize(threads);
            pool.setMaximumPoolSize(threads);
        }
        Farfield.LOG.info("{} threads: {}", name, threads);
    }

    /**
     * Where the fog becomes opaque in normal dimensions, in blocks, or
     * {@link RenderConfig#FOG_OFF} with the fog hidden (ADR-034, ADR-140).
     */
    public static int fogDistance() {
        return fog ? fogDistance : RenderConfig.FOG_OFF;
    }

    /** How far LODs are drawn in normal dimensions, in blocks, the fog shown or not (ADR-140). */
    public static int drawDistance() {
        return fogDistance;
    }

    /** The draw distance in normal dimensions; {@link RenderConfig#FOG_OFF} hides the fog instead. */
    public static void setFogDistance(int blocks) {
        if (blocks == RenderConfig.FOG_OFF) {
            fog = false;
        } else {
            fogDistance = RenderConfig.clampFogDistance(blocks);
        }
    }

    /** Whether the fog shows at the edge of the LODs in normal dimensions (ADR-140). */
    public static boolean fog() {
        return fog;
    }

    public static void setFog(boolean shown) {
        fog = shown;
    }

    /**
     * The same in dimensions with thick fog (the Nether), or
     * {@link RenderConfig#FOG_VANILLA}: LODs fade into the game's own fog
     * (ADR-033, ADR-034).
     */
    public static int thickFogDistance() {
        return thickFogDistance;
    }

    /** The dimension the player's fog was last seen in, and whether it is thick there. */
    private record FogSeen(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension, boolean thick) {
    }

    private static volatile FogSeen fogSeen = new FogSeen(null, false);

    /** What the client's fog found this frame; the dimension null outside a world. */
    public static void setThickFog(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                                   boolean thick) {
        FogSeen seen = fogSeen;
        if (seen.thick() != thick || seen.dimension() != dimension) {
            fogSeen = new FogSeen(dimension, thick);
        }
    }

    /**
     * The blocks the LODs are drawn to in a dimension, 0 where the game's
     * thick fog hides them (ADR-204: no preview is built for nobody). Until a
     * frame was drawn there, a ceiling stands for thick fog. Any thread.
     */
    public static int drawnDistance(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                                    boolean ceiling) {
        FogSeen seen = fogSeen;
        if (seen.dimension() != dimension) {
            return ceiling ? 0 : fogDistance;
        }
        if (!seen.thick()) {
            return fogDistance;
        }
        int thick = thickFogDistance;
        return thick == RenderConfig.FOG_VANILLA ? 0
                : thick == RenderConfig.FOG_OFF ? RenderConfig.DEFAULT_DRAW_DISTANCE : thick;
    }

    public static void setThickFogDistance(int blocks) {
        thickFogDistance = RenderConfig.clampThickFogDistance(blocks);
    }

    /**
     * Whether terrain not generated yet shows from the world's noise
     * (ADR-038): the integrated server builds it, the renderer draws it.
     */
    public static boolean noisePreview() {
        return noisePreview;
    }

    public static void setNoisePreview(boolean value) {
        noisePreview = value;
    }

    /**
     * Whether the preview's light sources light the voxels around them
     * (ADR-117): sea pickles, lava, glowing blocks and plants.
     */
    public static boolean previewLight() {
        return previewLight;
    }

    public static void setPreviewLight(boolean value) {
        previewLight = value;
    }

    /**
     * The kinds of features the preview shows (plan item D.3), as
     * {@link RenderConfig#FEATURE_TREES} and the other bits.
     */
    public static int previewFeatures() {
        return previewFeatures;
    }

    public static boolean previewShows(int feature) {
        return (previewFeatures & feature) != 0;
    }

    public static void setPreviewShows(int feature, boolean shown) {
        previewFeatures = shown ? previewFeatures | feature : previewFeatures & ~feature;
    }

    /**
     * Whether the performance lines go to the log (stat lines, fill and build
     * times): the client setting, or the {@code farfield.perfLogs} system
     * property. Lifecycle lines (stores opened and closed, settings) always do.
     */
    public static boolean performanceLogs() {
        return performanceLogs || PERFORMANCE_LOGS_PROPERTY;
    }

    public static void setPerformanceLogs(boolean value) {
        performanceLogs = value;
    }

    /**
     * Whether the LODs' depth is written into the game's own at the end of
     * the level (ADR-181): {@link RenderConfig#MOD_DEPTH_AUTO}, on or off.
     */
    public static int modDepth() {
        return modDepth;
    }

    public static void setModDepth(int value) {
        modDepth = value == RenderConfig.MOD_DEPTH_ON || value == RenderConfig.MOD_DEPTH_OFF
                ? value : RenderConfig.MOD_DEPTH_AUTO;
    }

    /**
     * Whether this client builds and draws no LOD in {@code dimension} and asks
     * the server for none there ({@code dimension_exclude}, roadmap R-20).
     */
    public static boolean excludesDimension(ResourceKey<Level> dimension) {
        return EXCLUDED.computeIfAbsent(dimension, d -> {
            boolean excluded = io.lakio.farfield.core.config.IdPatterns.matchesAny(dimensionExclude,
                    d.location().toString());
            if (excluded) {
                Farfield.LOG.info("LODs of {} on this client: none, listed in dimension_exclude", d.location());
            }
            return excluded;
        });
    }

    /** Physical client only: reads the saved settings, or keeps the defaults. */
    public static void load() {
        if (!Services.PLATFORM.isClient()) {
            return;
        }
        Path file = file();
        try {
            RenderConfig config = RenderConfig.read(file);
            enabled = config.enabled();
            voxelPixels = config.voxelPixels();
            textureDistance = config.textureDistance();
            debugLevels = config.levelColors();
            fogDistance = config.fogDistance();
            fog = config.fog();
            thickFogDistance = config.thickFogDistance();
            noisePreview = config.noisePreview();
            meshThreads = config.meshThreads();
            previewThreads = config.previewThreads();
            performanceLogs = config.performanceLogs();
            previewLight = config.previewLight();
            previewFeatures = config.previewFeatures();
            previewFeaturesDistance = config.previewFeaturesDistance();
            modDepth = config.modDepth();
            dimensionExclude = config.dimensionExclude();
            EXCLUDED.clear();
            Farfield.LOG.info(Files.exists(file) ? "LOD settings loaded from {}: {}" : "No {} yet, LOD settings at their defaults: {}",
                    file.getFileName(), config);
        } catch (IOException | RuntimeException e) {
            Farfield.LOG.warn("Could not read {}, LOD settings keep their defaults", file, e);
        }
    }

    /** Physical client only: writes the current settings. */
    public static void save() {
        if (!Services.PLATFORM.isClient()) {
            return;
        }
        Path file = file();
        RenderConfig config = new RenderConfig(enabled, voxelPixels, textureDistance, debugLevels, fogDistance,
                thickFogDistance, noisePreview, meshThreads, previewThreads, performanceLogs, previewLight,
                previewFeatures, fog, previewFeaturesDistance, modDepth, dimensionExclude);
        try {
            config.write(file);
            Farfield.LOG.info("LOD settings saved to {}: {}", file.getFileName(), config);
        } catch (IOException e) {
            Farfield.LOG.warn("Could not write {}", file, e);
        }
    }

    private static Path file() {
        return Services.PLATFORM.getConfigDir().resolve(FILE_NAME);
    }
}
