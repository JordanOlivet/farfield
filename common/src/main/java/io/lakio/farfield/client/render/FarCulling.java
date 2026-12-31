package io.lakio.farfield.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.lod.RenderSettings;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import static org.lwjgl.opengl.GL46C.*;

/**
 * GPU culling of the far sections (ADR-146): a compute pass does the
 * command loop's frustum and face tests and writes their draw commands. Per
 * selection, which sections go to it and which stay on the CPU loop; per
 * frame, three command lists (solid, cutout, plants) and their counts. Each
 * slot's groups and flags are written with its mesh ({@link ResidentSections}).
 * Render thread.
 */
final class FarCulling {

    private final ResidentSections resident;
    private final MaterialLooks colors;
    private final ViewFrustum view;
    /**
     * GPU culling of the far sections (ADR-146): a compute pass does the
     * command loop's frustum and face tests and writes their draw commands.
     * Per slot, its groups and flags ({@link ResidentSections}, written with
     * the mesh); per selection, the slots to cull; per frame, three command
     * lists (solid, cutout, plants) and their counts.
     */
    private GlProgram cullProgram;
    private int cullCountU;
    private int cullMaxU;
    private int cullPlanesU;
    private int cullCameraBlockU;
    private int cullCameraFracU;
    private int cullPlantsU;
    private GlBuffer cullCandidates;
    private GlBuffer gpuCommands;
    private GlBuffer gpuCounts;
    /** The slots the last selection gave the GPU, and the most commands a list of theirs may hold. */
    private int gpuCandidates;
    private int gpuMaxCommands;
    private IntArrayList gpuSlots = new IntArrayList();
    /** The selection's sections the CPU loop still draws: near the game's terrain, or not eligible. */
    private LongArrayList cpuList = new LongArrayList();
    /** GPU-culled sections with translucent faces: those stay sorted on the CPU, far to near. */
    private LongArrayList gpuTranslucent = new LongArrayList();
    /** The same lists of the selection being applied (ADR-148), swapped in when it is whole. */
    private IntArrayList nextGpuSlots = new IntArrayList();
    private LongArrayList nextCpuList = new LongArrayList();
    private LongArrayList nextGpuTranslucent = new LongArrayList();
    /** The quads of the GPU's sections at the last selection, and of the one being applied (stat line). */
    private long gpuQuads;
    private long nextGpuQuads;
    private final org.joml.Vector4f plane = new org.joml.Vector4f();
    private final float[] planes = new float[24];
    /**
     * The selection's split between the GPU culling and the CPU loop
     * (ADR-146): a section goes to the GPU when its mesh shows and it lies
     * wholly outside the game's render distance and a margin of 4 chunks:
     * there it never gives way to the game's terrain, so its only cutout is
     * its own; the hand-over and the cutouts near the game's terrain stay on
     * the CPU. A section without quads, or not resident yet, is in neither
     * list: a mesh that comes asks for another selection.
     */
    private boolean splitGpu;
    /** Why sections stayed on the CPU at the last selection: off, no mesh (dropped), unused, looks, near the game. */
    private final int[] cpuWhy = new int[5];
    private final int[] nextWhy = new int[5];
    private double nearX0;
    private double nearX1;
    private double nearZ0;
    private double nearZ1;

    FarCulling(ResidentSections resident, MaterialLooks colors, ViewFrustum view) {
        this.resident = resident;
        this.colors = colors;
        this.view = view;
    }

    void create() {
        // Not cleared: the culling pass reads its candidates below its count, uploaded first, and the draws
        // read the commands it wrote below its counts. A cleared growth took 5.3 ms in one frame.
        cullCandidates = new GlBuffer(4096L * 4, false);
        gpuCommands = new GlBuffer(3L * 4096 * DrawCommands.COMMAND_BYTES, false);
        gpuCounts = new GlBuffer(16);
        if (!Boolean.getBoolean("farfield.cpuCulling")) {
            try {
                cullProgram = GlProgram.compute("lod_cull.comp");
                cullCountU = cullProgram.uniform("u_count");
                cullMaxU = cullProgram.uniform("u_maxCommands");
                cullPlanesU = cullProgram.uniform("u_planes");
                cullCameraBlockU = cullProgram.uniform("u_cameraBlock");
                cullCameraFracU = cullProgram.uniform("u_cameraFrac");
                cullPlantsU = cullProgram.uniform("u_plants");
                Farfield.LOG.info("LOD far sections culled on the GPU");
            } catch (RuntimeException e) {
                cullProgram = null;
                Farfield.LOG.warn("LOD GPU culling unavailable, the CPU culls every section", e);
            }
        }
    }

    /** The sections the CPU loop draws. */
    LongArrayList cpuList() {
        return cpuList;
    }

    /** The GPU-culled sections with translucent faces. */
    LongArrayList translucentList() {
        return gpuTranslucent;
    }

    /** How many sections the GPU culls. */
    int candidates() {
        return gpuCandidates;
    }

    /** The quads of the sections the GPU culls. */
    long quads() {
        return gpuQuads;
    }

    /** Why sections stayed on the CPU at the last selection: off, no mesh (dropped), unused, looks, near the game. */
    String cpuReasons() {
        return java.util.Arrays.toString(cpuWhy);
    }

    /** Whether the GPU draws some sections this frame. */
    boolean active() {
        return gpuCandidates > 0 && cullProgram != null;
    }

    void clear() {
        gpuCandidates = 0;
        cpuList.clear();
        gpuTranslucent.clear();
        gpuSlots.clear();
    }

    void beginSplit(Vec3 cam, boolean locked) {
        java.util.Arrays.fill(nextWhy, 0);
        nextCpuList.clear();
        nextGpuSlots.clear();
        nextGpuTranslucent.clear();
        nextGpuQuads = 0;
        splitGpu = cullProgram != null && !locked;
        int reach = (Minecraft.getInstance().options.getEffectiveRenderDistance() + 4) * 16;
        nearX0 = cam.x - reach;
        nearX1 = cam.x + reach;
        nearZ0 = cam.z - reach;
        nearZ1 = cam.z + reach;
    }

    /** One drawn section to the GPU or the CPU list (see the class of rules above), {@code r} its resident or null. */
    void split(long key, Resident r, int size) {
        if (r == null || r.quadCount == 0) {
            nextWhy[1]++;
            return; // nothing to draw: a mesh that comes asks for another selection
        }
        if (!splitGpu || !r.looksReady(colors)) {
            nextWhy[!splitGpu ? 0 : 3]++;
            nextCpuList.add(key);
            return;
        }
        double x0 = LodKey.x(key) * (double) size;
        double z0 = LodKey.z(key) * (double) size;
        if (x0 < nearX1 && x0 + size > nearX0 && z0 < nearZ1 && z0 + size > nearZ0) {
            nextWhy[4]++;
            nextCpuList.add(key);
            return;
        }
        nextGpuSlots.add(r.slot);
        nextGpuQuads += r.quadCount;
        if (r.groups[Resident.PLANT_GROUP] > r.opaqueCount) {
            nextGpuTranslucent.add(key);
        }
    }

    /** The split is whole: its lists are drawn from now on. */
    void endSplit() {
        LongArrayList cpu = cpuList;
        cpuList = nextCpuList;
        nextCpuList = cpu;
        LongArrayList translucent = gpuTranslucent;
        gpuTranslucent = nextGpuTranslucent;
        nextGpuTranslucent = translucent;
        IntArrayList slots = gpuSlots;
        gpuSlots = nextGpuSlots;
        nextGpuSlots = slots;
        gpuQuads = nextGpuQuads;
        System.arraycopy(nextWhy, 0, cpuWhy, 0, cpuWhy.length);
        resident.recycleSlots(gpuSlots);
        uploadCandidates();
    }

    /** Uploads the GPU's slots of this selection and sizes its command lists. */
    private void uploadCandidates() {
        gpuCandidates = gpuSlots.size();
        if (gpuCandidates == 0) {
            return;
        }
        long bytes = (long) gpuCandidates * 4;
        if (bytes > cullCandidates.size()) {
            cullCandidates.grow(Math.max(bytes, cullCandidates.size() * 2), 0);
        }
        cullCandidates.upload(0, gpuSlots.toIntArray());
        // Seven commands at most per section and list: six runs of directions and the plants'.
        gpuMaxCommands = gpuCandidates * 8;
        long commandBytes = 3L * gpuMaxCommands * DrawCommands.COMMAND_BYTES;
        if (commandBytes > gpuCommands.size()) {
            gpuCommands.grow(Math.max(commandBytes, gpuCommands.size() * 2), 0);
        }
    }

    /**
     * The GPU culling pass of this frame (ADR-146): writes the far sections'
     * commands and their counts, read by the draws after a command barrier.
     */
    void cull(Vec3 cam) {
        if (gpuCandidates == 0 || cullProgram == null) {
            return;
        }
        for (int p = 0; p < 6; p++) {
            view.cullMatrix.frustumPlane(p, plane);
            if (p == Matrix4f.PLANE_NZ) {
                plane.set(0, 0, 0, 1); // no near plane: see inFrustum
            }
            planes[p * 4] = plane.x;
            planes[p * 4 + 1] = plane.y;
            planes[p * 4 + 2] = plane.z;
            planes[p * 4 + 3] = plane.w;
        }
        int blockX = (int) Math.floor(cam.x);
        int blockY = (int) Math.floor(cam.y);
        int blockZ = (int) Math.floor(cam.z);
        glClearNamedBufferData(gpuCounts.id(), GL_R32UI, GL_RED_INTEGER, GL_UNSIGNED_INT, (java.nio.ByteBuffer) null);
        GlStateManager._glUseProgram(cullProgram.id());
        glUniform1i(cullCountU, gpuCandidates);
        glUniform1i(cullMaxU, gpuMaxCommands);
        glUniform4fv(cullPlanesU, planes);
        glUniform3i(cullCameraBlockU, blockX, blockY, blockZ);
        glUniform3f(cullCameraFracU, (float) (cam.x - blockX), (float) (cam.y - blockY), (float) (cam.z - blockZ));
        glUniform1i(cullPlantsU, RenderSettings.drawPlants() ? 1 : 0);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, resident.groupsBufferId());
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 1, resident.recordsBufferId());
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 2, cullCandidates.id());
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 3, gpuCommands.id());
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 4, gpuCounts.id());
        glDispatchCompute((gpuCandidates + 63) / 64, 1, 1);
        glMemoryBarrier(GL_COMMAND_BARRIER_BIT | GL_SHADER_STORAGE_BARRIER_BIT);
        GlStateManager._glUseProgram(0);
    }

    /** Draws a GPU-culled list (0 solid, 1 cutout, 2 plants) with its count from the culling pass (ADR-146). */
    void draw(int list, int commandsId) {
        if (gpuCandidates == 0 || cullProgram == null) {
            return;
        }
        glBindBuffer(GL_DRAW_INDIRECT_BUFFER, gpuCommands.id());
        glBindBuffer(GL_PARAMETER_BUFFER, gpuCounts.id());
        GlFeatures.multiDrawElementsIndirectCount(GL_TRIANGLES, GL_UNSIGNED_INT,
                (long) list * gpuMaxCommands * DrawCommands.COMMAND_BYTES, (long) list * 4, gpuMaxCommands, 0);
        glBindBuffer(GL_PARAMETER_BUFFER, 0);
        glBindBuffer(GL_DRAW_INDIRECT_BUFFER, commandsId);
    }
}
