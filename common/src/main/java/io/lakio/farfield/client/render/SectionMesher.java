package io.lakio.farfield.client.render;

import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.mesh.BinaryGreedyMesher;
import io.lakio.farfield.core.mesh.MaterialClassifier;
import io.lakio.farfield.core.mesh.MeshBuffer;
import io.lakio.farfield.core.mesh.Quad;
import io.lakio.farfield.core.mesh.SurfaceBiomes;
import io.lakio.farfield.core.mesh.TranslucentOrder;
import io.lakio.farfield.core.world.LodWorld;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntPredicate;

/**
 * Builds the mesh of a section, real or preview: its quads by group, and
 * what the shader and the renderer read beside them (opaque voxels, surface
 * biomes, chunk columns drawn, borders). Mesher threads; each has its own
 * scratch.
 */
final class SectionMesher {

    /** Per direction, the step to the neighbor there. */
    static final int[][] STEP = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};
    /** A neighbor layer solid everywhere (read only). */
    private static final int[] FULL_PLANE = filledPlane();

    private final SectionSource source;
    private final PreviewLayer previewLayer;
    private final MaterialLooks colors;
    private final StaleSections stale;
    private final IntPredicate tintedMaterials;
    /** Time spent reading sections since the last {@link #takeReadNanos}. */
    private final AtomicLong meshReadNanos = new AtomicLong();
    private final ThreadLocal<BinaryGreedyMesher> mesher = ThreadLocal.withInitial(BinaryGreedyMesher::new);
    private final ThreadLocal<MeshBuffer> meshBuffer = ThreadLocal.withInitial(MeshBuffer::new);
    private final ThreadLocal<int[][]> borderPlanes = ThreadLocal.withInitial(() -> new int[6][LodSection.SIZE]);
    private final ThreadLocal<int[]> surfaceScratch =
            ThreadLocal.withInitial(() -> new int[LodSection.BIOME_CELLS_PER_AXIS * LodSection.BIOME_CELLS_PER_AXIS]);
    private final ThreadLocal<byte[][]> borderLights =
            ThreadLocal.withInitial(() -> new byte[6][LodSection.SIZE * LodSection.SIZE]);

    SectionMesher(SectionSource source, PreviewLayer previewLayer, MaterialLooks colors, StaleSections stale) {
        this.source = source;
        this.previewLayer = previewLayer;
        this.colors = colors;
        this.stale = stale;
        tintedMaterials = colors::tinted;
    }

    long takeReadNanos() {
        return meshReadNanos.getAndSet(0);
    }

    /** Builds the mesh of a section, empty when it is not stored. */
    MeshResult build(LodWorld w, int gen, long key) throws IOException {
        boolean previewKey = PreviewLayer.isPreview(key);
        LodSection section = previewKey ? previewLayer.builder().build(w, key) : readSection(w, key);
        if (previewKey) {
            boolean missed = previewLayer.builder().builtPartial(); // before the mesh reads its neighbors' layers
            stale.builtPartial(key, missed);
        }
        return section == null ? MeshResult.empty(gen, key) : mesh(w, gen, key, section);
    }

    /** A stored section through {@link #source}, timed for the stat line; null when not stored. */
    private LodSection readSection(LodWorld w, long key) throws IOException {
        long start = System.nanoTime();
        LodSection section = source.read(w, key);
        meshReadNanos.addAndGet(System.nanoTime() - start);
        return section;
    }

    /** Meshes a section: opaque quads first, then translucent ones, each by direction. */
    private MeshResult mesh(LodWorld w, int gen, long key, LodSection section) throws IOException {
        MaterialClassifier materials = w.materials();
        // Partial and shaped blocks keep their shape on the finest level only;
        // coarser voxels hold more than the block and stay full. The draw level, not
        // the key's: a preview key carries an offset (a snow layer meshed as a cube
        // there hid the faces beside it, while the shader drew it 2/16 high).
        MaterialClassifier classes = PreviewLayer.drawLevel(key) == 0 ? materials : new MaterialClassifier() {
            @Override
            public int classOf(int m) {
                int c = materials.classOf(m);
                return c == MaterialClassifier.PARTIAL || c == MaterialClassifier.SHAPED ? MaterialClassifier.OPAQUE
                        : c == MaterialClassifier.PLANT ? MaterialClassifier.AIR : c;
            }

            @Override
            public boolean isFluid(int m) {
                return materials.isFluid(m);
            }

            @Override
            public boolean hidesTranslucent(int m) {
                return materials.hidesTranslucent(m);
            }

            @Override
            public int fluidOf(int m) {
                return materials.fluidOf(m); // kelp is its water there, without its quads
            }
        };
        boolean translucent = hasTranslucent(section, classes);
        int[][] solid = translucent ? new int[6][] : null;
        byte[][] light = new byte[6][];
        if (PreviewLayer.isPreview(key)) {
            // Its neighbors are built from the tiles: their solid layers for water faces, and
            // their light for every face on a border (else a sea floor face there took full
            // light, white bands through the preview's sea).
            int[][] planes = previewLayer.builder().solidNeighbors(w, key, classes, borderPlanes.get(), light);
            solid = translucent ? planes : null;
        } else {
            readNeighbors(w, key, classes, solid, light);
        }
        MeshBuffer out = meshBuffer.get();
        // Stored terrain reads missing chunks as air: no water walls into them.
        mesher.get().setEmptyColumnsUnknown(!PreviewLayer.isPreview(key));
        // Coarse water keeps its highest block's light, stored or preview: faces in it see less.
        mesher.get().setVoxelBlocks(1 << PreviewLayer.drawLevel(key));
        mesher.get().mesh(section, classes, tintedMaterials, null, solid, light, out);
        // Masked preview columns only hide faces: their own quads are dropped.
        boolean preview = PreviewLayer.isPreview(key);
        int dropped = preview ? PreviewBuilder.maskGround(w) : -1;
        int droppedFluid = preview ? PreviewBuilder.maskFluid(w) : -1;
        int[] groups = new int[Resident.GROUPS + 1];
        for (int d = 0; d <= MeshBuffer.PLANTS; d++) {
            long[] quads = out.quads(d);
            for (int i = 0, c = out.count(d); i < c; i++) {
                int m = Quad.material(quads[i]);
                if (m != dropped && m != droppedFluid) {
                    groups[group(classes, m, d) + 1]++;
                }
            }
        }
        for (int g = 0; g < Resident.GROUPS; g++) {
            groups[g + 1] += groups[g];
        }
        long[] all = new long[groups[Resident.GROUPS]];
        int[] next = java.util.Arrays.copyOf(groups, Resident.GROUPS);
        boolean cutout = false;
        boolean provisional = false;
        for (int d = 0; d <= MeshBuffer.PLANTS; d++) {
            long[] quads = out.quads(d);
            for (int i = 0, c = out.count(d); i < c; i++) {
                long q = quads[i];
                int m = Quad.material(q);
                if (m != dropped && m != droppedFluid) {
                    int g = group(classes, m, d);
                    all[next[g]++] = q;
                    if (g == Resident.PLANT_GROUP) {
                        // Plants go to the cutout pass on their own; the section's faces keep theirs.
                        provisional |= !colors.built(m);
                    } else if (g < Quad.DIRECTIONS) {
                        cutout |= colors.cutout(m);
                        provisional |= !colors.built(m);
                    }
                }
            }
        }
        // Translucent faces far to near within each direction, for any camera (ADR-176).
        for (int d = 0; d < Quad.DIRECTIONS; d++) {
            TranslucentOrder.sortFarToNear(all, groups[Quad.DIRECTIONS + d],
                    groups[Quad.DIRECTIONS + d + 1], d);
        }
        int[] occupied = null;
        if (all.length > 0) {
            occupied = new int[SectionOcclusion.OCCUPANCY_INTS];
            mesher.get().copyOpaqueRows(occupied);
        }
        // Every section's columns, even without quads: its neighbors blend with them.
        int[] columns = SurfaceBiomes.columns(section, mesher.get(), surfaceScratch.get());
        int[] packed = new int[BiomeBlends.BIOME_COLUMN_INTS];
        for (int i = 0; i < packed.length; i++) {
            packed[i] = columns[2 * i] | columns[2 * i + 1] << 16;
        }
        int maxMaterial = -1;
        IntOpenHashSet used = new IntOpenHashSet();
        int octants = 0;
        int level = PreviewLayer.drawLevel(key);
        // The chunk columns a section draws, for the hole detector near the player: none kept above
        // level 7 (E.3d), where a section spans up to 65,536 chunks a side and the detector never looks.
        long[] drawnColumns = all.length == 0 || level > Resident.MAX_COLUMNS_LEVEL ? null
                : new long[Math.max(1, (4 << (2 * level)) >> 6)];
        for (long q : all) {
            maxMaterial = Math.max(maxMaterial, Quad.material(q));
            used.add(Quad.material(q));
            if (octants != 0xFF) {
                octants |= Quad.octants(q);
            }
            if (drawnColumns != null) {
                Quad.markColumns(q, 4 - level, drawnColumns);
            }
        }
        long[] borders = PreviewLayer.isPreview(key) ? null : borderHashes(section, classes, level);
        int[] usedMaterials = used.toIntArray();
        for (int m : usedMaterials) {
            colors.want(m); // the looks of what is meshed, nearest first, go before the others (ADR-078)
        }
        return new MeshResult(gen, key, all, groups, cutout, provisional, occupied, packed, maxMaterial,
                usedMaterials, mesher.get().borderFaces(), octants, drawnColumns, borders);
    }

    /** @param list a face direction, or {@link MeshBuffer#PLANTS} */
    private static int group(MaterialClassifier classes, int material, int list) {
        if (list == MeshBuffer.PLANTS) {
            return Resident.PLANT_GROUP;
        }
        return classes.classOf(material) == MaterialClassifier.TRANSLUCENT ? Quad.DIRECTIONS + list : list;
    }

    private static boolean hasTranslucent(LodSection section, MaterialClassifier classes) {
        for (int i = 0, n = section.paletteSize(); i < n; i++) {
            if (classes.classOf(section.paletteEntry(i)) == MaterialClassifier.TRANSLUCENT) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads the six same-level neighbors once: the light of their touching
     * layers into {@code light} (faces on a section border are lit like the
     * voxel in front of them, not in full sky light: underwater cliffs on a
     * border were bright), and their solid voxels into {@code solid} when
     * not null. Entries stay null for neighbors not stored, except the
     * horizontal ones of {@code solid}: there the edge of the known world
     * counts as solid, so water draws no wall toward chunks without data
     * (seen through the noise preview's water, or hanging over the void);
     * opaque ground keeps its wall. The neighbors' empty columns count as
     * solid the same way ({@link BinaryGreedyMesher#setEmptyColumnsUnknown}):
     * a section holds four chunks or more, some of them without data. A
     * neighbor written later meshes this section again ({@link SectionRewrites}).
     */
    private void readNeighbors(LodWorld w, long key, MaterialClassifier classes, int[][] solid, byte[][] light)
            throws IOException {
        int[][] planes = borderPlanes.get();
        byte[][] lights = borderLights.get();
        int level = LodKey.level(key);
        for (int d = 0; d < 6; d++) {
            int y = LodKey.y(key) + STEP[d][1];
            if (y < LodKey.Y_MIN || y > LodKey.Y_MAX) {
                continue;
            }
            long neighbor = LodKey.pack(level, LodKey.x(key) + STEP[d][0], y, LodKey.z(key) + STEP[d][2]);
            LodSection section = readSection(w, neighbor);
            if (section != null) {
                light[d] = BinaryGreedyMesher.borderLight(section, d, lights[d], classes, 1 << level);
                if (solid != null) {
                    solid[d] = BinaryGreedyMesher.borderPlane(section, d, classes, true, planes[d]);
                    BinaryGreedyMesher.addEmptyColumns(section, d, classes, solid[d]);
                }
            } else if (solid != null && STEP[d][1] == 0) {
                solid[d] = FULL_PLANE;
            }
        }
    }

    /**
     * Per direction d, a hash of what the neighbor in that direction reads of
     * this section ({@link #readNeighbors}: the touching layer's light, its
     * solid voxels and its empty columns), so a rewrite meshes a neighbor
     * again only when that changed. Mesher threads.
     */
    private long[] borderHashes(LodSection section, MaterialClassifier classes, int level) {
        long[] hashes = new long[6];
        int[] plane = new int[LodSection.SIZE];
        byte[] light = new byte[LodSection.SIZE * LodSection.SIZE];
        for (int d = 0; d < 6; d++) {
            // The neighbor in direction d reads this section across the opposite direction.
            int seen = d ^ 1;
            BinaryGreedyMesher.borderLight(section, seen, light, classes, 1 << level);
            BinaryGreedyMesher.borderPlane(section, seen, classes, true, plane);
            BinaryGreedyMesher.addEmptyColumns(section, seen, classes, plane);
            long h = 0x9E3779B97F4A7C15L;
            for (int row : plane) {
                h = (h ^ row) * 0x100000001B3L;
            }
            for (byte b : light) {
                h = (h ^ b) * 0x100000001B3L;
            }
            hashes[d] = h;
        }
        return hashes;
    }

    private static int[] filledPlane() {
        int[] plane = new int[LodSection.SIZE];
        java.util.Arrays.fill(plane, -1);
        return plane;
    }
}
