package io.lakio.farfield.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;

import static org.lwjgl.opengl.GL46C.*;

/**
 * What the shader reads for ambient occlusion (vanilla's smooth lighting,
 * per fragment): the opaque voxels of each resident section, and the slots
 * of its 26 same-level neighbors, so it reads across section borders.
 * Render thread.
 */
final class SectionOcclusion {

    /** Ints of a section's opaque voxels, one bit each. */
    static final int OCCUPANCY_INTS = LodSection.SIZE * LodSection.SIZE;
    /** Neighbor slots per section slot: (dx + 1) * 9 + (dy + 1) * 3 + (dz + 1), slot + 1 or 0. */
    private static final int NEIGHBOR_INTS = 27;

    private final ResidentSections resident;
    /** Opaque voxels per section slot ({@link #OCCUPANCY_INTS} ints), for ambient occlusion. */
    private GlBuffer occupancy;
    /** Per section slot, the slots of its resident same-level neighbors ({@link #NEIGHBOR_INTS}). */
    private GlBuffer neighborSlots;
    private final int[] neighborScratch = new int[NEIGHBOR_INTS];
    private final int[] oneInt = new int[1];
    /**
     * Single ints written into the neighbor tables this frame, by int index,
     * the last write kept: one compute pass writes them all before the draws
     * (ADR-148). One buffer call per int cost 8 us a mesh and 5 to 10 ms for
     * 512 evictions.
     */
    private final Int2IntOpenHashMap neighborWrites =
            new Int2IntOpenHashMap();
    private java.nio.IntBuffer scatterScratch = org.lwjgl.BufferUtils.createIntBuffer(4096);
    private GlProgram scatterProgram;
    private int scatterCountU;
    private GlBuffer scatterPairs;

    SectionOcclusion(ResidentSections resident) {
        this.resident = resident;
    }

    /** Makes the per-slot buffers, for {@code slots} slots to start. */
    void create(long slots) {
        // Not cleared: a slot's voxels are read only when its section info or a neighbor table says it holds
        // them. Clearing 384 MB with the blends made the first upload of a session wait 110 ms.
        occupancy = new GlBuffer(slots * OCCUPANCY_INTS * 4, false);
        neighborSlots = new GlBuffer(slots * NEIGHBOR_INTS * 4);
        scatterPairs = new GlBuffer(16384L * 8);
        try {
            scatterProgram = GlProgram.compute("lod_scatter.comp");
            scatterCountU = scatterProgram.uniform("u_count");
        } catch (RuntimeException e) {
            scatterProgram = null;
            Farfield.LOG.warn("LOD neighbor writes in one pass unavailable, written one by one", e);
        }
    }

    void bind() {
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 4, occupancy.id());
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 6, neighborSlots.id());
    }

    /** Another world: what waits to be written is of the last one. */
    void clear() {
        neighborWrites.clear();
    }

    /** A new mesh of a section: its opaque voxels, null for none. */
    void upload(Resident r, int[] voxels) {
        r.occluders = voxels != null;
        if (r.occluders) {
            long needed = (long) (r.slot + 1) * OCCUPANCY_INTS * 4;
            if (needed > occupancy.size()) {
                occupancy.grow(Math.max(needed, occupancy.size() * 2), occupancy.size());
            }
            occupancy.upload((long) r.slot * OCCUPANCY_INTS * 4, voxels);
        }
    }

    /**
     * Writes a section's neighbor slots and its own slot into its resident
     * neighbors' tables (ambient occlusion across section borders); a
     * section without occluders is written as absent.
     */
    void linkNeighbors(long key, Resident r) {
        long needed = (long) (r.slot + 1) * NEIGHBOR_INTS * 4;
        if (needed > neighborSlots.size()) {
            neighborSlots.grow(Math.max(needed, neighborSlots.size() * 2), neighborSlots.size());
        }
        int level = LodKey.level(key);
        int x = LodKey.x(key);
        int y = LodKey.y(key);
        int z = LodKey.z(key);
        for (int i = 0; i < NEIGHBOR_INTS; i++) {
            neighborScratch[i] = 0;
            if (i == 13) {
                continue;
            }
            int ny = y + i / 3 % 3 - 1;
            if (ny < LodKey.Y_MIN || ny > LodKey.Y_MAX) {
                continue;
            }
            Resident n = resident.get(LodKey.pack(level, x + i / 9 - 1, ny, z + i % 3 - 1));
            if (n == null) {
                continue;
            }
            if (n.occluders) {
                neighborScratch[i] = n.slot + 1;
            }
            writeNeighbor((long) n.slot * NEIGHBOR_INTS + (26 - i), r.occluders ? r.slot + 1 : 0);
        }
        neighborSlots.upload((long) r.slot * NEIGHBOR_INTS * 4, neighborScratch);
        if (!neighborWrites.isEmpty()) {
            // The row just written holds the current neighbors: an earlier write into it is outdated.
            int row = r.slot * NEIGHBOR_INTS;
            for (int i = 0; i < NEIGHBOR_INTS; i++) {
                neighborWrites.remove(row + i);
            }
        }
    }

    /** Removes an evicted section from its resident neighbors' tables. */
    void unlinkNeighbors(long key) {
        int level = LodKey.level(key);
        for (int i = 0; i < NEIGHBOR_INTS; i++) {
            int ny = LodKey.y(key) + i / 3 % 3 - 1;
            if (i == 13 || ny < LodKey.Y_MIN || ny > LodKey.Y_MAX) {
                continue;
            }
            Resident n = resident.get(LodKey.pack(level, LodKey.x(key) + i / 9 - 1, ny, LodKey.z(key) + i % 3 - 1));
            if (n != null) {
                writeNeighbor((long) n.slot * NEIGHBOR_INTS + (26 - i), 0);
            }
        }
    }

    /** One int of the neighbor tables, written by the next {@link #flushNeighborWrites}. */
    private void writeNeighbor(long index, int value) {
        if (scatterProgram == null) {
            oneInt[0] = value;
            neighborSlots.upload(index * 4, oneInt);
            return;
        }
        neighborWrites.put((int) index, value);
    }

    /** Writes this frame's single ints into the neighbor tables in one compute pass (ADR-148). */
    void flushNeighborWrites() {
        int n = neighborWrites.size();
        if (n == 0) {
            return;
        }
        if (scatterScratch.capacity() < n * 2) {
            scatterScratch = org.lwjgl.BufferUtils.createIntBuffer(Math.max(n * 2, scatterScratch.capacity() * 2));
        }
        scatterScratch.clear();
        var it = neighborWrites.int2IntEntrySet().fastIterator();
        while (it.hasNext()) {
            var e = it.next();
            scatterScratch.put(e.getIntKey()).put(e.getIntValue());
        }
        scatterScratch.flip();
        neighborWrites.clear();
        long bytes = (long) n * 8;
        if (bytes > scatterPairs.size()) {
            scatterPairs.grow(Math.max(bytes, scatterPairs.size() * 2), 0);
        }
        scatterPairs.upload(0, scatterScratch);
        GlStateManager._glUseProgram(scatterProgram.id());
        glUniform1i(scatterCountU, n);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, neighborSlots.id());
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 1, scatterPairs.id());
        glDispatchCompute((n + 63) / 64, 1, 1);
        // Read by the draws as storage, and copied when the buffer grows.
        glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT | GL_BUFFER_UPDATE_BARRIER_BIT);
        GlStateManager._glUseProgram(0);
    }
}
