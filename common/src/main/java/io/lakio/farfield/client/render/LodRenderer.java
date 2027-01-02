package io.lakio.farfield.client.render;

import io.lakio.farfield.compat.GlCompat;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.client.LodWorldProvider;
import io.lakio.farfield.client.StreamClient;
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

import java.util.function.BooleanSupplier;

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
public final class LodRenderer {

    private static final LodRenderer INSTANCE = new LodRenderer();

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
            fill, requests, swaps, colors);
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
    private final LodPasses passes = new LodPasses(quads, resident, occlusion, looks, blends, handOver, compiled,
            selectionThread, selection, culling, commands, pack, fog, timers);
    private final FrameStats stats = new FrameStats(source, resident, quads, requests, swaps, uploads, handOver, holes,
            selectionThread, wants, selection, culling, commands, timers);

    private final BooleanSupplier stagedQuads = swaps::hasStagedQuads;

    private boolean initialized;
    private boolean disabled;
    private boolean evictBacklog;

    private LodWorld world;
    /** On a server with Farfield, the streaming that fills {@link #world} (ADR-068); else null. */
    private StreamClient stream;
    private int streamGeneration;
    /** For the agent inbox (ADR-095): sections the last frame drew. */
    private int lastDrawn;
    private long frame;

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
     * At the end of the level's frame, from the level renderer mixin: the
     * LODs' depth into the game's own for the mods that read it next (ADR-181).
     */
    public static void endOfLevel() {
        LodRenderer r = INSTANCE;
        if (!r.disabled) {
            r.passes.endOfLevel();
        }
    }

    /**
     * At the start of the level's frame, from the level renderer mixin: the
     * shader pack's LOD state for it (ADR-113), set even when no LOD draws.
     */
    public static void beginLevel(Matrix4f viewRotation, Matrix4f projection) {
        INSTANCE.passes.beginLevel(viewRotation, projection, !INSTANCE.disabled);
    }

    /**
     * Called from the level renderer mixin at the game's translucent stage:
     * under a shader pack, the translucent LODs this frame's draw left.
     */
    public static void renderTranslucent(boolean beforeDeferred) {
        INSTANCE.passes.renderTranslucent(beforeDeferred, INSTANCE.world);
    }

    /** Called from the level renderer mixin, after the sky, before the terrain. */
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
            passes.createPrograms();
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
        passes.createIndices();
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
        stats.beginFrame();
        quads.takeSendNanos();
        uploads.beginFrame();
        selection.beginFrame();
        blends.update();
        stats.endStep(0);
        rewrites.apply(camera.getPosition(), stream);
        stats.endStep(1);
        uploads.uploadMeshes();
        quads.endFrame();
        stats.endStep(2);
        looks.update(mc, level, world, frameStart);
        stats.endStep(3);
        compiled.update(mc, level, camera, frame);
        stats.endStep(4);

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
        stats.endStep(5);
        wants.request(world, stream);
        holes.update(frameStart, mc.options.getEffectiveRenderDistance(), world, stream);
        handOver.update(cam, frameStart);
        holes.watchColumns(mc.options.getEffectiveRenderDistance());
        fill.log(frameStart, false);
        stats.endStep(6);
        int count = commands.build(cam, mc.options.getEffectiveRenderDistance());
        stats.endStep(7);
        if (frame % 60 == 0 || evictBacklog) {
            evictBacklog = uploads.evictUnused(frameStart);
            if (frame % 60 == 0) {
                quads.shrink(frameStart, resident, stagedQuads);
            }
        }
        stats.endStep(8);
        lastDrawn = count;
        occlusion.flushNeighborWrites();
        if (count > 0) {
            culling.cull(cam);
            passes.draw(cam, viewRotation, projection, mc, world);
        }
        stats.endFrame(frameStart, count);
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
}
