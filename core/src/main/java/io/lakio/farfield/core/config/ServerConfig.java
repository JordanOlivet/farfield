package io.lakio.farfield.core.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Properties;

/**
 * The server's streaming settings (ADR-068), {@code config/farfield-server.properties}:
 * streaming on or off, the radius in blocks within which players may ask
 * for sections, the bandwidth per player and for all players in KB/s (0:
 * no limit), the threads that read sections for players ({@link #AUTO}:
 * min(4, processors / 2)), whether sections under the surface are sent
 * too (full data; off by default, ADR-013), whether a dedicated server
 * builds the noise preview of terrain not generated yet for its players,
 * whether that preview runs the world's own features (trees, plants,
 * rocks, ADR-079) and which of them it leaves out ({@link #excludesFeature}),
 * the radius around the world's spawn its preview is built in ahead of the
 * players (0: none, ADR-123), whether that pregeneration (and the import
 * at start) pauses while players are online, whether the server
 * imports its region files into its LODs at start (ADR-124), the distance
 * from a player within which the preview grows the world's own features
 * (farther, a canopy from what they grow, ADR-126), and the threads that
 * build the pregeneration while nobody is online ({@link #AUTO}: the
 * preview's threads setting), and the threads that build the preview
 * around players ({@link #AUTO}: the preview's own setting, one per three
 * processors on a dedicated server, ADR-129), and the dimensions where
 * Farfield does nothing ({@link #excludesDimension}, roadmap R-20).
 * Defaults from Neo-Voxy, whose streaming worked at these values. Missing
 * or invalid keys take their default.
 */
public record ServerConfig(boolean streaming, int radiusBlocks, int playerKBps, int totalKBps, int threads,
                           boolean fullData, boolean preview, boolean previewFeatures, String previewFeatureExclude,
                           int previewSpawnRadius, boolean pregenPausesForPlayers, boolean importOnStart,
                           int previewFeaturesDistance, int pregenThreads, int previewThreads,
                           String dimensionExclude) {

    public static final int AUTO = 0;
    public static final int MAX_RADIUS = 30_000_000;

    /**
     * Pregeneration radii, in blocks: to the world border (ADR-161); every
     * level within 16,384 blocks, past it what a player at the spawn sees.
     */
    public static final int MAX_PREGEN_RADIUS = io.lakio.farfield.core.preview.PregenTasks.MAX_RADIUS;

    /** The farthest the preview grows the world's own features: its drawn range. */
    public static final int MAX_FEATURES_DISTANCE = 4096;
    /** Default distance within which the preview grows the world's own features. */
    public static final int DEFAULT_FEATURES_DISTANCE = 1250;

    public static final ServerConfig DEFAULTS = new ServerConfig(true, 4096, 1024, 10240, AUTO, false, true, true, "",
            4096, true, true, DEFAULT_FEATURES_DISTANCE, AUTO, AUTO, "");

    static final String STREAMING = "streaming";
    static final String RADIUS = "streaming_radius";
    static final String PLAYER_KBPS = "player_kbps";
    static final String TOTAL_KBPS = "total_kbps";
    static final String THREADS = "streaming_threads";
    static final String FULL_DATA = "full_data";
    static final String PREVIEW = "preview";
    static final String PREVIEW_FEATURES = "preview_features";
    static final String PREVIEW_FEATURE_EXCLUDE = "preview_feature_exclude";
    static final String PREVIEW_SPAWN_RADIUS = "preview_spawn_radius";
    static final String PREGEN_WHEN_PLAYERS = "pregen_when_players";
    static final String IMPORT_ON_START = "import_on_start";
    static final String PREVIEW_FEATURES_DISTANCE = "preview_features_distance";
    static final String PREGEN_THREADS = "pregen_threads";
    static final String PREVIEW_THREADS = "preview_threads";
    static final String DIMENSION_EXCLUDE = "dimension_exclude";

    public ServerConfig {
        radiusBlocks = Math.max(0, Math.min(MAX_RADIUS, radiusBlocks));
        playerKBps = Math.max(0, playerKBps);
        totalKBps = Math.max(0, totalKBps);
        threads = Math.max(AUTO, Math.min(16, threads));
        previewFeatureExclude = previewFeatureExclude == null ? "" : previewFeatureExclude.trim();
        previewSpawnRadius = Math.max(0, Math.min(MAX_PREGEN_RADIUS, previewSpawnRadius));
        previewFeaturesDistance = Math.max(0, Math.min(MAX_FEATURES_DISTANCE, previewFeaturesDistance));
        pregenThreads = Math.max(AUTO, Math.min(16, pregenThreads));
        previewThreads = Math.max(AUTO, Math.min(16, previewThreads));
        dimensionExclude = dimensionExclude == null ? "" : dimensionExclude.trim();
    }

    /** The settings before R-20: no dimension left out. */
    public ServerConfig(boolean streaming, int radiusBlocks, int playerKBps, int totalKBps, int threads,
                        boolean fullData, boolean preview, boolean previewFeatures, String previewFeatureExclude,
                        int previewSpawnRadius, boolean pregenPausesForPlayers, boolean importOnStart,
                        int previewFeaturesDistance, int pregenThreads, int previewThreads) {
        this(streaming, radiusBlocks, playerKBps, totalKBps, threads, fullData, preview, previewFeatures,
                previewFeatureExclude, previewSpawnRadius, pregenPausesForPlayers, importOnStart,
                previewFeaturesDistance, pregenThreads, previewThreads, "");
    }

    /** The settings before ADR-129: the preview's threads from the preview's own setting. */
    public ServerConfig(boolean streaming, int radiusBlocks, int playerKBps, int totalKBps, int threads,
                        boolean fullData, boolean preview, boolean previewFeatures, String previewFeatureExclude,
                        int previewSpawnRadius, boolean pregenPausesForPlayers, boolean importOnStart,
                        int previewFeaturesDistance, int pregenThreads) {
        this(streaming, radiusBlocks, playerKBps, totalKBps, threads, fullData, preview, previewFeatures,
                previewFeatureExclude, previewSpawnRadius, pregenPausesForPlayers, importOnStart,
                previewFeaturesDistance, pregenThreads, AUTO);
    }

    /** The settings before ADR-126: features to 1,250 blocks, the pregeneration on the preview's threads. */
    public ServerConfig(boolean streaming, int radiusBlocks, int playerKBps, int totalKBps, int threads,
                        boolean fullData, boolean preview, boolean previewFeatures, String previewFeatureExclude,
                        int previewSpawnRadius, boolean pregenPausesForPlayers, boolean importOnStart) {
        this(streaming, radiusBlocks, playerKBps, totalKBps, threads, fullData, preview, previewFeatures,
                previewFeatureExclude, previewSpawnRadius, pregenPausesForPlayers, importOnStart,
                DEFAULT_FEATURES_DISTANCE, AUTO, AUTO);
    }

    /** The settings before ADR-123: the spawn's preview built ahead in 4,096 blocks, paused for players. */
    public ServerConfig(boolean streaming, int radiusBlocks, int playerKBps, int totalKBps, int threads,
                        boolean fullData, boolean preview, boolean previewFeatures, String previewFeatureExclude) {
        this(streaming, radiusBlocks, playerKBps, totalKBps, threads, fullData, preview, previewFeatures,
                previewFeatureExclude, 4096, true);
    }

    /** The settings before ADR-124: the import at start on. */
    public ServerConfig(boolean streaming, int radiusBlocks, int playerKBps, int totalKBps, int threads,
                        boolean fullData, boolean preview, boolean previewFeatures, String previewFeatureExclude,
                        int previewSpawnRadius, boolean pregenPausesForPlayers) {
        this(streaming, radiusBlocks, playerKBps, totalKBps, threads, fullData, preview, previewFeatures,
                previewFeatureExclude, previewSpawnRadius, pregenPausesForPlayers, true);
    }

    /**
     * Whether the preview leaves out the placed feature {@code id}
     * ({@code namespace:path}): {@link #previewFeatureExclude} lists
     * patterns as {@link IdPatterns} reads them.
     */
    public boolean excludesFeature(String id) {
        return IdPatterns.matchesAny(previewFeatureExclude, id);
    }

    /**
     * Whether Farfield leaves the dimension {@code id} ({@code namespace:path})
     * alone: no LOD store, no import, no preview, nothing streamed. Its
     * {@link #dimensionExclude} lists patterns as {@link IdPatterns} reads them.
     */
    public boolean excludesDimension(String id) {
        return IdPatterns.matchesAny(dimensionExclude, id);
    }

    /** The threads {@link #threads} stands for on a machine with {@code processors}. */
    public int effectiveThreads(int processors) {
        return threads == AUTO ? Math.max(1, Math.min(4, processors / 2)) : threads;
    }

    /** Reads the file, or returns the defaults when it does not exist. */
    public static ServerConfig read(Path file) throws IOException {
        if (!Files.exists(file)) {
            return DEFAULTS;
        }
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
        }
        return new ServerConfig(bool(p, STREAMING, DEFAULTS.streaming), integer(p, RADIUS, DEFAULTS.radiusBlocks),
                integer(p, PLAYER_KBPS, DEFAULTS.playerKBps), integer(p, TOTAL_KBPS, DEFAULTS.totalKBps),
                threads(p, THREADS), bool(p, FULL_DATA, DEFAULTS.fullData), bool(p, PREVIEW, DEFAULTS.preview),
                bool(p, PREVIEW_FEATURES, DEFAULTS.previewFeatures),
                p.getProperty(PREVIEW_FEATURE_EXCLUDE, DEFAULTS.previewFeatureExclude),
                integer(p, PREVIEW_SPAWN_RADIUS, DEFAULTS.previewSpawnRadius),
                !"run".equalsIgnoreCase(p.getProperty(PREGEN_WHEN_PLAYERS, "pause").trim()),
                bool(p, IMPORT_ON_START, DEFAULTS.importOnStart),
                integer(p, PREVIEW_FEATURES_DISTANCE, DEFAULTS.previewFeaturesDistance),
                threads(p, PREGEN_THREADS),
                threads(p, PREVIEW_THREADS),
                p.getProperty(DIMENSION_EXCLUDE, DEFAULTS.dimensionExclude));
    }

    /** Writes the file through a temporary file. */
    public void write(Path file) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = dir.resolve(file.getFileName() + ".tmp");
        try (Writer out = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            out.write("# Farfield server settings: streaming LODs to players who have Farfield.\n");
            out.write("# Dimensions where Farfield does nothing (no LODs, no import, no preview, nothing sent to\n");
            out.write("# players), by id, separated by commas; * matches anything. Single player reads it too.\n");
            out.write("# What was built before stays on disk. Players' clients still build LODs of the chunks\n");
            out.write("# they receive there, unless their farfield-client.properties lists it too.\n");
            out.write("# Examples: mymod:mining  othermod:*\n");
            out.write(DIMENSION_EXCLUDE + "=" + dimensionExclude + "\n");
            out.write("# Send LODs to players' clients (true), or let each client build its own (false).\n");
            out.write(STREAMING + "=" + streaming + "\n");
            out.write("# Distance in blocks around a player within which it may ask for LODs. Default "
                    + DEFAULTS.radiusBlocks + ".\n");
            out.write(RADIUS + "=" + radiusBlocks + "\n");
            out.write("# Bandwidth per player and for all players together, in KB/s (0: no limit).\n");
            out.write("# Defaults " + DEFAULTS.playerKBps + " and " + DEFAULTS.totalKBps
                    + ": the game's own packets always pass first.\n");
            out.write(PLAYER_KBPS + "=" + playerKBps + "\n");
            out.write(TOTAL_KBPS + "=" + totalKBps + "\n");
            out.write("# Threads that read LODs for players, 1 to 16, or auto (half the processors, 1 to 4).\n");
            out.write(THREADS + "=" + (threads == AUTO ? "auto" : Integer.toString(threads)) + "\n");
            out.write("# Send the sections under the surface too (caves, ores): true lets players see\n");
            out.write("# them through the LODs. Default false: only what is seen from the sky down.\n");
            out.write(FULL_DATA + "=" + fullData + "\n");
            out.write("# Build the preview of terrain not generated yet around players and send it to\n");
            out.write("# them (costs server CPU on low-priority threads). Default true.\n");
            out.write(PREVIEW + "=" + preview + "\n");
            out.write("# Grow the world's own features in the preview: trees, plants, rocks of every mod,\n");
            out.write("# where the game will place them (more server CPU per tile). Default true.\n");
            out.write(PREVIEW_FEATURES + "=" + previewFeatures + "\n");
            out.write("# Placed features the preview leaves out, by id, separated by commas; * matches\n");
            out.write("# anything. Examples: biomesoplenty:*  *:patch_*  minecraft:trees_jungle\n");
            out.write(PREVIEW_FEATURE_EXCLUDE + "=" + previewFeatureExclude + "\n");
            out.write("# Build the preview this many blocks around the world's spawn ahead of the players,\n");
            out.write("# from the server's start (0 to " + MAX_PREGEN_RADIUS + ", past the world border; 0: off).\n");
            out.write("# Within 16384 blocks every level, for players anywhere there; past it, what a player\n");
            out.write("# at the spawn sees to the radius. /farfield pregen starts other areas. Default "
                    + DEFAULTS.previewSpawnRadius + ".\n");
            out.write(PREVIEW_SPAWN_RADIUS + "=" + previewSpawnRadius + "\n");
            out.write("# While players are online, preview pregeneration pauses (pause), or goes on at low\n");
            out.write("# priority (run). The preview around the players themselves is always built. Default pause.\n");
            out.write(PREGEN_WHEN_PLAYERS + "=" + (pregenPausesForPlayers ? "pause" : "run") + "\n");
            out.write("# At start, read into the LODs the region files they have never seen: a world that\n");
            out.write("# lived without Farfield, regions changed while it was away. Every dimension, nearest\n");
            out.write("# the spawn first; paused while players are online as above. Default true.\n");
            out.write(IMPORT_ON_START + "=" + importOnStart + "\n");
            out.write("# Distance from a player in blocks within which the preview grows the world's own\n");
            out.write("# features (0 to " + MAX_FEATURES_DISTANCE + "). Farther it draws a canopy from what they grow in each\n");
            out.write("# biome: the cost of the real features grows with the square of this distance. Default "
                    + DEFAULTS.previewFeaturesDistance + ".\n");
            out.write(PREVIEW_FEATURES_DISTANCE + "=" + previewFeaturesDistance + "\n");
            out.write("# Threads that build the preview pregeneration while no player is online, 1 to 16,\n");
            out.write("# or auto (the preview's threads setting). Default auto.\n");
            out.write(PREGEN_THREADS + "=" + (pregenThreads == AUTO ? "auto" : Integer.toString(pregenThreads)) + "\n");
            out.write("# Threads that build the preview around players, 1 to 16, or auto (one per three\n");
            out.write("# logical processors, at least one). More builds it sooner but takes cores from the game: the\n");
            out.write("# server's own chunk generation and tick get less. Half of them stand aside while\n");
            out.write("# the server takes in newly generated chunks. Default auto.\n");
            out.write(PREVIEW_THREADS + "=" + (previewThreads == AUTO ? "auto" : Integer.toString(previewThreads)) + "\n");
        }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static boolean bool(Properties p, String key, boolean fallback) {
        String v = p.getProperty(key);
        if (v == null) {
            return fallback;
        }
        return switch (v.trim().toLowerCase(Locale.ROOT)) {
            case "true", "on", "yes" -> true;
            case "false", "off", "no" -> false;
            default -> fallback;
        };
    }

    private static int integer(Properties p, String key, int fallback) {
        String v = p.getProperty(key);
        if (v == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static int threads(Properties p, String key) {
        String v = p.getProperty(key);
        if (v == null || v.trim().equalsIgnoreCase("auto")) {
            return AUTO;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return AUTO;
        }
    }
}
