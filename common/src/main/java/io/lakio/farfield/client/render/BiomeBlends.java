package io.lakio.farfield.client.render;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.mesh.BiomeBlend;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;

import static org.lwjgl.opengl.GL46C.*;

/**
 * Vanilla's Biome Blend over the LODs: each resident section's surface
 * biomes, and its columns' tints blended once on the CPU ({@link BiomeBlend}),
 * which the shader reads instead of blending up to 25 columns a fragment.
 * Render thread.
 */
final class BiomeBlends {

    /** Surface biome per 4x4-voxel column and section slot, two 16-bit entries per int (SurfaceBiomes). */
    static final int BIOME_COLUMN_INTS = LodSection.BIOME_CELLS_PER_AXIS * LodSection.BIOME_CELLS_PER_AXIS / 2;
    /** Per section slot: blended tints per column and kind (BiomeBlend), then the radius + 1 they were made with. */
    private static final int BLEND_SLOT_INTS = BiomeBlend.COLUMNS * BiomeTints.KINDS + 1;
    /** Render-thread time per frame for blending sections again (neighbors arrived, radius or tints changed). */
    private static final long BLEND_BUDGET_NANOS = 1_000_000L;
    /** A slot's stamp when it holds no blend. */
    private static final int[] NO_BLEND = {0};

    private final ResidentSections resident;
    private final BiomeTints tints;
    /** Per section slot, its columns' surface biomes ({@link #BIOME_COLUMN_INTS}), for biome blending. */
    private GlBuffer biomeColumns;
    /**
     * Per section slot, its columns' tints blended once ({@link #BLEND_SLOT_INTS}, binding 10):
     * the shader reads 4 of them per fragment instead of blending up to 25 columns.
     */
    private GlBuffer blendedTints;
    /** Sections to blend again within {@link #BLEND_BUDGET_NANOS}: a neighbor arrived, the radius or the tints changed. */
    private final LongOpenHashSet blendDirty = new LongOpenHashSet();
    private final int[][] blendSections = new int[9][];
    private final int[] blendScratch = new int[BLEND_SLOT_INTS];
    /** Vanilla's Biome Blend the blended tints follow; -1 before the first frame. */
    private int blendRadius = -1;

    BiomeBlends(ResidentSections resident, BiomeTints tints) {
        this.resident = resident;
        this.tints = tints;
    }

    /** Makes the per-slot buffers, for {@code slots} slots to start. */
    void create(long slots) {
        biomeColumns = new GlBuffer(slots * BIOME_COLUMN_INTS * 4);
        // Not cleared: a slot's blends are read only behind the stamp its first upload writes.
        blendedTints = new GlBuffer(slots * BLEND_SLOT_INTS * 4, false);
    }

    void bind() {
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 7, biomeColumns.id());
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 10, blendedTints.id());
    }

    void clear() {
        blendDirty.clear();
    }

    /** The biomes' tints changed: every section is blended again. */
    void tintsChanged() {
        blendDirty.addAll(resident.keySet());
    }

    /** A new mesh of a section: its columns' surface biomes. */
    void upload(Resident r, int[] columns) {
        long needed = (long) (r.slot + 1) * BIOME_COLUMN_INTS * 4;
        if (needed > biomeColumns.size()) {
            biomeColumns.grow(Math.max(needed, biomeColumns.size() * 2), biomeColumns.size());
        }
        biomeColumns.upload((long) r.slot * BIOME_COLUMN_INTS * 4, columns);
        r.biomeColumns = columns;
    }

    /** After a section's mesh went in: its blend, and its neighbors' again. */
    void meshed(long key, Resident r, boolean fresh) {
        if (fresh) {
            blendSection(key, r);
        } else {
            // A new mesh of a drawn section: its slot holds its last blend meanwhile (ADR-148).
            blendDirty.add(key);
        }
        markBlendNeighbors(key);
    }

    /**
     * Blends a section's columns into its slot (BiomeBlend) when its level and
     * the radius send its fragments that way; otherwise clears the slot's
     * radius, so the shader never reads the blends of the slot's last section.
     */
    private void blendSection(long key, Resident r) {
        long needed = (long) (r.slot + 1) * BLEND_SLOT_INTS * 4;
        if (needed > blendedTints.size()) {
            blendedTints.grow(Math.max(needed, blendedTints.size() * 2), blendedTints.size());
        }
        int level = PreviewLayer.drawLevel(key);
        if (r.biomeColumns == null || !BiomeBlend.needed(blendRadius, level)) {
            blendedTints.upload(((long) r.slot * BLEND_SLOT_INTS + BLEND_SLOT_INTS - 1) * 4, NO_BLEND);
            return;
        }
        int keyLevel = LodKey.level(key);
        int x = LodKey.x(key);
        int y = LodKey.y(key);
        int z = LodKey.z(key);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int i = (dx + 1) * 3 + dz + 1;
                if (i == 4) {
                    blendSections[i] = r.biomeColumns;
                    continue;
                }
                // The neighbors the shader sees: those of the neighbor table, which holds them with occluders.
                Resident n = resident.get(LodKey.pack(keyLevel, x + dx, y, z + dz));
                blendSections[i] = n != null && n.occluders ? n.biomeColumns : null;
            }
        }
        BiomeBlend.blend(blendSections, tints.table(), tints.length() / BiomeTints.KINDS, tints.kinds(),
                BiomeTints.KINDS, level, blendRadius, blendScratch);
        blendScratch[BLEND_SLOT_INTS - 1] = blendRadius + 1;
        blendedTints.upload((long) r.slot * BLEND_SLOT_INTS * 4, blendScratch);
    }

    /** Its horizontal neighbors blend with a section's columns: they are blended again. */
    private void markBlendNeighbors(long key) {
        // At a level no blend is read, a neighbor's blend is only its stamp of 0, written at its upload.
        if (blendRadius <= 0 || !BiomeBlend.needed(blendRadius, PreviewLayer.drawLevel(key))) {
            return;
        }
        int keyLevel = LodKey.level(key);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long k = LodKey.pack(keyLevel, LodKey.x(key) + dx, LodKey.y(key), LodKey.z(key) + dz);
                if ((dx != 0 || dz != 0) && resident.containsKey(k)) {
                    blendDirty.add(k);
                }
            }
        }
    }

    /** Follows vanilla's Biome Blend, then blends the waiting sections within {@link #BLEND_BUDGET_NANOS}. */
    void update() {
        int radius = Minecraft.getInstance().options.biomeBlendRadius().get();
        if (radius != blendRadius) {
            blendRadius = radius;
            blendDirty.clear();
            blendDirty.addAll(resident.keySet());
        }
        if (blendDirty.isEmpty()) {
            return;
        }
        long end = System.nanoTime() + BLEND_BUDGET_NANOS;
        LongIterator it = blendDirty.iterator();
        while (it.hasNext() && System.nanoTime() < end) {
            long key = it.nextLong();
            it.remove();
            Resident r = resident.get(key);
            if (r != null) {
                blendSection(key, r);
            }
        }
    }
}
