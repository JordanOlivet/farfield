package io.lakio.farfield.core.preview;

import io.lakio.farfield.core.lod.LodSection;

/** Writes the blocks of trees, features and buildings into a section, or counts them per voxel on coarse levels. */
final class SectionStamp {

    private static final int S = LodSection.SIZE;
    /** Tests only: count coarse tree voxels block by block, as the finest level does. */
    static boolean blockByBlockTrees;

    /** Per thread, a coarse stamp's per-voxel arrays (ADR-141). */
    private static final class StampArrays {
        static final ThreadLocal<StampArrays> MINE = ThreadLocal.withInitial(StampArrays::new);
        final int[] counts = new int[S * S * S];
        final int[] materials = new int[S * S * S];
        final int[] snow = new int[S * S * S];
        final int[] snowBlocks = new int[S * S * S];
        boolean taken;
        boolean snowTaken;
    }

    private final int level;
    private final int s;
    private final int ox;
    private final int oy;
    private final int oz;
    private final int size;
    private final PreviewVoxels.Mask mask;
    private final int air;
    /**
     * The preview's water, which a feature takes the place of as it does
     * air: the columns fill their sea before the features, and coral reefs
     * under it never showed (ADR-108). -1: none.
     */
    int water = -1;
    private final int layerAxis;
    private final int layerIndex;
    /** Coarse levels: per voxel the tree blocks counted and their material; null until the first. */
    private int[] counts;
    private int[] materials;
    /** The thread's arrays when this stamp holds them (ADR-141): two of 128 KB per stamp were garbage. */
    private StampArrays borrowed;
    /** Coarse levels: per voxel the snow layers in it and their material; null until a snowy crown. */
    private int[] snowBlocks;
    private int[] snow;
    /** Finest level: snow layers to lay once every tree is in, voxel index then material. */
    private int[] snowLayers = new int[0];
    private int snowCount;
    /** The crown being stamped ({@link #crown}): per row from the bottom, its radius and the widest row above. */
    private int[] radii = new int[17];
    private int[] widest = new int[17];
    private LodSection section;

    SectionStamp(LodSection section, int level, int ox, int oy, int oz, int size, PreviewVoxels.Mask mask, int air, int layerAxis,
          int layerIndex) {
        this.section = section;
        this.level = level;
        this.s = 1 << level;
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
        this.size = size;
        this.mask = mask;
        this.air = air;
        this.layerAxis = layerAxis;
        this.layerIndex = layerIndex;
    }

    /** The counts and materials, the thread's when free (counts cleared; a material is read only where counted). */
    private void counting() {
        if (counts != null) {
            return;
        }
        StampArrays a = StampArrays.MINE.get();
        if (!a.taken) {
            a.taken = true;
            borrowed = a;
            java.util.Arrays.fill(a.counts, 0);
            counts = a.counts;
            materials = a.materials;
        } else {
            counts = new int[S * S * S];
            materials = new int[S * S * S];
        }
    }

    void giveBack() {
        if (borrowed != null) {
            borrowed.taken = false;
            borrowed.snowTaken = false;
            borrowed = null;
        }
    }

    void tree(PreviewTile.TreeKind k, int x, int ground, int z, int chunkX, int chunkZ) {
        int top = ground + k.height();
        if (top + 1 < oy || ground >= oy + size) {
            return;
        }
        if (level > 0 && layerAxis < 0 && !blockByBlockTrees && !overReal(x, z, k.radius(), chunkX, chunkZ)) {
            treeByArea(k, x, ground, top, z);
            return;
        }
        for (int y = ground; y < top; y++) {
            put(x, y, z, k.trunk(), chunkX, chunkZ);
        }
        if (k.shape() == PreviewTile.COLUMN) {
            return;
        }
        int rows = crown(k);
        for (int r = 0; r <= rows; r++) {
            int y = top - rows + r;
            int radius = radii[r];
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (rounded(k, radius) && Math.abs(dx) == radius && Math.abs(dz) == radius) {
                        continue; // rounded corners
                    }
                    if (dx == 0 && dz == 0 && y < top) {
                        continue; // the trunk
                    }
                    put(x + dx, y, z + dz, k.leaves(), chunkX, chunkZ);
                }
            }
        }
        if (k.snow() >= 0) {
            snowBlockByBlock(k, x, top, z, rows, chunkX, chunkZ);
        }
    }

    /**
     * Fills {@link #radii} and {@link #widest} for a crown; returns its
     * rows minus one. The widest row above a row holds every other row
     * above it: rows are squares around the trunk less their corners
     * ({@link #rounded}), and a narrower square lies inside a wider one.
     */
    private int crown(PreviewTile.TreeKind k) {
        int rows = k.shape() == PreviewTile.FLAT ? 0 : k.crownHeight();
        if (radii.length <= rows) {
            radii = new int[rows + 1];
            widest = new int[rows + 1];
        }
        // Vanilla's spruce foliage from the top: tiers one row wider each, each from radius 1 again.
        int tier = 0;
        int tierWidest = 1;
        int start = 0;
        int above = -1;
        for (int r = rows; r >= 0; r--) {
            int radius;
            if (k.shape() == PreviewTile.TIERED) {
                radius = Math.min(tier, k.radius());
                if (tier >= tierWidest) {
                    tier = start;
                    start = 1;
                    tierWidest = Math.min(tierWidest + 1, k.radius());
                } else {
                    tier++;
                }
            } else if (k.shape() == PreviewTile.CONE) {
                radius = Math.round(k.radius() * (rows - r) / (float) Math.max(1, rows));
            } else {
                radius = r == rows && rows > 0 ? Math.max(0, k.radius() - 1) : k.radius();
            }
            radii[r] = radius;
            widest[r] = above;
            above = Math.max(above, radius);
        }
        return rows;
    }

    /**
     * Whether rows of {@code radius} leave out their corners: from radius
     * 1 for cones and tiers (vanilla's spruces and pines, a plus on top),
     * from radius 2 for blobs and caps.
     */
    private static boolean rounded(PreviewTile.TreeKind k, int radius) {
        return radius > (k.shape() == PreviewTile.CONE || k.shape() == PreviewTile.TIERED ? 0 : 1);
    }

    /** Whether (dx, dz) from the trunk lies in a crown row of {@code radius}. */
    private static boolean inRow(PreviewTile.TreeKind k, int radius, int dx, int dz) {
        if (Math.abs(dx) > radius || Math.abs(dz) > radius) {
            return false;
        }
        return !rounded(k, radius) || Math.abs(dx) != radius || Math.abs(dz) != radius;
    }

    /**
     * The snow of a crown, block by block: over each block of a row that
     * no row above covers, a snow layer on the finest level, counted in
     * its voxel on coarser ones ({@link #finish}).
     */
    private void snowBlockByBlock(PreviewTile.TreeKind k, int x, int top, int z, int rows, int chunkX, int chunkZ) {
        for (int r = 0; r <= rows; r++) {
            int y = top - rows + r;
            int radius = radii[r];
            int above = widest[r];
            if (above >= radius) {
                continue; // covered by a row above
            }
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (!inRow(k, radius, dx, dz) || above >= 0 && inRow(k, above, dx, dz)) {
                        continue;
                    }
                    int i = voxel(x + dx, y + 1, z + dz, chunkX, chunkZ);
                    if (i >= 0) {
                        snowOn(i, 1, k.snow());
                    }
                }
            }
        }
    }

    /** {@code blocks} snow layers of {@code material} in voxel {@code i}. */
    private void snowOn(int i, int blocks, int material) {
        if (level == 0) {
            if (snowCount + 2 > snowLayers.length) {
                snowLayers = java.util.Arrays.copyOf(snowLayers, Math.max(64, snowLayers.length * 2));
            }
            snowLayers[snowCount++] = i;
            snowLayers[snowCount++] = material;
            return;
        }
        if (snow == null) {
            if (borrowed != null && !borrowed.snowTaken) {
                borrowed.snowTaken = true;
                java.util.Arrays.fill(borrowed.snowBlocks, 0);
                snow = borrowed.snow;
                snowBlocks = borrowed.snowBlocks;
            } else {
                snow = new int[S * S * S];
                snowBlocks = new int[S * S * S];
            }
        }
        snowBlocks[i] += blocks;
        snow[i] = material;
    }

    /** Whether a crown of {@code radius} around (x, z) reaches a real chunk other than its own. */
    private boolean overReal(int x, int z, int radius, int chunkX, int chunkZ) {
        if (mask == null) {
            return false;
        }
        for (int cz = (z - radius) >> 4; cz <= (z + radius) >> 4; cz++) {
            for (int cx = (x - radius) >> 4; cx <= (x + radius) >> 4; cx++) {
                if ((cx != chunkX || cz != chunkZ) && mask.real(cx, cz)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The counts {@link #tree} gives on a coarse level, from areas instead
     * of blocks (a forest section of level 4 holds some 11,000 trees):
     * the trunk as a vertical run, each crown row as its square cut by the
     * voxel grid, less its rounded corners and the trunk under the top.
     * Same rows in the same order, so each voxel keeps the same last
     * material.
     */
    private void treeByArea(PreviewTile.TreeKind k, int x, int ground, int top, int z) {
        int lx = x - ox;
        int lz = z - oz;
        if (lx >= 0 && lz >= 0 && lx < size && lz < size) {
            for (int y = Math.max(ground, oy); y < Math.min(top, oy + size); ) {
                int vy = (y - oy) >> level;
                int end = Math.min(Math.min(top, oy + size), oy + (vy + 1) * s);
                add(lx >> level, vy, lz >> level, end - y, k.trunk());
                y = end;
            }
        }
        if (k.shape() == PreviewTile.COLUMN) {
            return;
        }
        int rows = crown(k);
        for (int r = 0; r <= rows; r++) {
            int y = top - rows + r;
            // Snow (see snowBlockByBlock) over the blocks no row above covers, in the
            // block above the row: none under a row as wide.
            int radius = radii[r];
            int above = widest[r];
            boolean snowy = k.snow() >= 0 && above < radius && y + 1 >= oy && y + 1 < oy + size;
            boolean leaves = y >= oy && y < oy + size;
            if (!leaves && !snowy) {
                continue;
            }
            int vy = (y - oy) >> level;
            int snowVy = (y + 1 - oy) >> level;
            boolean rounded = rounded(k, radius);
            int x0 = Math.max(lx - radius, 0);
            int x1 = Math.min(lx + radius, size - 1);
            int z0 = Math.max(lz - radius, 0);
            int z1 = Math.min(lz + radius, size - 1);
            for (int vz = z0 >> level; vz <= z1 >> level; vz++) {
                int a0 = Math.max(z0, vz * s);
                int a1 = Math.min(z1, vz * s + s - 1);
                for (int vx = x0 >> level; vx <= x1 >> level; vx++) {
                    int b0 = Math.max(x0, vx * s);
                    int b1 = Math.min(x1, vx * s + s - 1);
                    int blocks = (a1 - a0 + 1) * (b1 - b0 + 1);
                    if (rounded) {
                        blocks -= inside(lx - radius, lz - radius, b0, b1, a0, a1)
                                + inside(lx + radius, lz - radius, b0, b1, a0, a1)
                                + inside(lx - radius, lz + radius, b0, b1, a0, a1)
                                + inside(lx + radius, lz + radius, b0, b1, a0, a1);
                    }
                    if (snowy) {
                        int open = blocks - (above >= 0 ? rowBlocks(k, above, lx, lz, b0, b1, a0, a1) : 0);
                        if (open > 0) {
                            snowOn((snowVy * S + vz) * S + vx, open, k.snow());
                        }
                    }
                    if (!leaves) {
                        continue;
                    }
                    if (y < top) {
                        blocks -= inside(lx, lz, b0, b1, a0, a1);
                    }
                    if (blocks > 0) {
                        add(vx, vy, vz, blocks, k.leaves());
                    }
                }
            }
        }
    }

    /** Blocks of a crown row of {@code radius} around (lx, lz) inside [x0, x1] x [z0, z1]. */
    private static int rowBlocks(PreviewTile.TreeKind k, int radius, int lx, int lz, int x0, int x1, int z0, int z1) {
        int w = Math.min(x1, lx + radius) - Math.max(x0, lx - radius) + 1;
        int d = Math.min(z1, lz + radius) - Math.max(z0, lz - radius) + 1;
        if (w <= 0 || d <= 0) {
            return 0;
        }
        int blocks = w * d;
        if (rounded(k, radius)) {
            blocks -= inside(lx - radius, lz - radius, x0, x1, z0, z1)
                    + inside(lx + radius, lz - radius, x0, x1, z0, z1)
                    + inside(lx - radius, lz + radius, x0, x1, z0, z1)
                    + inside(lx + radius, lz + radius, x0, x1, z0, z1);
        }
        return blocks;
    }

    private static int inside(int x, int z, int x0, int x1, int z0, int z1) {
        return x >= x0 && x <= x1 && z >= z0 && z <= z1 ? 1 : 0;
    }

    private void add(int vx, int vy, int vz, int blocks, int material) {
        int i = (vy * S + vz) * S + vx;
        counting();
        counts[i] += blocks;
        materials[i] = material;
    }

    /** Walls from the floor up, the roof layer on top. */
    void building(PreviewTile.Building b, int x, int z) {
        if (b.top() < oy || b.floor() >= oy + size) {
            return;
        }
        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        for (int y = Math.max(b.floor(), oy); y <= Math.min(b.top(), oy + size - 1); y++) {
            int material = y == b.top() ? b.roof() : b.wall();
            for (int dz = 0; dz < b.depth(); dz++) {
                for (int dx = 0; dx < b.width(); dx++) {
                    put(x + dx, y, z + dz, material, chunkX, chunkZ);
                }
            }
        }
    }

    /**
     * Puts a box of blocks [x, x + w) x [y, y + h) x [z, z + d) of one
     * material, over a chunk whose mask was checked: block by block on
     * the finest level, by its overlap with each voxel on coarser ones.
     */
    void box(int x, int y, int z, int w, int h, int d, int material) {
        int x0 = Math.max(x, ox);
        int y0 = Math.max(y, oy);
        int z0 = Math.max(z, oz);
        int x1 = Math.min(x + w, ox + size);
        int y1 = Math.min(y + h, oy + size);
        int z1 = Math.min(z + d, oz + size);
        if (x0 >= x1 || y0 >= y1 || z0 >= z1) {
            return;
        }
        for (int vy = (y0 - oy) >> level; vy <= (y1 - 1 - oy) >> level; vy++) {
            if (layerAxis == 1 && vy != layerIndex) {
                continue;
            }
            int dy = Math.min(y1, oy + (vy + 1) * s) - Math.max(y0, oy + vy * s);
            for (int vz = (z0 - oz) >> level; vz <= (z1 - 1 - oz) >> level; vz++) {
                if (layerAxis == 2 && vz != layerIndex) {
                    continue;
                }
                int dz = Math.min(z1, oz + (vz + 1) * s) - Math.max(z0, oz + vz * s);
                for (int vx = (x0 - ox) >> level; vx <= (x1 - 1 - ox) >> level; vx++) {
                    if (layerAxis == 0 && vx != layerIndex) {
                        continue;
                    }
                    int i = (vy * S + vz) * S + vx;
                    if (level == 0) {
                        setIfAir(i, material);
                    } else {
                        int dx = Math.min(x1, ox + (vx + 1) * s) - Math.max(x0, ox + vx * s);
                        counting();
                        counts[i] += dx * dy * dz;
                        materials[i] = material;
                    }
                }
            }
        }
    }

    private void put(int x, int y, int z, int material, int chunkX, int chunkZ) {
        int i = voxel(x, y, z, chunkX, chunkZ);
        if (i < 0) {
            return;
        }
        if (level == 0) {
            setIfAir(i, material);
            return;
        }
        counting();
        counts[i]++;
        materials[i] = material;
    }

    /**
     * The voxel index, {@code (vy * S + vz) * S + vx}, of block (x, y, z)
     * of a tree or building of chunk (chunkX, chunkZ); -1 outside the
     * section or its layer, or over a real chunk other than its own.
     */
    private int voxel(int x, int y, int z, int chunkX, int chunkZ) {
        int lx = x - ox;
        int ly = y - oy;
        int lz = z - oz;
        if (lx < 0 || ly < 0 || lz < 0 || lx >= size || ly >= size || lz >= size) {
            return -1;
        }
        if (mask != null && ((x >> 4) != chunkX || (z >> 4) != chunkZ) && mask.real(x >> 4, z >> 4)) {
            return -1; // a crown reaching over real terrain
        }
        int vx = lx >> level;
        int vy = ly >> level;
        int vz = lz >> level;
        if (layerAxis == 0 && vx != layerIndex || layerAxis == 1 && vy != layerIndex
                || layerAxis == 2 && vz != layerIndex) {
            return -1;
        }
        return (vy * S + vz) * S + vx;
    }

    private void setIfAir(int i, int material) {
        int vx = i % S;
        int vz = i / S % S;
        int vy = i / (S * S);
        if (section == null) {
            section = new LodSection(air);
        }
        int there = section.material(vx, vy, vz);
        if (there == air || there == water && water >= 0) {
            section.set(vx, vy, vz, material);
        }
    }

    LodSection finish() {
        if (level == 0) {
            // Snow last: a layer never takes the place of another tree's leaves.
            for (int j = 0; j < snowCount; j += 2) {
                setIfAir(snowLayers[j], snowLayers[j + 1]);
            }
            return section;
        }
        int threshold = Math.max(1, s * s * s / 4);
        // The real mip rule's view from above: snow where it tops half the voxel's columns or more.
        int snowy = s * s / 2;
        if (counts == null) {
            return section; // no tree block counted
        }
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] >= threshold) {
                setIfAir(i, snow != null && snowBlocks[i] >= snowy ? snow[i] : materials[i]);
            }
        }
        return section;
    }
}
