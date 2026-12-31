package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.client.sodium.SodiumDistanceRule;
import io.lakio.farfield.compat.GlCompat;
import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.mixin.client.LevelRendererAccessor;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
//? if >=1.20.2 {
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
//?}
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.function.BooleanSupplier;

import static org.lwjgl.opengl.GL46C.*;

/**
 * The chunk sections the game's terrain renderer draws around the camera,
 * one bit each: the LODs give way only there ({@code vanillaDraws} in
 * {@code lod.frag}, {@link #gameDrawsAll} on this side). Render thread, but
 * for the snapshot a selection takes.
 */
final class CompiledSections {

    /** The compiled-sections grid is rebuilt every this many frames. */
    private static final int DRAWN_SECTIONS_EVERY = 8;
    /** Chunks of the outer ring of that grid read again every frame. */
    private static final int RING_CHUNKS = 3;
    private static final long FADE_EPOCH = System.currentTimeMillis();
    /** Columns (chunk x, z) where Sodium set or cleared a section's built state; render thread mostly. */
    private static final it.unimi.dsi.fastutil.longs.LongOpenHashSet SODIUM_CHANGED =
            new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private static final it.unimi.dsi.fastutil.longs.LongOpenHashSet SODIUM_CHANGED_DRAIN =
            new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private static final int SODIUM_CHANGED_MAX = 1 << 16;
    /** Sodium told of a change once: its hook is in, the grid follows it. */
    private static volatile boolean sodiumTold;
    /** The game's terrain renderer was reloaded or got another level: every column is tested whole again. */
    private static volatile boolean terrainReloaded;

    /** Sodium or a fork draws the terrain: its section rule decides where LODs give way. */
    private boolean sodiumRule;
    /** Blocks Sodium grows a section by in its distance test, read from the loaded Sodium (ADR-189). */
    private int sodiumGrow = 1;
    /** Sodium itself, whose sections leave the built state only a column at a time (checked on 0.8.13). */
    private boolean columnShortcut;
    /**
     * Sections the terrain renderer has compiled around the camera, one bit
     * each ({@link #update}): LODs give way only where the game
     * really draws, so chunks not built yet (the outer ring waiting for its
     * neighbors, everything right after a teleport) keep their LODs.
     */
    private GlBuffer drawnSections;
    private int[] drawnBits = new int[0];
    /** Raw compiled state of the last pass, same layout: a section must stay built for two passes. */
    private int[] compiledBits = new int[0];
    /**
     * When each built section was first seen built, in milliseconds since
     * {@link #FADE_EPOCH} (0: before the grid knew it), same layout: since
     * 1.21.9 a section fades in over the Chunk Fade time, and LODs giving
     * way at once showed the sky through it (white patches, ADR-170).
     */
    private int[] compiledAt = new int[0];
    /**
     * Per column of the grid, whether a new test would change nothing
     * unless Sodium changed one of its sections: no section built since the
     * test before (its drawn bit waits for the next).
     */
    private boolean[] settledColumns = new boolean[0];
    /**
     * Per column of the grid, whether all its sections were compiled and
     * drawn at its last test, so one section stands for them (Sodium only).
     */
    private boolean[] wholeColumns = new boolean[0];
    /** Per column of the grid, whether none of its sections was compiled at its last test. */
    private boolean[] emptyColumns = new boolean[0];
    private final BlockPos.MutableBlockPos sectionPos = new BlockPos.MutableBlockPos();
    private int gridMinX;
    private int gridMinY;
    private int gridMinZ;
    private int gridWidth = -1;
    private int gridHeight;
    /** The LODs draw over the game's terrain now, or under it whole: none gives way ({@link #gameDrawsAll}). */
    private final BooleanSupplier neverGivesWay;

    CompiledSections(BooleanSupplier neverGivesWay) {
        this.neverGivesWay = neverGivesWay;
    }

    /** Finds which terrain renderer draws, and makes the grid's buffer. */
    void create() {
        sodiumRule = classExists("net.caffeinemc.mods.sodium.client.SodiumClientMod")
                || classExists("org.embeddedt.embeddium.impl.Embeddium")
                || classExists("me.jellysquid.mods.sodium.client.SodiumClientMod");
        columnShortcut = classExists("net.caffeinemc.mods.sodium.client.SodiumClientMod");
        // The grow changed between Sodium versions (0 up to 0.6, 1 from 0.8): read from the one loaded,
        // ADR-189. The fallback, with a warning, is the newest versions' grow.
        if (sodiumRule) {
            sodiumGrow = SodiumDistanceRule.sectionGrow(1);
        }
        Farfield.LOG.info("LOD hand-off follows the {} section rule{}", sodiumRule ? "Sodium" : "vanilla",
                sodiumRule ? " (sections grown by " + sodiumGrow + " block in its distance test)" : "");
        drawnSections = new GlBuffer(4096L * 4);
    }

    private static boolean classExists(String name) {
        try {
            Class.forName(name, false, CompiledSections.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /** The grid's buffer, for the shaders. */
    int bufferId() {
        return drawnSections.id();
    }

    /**
     * Sets the uniforms of the grid and of the terrain renderer's distance rule.
     *
     * @param locked a level lock draws the LODs where the game draws too: an empty grid gives way nowhere
     */
    void use(LodShader s, boolean locked) {
        glUniform3i(s.gridMin, gridMinX, gridMinY, gridMinZ);
        glUniform2i(s.gridSize, locked ? 0 : gridWidth, locked ? 0 : gridHeight);
        glUniform1i(s.sodiumRule, sodiumRule ? 1 : 0);
        glUniform1i(s.sodiumGrow, sodiumGrow);
    }

    /**
     * Rebuilds the grid of sections the terrain renderer has compiled, over
     * the render distance plus one chunk around the camera and the level's
     * height. With Sodium, {@code LevelRenderer.isSectionCompiled} (Sodium
     * overrides it); with vanilla, the sections its renderer draws this frame
     * ({@link #vanillaDrawnSections}).
     */
    void update(Minecraft mc, ClientLevel level, Camera camera, long frame) {
        int rd = mc.options.getEffectiveRenderDistance() + 1;
        BlockPos cam = camera.getBlockPosition();
        int minX = (cam.getX() >> 4) - rd;
        int minZ = (cam.getZ() >> 4) - rd;
        int minY = level.getMinSection();
        int width = rd * 2 + 1;
        int height = level.getSectionsCount();
        // The whole grid every few frames or when it moves; else only the outer
        // ring, where chunks load, build and unload while the camera moves.
        boolean full = frame % DRAWN_SECTIONS_EVERY == 1;
        if (minX != gridMinX || minZ != gridMinZ || minY != gridMinY || width != gridWidth || height != gridHeight) {
            remapCompiled(minX, minY, minZ, width, height);
            full = true;
        }
        int bits = gridWidth * gridWidth * gridHeight;
        int ints = (bits + 31) >> 5;
        if (!sodiumRule) {
            vanillaDrawnSections(mc);
            uploadDrawnSections(ints);
            return;
        }
        int ring = rd - RING_CHUNKS;
        long fade = GlCompat.chunkFadeMillis(mc);
        int now = (int) (System.currentTimeMillis() - FADE_EPOCH);
        net.minecraft.client.renderer.LevelRenderer renderer = mc.levelRenderer;
        if (terrainReloaded) {
            terrainReloaded = false;
            java.util.Arrays.fill(wholeColumns, false);
            java.util.Arrays.fill(emptyColumns, false);
            java.util.Arrays.fill(settledColumns, false);
        }
        // Told by Sodium which columns changed (RenderSectionMixin): only those, and the columns whose
        // drawn state still follows their compiled one, are tested, every frame. Without it, the outer
        // ring every frame and the whole grid every 8 frames.
        boolean told = columnShortcut && sodiumTold;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet changed = SODIUM_CHANGED_DRAIN;
        changed.clear();
        if (told) {
            synchronized (SODIUM_CHANGED) {
                changed.addAll(SODIUM_CHANGED);
                SODIUM_CHANGED.clear();
            }
        }
        for (int z = 0; z < gridWidth; z++) {
            for (int x = 0; x < gridWidth; x++) {
                int index = z * gridWidth + x;
                if (told) {
                    if (settledColumns[index] && !changed.contains(columnKey(gridMinX + x, gridMinZ + z))) {
                        continue;
                    }
                } else if (!full && Math.max(Math.abs(x - rd), Math.abs(z - rd)) < ring) {
                    continue;
                }
                if (!told && wholeColumns[index]) {
                    // Sodium drops a column's sections together (a chunk unloaded, or its renderer
                    // reloaded, which clears this mark): one still built means all are. Testing every
                    // section took about 30 ns each, 287 us per frame at 12 chunks.
                    sectionPos.set((gridMinX + x) << 4, gridMinY << 4, (gridMinZ + z) << 4);
                    if (io.lakio.farfield.compat.McClient.sectionCompiled(renderer, sectionPos)) {
                        continue;
                    }
                    wholeColumns[index] = false;
                }
                if (!told && emptyColumns[index] && !level.getChunkSource().hasChunk(gridMinX + x, gridMinZ + z)) {
                    // None of its sections built at its last test, and no chunk to build them from since:
                    // still none (a chunk dropped with sections built is tested until they are gone). Most
                    // of the outer ring, past the chunks the client holds, was tested section by section.
                    continue;
                }
                boolean whole = columnShortcut;
                boolean empty = columnShortcut;
                boolean settled = true;
                int column = index * gridHeight;
                for (int y = 0; y < gridHeight; y++) {
                    sectionPos.set((gridMinX + x) << 4, (gridMinY + y) << 4, (gridMinZ + z) << 4);
                    int bit = column + y;
                    int mask = 1 << (bit & 31);
                    boolean compiled = io.lakio.farfield.compat.McClient.sectionCompiled(renderer, sectionPos);
                    boolean before = (compiledBits[bit >> 5] & mask) != 0;
                    if (compiled && !before) {
                        compiledAt[bit] = Math.max(1, now);
                    }
                    // Faded in: the game's Chunk Fade time since it was first seen built (1.21.9 on).
                    boolean faded = fade <= 0 || compiledAt[bit] == 0 || now - compiledAt[bit] >= fade;
                    // A section built this frame enters Sodium's render lists only on
                    // the next one: LODs give way once it has been built for two
                    // passes, else the area showed neither for a frame.
                    if (compiled && before && faded) {
                        drawnBits[bit >> 5] |= mask;
                    } else {
                        drawnBits[bit >> 5] &= ~mask;
                        whole = false;
                    }
                    if (compiled) {
                        compiledBits[bit >> 5] |= mask;
                        empty = false;
                        settled &= before && faded; // built since the last test, or fading in: tested again
                    } else {
                        compiledBits[bit >> 5] &= ~mask;
                    }
                }
                wholeColumns[index] = whole;
                emptyColumns[index] = empty;
                settledColumns[index] = settled;
            }
        }
        uploadDrawnSections(ints);
    }

    /** From {@code RenderSectionMixin}: a Sodium section of this chunk column may have changed its built state. */
    static void sodiumSectionChanged(int chunkX, int chunkZ) {
        synchronized (SODIUM_CHANGED) {
            if (SODIUM_CHANGED.size() >= SODIUM_CHANGED_MAX) {
                // Not drained for long (LODs off while the game ran): every column is tested again.
                SODIUM_CHANGED.clear();
                terrainReloaded = true;
            }
            SODIUM_CHANGED.add(columnKey(chunkX, chunkZ));
        }
        if (!sodiumTold) {
            sodiumTold = true;
            Farfield.LOG.info("LOD compiled-sections grid follows Sodium's section changes");
        }
    }

    private static long columnKey(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | (chunkZ & 0xFFFFFFFFL);
    }

    /** Called when the game's terrain renderer reloads ({@code allChanged}) or changes level. */
    static void terrainReloaded() {
        terrainReloaded = true;
    }

    /**
     * Vanilla draws only the compiled sections of its visible list: its
     * occlusion graph, rebuilt in the background after the camera moves 8
     * blocks, cut by the frustum. Compiled was not enough: a section missing
     * from the list for a frame or two while the camera moved showed neither
     * the game's terrain nor the LODs (ADR-052).
     */
    private void vanillaDrawnSections(Minecraft mc) {
        int[] bits = drawnBits;
        java.util.Arrays.fill(bits, 0);
        //? if >=1.20.2 {
        for (SectionRenderDispatcher.RenderSection s : ((LevelRendererAccessor) mc.levelRenderer).farfield$visibleSections()) {
        //?} else {
        /*// 1.20.1: the frustum's list holds the graph's entries, each with its render chunk.
        for (Object info : ((LevelRendererAccessor) mc.levelRenderer).farfield$visibleSections()) {
            net.minecraft.client.renderer.chunk.ChunkRenderDispatcher.RenderChunk s =
                    ((io.lakio.farfield.mixin.client.RenderChunkInfoAccessor) info).farfield$chunk();
        *///?}
            //? if >=1.21.11 {
            /*if (s.sectionMesh.get() == net.minecraft.client.renderer.chunk.CompiledSectionMesh.UNCOMPILED) {
                continue;
            }
            // Fading in (the Chunk Fade option): the LODs stay under it until it is opaque (ADR-170).
            if (s.getVisibility(net.minecraft.util.Util.getMillis()) < 1.0F) {
                continue;
            }
            BlockPos origin = s.getRenderOrigin();
            *///?} else if >=1.20.2 {
            if (s.compiled.get() == SectionRenderDispatcher.CompiledSection.UNCOMPILED) {
                continue;
            }
            BlockPos origin = s.getOrigin();
            //?} else {
            /*if (s.compiled.get() == net.minecraft.client.renderer.chunk.ChunkRenderDispatcher.CompiledChunk.UNCOMPILED) {
                continue;
            }
            BlockPos origin = s.getOrigin();
            *///?}
            int gx = (origin.getX() >> 4) - gridMinX;
            int gy = (origin.getY() >> 4) - gridMinY;
            int gz = (origin.getZ() >> 4) - gridMinZ;
            if (gx < 0 || gy < 0 || gz < 0 || gx >= gridWidth || gz >= gridWidth || gy >= gridHeight) {
                continue;
            }
            int bit = (gz * gridWidth + gx) * gridHeight + gy;
            bits[bit >> 5] |= 1 << (bit & 31);
        }
    }

    private void uploadDrawnSections(int ints) {
        long needed = (long) ints * 4;
        if (needed > drawnSections.size()) {
            drawnSections.grow(Math.max(needed, drawnSections.size() * 2), 0);
        }
        drawnSections.upload(0, java.util.Arrays.copyOf(drawnBits, ints));
    }

    /** Moves the grids to a new origin or size, keeping the compiled state of sections still inside. */
    private void remapCompiled(int minX, int minY, int minZ, int width, int height) {
        int ints = (width * width * height + 31) >> 5;
        int[] compiled = new int[ints];
        int[] at = new int[width * width * height];
        if (gridWidth > 0 && minY == gridMinY && height == gridHeight) {
            for (int z = 0; z < width; z++) {
                int oz = z + minZ - gridMinZ;
                if (oz < 0 || oz >= gridWidth) {
                    continue;
                }
                for (int x = 0; x < width; x++) {
                    int ox = x + minX - gridMinX;
                    if (ox < 0 || ox >= gridWidth) {
                        continue;
                    }
                    int from = (oz * gridWidth + ox) * gridHeight;
                    int to = (z * width + x) * height;
                    for (int y = 0; y < height; y++) {
                        int f = from + y;
                        if ((compiledBits[f >> 5] >>> (f & 31) & 1) != 0) {
                            int t = to + y;
                            compiled[t >> 5] |= 1 << (t & 31);
                            at[t] = compiledAt[f];
                        }
                    }
                }
            }
        }
        compiledBits = compiled;
        compiledAt = at;
        drawnBits = new int[ints];
        wholeColumns = new boolean[width * width];
        emptyColumns = new boolean[width * width];
        settledColumns = new boolean[width * width];
        gridMinX = minX;
        gridMinY = minY;
        gridMinZ = minZ;
        gridWidth = width;
        gridHeight = height;
    }

    /**
     * Whether the game draws every chunk section a LOD section covers, by
     * the rule of {@code vanillaDraws} in {@code lod.frag}: every fragment of
     * the section would be discarded, so it is not drawn at all (ADR-047).
     * Levels 0 and 1 only (8 and 64 chunk sections); the Sodium distance
     * keeps a block of margin against float rounding, so a section is never
     * skipped where the shader would keep a fragment.
     */
    boolean gameDrawsAll(long key, Vec3 cam, int renderDistance) {
        if (neverGivesWay.getAsBoolean()) {
            return false;
        }
        return gameDrawsAll(key, cam, renderDistance, drawnBits, gridMinX, gridMinY, gridMinZ, gridWidth, gridHeight,
                sodiumRule, sodiumGrow);
    }

    /**
     * {@link #gameDrawsAll(long, Vec3, int)} for the selection thread (ADR-164):
     * a copy of the compiled-sections grid as it is now, taken on the render
     * thread; null when the LODs draw over the game's terrain anyway.
     */
    java.util.function.LongPredicate gameDrawsAllSnapshot(Vec3 cam, int renderDistance) {
        if (neverGivesWay.getAsBoolean() || gridWidth <= 0) {
            return null;
        }
        int[] bits = drawnBits.clone();
        int minX = gridMinX;
        int minY = gridMinY;
        int minZ = gridMinZ;
        int width = gridWidth;
        int height = gridHeight;
        boolean sodium = sodiumRule;
        int grow = sodiumGrow;
        return key -> gameDrawsAll(key, cam, renderDistance, bits, minX, minY, minZ, width, height, sodium, grow);
    }

    private static boolean gameDrawsAll(long key, Vec3 cam, int renderDistance, int[] drawnBits, int gridMinX,
                                        int gridMinY, int gridMinZ, int gridWidth, int gridHeight,
                                        boolean sodiumRule, int sodiumGrow) {
        int level = PreviewLayer.drawLevel(key);
        if (level > 1 || gridWidth <= 0) {
            return false;
        }
        int chunks = 2 << level;
        int sx0 = LodKey.x(key) * chunks;
        int sy0 = LodKey.y(key) * chunks;
        int sz0 = LodKey.z(key) * chunks;
        int camX = (int) Math.floor(cam.x);
        int camY = (int) Math.floor(cam.y);
        int camZ = (int) Math.floor(cam.z);
        for (int sy = sy0; sy < sy0 + chunks; sy++) {
            for (int sz = sz0; sz < sz0 + chunks; sz++) {
                for (int sx = sx0; sx < sx0 + chunks; sx++) {
                    int gx = sx - gridMinX;
                    int gy = sy - gridMinY;
                    int gz = sz - gridMinZ;
                    if (gx < 0 || gy < 0 || gz < 0 || gx >= gridWidth || gz >= gridWidth || gy >= gridHeight) {
                        return false;
                    }
                    int bit = (gz * gridWidth + gx) * gridHeight + gy;
                    if ((drawnBits[bit >> 5] >>> (bit & 31) & 1) == 0) {
                        return false;
                    }
                    if (sodiumRule) {
                        double d = renderDistance * 16 - 1;
                        double nx = nearest(sx * 16 - camX, cam.x - camX, sodiumGrow);
                        double ny = nearest(sy * 16 - camY, cam.y - camY, sodiumGrow);
                        double nz = nearest(sz * 16 - camZ, cam.z - camZ, sodiumGrow);
                        if (nx * nx + nz * nz >= d * d || Math.abs(ny) >= d) {
                            return false;
                        }
                    } else {
                        if (Math.abs(sy - (camY >> 4)) > renderDistance) {
                            return false;
                        }
                        int cx = Math.max(0, Math.abs(sx - (camX >> 4)) - 1);
                        int cz = Math.max(0, Math.abs(sz - (camZ >> 4)) - 1);
                        int far = Math.max(cx, cz);
                        int near = Math.min(cx, cz);
                        if (near * near + far * far >= renderDistance * renderDistance) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    /**
     * Sodium's nearest point of a section, on one axis, relative to the
     * camera: the section grown by {@code grow} blocks ({@link #sodiumGrow}).
     * Growing a section that Sodium tests as it is brings its diagonal corner
     * up to 1.4 blocks nearer: a section just past the render distance counts
     * as drawn by the game, and its LOD is not drawn either.
     */
    private static double nearest(int offset, double cameraFrac, int grow) {
        int lo = offset - grow;
        int hi = offset + 16 + grow;
        return (lo > 0 ? lo : hi < 0 ? hi : 0) - cameraFrac;
    }

    /**
     * Whether a section overlaps the grid of sections the game may draw: only
     * there can its fragments give way to the game's terrain (lod.frag).
     */
    boolean nearGame(long key) {
        int size = LodSection.SIZE << PreviewLayer.drawLevel(key);
        long x = LodKey.x(key) * (long) size;
        long y = LodKey.y(key) * (long) size;
        long z = LodKey.z(key) * (long) size;
        return x < (gridMinX + gridWidth) * 16L && x + size > gridMinX * 16L
                && y < (gridMinY + gridHeight) * 16L && y + size > gridMinY * 16L
                && z < (gridMinZ + gridWidth) * 16L && z + size > gridMinZ * 16L;
    }

    String gameState(Minecraft mc, int sx, int sy, int sz, Vec3 cam) {
        boolean loaded = mc.level.getChunkSource().getChunk(sx, sz, false) != null;
        int gx = sx - gridMinX;
        int gy = sy - gridMinY;
        int gz = sz - gridMinZ;
        if (gx < 0 || gy < 0 || gz < 0 || gx >= gridWidth || gz >= gridWidth || gy >= gridHeight) {
            return "chunk " + (loaded ? "loaded" : "not loaded") + ", outside the compiled-sections grid";
        }
        int bit = (gz * gridWidth + gx) * gridHeight + gy;
        boolean compiled = (compiledBits[bit >> 5] >>> (bit & 31) & 1) != 0;
        boolean givesWay = (drawnBits[bit >> 5] >>> (bit & 31) & 1) != 0;
        int rd = mc.options.getEffectiveRenderDistance();
        int camX = Mth.floor(cam.x);
        int camY = Mth.floor(cam.y);
        int camZ = Mth.floor(cam.z);
        double nx = nearest(sx * 16 - camX, cam.x - camX, sodiumGrow);
        double ny = nearest(sy * 16 - camY, cam.y - camY, sodiumGrow);
        double nz = nearest(sz * 16 - camZ, cam.z - camZ, sodiumGrow);
        double d = rd * 16;
        boolean inReach = nx * nx + nz * nz < d * d && Math.abs(ny) < d;
        return "chunk " + (loaded ? "loaded" : "not loaded") + ", section " + (compiled ? "compiled" : "not compiled")
                + ", in the drawn grid: " + (givesWay ? "yes" : "no") + ", within the render distance ("
                + (sodiumRule ? "Sodium" : "vanilla") + " terrain, Sodium rule): " + (inReach ? "yes" : "no");
    }
}
