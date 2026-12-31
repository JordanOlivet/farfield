package io.lakio.farfield.client.render;

import io.lakio.farfield.core.mesh.Quad;
import io.lakio.farfield.lod.RenderSettings;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.system.MemoryUtil;

import java.nio.IntBuffer;

/**
 * The frame's indirect draw commands: the sections the CPU culls, by list,
 * and every translucent section far to near. Off-heap lists and reused
 * arrays, so a steady frame allocates nothing. Render thread.
 */
final class DrawCommands {

    /** An indexed indirect command: count, instances, first index, base vertex, base instance (the slot). */
    private static final int COMMAND_INTS = 5;
    static final int COMMAND_BYTES = COMMAND_INTS * 4;
    /**
     * Quads the shared index buffer describes: 4 vertices and 6 indices
     * each, so the vertex shader runs 4 times per quad instead of 6 (the
     * GPU reuses the shared corners). A longer run of quads takes several
     * commands.
     */
    static final int INDEXED_QUADS = 1 << 17;
    /** Command lists: opaque quads of sections that cannot discard a fragment... */
    static final int SOLID = 0;
    /** ...opaque quads of sections that may (near the game's terrain, or faces with holes)... */
    static final int DISCARD = 1;
    /** ...translucent quads... */
    static final int TRANSLUCENT = 2;
    /**
     * ...and the plants' diagonals, drawn once after the opaque pass, outside
     * the depth pre-pass, with their holes cut out (ADR-059).
     */
    static final int PLANTS = 3;

    private final ResidentSections resident;
    private final MaterialLooks colors;
    private final ViewFrustum view;
    private final CompiledSections compiled;
    private final PreviewHandOver handOver;
    private final FarCulling culling;
    /** Draw commands per list ({@link #SOLID}, {@link #DISCARD}, {@link #TRANSLUCENT}, {@link #PLANTS}), in indirect buffer order. */
    private final IntBuffer[] commands = {MemoryUtil.memAllocInt(4 * 1024), MemoryUtil.memAllocInt(4 * 1024),
            MemoryUtil.memAllocInt(4 * 1024), MemoryUtil.memAllocInt(1024)};
    private final int[] draws = new int[4];
    /** The lists one after another, for the draws. */
    private GlBuffer indirect;
    /** Sections with translucent quads this frame: distance bits << 32 | draw list index << 6 | faces. */
    private final LongArrayList translucentOrder = new LongArrayList();
    /** Translucent sections of this frame, the translucent order's indexes point here. */
    private final LongArrayList frameTranslucent = new LongArrayList();
    // Summed over the frames since the last stat line.
    /** Quads of the drawn sections, and those of the directions that can face the camera (sent to the GPU). */
    long quadsInView;
    long quadsSubmitted;
    long plantQuadsSubmitted;
    /** Drawn sections in the pre-pass that may discard ({@link #DISCARD}). */
    long discardSections;
    /** Sections in view the game draws entirely, skipped ({@link CompiledSections#gameDrawsAll}). */
    long leftToGame;
    /** Per stat line, the GPU's sections' quads summed per frame, before the GPU's frustum test. */
    long gpuQuadsCandidate;

    DrawCommands(ResidentSections resident, MaterialLooks colors, ViewFrustum view, CompiledSections compiled,
                 PreviewHandOver handOver, FarCulling culling) {
        this.resident = resident;
        this.colors = colors;
        this.view = view;
        this.compiled = compiled;
        this.handOver = handOver;
        this.culling = culling;
    }

    void create() {
        indirect = new GlBuffer(1024L * COMMAND_BYTES);
    }

    int bufferId() {
        return indirect.id();
    }

    /** The commands of one list this frame. */
    int count(int list) {
        return draws[list];
    }

    /** Where a list's commands start in the buffer, in bytes. */
    long offset(int list) {
        long commandsBefore = 0;
        for (int l = 0; l < list; l++) {
            commandsBefore += draws[l];
        }
        return commandsBefore * COMMAND_BYTES;
    }

    /** Writes the commands of the frame; returns the sections it draws, those the GPU culls included. */
    int build(Vec3 cam, int renderDistance) {
        for (int l = 0; l < commands.length; l++) {
            commands[l].clear();
            draws[l] = 0;
        }
        int count = 0;
        translucentOrder.clear();
        frameTranslucent.clear();
        for (int i = 0, n = culling.cpuList().size(); i < n; i++) {
            long key = culling.cpuList().getLong(i);
            // The view first, from the key alone: most sections of the list lie outside it, and their
            // resident was looked up for nothing.
            int faces = view.visibleFaces(key, cam);
            if (faces == 0) {
                continue;
            }
            Resident r = resident.get(key);
            if (r == null || r.quadCount == 0) {
                continue;
            }
            if (!r.looksReady(colors)) {
                if (FrameProbe.enabled()) {
                    FrameProbe.note("looks" + DrawnSections.probeName(key));
                }
                continue; // a material without its look yet: drawn once all have one (ADR-062, ADR-078)
            }
            if (compiled.gameDrawsAll(key, cam, renderDistance)) {
                leftToGame++; // every fragment would give way to the game's terrain
                continue;
            }
            count++;
            quadsInView += r.quadCount;
            boolean discards = r.cutout || compiled.nearGame(key) || handOver.hides(key);
            discardSections += discards ? 1 : 0;
            addCommands(r, discards ? DISCARD : SOLID, faces);
            // Plants' diagonals face every way and always cut their holes: their own pass,
            // so a section with grass keeps its faces in the solid one (ADR-059).
            if (RenderSettings.drawPlants()) {
                plantQuadsSubmitted += r.groups[Resident.PLANT_GROUP + 1] - r.groups[Resident.PLANT_GROUP];
                addCommand(PLANTS, r.groups[Resident.PLANT_GROUP], r.groups[Resident.PLANT_GROUP + 1], r.slot);
            }
            if (r.groups[Resident.PLANT_GROUP] > r.opaqueCount) {
                translucentOrder.add((long) Float.floatToIntBits(ViewFrustum.centerDistanceSq(key, cam)) << 32
                        | (long) frameTranslucent.size() << 6 | faces);
                frameTranslucent.add(key);
            }
        }
        // The GPU-culled sections' translucent faces, sorted with the others (ADR-146).
        for (int i = 0, n = culling.translucentList().size(); i < n; i++) {
            long key = culling.translucentList().getLong(i);
            int faces = view.visibleFaces(key, cam);
            if (faces == 0) {
                continue;
            }
            Resident r = resident.get(key);
            if (r == null || r.quadCount == 0) {
                continue;
            }
            translucentOrder.add((long) Float.floatToIntBits(ViewFrustum.centerDistanceSq(key, cam)) << 32
                    | (long) frameTranslucent.size() << 6 | faces);
            frameTranslucent.add(key);
        }
        count += culling.candidates(); // culled on the GPU: counted before its frustum test
        gpuQuadsCandidate += culling.quads();
        // Translucent sections far to near, as vanilla: a ray through one section's ice
        // can reach a neighbor's water surface, which must be blended first (ADR-055).
        // Positive floats sort as their bits.
        java.util.Arrays.sort(translucentOrder.elements(), 0, translucentOrder.size());
        for (int i = translucentOrder.size() - 1; i >= 0; i--) {
            long e = translucentOrder.getLong(i);
            long key = frameTranslucent.getLong((int) (e & 0xFFFFFFFFL) >>> 6);
            // Within the section: side faces, then the horizontal ones facing the camera last (ADR-176).
            int[] order = io.lakio.farfield.core.mesh.TranslucentOrder.directions(ViewFrustum.cameraBelowMiddle(key, cam));
            addTranslucentCommands(resident.get(key), (int) e & 63, order);
        }
        return count;
    }

    /**
     * Writes the draw commands of a section into a list: its opaque groups
     * whose direction is in {@code faces}, adjacent groups in one command
     * (translucent ones: {@link #addTranslucentCommands}).
     */
    private void addCommands(Resident r, int list, int faces) {
        int runStart = r.groups[0];
        int runEnd = runStart;
        for (int d = 0; d < Quad.DIRECTIONS; d++) {
            int start = r.groups[d];
            int end = r.groups[d + 1];
            if ((faces & 1 << d) == 0 || start == end) {
                continue;
            }
            if (start != runEnd) {
                addCommand(list, runStart, runEnd, r.slot);
                runStart = start;
            }
            runEnd = end;
        }
        addCommand(list, runStart, runEnd, r.slot);
    }

    /**
     * The translucent groups of a section facing the camera ({@code faces}),
     * in {@code order}; ranges that follow each other in the buffer share a
     * command.
     */
    private void addTranslucentCommands(Resident r, int faces, int[] order) {
        int runStart = -1;
        int runEnd = -1;
        for (int d : order) {
            int start = r.groups[Quad.DIRECTIONS + d];
            int end = r.groups[Quad.DIRECTIONS + d + 1];
            if ((faces & 1 << d) == 0 || start == end) {
                continue;
            }
            if (start != runEnd) {
                if (runStart >= 0) {
                    addCommand(TRANSLUCENT, runStart, runEnd, r.slot);
                }
                runStart = start;
            }
            runEnd = end;
        }
        if (runStart >= 0) {
            addCommand(TRANSLUCENT, runStart, runEnd, r.slot);
        }
    }

    private void addCommand(int list, int start, int end, int slot) {
        if (end == start) {
            return;
        }
        while (end - start > INDEXED_QUADS) {
            addCommand(list, start, start + INDEXED_QUADS, slot);
            start += INDEXED_QUADS;
        }
        IntBuffer out = commands[list];
        if (out.remaining() < COMMAND_INTS) {
            out = MemoryUtil.memRealloc(out, out.capacity() * 2);
            commands[list] = out;
        }
        // gl_VertexID is the index plus the base vertex: the shader reads the quads from the group's start.
        out.put((end - start) * 6).put(1).put(0).put(start * 4).put(slot);
        quadsSubmitted += end - start;
        draws[list]++;
    }

    /** Sends the frame's commands to the buffer. */
    void upload() {
        long bytes = offset(PLANTS) + (long) draws[PLANTS] * COMMAND_BYTES;
        if (bytes > indirect.size()) {
            indirect.grow(Math.max(bytes, indirect.size() * 2), 0);
        }
        long offset = 0;
        for (IntBuffer list : commands) {
            list.flip();
            indirect.upload(offset, list);
            offset += (long) list.remaining() * 4;
        }
    }

    void resetCounts() {
        quadsInView = 0;
        quadsSubmitted = 0;
        plantQuadsSubmitted = 0;
        discardSections = 0;
        leftToGame = 0;
        gpuQuadsCandidate = 0;
    }
}
