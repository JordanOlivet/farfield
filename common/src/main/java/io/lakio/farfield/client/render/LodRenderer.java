package io.lakio.farfield.client.render;

import io.lakio.farfield.compat.GlCompat;

import com.mojang.blaze3d.platform.GlStateManager;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.client.LodWorldProvider;
import io.lakio.farfield.client.StreamClient;
import io.lakio.farfield.core.config.RenderConfig;
import io.lakio.farfield.core.mesh.BinaryGreedyMesher;
import io.lakio.farfield.core.mesh.FaceDirections;
import io.lakio.farfield.core.select.LodSelector;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.RenderSettings;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;

import static org.lwjgl.opengl.GL46C.*;

/**
 * Draws the LOD sections of the current dimension beyond the vanilla render
 * distance (plan item E.4), on the minimal OpenGL 4.6 RHI (E.3).
 *
 * <ul>
 *   <li>Data: the {@link LodWorld} that {@link LodWorldProvider} gives for
 *       the current dimension (ADR-022).</li>
 *   <li>Selection: {@link LodSelector} with a screen-space criterion: a
 *       section splits into the finer level when its voxels would exceed
 *       {@link RenderSettings#voxelPixels()} pixels on screen (from the
 *       window height and the field of view). Run again only when the camera
 *       moved 8 blocks, meshes arrived or left, the store changed, the
 *       detail changed, or once a second; between runs each frame only culls the cached list against
 *       the frustum. Section existence is cached (the store's listener keeps
 *       it exact). Missing meshes are built by {@link BinaryGreedyMesher} on
 *       two low-priority threads and uploaded on the render thread under a
 *       per-frame budget; a section the server rewrites is meshed again.</li>
 *   <li>Noise preview (ADR-039, {@link PreviewLayer}): its own selection
 *       over the preview tiles, at every level, with sections built from the
 *       tiles on the mesher threads; chunks with real data are masked out. A
 *       tile written again, or real data arriving in it, meshes its resident
 *       preview sections again.</li>
 *   <li>Steady frames allocate nothing (primitive collections, reused
 *       matrices and buffers), so they add no garbage-collection pauses.</li>
 *   <li>GPU: quads in one storage buffer (first-fit ranges, grown on
 *       demand, compacted down once mostly empty), one 32-byte record per resident section, baked face
 *       textures and their mean colors per block state and face
 *       ({@link MaterialColors}, {@link FaceTextures}), tints per biome
 *       ({@link BiomeTints}). Textures show up to
 *       {@link RenderSettings#textureDistance()} and fade into the mean
 *       colors over its last quarter. Indexed indirect draws ({@code glMultiDrawElementsIndirect}, 4 vertices per quad)
 *       per frame: opaque quads, then translucent ones (water, glass, ice)
 *       blended with their texture coverage, without depth writes; each
 *       section stores its opaque quads first, each pass grouped by face
 *       direction, and only the directions that can face the camera are
 *       drawn ({@link FaceDirections}): beyond its box on every axis, a
 *       section sends three of its six. Vertex pulling in
 *       {@code lod.vert}, back faces culled. GPU time is measured with
 *       timestamp queries and logged with the render-thread time.</li>
 *   <li>Sections with translucent voxels are meshed with their six
 *       same-level neighbors' border layers, so water spanning sections
 *       shows no inner walls; a rewritten section meshes its translucent
 *       neighbors again.</li>
 *   <li>Ambient occlusion as vanilla's smooth lighting, per fragment: the
 *       opaque voxels of each section (4 KB) go to a storage buffer by
 *       slot, with the slots of its 26 same-level neighbors; {@code lod.frag}
 *       reads the eight voxels around the one in front of the face, across
 *       section borders, so merged quads stay merged and no grid of lighter
 *       lines shows along section borders.</li>
 *   <li>Hand-off: drawn after the sky and before the terrain, with its own
 *       depth range; the depth buffer is cleared afterwards so vanilla
 *       terrain covers it, and fragments within the vanilla distance are
 *       discarded. Vanilla's terrain fog moves out to the LOD fog
 *       ({@link TerrainFog}, {@code FogRendererMixin} since 1.21.11), so near terrain does not fade into the
 *       sky just before the LODs start.</li>
 * </ul>
 */
public final class LodRenderer {    private static final LodRenderer INSTANCE = new LodRenderer();

    private final RememberedSizes remembered = new RememberedSizes();
    private final QuadBuffer quads = new QuadBuffer(remembered);
    private final ResidentSections resident = new ResidentSections(remembered);
    private final SectionOcclusion occlusion = new SectionOcclusion(resident);
    private final FaceTextures faceTextures = new FaceTextures();
    private final MaterialLooks colors = new MaterialLooks(faceTextures);
    private final BiomeTints tints = new BiomeTints();
    private final BiomeBlends blends = new BiomeBlends(resident, tints);
    /** The sections the last selection draws. */
    private final DrawnSections drawn = new DrawnSections(resident, colors);
    private final PreviewHandOver handOver = new PreviewHandOver(drawn);
    private final StaleSections stale = new StaleSections();
    private final SelectionTrigger reselect = new SelectionTrigger();
    /** The store's sections, its writes and what it holds, as the renderer reads them. */
    private final SectionSource source = new SectionSource();
    private final LookUploads looks = new LookUploads(resident, blends, stale, reselect, faceTextures, colors, tints);
    private final java.util.concurrent.ThreadPoolExecutor meshers = MeshRequests.newPool();
    final PreviewLayer previewLayer = new PreviewLayer(meshers);
    private final SectionMesher sectionMesher = new SectionMesher(source, previewLayer, colors, stale);
    private final ViewFrustum view = new ViewFrustum();
    private final RevealDisc disc = new RevealDisc(resident, drawn, stale, view);
    private final ViewFill fill = new ViewFill(disc);
    private final MeshRequests requests = new MeshRequests(sectionMesher, resident, stale, fill, meshers);
    final CompiledSections compiled = new CompiledSections(this::neverGivesWay);
    private final MeshSwaps swaps = new MeshSwaps(quads, stale, requests);
    private final MeshUploads uploads = new MeshUploads(quads, resident, occlusion, blends, drawn, handOver, stale, reselect,
            fill, requests, swaps);
    private final SectionRewrites rewrites = new SectionRewrites(source, previewLayer, resident, drawn, stale, reselect,
            requests, swaps);
    private final HoleDetector holes = new HoleDetector(reselect, drawn, resident, stale, requests, source, previewLayer);
    private final SelectionThread selectionThread = new SelectionThread(source, previewLayer, resident, view, compiled,
            reselect, disc);
    private final WantedMeshes wants = new WantedMeshes(resident, drawn, stale, view, compiled, source, requests, rewrites);
    private final FarCulling culling = new FarCulling(resident, colors, view);
    private final SectionSelection selection = new SectionSelection(source, resident, drawn, stale, reselect, selectionThread,
            disc, culling, wants, requests, uploads, fill);
    private final DrawCommands commands = new DrawCommands(resident, colors, view, compiled, handOver, culling);
    private final PackPrograms pack = new PackPrograms();
    private final LodFog fog = new LodFog(source, pack);
    private final GpuTimers timers = new GpuTimers();
    /**
     * The largest far / near ratio of the LODs' depth range (ADR-140): the
     * near plane moves out past 8 blocks only for draw distances past about
     * 4 million blocks.
     */
    private static final float DEPTH_RATIO = 1 << 20;
    private boolean evictBacklog;
    /** Time between two stat lines. */
    private static final long STATS_INTERVAL_NANOS = 10_000_000_000L;

    private boolean initialized;
    private boolean disabled;
    /** One pass, discards in the shaded shader (the depth pre-pass switched off). */
    private LodShader plain;
    /** Opaque depth pre-pass: only the hand-off and cutout discards. */
    private LodShader depthOnly;
    /** Shaded passes after the pre-pass, with early depth tests. */
    private LodShader earlyZ;
    /** Opaque depth pre-pass of sections that cannot discard: no discard, so early depth tests. */
    private LodShader depthSolid;
    /**
     * The plants' pass: holes cut before any shading, the tint once per vertex.
     * Its own program, so the other passes keep a shader without that code
     * (in theirs it cost the opaque pass 126 us).
     */
    private LodShader plants;
    /** The translucent LODs of this frame wait for the game's translucent stage (under a pack). */
    private boolean translucentPending;
    /** Their program, and whether they wait for the pack's deferred passes to have run (DH's water). */
    private LodShader translucentShader;
    private boolean translucentAfterDeferred;
    private Vec3 translucentCam;
    private long translucentOffset;
    private int translucentCount;
    /** The shared index buffer of {@link DrawCommands#INDEXED_QUADS} quads. */
    private GlBuffer quadIndices;
    private int vao;
    /** The LODs' depth range of this frame, set at {@link #beginLevel} (ADR-140). */
    private float depthNear = 8f;
    private float depthFar = 2f * RenderConfig.DEFAULT_DRAW_DISTANCE;

    private LodWorld world;
    /** On a server with Farfield, the streaming that fills {@link #world} (ADR-068); else null. */
    private StreamClient stream;
    private int streamGeneration;
    /** For the agent inbox (ADR-095): sections the last frame drew. */
    private int lastDrawn;
    private final Matrix4f viewProj = new Matrix4f();
    private final float[] matrix = new float[16];
    /** The LOD depth kept for other mods, once one asked (ADR-173). */
    private final LodDepthShare depthShare = new LodDepthShare();

    // Statistics for the periodic log line.
    private long frame;
    private long frameNanos;
    /** The longest LOD frame on the render thread, the longest time between two frames, since the last stat line. */
    private long maxFrameNanos;
    private long maxFrameGapNanos;
    private long previousFrameStart;
    /** Frames that came more than {@link #LONG_FRAME_NANOS} after the one before, since the last stat line. */
    private int longFrames;
    private static final long LONG_FRAME_NANOS = 50_000_000L;
    /** Each step's mean time a frame, in microseconds, since the last stat line (ADR-146). */
    private String stepMeans(long frames) {
        StringBuilder out = new StringBuilder("(");
        for (int i = 0; i < PHASES.length; i++) {
            out.append(i == 0 ? "" : ", ").append(PHASES[i]).append(' ').append(stepNanos[i] / 1000 / Math.max(1, frames));
        }
        return out.append(" us)").toString();
    }

    /** The steps of a frame, timed for {@link #worstFrame} (ADR-141). */
    private static final String[] PHASES = {"blends", "rewrites", "uploads", "colors", "compiled", "selection", "wanted",
            "commands", "eviction", "draw"};
    /** A constant, not {@code PHASES.length}: the instance is built before the array in the class's init. */
    private static final int TIMED_PHASES = 9;
    private final long[] phase = new long[TIMED_PHASES];
    /** Each step's time summed over the frames since the last stat line, for its mean (ADR-146). */
    private final long[] stepNanos = new long[TIMED_PHASES + 1];
    /** The steps of the longest LOD frame since the last stat line. */
    private String worstFrame = "";
    private long timedFrames;
    private long nextStats;

    private LodRenderer() {
    }

    /**
     * {@code /farfieldclient debug here}: follows the view from the camera to
     * the first stored opaque voxel or the preview's surface, and logs what
     * each level, the stream, the preview and the game know there, so a hole
     * can be reported by pointing at it. Returns the line for the chat.
     */
    public static String describeLook() {
        return LookProbe.report(Minecraft.getInstance(), INSTANCE.world, INSTANCE.stream, INSTANCE.source, INSTANCE);
    }

    String rendererState(long key) {
        Resident r = resident.get(key);
        String state = r == null ? "not meshed" : "meshed, " + r.quadCount + " quads";
        if (selection.draws(key)) {
            state += ", drawn";
        }
        if (requests.contains(key)) {
            state += ", meshing";
        }
        if (stale.contains(key)) {
            state += ", stale";
        }
        if (selection.wants(key)) {
            state += ", wanted";
        }
        return state;
    }

    /**
     * What the agent inbox reads (ADR-095), client thread.
     *
     * @param disabled      LOD rendering turned itself off (no OpenGL 4.6, a failed start)
     * @param drawing       a LOD world is attached and drawn
     * @param drawn         sections the last frame drew
     * @param wantedInView  sections in view the last selection wanted and had no mesh for
     * @param meshing       mesh jobs in flight
     * @param holesOpen     chunk columns near the camera with nothing drawn (ADR-077 detector)
     */
    public record Snapshot(boolean disabled, boolean drawing, int drawn, int resident, int wantedInView, int meshing, int holesOpen) {
    }

    public static Snapshot snapshot() {
        LodRenderer r = INSTANCE;
        return new Snapshot(r.disabled, drawsBeyondVanilla(), r.lastDrawn, r.resident.size(), r.selection.wantedInView(),
                r.requests.size(), r.holes.open());
    }

    /** Whether LODs are drawn beyond the vanilla terrain (a LOD world is attached and rendering is on). */
    public static boolean drawsBeyondVanilla() {
        LodRenderer r = INSTANCE;
        return r.world != null && r.initialized && !r.disabled && RenderSettings.enabled();
    }

    /**
     * Set by the fog mixin for every terrain frame (ADR-033, ADR-034).
     *
     * @param pushed          the terrain fog was moved out to the player's fog distance
     * @param followVanilla   the LODs take the game's fog as it is (thick fog kept, fluids, effects,
     *                        a mod's thick fog or one that follows the render distance, ADR-196)
     * @param thickDimension  the dimension has thick fog (the Nether)
     */
    public static void setFogState(boolean pushed, boolean followVanilla, boolean thickDimension) {
        INSTANCE.fog.set(pushed, followVanilla, thickDimension);
    }

    /**
     * Whether a boss bar's world fog is left out (ADR-179): while LODs are
     * drawn, so the dimension keeps the fog, the sky and the light it has
     * without the boss, and the LODs show. Asked by the boss overlay's mixin
     * each time the game asks for that fog.
     *
     * @param created the game's own answer: a boss bar in view creates world fog
     */
    public static boolean leavesOutBossFog(boolean created) {
        return INSTANCE.fog.leavesOutBossFog(created && drawsBeyondVanilla());
    }

    /**
     * How far the world lets a view reach, in blocks; the fog ends there too (ADR-191).
     */
    public static double fogReach() {
        return INSTANCE.source.reach();
    }

    /**
     * The least view depth of anything the game's own terrain does not
     * cover: the LODs show from one chunk inside the game's render distance
     * (its sections give way where the game draws), and a point that far
     * away lies, at a corner of the screen, at that distance times the
     * cosine of the view's half diagonal. The ratio's near plane (64 to 67
     * blocks at the largest draw distance) cut the LODs nearer than itself:
     * with a game view of 7 chunks or less they showed holes at the bottom
     * and sides of the screen, the inside of the terrain behind them
     * (2026-11-15, found at 4 chunks). At 12 chunks this is past the
     * ratio's plane, which then stands as before.
     */
    private static float coveredDepth(Matrix4f projection) {
        int renderDistance = Minecraft.getInstance().options.getEffectiveRenderDistance();
        double tanX = 1 / Math.abs(projection.m00());
        double tanY = 1 / Math.abs(projection.m11());
        double cos = 1 / Math.sqrt(1 + tanX * tanX + tanY * tanY);
        return (float) Math.max(8, (renderDistance - 1) * 16 * cos * 0.9);
    }

    /**
     * At the end of the level's frame, from the level renderer mixin: the
     * LODs' depth into the game's own for the mods that read it next (ADR-181).
     */
    public static void endOfLevel() {
        LodRenderer r = INSTANCE;
        if (!r.disabled) {
            r.depthShare.endOfLevel();
        }
    }

    /** Called from the level renderer mixin, after the sky, before the terrain. */
    /**
     * At the start of the level's frame: the shader pack's LOD state for it
     * (ADR-113), set even when no LOD draws.
     */
    public static void beginLevel(Matrix4f viewRotation, Matrix4f projection) {
        LodRenderer r = INSTANCE;
        r.translucentPending = false;
        r.depthShare.beginFrame();
        // The depth range follows the drawn extent (ADR-140): a fixed far plane at twice the maximum
        // (67 million blocks) against a near plane of 8 lost the packs' inverse projection in float,
        // and Photon drew black squares over the LODs at every distance.
        r.depthFar = (float) Math.max(1024, 2 * r.selection.drawnExtent());
        // The near plane at half the nearest drawn geometry (ADR-141): the LODs' depth is cleared before the
        // game's terrain draws, so nothing nearer needs it; seen from 2 million blocks up, a near plane of 64
        // left the preview's surfaces fighting over a few thousand blocks of depth (a grey cast over it).
        r.depthNear = (float) Math.max(Math.max(8, r.selection.drawnNearest() * 0.5),
                Math.min(r.depthFar / DEPTH_RATIO, coveredDepth(projection)));
        if (r.pack.link() != null && !r.disabled) {
            try {
                // The farthest LOD geometry, not the selection's radius: square sections cross it, and
                // packs put their LOD far plane there (Photon's combined_far = 16 * vxRenderDistance), so
                // geometry past it came out as fog.
                r.pack.link().frame(projection, viewRotation, r.depthNear, r.depthFar, (int) Math.ceil(r.selection.drawnExtent()));
            } catch (RuntimeException e) {
                r.pack.failed(e);
            }
        }
    }

    public static void render(Camera camera, Matrix4f viewRotation, Matrix4f projection) {
        FrameProbe.beforeLods(); // glitch watch (ADR-099), off by default
        INSTANCE.renderFrame(camera, viewRotation, projection);
        FrameProbe.afterLods();
    }

    /** The camera's look direction this frame, copied (the game's is read-only since 1.21.5). */
    private final org.joml.Vector3f frameLook = new org.joml.Vector3f();

    /** The frame's camera and matrices, when the LODs draw later than the level's start (1.21.5 on). */
    private static Camera frameCamera;
    private static final Matrix4f FRAME_VIEW = new Matrix4f();
    private static final Matrix4f FRAME_PROJECTION = new Matrix4f();

    public static void setFrame(Camera camera, Matrix4f viewRotation, Matrix4f projection) {
        frameCamera = camera;
        FRAME_VIEW.set(viewRotation);
        FRAME_PROJECTION.set(projection);
    }

    /** {@link #render} with the frame {@link #setFrame} gave. */
    public static void renderFrame() {
        if (frameCamera != null) {
            render(frameCamera, FRAME_VIEW, FRAME_PROJECTION);
        }
    }

    /**
     * Whether the LODs draw where the game draws too: over its terrain under a level lock, under it
     * with a pack's DH contract (ADR-119).
     */
    private boolean neverGivesWay() {
        return selectionThread.locked() || pack.followsDh();
    }

    /** From {@code RenderSectionMixin}: a Sodium section of this chunk column may have changed its built state. */
    public static void sodiumSectionChanged(int chunkX, int chunkZ) {
        CompiledSections.sodiumSectionChanged(chunkX, chunkZ);
    }

    /** Called when the game's terrain renderer reloads ({@code allChanged}) or changes level. */
    public static void terrainReloaded() {
        CompiledSections.terrainReloaded();
    }

    /**
     * Forces a shader pack's LOD contract ({@link PackPrograms#force}).
     *
     * @return the reply line
     */
    public static String forcePackContract(int contract) {
        return INSTANCE.pack.force(contract);
    }

    private boolean init() {
        if (initialized) {
            return !disabled;
        }
        initialized = true;
        // Beside another LOD mod (ADR-167): off, said once in the log and to the player.
        if (io.lakio.farfield.compat.RivalLodMods.any()) {
            disabled = true;
            String names = io.lakio.farfield.compat.RivalLodMods.names();
            Farfield.LOG.warn("LOD rendering disabled: {} is installed, and two LOD mods draw over each other"
                    + " (use one at a time)", names);
            Minecraft mc = Minecraft.getInstance();
            if (mc.gui != null) {
                io.lakio.farfield.compat.McClient.clientMessage(mc, net.minecraft.network.chat.Component.translatable(
                        "farfield.rival_lod_mod", String.join(", ", io.lakio.farfield.compat.RivalLodMods.present()))
                        .withStyle(net.minecraft.ChatFormatting.YELLOW));
            }
            return false;
        }
        // Since 26.3 the game may draw through Vulkan (the player's choice): the renderer is OpenGL's (ADR-171).
        String backend = GlCompat.backendName();
        if (backend != null) {
            disabled = true;
            Farfield.LOG.warn("LOD rendering disabled: the game draws through {}, and the LOD renderer through OpenGL"
                    + " (set the graphics API to OpenGL)", backend);
            return false;
        }
        GLCapabilities caps = GL.getCapabilities();
        // The functions it calls, not the context's version (ADR-166): NeoForge's early window makes a
        // 3.3 context since FML 10, and drivers give its 4.x functions through their extensions.
        String missing = GlFeatures.missing(caps);
        if (missing != null) {
            disabled = true;
            Farfield.LOG.warn("LOD rendering disabled: the OpenGL context ({}) lacks {}", glGetString(GL_VERSION),
                    missing);
            return false;
        }
        if (!caps.OpenGL46) {
            Farfield.LOG.info("LOD rendering on an OpenGL {} context, its 4.x functions from the driver's extensions{}",
                    glGetString(GL_VERSION), GlFeatures.indirectCountFromExtension()
                            ? " (draw counts from ARB_indirect_parameters)" : "");
        }
        try {
            plain = new LodShader("");
            depthOnly = new LodShader("#define DEPTH_ONLY\n");
            earlyZ = new LodShader("#define EARLY_Z\n");
            depthSolid = new LodShader("#define DEPTH_ONLY\n#define SOLID\n");
            plants = new LodShader("#define PLANTS\n");
        } catch (RuntimeException e) {
            disabled = true;
            Farfield.LOG.error("LOD rendering disabled: shader setup failed", e);
            return false;
        }
        compiled.create();
        pack.create();
        timers.create();
        remembered.read();
        quads.create();
        // The per-slot buffers at the slots the last session used (ADR-144): each doubling is a copy.
        long slots = remembered.slots();
        resident.create(slots);
        looks.create();
        occlusion.create(slots);
        blends.create(slots);
        handOver.create();
        commands.create();
        culling.create();
        vao = glCreateVertexArrays();
        int[] indices = new int[DrawCommands.INDEXED_QUADS * 6];
        for (int q = 0; q < DrawCommands.INDEXED_QUADS; q++) {
            // Corners: 0 (0, 0), 1 (1, 0), 2 (0, 1), 3 (1, 1) along the face's (U, V).
            int v = q * 4;
            int i = q * 6;
            indices[i] = v;
            indices[i + 1] = v + 1;
            indices[i + 2] = v + 3;
            indices[i + 3] = v;
            indices[i + 4] = v + 3;
            indices[i + 5] = v + 2;
        }
        quadIndices = new GlBuffer((long) indices.length * 4);
        quadIndices.upload(0, indices);
        glVertexArrayElementBuffer(vao, quadIndices.id());
        Farfield.LOG.info("LOD renderer ready on {}, OpenGL {} ({} MB of quads to start, {} meshes in flight at most)",
                glGetString(GL_RENDERER), glGetString(GL_VERSION), quads.capacity() * 8 >> 20, MeshRequests.MAX_IN_FLIGHT);
        return true;
    }

    private void renderFrame(Camera camera, Matrix4f viewRotation, Matrix4f projection) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !RenderSettings.enabled() || !init()) {
            return;
        }
        LodWorld current = LodWorldProvider.current(mc, level);
        if (current != world) {
            switchWorld(current);
        }
        if (world == null) {
            return;
        }
        stream = io.lakio.farfield.client.StreamSessions.of(world);
        selectionThread.followLevelLock();
        if (stream != null && stream.generation() != streamGeneration) {
            streamGeneration = stream.generation(); // region indexes arrived: more sections exist
            reselect.ask();
        }
        long frameStart = System.nanoTime();
        RenderSettings.resize(meshers, RenderSettings.effectiveThreads(RenderSettings.meshThreads()), "LOD mesher");
        frame++;
        timers.read();
        int uploadedBefore = uploads.meshesUploaded;
        long growBefore = GlBuffer.growNanos;
        quads.takeSendNanos();
        uploads.beginFrame();
        selection.beginFrame();
        blends.update();
        phase[0] = System.nanoTime();
        rewrites.apply(camera.getPosition(), stream);
        phase[1] = System.nanoTime();
        uploads.uploadMeshes();
        quads.endFrame();
        phase[2] = System.nanoTime();
        looks.update(mc, level, world, frameStart);
        phase[3] = System.nanoTime();
        compiled.update(mc, level, camera, frame);
        phase[4] = System.nanoTime();

        Vec3 cam = camera.getPosition();
        fill.camera(cam, frameStart);
        org.joml.Vector3f look = frameLook.set(camera.getLookVector());
        selectionThread.updateDetail(mc, projection);
        if (stale.restOver()) {
            reselect.ask(); // a resting real section may be asked now (ADR-156)
        }
        selection.follow(source.reach(fog.selectionDistance()));
        rewrites.followPreviewSettings();
        view.update(viewRotation, projection, fog.selectionDistance(), selection.drawnExtent());
        if (stream != null) {
            stream.askRegions(); // the regions the selection's thread wanted an index of (ADR-147)
        }
        selection.update(level, cam, look, frameStart, world, stream);
        phase[5] = System.nanoTime();
        wants.request(world, stream);
        holes.update(frameStart, mc.options.getEffectiveRenderDistance(), world, stream);
        handOver.update(cam, frameStart);
        holes.watchColumns(mc.options.getEffectiveRenderDistance());
        fill.log(frameStart, false);
        phase[6] = System.nanoTime();
        int count = commands.build(cam, mc.options.getEffectiveRenderDistance());
        phase[7] = System.nanoTime();
        if (frame % 60 == 0 || evictBacklog) {
            evictBacklog = uploads.evictUnused(frameStart);
            if (frame % 60 == 0) {
                quads.shrink(frameStart, resident, swaps::hasStagedQuads);
            }
        }
        phase[8] = System.nanoTime();
        lastDrawn = count;
        occlusion.flushNeighborWrites();
        if (count > 0) {
            culling.cull(cam);
            draw(cam, viewRotation, projection, mc);
        }
        long took = System.nanoTime() - frameStart;
        frameNanos += took;
        long stepStart = frameStart;
        for (int i = 0; i < PHASES.length; i++) {
            long end = i < phase.length ? phase[i] : frameStart + took;
            stepNanos[i] += end - stepStart;
            stepStart = end;
        }
        if (took > maxFrameNanos) {
            // The steps of the longest frame (ADR-141): what a stutter spent its time on.
            long before = frameStart;
            StringBuilder steps = new StringBuilder();
            for (int i = 0; i < PHASES.length; i++) {
                long end = i < phase.length ? phase[i] : frameStart + took;
                steps.append(i == 0 ? "" : ", ").append(PHASES[i]).append(' ').append((end - before) / 1000);
                before = end;
            }
            worstFrame = steps.append(" us; ").append(uploads.meshesUploaded - uploadedBefore).append(" meshes uploaded")
                    .append(", buffers grown ").append((GlBuffer.growNanos - growBefore) / 1000).append(" us, quads sent ")
                    .append(quads.takeSendNanos() / 1000).append(" us, blends ").append(uploads.uploadBlendNanos / 1000).append(" us")
                    .append(selection.frameTimes()).toString();
        }
        maxFrameNanos = Math.max(maxFrameNanos, took);
        // The whole frame, the game's own work included: the stutters a mean hides (ADR-141).
        if (previousFrameStart != 0) {
            maxFrameGapNanos = Math.max(maxFrameGapNanos, frameStart - previousFrameStart);
            if (frameStart - previousFrameStart > LONG_FRAME_NANOS) {
                longFrames++;
            }
        }
        previousFrameStart = frameStart;
        timedFrames++;
        if (frameStart > nextStats) {
            logStats(count);
        }
    }

    private void logStats(int count) {
        nextStats = System.nanoTime() + STATS_INTERVAL_NANOS;
        requests.logStats(source.takeCounts());
        long[] ringCounts = quads.takeRingCounts();
        long[] handOvers = handOver.takeCounts();
        long orderedLater = wants.takeOrderedLater();
        long selectNanosMax = selectionThread.takeLongestNanos();
        long[] swapCounts = swaps.takeCounts();
        if (RenderSettings.performanceLogs()) {
            Farfield.LOG.info("LOD renderer: {} sections drawn, {} resident, {} MB of {} MB quads used, {} meshing,"
                            + " {} meshes uploaded and {} freed, {} selections since last line; per frame {} us on the"
                            + " render thread and {} us on the GPU (depth pre-pass {}, opaque {}, plants {}, translucent {}),"
                            + " {} of {} quads sent (face directions), {} of them plants, {} sections may discard, {} left"
                            + " to the game, over {}"
                            + " frames; detail {}; at most {} coarse fallbacks, {} finer fallbacks and {} outdated"
                            + " sections drawn per selection; the longest LOD frame {} us ({}), the longest frame {} ms, {}"
                            + " frames over 50 ms; the longest preview selection {} ms on its thread; steps per frame {};"
                            + " {} sections culled on the GPU, {} on the CPU {}; {} quads in the GPU's sections before"
                            + " its tests; {} orders put a section the game draws last; {} MB of quads through the upload ring,"
                            + " {} meshes sent directly",
                    count, resident.size(),
                    quads.used() * 8 >> 20, quads.capacity() * 8 >> 20, requests.size(), uploads.meshesUploaded, uploads.meshesEvicted,
                    selection.selections, frameNanos / 1000 / Math.max(1, timedFrames),
                    timers.totalMicros(),
                    RenderSettings.depthPrepass() ? timers.passMicros(0) + " us" : "off",
                    timers.passMicros(1),
                    RenderSettings.drawPlants() ? timers.passMicros(2) : "off",
                    timers.passMicros(3),
                    commands.quadsSubmitted / Math.max(1, timedFrames), commands.quadsInView / Math.max(1, timedFrames),
                    commands.plantQuadsSubmitted / Math.max(1, timedFrames),
                    commands.discardSections / Math.max(1, timedFrames), commands.leftToGame / Math.max(1, timedFrames), timedFrames,
                    String.format("%.1f", selectionThread.detail()), selection.maxFallbacks, selection.maxFinerFallbacks, selection.maxOutdatedDrawn,
                    maxFrameNanos / 1000, worstFrame, maxFrameGapNanos / 1_000_000, longFrames,
                    selectNanosMax / 1_000_000, stepMeans(timedFrames), culling.candidates(), culling.cpuList().size(), culling.cpuReasons(),
                    commands.gpuQuadsCandidate / Math.max(1, timedFrames), orderedLater, ringCounts[0] >> 20, ringCounts[1]);
        }
        holes.logStats(swapCounts, handOvers);
        selection.logFallbacks();
        selection.resetCounts();
        commands.resetCounts();
        frameNanos = 0;
        maxFrameNanos = 0;
        java.util.Arrays.fill(stepNanos, 0);
        maxFrameGapNanos = 0;
        longFrames = 0;
        timedFrames = 0;
        timers.reset();
        uploads.meshesUploaded = 0;
        uploads.meshesEvicted = 0;
    }

    private void switchWorld(LodWorld next) {
        if (world != null) {
            world.removeListener(source.listener);
        }
        requests.clear();
        for (Resident r : resident.values()) {
            if (r.quadCount > 0) {
                quads.release(r.start, r.quadCount);
            }
        }
        resident.clear();
        blends.clear();
        rewrites.clear();
        swaps.clear();
        stale.clear();
        source.attach(next == null ? null : Minecraft.getInstance().level);
        selection.clear();
        wants.clear();
        fill.forgetCamera(); // the first frame of a world is a join, not a teleport
        occlusion.clear();
        looks.reset();
        culling.clear();
        drawn.clear();
        uploads.selectionApplied(0);
        reselect.ask();
        world = next;
        selectionThread.clear();
        previewLayer.attach(next);
        if (world != null) {
            world.addListener(source.listener);
            Farfield.LOG.info("LOD renderer attached to a LOD store");
            wants.logRatio();
            fill.start(System.nanoTime(), "joining");
        }
    }

    /**
     * Vanilla's lightmap texture (updated by the game renderer before the
     * level renders): binding it as the light layer stores its id in shader
     * texture slot 2, as the terrain shaders expect.
     */
    private static int lightmap(Minecraft mc) {
        return GlCompat.lightmapTexture(mc);
    }

    /** Binds a program variant and sets its uniforms for this frame ({@link #viewProj} set). */
    /** The ambient occlusion state last logged: -1 none yet, 0 off, 1 on. */
    private int loggedOcclusion = -1;

    private void use(LodShader s, Vec3 cam, Minecraft mc, boolean translucent) {
        int blockX = (int) Math.floor(cam.x);
        int blockY = (int) Math.floor(cam.y);
        int blockZ = (int) Math.floor(cam.z);
        GlStateManager._glUseProgram(s.program.id());
        if (s.pack) {
            pack.link().bind(s.program.id());
        }
        glUniformMatrix4fv(s.viewProj, false, viewProj.get(matrix));
        glUniform3i(s.cameraBlock, blockX, blockY, blockZ);
        glUniform3f(s.cameraFrac, (float) (cam.x - blockX), (float) (cam.y - blockY), (float) (cam.z - blockZ));
        glUniform2f(s.depthRange, depthNear, depthFar);
        glUniform1i(s.renderDistance, mc.options.getEffectiveRenderDistance());
        compiled.use(s, selectionThread.locked());
        handOver.use(s);
        glUniform1i(s.lightmap, LodShader.LIGHTMAP_UNIT);
        fog.use(s);
        s.setWater(translucent, mc.level, world);
        glUniform1i(s.debugLevels, RenderSettings.debugLevels() ? 1 : 0);
        // Vanilla's Smooth Lighting option, as the game's terrain (ADR-116); the debug switch on top.
        boolean smoothLighting = mc.options.ambientOcclusion().get();
        int occlusion = smoothLighting && RenderSettings.ambientOcclusion() ? 1 : 0;
        if (occlusion != loggedOcclusion) {
            loggedOcclusion = occlusion;
            Farfield.LOG.info("LOD ambient occlusion {} (Smooth Lighting {}, debug switch {})",
                    occlusion == 1 ? "on" : "off", smoothLighting ? "on" : "off",
                    RenderSettings.ambientOcclusion() ? "on" : "off");
        }
        glUniform1i(s.ambientOcclusion, occlusion);
        looks.use(s);
        glUniform1i(s.gameDepth, LodShader.GAME_DEPTH_UNIT);
    }

    /**
     * Called from the level renderer mixin at the game's translucent stage:
     * under a shader pack, the translucent LODs this frame's draw left.
     */
    public static void renderTranslucent(boolean beforeDeferred) {
        LodRenderer r = INSTANCE;
        // DH's water draws after the pack's deferred passes, as Iris draws Distant Horizons' (ADR-119).
        if (r.translucentPending && !(beforeDeferred && r.translucentAfterDeferred)) {
            r.translucentPending = false;
            if (r.translucentStage != (beforeDeferred ? 1 : 2)) {
                r.translucentStage = beforeDeferred ? 1 : 2;
                Farfield.LOG.info("Shader pack LODs: translucent LODs drawn {}", beforeDeferred
                        ? "before the pack's deferred passes" : r.translucentAfterDeferred
                        ? "at the game's translucent stage, after the pack's deferred passes (DH contract)"
                        : "at the game's translucent stage (Iris's hook missing)");
            }
            try {
                r.drawPackTranslucent(Minecraft.getInstance());
            } catch (RuntimeException e) {
                r.pack.failed(e);
            }
        }
    }

    /** Where the translucent LODs last drew under a pack: 0 not yet, 1 before deferred, 2 the fallback. */
    private int translucentStage;

    private void drawPackTranslucent(Minecraft mc) {
        if (!pack.link().beginTranslucent()) {
            return;
        }
        int previousUnit = GlCompat.activeTexture();
        GlStateManager._activeTexture(GL_TEXTURE0 + LodShader.ATLAS_UNIT);
        GlStateManager._bindTexture(looks.atlas());
        GlStateManager._activeTexture(GL_TEXTURE0 + LodShader.LIGHTMAP_UNIT);
        GlStateManager._bindTexture(lightmap(mc));
        GlStateManager._activeTexture(previousUnit);
        org.lwjgl.opengl.GL45C.glBindTextureUnit(LodShader.GAME_DEPTH_UNIT, pack.link().gameDepthTexture());
        boolean dh = translucentShader == pack.dhTranslucent;

        GlStateManager._glBindVertexArray(vao);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, quads.id());
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 1, resident.recordsBufferId());
        looks.bind();
        occlusion.bind();
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 5, compiled.bufferId());
        blends.bind();
        handOver.bind();
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 9, pack.idsBufferId());
        glBindBuffer(GL_DRAW_INDIRECT_BUFFER, commands.bufferId());
        GlStateManager._enableDepthTest();
        GlStateManager._depthFunc(GL_LEQUAL);
        // The pack reads the nearest LOD surface, translucent ones included.
        GlStateManager._depthMask(true);
        if (dh) {
            GlStateManager._disableCull(); // as Iris draws DH's water
        } else {
            GlStateManager._enableCull();
        }
        GlStateManager._colorMask(true, true, true, true);
        boolean timed = timers.beginPackTranslucent();
        use(translucentShader, translucentCam, mc, true);
        glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, translucentOffset, translucentCount, 0);
        if (dh) {
            GlStateManager._enableCull();
        }
        timers.endPackTranslucent(timed);

        glBindBuffer(GL_DRAW_INDIRECT_BUFFER, 0);
        GlStateManager._glBindVertexArray(0);
        GlCompat.endRawDraw();
        GlStateManager._glUseProgram(0);
        org.lwjgl.opengl.GL45C.glBindTextureUnit(LodShader.GAME_DEPTH_UNIT, 0);
        pack.link().endTranslucent();
    }

    private void draw(Vec3 cam, Matrix4f viewRotation, Matrix4f projection, Minecraft mc) {
        int solidDraws = commands.count(DrawCommands.SOLID);
        int discardDraws = commands.count(DrawCommands.DISCARD);
        int translucentDraws = commands.count(DrawCommands.TRANSLUCENT);
        int plantDraws = commands.count(DrawCommands.PLANTS);
        commands.upload();

        viewProj.set(projection).mul(viewRotation);

        // Under a shader pack, its own target and program code, or nothing (ADR-113).
        int packMode;
        try {
            packMode = pack.link() == null ? ShaderPackLink.VANILLA : pack.link().begin();
        } catch (RuntimeException e) {
            pack.failed(e);
            return;
        }
        if (packMode == ShaderPackLink.NONE) {
            return;
        }
        boolean packed = packMode == ShaderPackLink.VOXY;
        boolean dh = packMode == ShaderPackLink.DH;
        if (packed && !pack.packShaders() || dh && !pack.dhShaders()) {
            pack.link().end();
            return;
        }
        if (packed || dh) {
            pack.updateIds(world);
        }

        boolean timed = timers.begin();

        int previousUnit = GlCompat.activeTexture();
        GlStateManager._activeTexture(GL_TEXTURE0 + LodShader.ATLAS_UNIT);
        GlStateManager._bindTexture(looks.atlas());
        GlStateManager._activeTexture(GL_TEXTURE0 + LodShader.LIGHTMAP_UNIT);
        GlStateManager._bindTexture(lightmap(mc));
        GlStateManager._activeTexture(previousUnit);

        GlStateManager._glBindVertexArray(vao);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, quads.id());
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 1, resident.recordsBufferId());
        looks.bind();
        occlusion.bind();
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 5, compiled.bufferId());
        blends.bind();
        handOver.bind();
        if (packed || dh) {
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 9, pack.idsBufferId());
        }
        glBindBuffer(GL_DRAW_INDIRECT_BUFFER, commands.bufferId());
        // The LODs' own depth convention, whatever the game's (26.2 reverses it, ADR-171); a pack
        // gives them a depth target of their own.
        GlCompat.beginLodDepth(!packed && !dh);
        GlStateManager._enableDepthTest();
        GlStateManager._depthFunc(GL_LEQUAL);
        GlStateManager._depthMask(true);
        GlStateManager._disableBlend();
        GlStateManager._enableCull(); // lod.vert winds every face counter-clockwise from outside

        // Depth pre-pass: the shaded passes then run the full fragment shader
        // (ambient occlusion, biome blending, textures) once per pixel instead
        // of once per overlapping face; its discards would otherwise switch
        // off the early depth test. Sections that cannot discard go first,
        // with a shader without discard, so the pre-pass keeps early tests
        // for them and the others mostly land behind depth already written.
        // Under DH's contract the pack's own vertex shader places the faces: a
        // pre-pass of ours would not match its depth to the bit (GL_EQUAL).
        boolean prepass = RenderSettings.depthPrepass() && !dh;
        LodShader shaded = dh ? pack.dhOpaque : packed ? (prepass ? pack.shaded : pack.plain) : (prepass ? earlyZ : plain);
        int opaqueDraws = solidDraws + discardDraws;
        boolean culled = culling.active();
        if (prepass && (opaqueDraws > 0 || culled)) {
            GlStateManager._colorMask(false, false, false, false);
            if (solidDraws > 0 || culled) {
                use(packed && pack.depthSolid != null ? pack.depthSolid : depthSolid, cam, mc, false);
                if (solidDraws > 0) {
                    glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, 0, solidDraws, 0);
                }
                culling.draw(0, commands.bufferId());
            }
            if (discardDraws > 0 || culled) {
                use(packed && pack.depthOnly != null ? pack.depthOnly : depthOnly, cam, mc, false);
                if (discardDraws > 0) {
                    glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, commands.offset(DrawCommands.DISCARD),
                            discardDraws, 0);
                }
                culling.draw(1, commands.bufferId());
            }
            GlStateManager._colorMask(true, true, true, true);
        }
        timers.stamp(timed, 1);
        if (opaqueDraws > 0 || culled) {
            use(shaded, cam, mc, false);
            if (prepass) {
                GlStateManager._depthFunc(GL_EQUAL);
                GlStateManager._depthMask(false);
            }
            if (opaqueDraws > 0) {
                glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, 0, opaqueDraws, 0);
            }
            culling.draw(0, commands.bufferId());
            culling.draw(1, commands.bufferId());
            GlStateManager._depthFunc(GL_LEQUAL);
            GlStateManager._depthMask(true);
        }
        timers.stamp(timed, 2);
        // Under DH's contract plants are left out: without their texture to cut, each would be a solid rectangle.
        if ((plantDraws > 0 || culled && RenderSettings.drawPlants()) && !dh) {
            // Plants: once, depth-tested against the opaque faces and writing their own,
            // holes cut out; the pre-pass would draw their thin quads twice.
            use(packed ? pack.plants : plants, cam, mc, false);
            if (plantDraws > 0) {
                glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, commands.offset(DrawCommands.PLANTS), plantDraws, 0);
            }
            culling.draw(2, commands.bufferId());
        }
        timers.stamp(timed, 3);
        // Under a shader pack, translucent LODs wait for voxy_translucent (C.1b).
        if (translucentDraws > 0 && RenderSettings.drawTranslucent() && !packed && !dh) {
            use(shaded, cam, mc, true);
            GlStateManager._enableBlend();
            GlStateManager._blendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager._depthMask(false);
            glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, commands.offset(DrawCommands.TRANSLUCENT), translucentDraws, 0);
            GlStateManager._depthMask(true);
            GlStateManager._blendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager._disableBlend();
        }

        timers.end(timed);
        glBindBuffer(GL_DRAW_INDIRECT_BUFFER, 0);
        GlStateManager._glBindVertexArray(0);
        GlCompat.endLodDepth();
        GlCompat.endRawDraw();
        GlStateManager._glUseProgram(0);
        if (packed || dh) {
            // The LODs drew into their own depth texture: the game's depth is untouched.
            pack.link().end();
            // Translucent LODs at the game's translucent stage: Voxy's before the pack's deferred passes, DH's after.
            translucentShader = dh ? pack.dhTranslucent : pack.translucent;
            translucentAfterDeferred = dh;
            translucentPending = translucentDraws > 0 && RenderSettings.drawTranslucent() && translucentShader != null;
            translucentCam = cam;
            translucentOffset = commands.offset(DrawCommands.TRANSLUCENT);
            translucentCount = translucentDraws;
            return;
        }
        // The LODs' depth for the mods that asked (clouds, sky), before it goes (ADR-173).
        depthShare.capture(projection, viewRotation, depthNear, depthFar, selection.geometryExtent());
        // Vanilla terrain draws next with its own depth range: start it clean.
        GlCompat.clearMainDepth();
    }
}
