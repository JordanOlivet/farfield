package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.storage.LooksCache;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.RenderSettings;
import io.lakio.farfield.platform.Services;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;

import static org.lwjgl.opengl.GL46C.*;

/**
 * Builds the looks of new block states and the biomes' tints within the
 * frame's time, and sends them to the GPU: the colors per material, the face
 * textures, the tints. A resource reload or another level builds everything
 * again. Render thread.
 */
final class LookUploads {

    /** Time per frame for building material looks ({@link MaterialLooks})... */
    private static final long LOOKS_BUDGET_NANOS = 3_000_000L;
    /** ...up to what keeps the frame at 60 fps when more than this many wait (ADR-062)... */
    private static final int LOOKS_BACKLOG = 64;
    /**
     * ...and never less than this while they wait: the sections that need
     * them are not drawn meanwhile. At a join the frame is already full and
     * the 3 ms floor set the time: 45,064 looks in 22 s on the user's pack
     * (2026-11-16), most of them from the cache and cheap since.
     */
    private static final long LOOKS_BACKLOG_BUDGET_NANOS = 6_000_000L;
    private static final long LOOKS_FRAME_NANOS = 1_000_000_000L / 60;
    private static final long LOOKS_APPEND_NANOS = 30_000_000_000L;

    private final ResidentSections resident;
    private final BiomeBlends blends;
    private final StaleSections stale;
    private final SelectionTrigger reselect;
    private final FaceTextures faceTextures;
    private final MaterialLooks colors;
    private final BiomeTints tints;
    private final TintBuffers tintBuffers = new TintBuffers();
    private GlBuffer colorBuffer;
    private int atlas;
    /** Changes on every resource reload: the colors are built again. */
    private Object missingModel;
    private ClientLevel colorLevel;
    /** Start of the previous frame and the time its looks took, for the looks' budget. */
    private long lastFrameStart;
    private long lastLooksNanos;
    /** Start of the current backlog of looks (0: none) and its size, for its log line. */
    private long looksBacklogStart;
    /** When new looks last went to the cache file. */
    private long lastLooksAppend;
    private int looksFromCache;
    private int looksBacklog;

    LookUploads(ResidentSections resident, BiomeBlends blends, StaleSections stale, SelectionTrigger reselect,
                FaceTextures faceTextures, MaterialLooks colors, BiomeTints tints) {
        this.resident = resident;
        this.blends = blends;
        this.stale = stale;
        this.reselect = reselect;
        this.faceTextures = faceTextures;
        this.colors = colors;
        this.tints = tints;
    }

    void create() {
        colorBuffer = new GlBuffer(4096L * MaterialColors.STRIDE * 4);
        tintBuffers.create();
    }

    /** The face atlas' texture, 0 before the first look. */
    int atlas() {
        return atlas;
    }

    void bind() {
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 2, colorBuffer.id());
        tintBuffers.bind();
    }

    /** Sets the uniforms of the tints and of the face textures. */
    void use(LodShader s) {
        tintBuffers.use(s.program);
        glUniform1i(s.atlas, LodShader.ATLAS_UNIT);
        glUniform2f(s.atlasSize, faceTextures.width(), Math.max(1, faceTextures.height()));
        int textureDistance = RenderSettings.textureDistance();
        glUniform1f(s.textureEnd, atlas == 0 ? 0
                : textureDistance == RenderSettings.ALL_DISTANCES ? Float.MAX_VALUE : textureDistance);
    }

    /** Another world: every look is built again. */
    void reset() {
        colors.reset();
        tints.reset();
    }

    /** This frame's share of the work. */
    void update(Minecraft mc, ClientLevel level, LodWorld world, long frameStart) {
        uploadColors(mc, level, world, looksBudget(world, frameStart));
    }

    /**
     * Time this frame may spend building looks: {@link #LOOKS_BUDGET_NANOS},
     * or, while more than {@link #LOOKS_BACKLOG} wait, what the previous
     * frame left before 60 fps (never less): the rest of the frame keeps its
     * time, and a game already under 60 fps loses no more than before.
     */
    private long looksBudget(LodWorld world, long frameStart) {
        long interval = lastFrameStart == 0 ? 0 : frameStart - lastFrameStart;
        lastFrameStart = frameStart;
        int waiting = world.blockStates().size() - colors.count();
        if (waiting <= LOOKS_BACKLOG || interval <= 0) {
            return LOOKS_BUDGET_NANOS;
        }
        long rest = interval - lastLooksNanos;
        return Math.max(LOOKS_BACKLOG_BUDGET_NANOS, Math.min(LOOKS_FRAME_NANOS, LOOKS_FRAME_NANOS - rest));
    }

    /**
     * Builds and uploads the colors of new block states and the biome tints.
     * A resource reload or another level builds everything again, and meshes
     * again what is resident (which materials depend on the biome may change).
     */
    private void uploadColors(Minecraft mc, ClientLevel level, LodWorld world, long budget) {
        Object missing = io.lakio.farfield.compat.Models.missingModel();
        if (missing != missingModel || level != colorLevel) {
            if (missingModel != null) {
                stale.addAll(resident.keySet());
                reselect.ask();
            }
            missingModel = missing;
            colorLevel = level;
            colors.reset();
            tints.reset();
            if (colors.cache() != null) {
                appendLooks(colors.cache()); // what the last world baked, before its cache goes
            }
            colors.setCache(openLooksCache(mc));
        }
        Registry<Biome> biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        Biome plains = io.lakio.farfield.compat.Mc.value(biomes, Biomes.PLAINS);
        if (plains == null) {
            plains = biomes.stream().findFirst().orElse(null);
            if (plains == null) {
                return;
            }
        }
        int waiting = world.blockStates().size() - colors.count();
        if (waiting > LOOKS_BACKLOG && looksBacklogStart == 0) {
            looksBacklogStart = System.nanoTime();
            looksBacklog = waiting;
        }
        long looksStart = System.nanoTime();
        int first = colors.update(world.blockStates(), world.materials(), tints, plains, budget);
        lastLooksNanos = System.nanoTime() - looksStart;
        looksFromCache += colors.takeFromCache();
        boolean allBuilt = colors.count() == world.blockStates().size();
        if (looksBacklogStart != 0 && allBuilt) {
            if (RenderSettings.performanceLogs()) {
                Farfield.LOG.info("LOD looks: {} built in {} ms, {} of them from the cache", looksBacklog,
                        (System.nanoTime() - looksBacklogStart) / 1_000_000, looksFromCache);
            }
            looksBacklogStart = 0;
            looksFromCache = 0;
        }
        if (allBuilt) {
            colors.looksDone();
        }
        // New looks go to the cache file once every look is built, at most every LOOKS_APPEND_NANOS:
        // exploring brings a few new block states at a time (ADR-081).
        long now = System.nanoTime();
        if (allBuilt && colors.cache() != null && colors.cache().hasPending()
                && now - lastLooksAppend > LOOKS_APPEND_NANOS) {
            lastLooksAppend = now;
            appendLooks(colors.cache());
        }
        if (first >= 0 && stale.looksBuilt(resident, colors)) {
            reselect.ask();
        }
        colors.animate(world.blockStates(), world.materials(), tints, plains, allBuilt);
        if (colors.hasBuilt()) {
            int stride = MaterialColors.STRIDE;
            int[] ids = colors.drainBuilt();
            long needed = (long) world.blockStates().size() * stride * 4;
            if (needed > colorBuffer.size()) {
                colorBuffer.grow(Math.max(needed, colorBuffer.size() * 2), colorBuffer.size());
            }
            int[] all = colors.colors();
            for (int i = 0; i < ids.length; ) {
                int from = ids[i];
                int to = from + 1;
                while (++i < ids.length && ids[i] == to) {
                    to++;
                }
                colorBuffer.upload((long) from * stride * 4, java.util.Arrays.copyOfRange(all, from * stride, to * stride));
            }
        }
        atlas = faceTextures.upload();
        if (tintBuffers.update(tints, world.biomes(), biomes, plains, level)) {
            blends.tintsChanged(); // their blends hold the old tints
        }
    }

    /** Appends a cache's new looks to its file, on a thread of its own. */
    private static void appendLooks(LooksCache cache) {
        cache.appendPending(outcome -> {
            if (outcome instanceof Exception e) {
                Farfield.LOG.warn("LOD looks cache not written", e);
            } else if (RenderSettings.performanceLogs()) {
                Farfield.LOG.info("LOD looks cache: {} looks appended, {} in all", outcome, cache.size());
            }
        });
    }

    /**
     * The looks cache for the loaded mods and the resource packs in use
     * ({@link LooksCache}), read on the render thread once per world or
     * resource reload.
     */
    private static LooksCache openLooksCache(Minecraft mc) {
        long start = System.nanoTime();
        long fingerprint = LooksCache.fingerprint(MaterialColors.BAKE_VERSION, Services.PLATFORM.modVersions(),
                java.util.List.copyOf(mc.getResourcePackRepository().getSelectedIds()));
        java.nio.file.Path file = Services.PLATFORM.getGameDir().resolve("farfield").resolve("looks.bin");
        LooksCache cache = LooksCache.open(file, fingerprint);
        Farfield.LOG.info("LOD looks cache {}: {} looks and {} tiles ({}{}) in {} ms", file, cache.size(),
                cache.tilesRead(), switch (cache.status()) {
                    case READ -> "read";
                    case MISSING -> "none yet";
                    case OTHER_FINGERPRINT -> "for other mods or resource packs, baked again";
                    case UNREADABLE -> "unreadable or of an older format, baked again";
                }, cache.recordsDropped() > 0 ? ", a tail cut short dropped" : "",
                (System.nanoTime() - start) / 1_000_000);
        return cache;
    }
}
