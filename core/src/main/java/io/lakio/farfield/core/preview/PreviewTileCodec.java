package io.lakio.farfield.core.preview;

import io.lakio.farfield.core.util.ByteReader;
import io.lakio.farfield.core.util.ByteWriter;

/** The bytes of a preview tile, in its file and on the wire. */
final class PreviewTileCodec {

    /**
     * Format 2 adds the trees, 3 their shapes and the buildings, 4 the ice,
     * 5 the grid the heights were computed on, 6 the snow on tree tops and
     * tiered spruces, 7 the icebergs, 8 the plants, 9 only the plants the
     * renderer draws as plants, 10 a quarter as many plants (measured
     * against generated chunks), 11 the world's own features instead of the
     * guessed trees, 12 vines-like plants as plants and nothing LODs leave
     * out among the features (ADR-080), 13 the trees of snowy forests
     * (ADR-086), 14 and 15 the ground from the surface rules (ADR-101,
     * ADR-104), 16 the plants under the sea (ADR-105), 17 the light sources
     * of the features (ADR-117), 18 the lakes they dig (ADR-118); older
     * tiles are built again; 19 the levels of the pyramid, the canopy, and
     * no far grid any more (ADR-126); 20 built by quarters (ADR-127); 21 the
     * heights searched from vanilla's estimate without caves (ADR-133); 22
     * the levels from 3 up with the ground only, from the surface rules
     * (ADR-135); 23 the undersides of floating ground (ADR-159). 24 is the
     * cave tiles' ({@link CaveTileCodec}).
     */
    private static final int FORMAT = 23;

    private PreviewTileCodec() {
    }

    static void encode(PreviewTile t, ByteWriter out) {
        if (t.cave != null) {
            out.writeVarInt(CaveTileCodec.FORMAT);
            CaveTileCodec.encode(t, out);
            return;
        }
        out.writeVarInt(FORMAT);
        out.writeVarInt(t.level);
        out.writeVarInt(t.quarters);
        out.writeVarInt(t.below);
        out.writeVarInt(t.water + 1);
        out.writeInt(t.seaLevel);
        out.writeVarInt(t.ice + 1);
        out.writeVarInt(t.iceberg + 1);
        for (long bits : t.frozen) {
            out.writeLong(bits);
        }
        // Rows of height deltas: small numbers for the compressor.
        for (int k = 0; k < PreviewTile.SAMPLES; k++) {
            int previous = k == 0 ? 0 : t.sample(0, k - 1);
            for (int i = 0; i < PreviewTile.SAMPLES; i++) {
                int h = t.sample(i, k);
                out.writeVarInt(zigZag(h - previous));
                previous = h;
            }
        }
        // The undersides as depths under the surface, 0 for none (ADR-159).
        out.writeVarInt(t.undersides == null ? 0 : 1);
        if (t.undersides != null) {
            for (int k = 0; k < PreviewTile.SAMPLES; k++) {
                for (int i = 0; i < PreviewTile.SAMPLES; i++) {
                    int u = t.underside(i, k);
                    out.writeVarInt(u == PreviewTile.SOLID_DOWN ? 0 : zigZag(t.sample(i, k) - u) + 1);
                }
            }
        }
        for (int v : t.top) {
            out.writeVarInt(v);
        }
        for (int v : t.filler) {
            out.writeVarInt(v);
        }
        for (int v : t.biomes) {
            out.writeVarInt(v + 1);
        }
        out.writeVarInt(t.kinds.size());
        for (PreviewTile.TreeKind k : t.kinds) {
            out.writeVarInt(k.trunk());
            out.writeVarInt(k.leaves());
            out.writeVarInt(k.height());
            out.writeVarInt(k.radius());
            out.writeVarInt(k.crownHeight());
            out.writeVarInt(k.shape());
            out.writeVarInt(k.snow() + 1);
        }
        for (int[] list : t.trees) {
            int n = list == null ? 0 : list.length;
            out.writeVarInt(n);
            for (int i = 0; i < n; i++) {
                out.writeVarInt(list[i]);
            }
        }
        out.writeVarInt(t.buildings.size());
        for (PreviewTile.Building b : t.buildings) {
            out.writeInt(b.x());
            out.writeInt(b.z());
            out.writeVarInt(b.width());
            out.writeVarInt(b.depth());
            out.writeInt(b.floor());
            out.writeInt(b.top());
            out.writeVarInt(b.wall());
            out.writeVarInt(b.roof());
        }
        out.writeVarInt(t.plantGround + 1);
        out.writeVarInt(t.plantKinds.size());
        for (int material : t.plantKinds) {
            out.writeVarInt(material);
        }
        for (int[] list : t.plants) {
            int n = list == null ? 0 : list.length;
            out.writeVarInt(n);
            for (int i = 0; i < n; i++) {
                out.writeVarInt(list[i]);
            }
        }
        for (int[] list : t.seaPlants) {
            int n = list == null ? 0 : list.length;
            out.writeVarInt(n);
            for (int i = 0; i < n; i++) {
                out.writeVarInt(list[i]);
            }
        }
        // Feature runs: per column their count, then each run's rise from the last one's top
        // (small numbers for the compressor), its length and its material.
        for (int[] runs : t.features) {
            int n = runs == null ? 0 : runs.length / 2;
            out.writeVarInt(n);
            int y = 0;
            for (int r = 0; r < n; r++) {
                int word = runs[r * 2];
                out.writeVarInt(zigZag((word >> 8) - y));
                out.writeVarInt(word & 0xFF);
                out.writeVarInt(runs[r * 2 + 1]);
                y = (word >> 8) + (word & 0xFF);
            }
        }
        out.writeVarInt(t.lights.length / 2);
        for (int i = 0; i < t.lights.length; i += 2) {
            out.writeVarInt(t.lights[i]);
            out.writeVarInt(zigZag(t.lights[i + 1]));
        }
        out.writeVarInt(t.pits.length / PreviewTile.PIT_INTS);
        for (int i = 0; i < t.pits.length; i += PreviewTile.PIT_INTS) {
            out.writeVarInt(t.pits[i]);
            out.writeVarInt(zigZag(t.pits[i + 1]));
            out.writeVarInt(t.pits[i + 2] - t.pits[i + 1]);
            out.writeVarInt(t.pits[i + 3] + 1);
        }
        out.writeVarInt(t.canopySnow + 1);
        boolean anyCanopy = t.hasCanopy();
        out.writeVarInt(anyCanopy ? 1 : 0);
        if (anyCanopy) {
            for (int w : t.canopy) {
                out.writeVarInt(w);
            }
        }
    }

    static PreviewTile decode(ByteReader in) {
        int format = in.readVarInt();
        if (format == CaveTileCodec.FORMAT) {
            return CaveTileCodec.decode(in);
        }
        if (format != FORMAT) {
            throw new IllegalArgumentException("unknown preview tile format " + format);
        }
        PreviewTile t = new PreviewTile();
        t.setLevel(in.readVarInt());
        t.quarters = in.readVarInt() & PreviewTile.ALL_QUARTERS;
        t.below = in.readVarInt();
        t.water = in.readVarInt() - 1;
        t.seaLevel = in.readInt();
        t.ice = in.readVarInt() - 1;
        t.iceberg = in.readVarInt() - 1;
        for (int i = 0; i < t.frozen.length; i++) {
            t.frozen[i] = in.readLong();
        }
        for (int k = 0; k < PreviewTile.SAMPLES; k++) {
            int previous = k == 0 ? 0 : t.sample(0, k - 1);
            for (int i = 0; i < PreviewTile.SAMPLES; i++) {
                int h = previous + unZigZag(in.readVarInt());
                t.setHeight(i, k, h);
                previous = h;
            }
        }
        if (in.readVarInt() != 0) {
            for (int k = 0; k < PreviewTile.SAMPLES; k++) {
                for (int i = 0; i < PreviewTile.SAMPLES; i++) {
                    int depth = in.readVarInt();
                    t.setUnderside(i, k, depth == 0 ? PreviewTile.SOLID_DOWN : t.sample(i, k) - unZigZag(depth - 1));
                }
            }
        }
        for (int i = 0; i < t.top.length; i++) {
            t.top[i] = in.readVarInt();
        }
        for (int i = 0; i < t.filler.length; i++) {
            t.filler[i] = in.readVarInt();
        }
        for (int i = 0; i < t.biomes.length; i++) {
            t.biomes[i] = in.readVarInt() - 1;
        }
        int kinds = in.readVarInt();
        for (int i = 0; i < kinds; i++) {
            t.kinds.add(new PreviewTile.TreeKind(in.readVarInt(), in.readVarInt(), in.readVarInt(), in.readVarInt(),
                    in.readVarInt(), in.readVarInt(), in.readVarInt() - 1));
        }
        for (int c = 0; c < t.trees.length; c++) {
            int n = in.readVarInt();
            if (n > 0) {
                int[] list = new int[n];
                for (int i = 0; i < n; i++) {
                    list[i] = in.readVarInt();
                }
                t.trees[c] = list;
            }
        }
        int buildings = in.readVarInt();
        for (int i = 0; i < buildings; i++) {
            t.buildings.add(new PreviewTile.Building(in.readInt(), in.readInt(), in.readVarInt(), in.readVarInt(), in.readInt(),
                    in.readInt(), in.readVarInt(), in.readVarInt()));
        }
        t.plantGround = in.readVarInt() - 1;
        int plantKinds = in.readVarInt();
        for (int i = 0; i < plantKinds; i++) {
            t.plantKinds.add(in.readVarInt());
        }
        for (int c = 0; c < t.plants.length; c++) {
            int n = in.readVarInt();
            if (n > 0) {
                int[] list = new int[n];
                for (int i = 0; i < n; i++) {
                    list[i] = in.readVarInt();
                }
                t.plants[c] = list;
            }
        }
        for (int c = 0; c < t.seaPlants.length; c++) {
            int n = in.readVarInt();
            if (n > 0) {
                int[] list = new int[n];
                for (int i = 0; i < n; i++) {
                    list[i] = in.readVarInt();
                }
                t.seaPlants[c] = list;
            }
        }
        for (int c = 0; c < t.features.length; c++) {
            int n = in.readVarInt();
            if (n < 0 || n > 4096) {
                throw new IllegalArgumentException("bad feature run count " + n);
            }
            if (n > 0) {
                int[] runs = new int[n * 2];
                int y = 0;
                for (int r = 0; r < n; r++) {
                    int voxelY = y + unZigZag(in.readVarInt());
                    int voxels = in.readVarInt();
                    runs[r * 2] = PreviewTile.featureRun(voxelY, voxels);
                    runs[r * 2 + 1] = in.readVarInt();
                    y = voxelY + voxels;
                }
                t.features[c] = runs;
            }
        }
        int lights = in.readVarInt();
        if (lights < 0 || lights > PreviewTile.FEATURE_SIDE * PreviewTile.FEATURE_SIDE * 64) {
            throw new IllegalArgumentException("bad light source count " + lights);
        }
        t.lights = new int[lights * 2];
        for (int i = 0; i < t.lights.length; i += 2) {
            t.lights[i] = in.readVarInt();
            t.lights[i + 1] = unZigZag(in.readVarInt());
        }
        int pits = in.readVarInt();
        int columns = (PreviewTile.BLOCKS + 2 * PreviewTile.FEATURE_MARGIN) * (PreviewTile.BLOCKS + 2 * PreviewTile.FEATURE_MARGIN);
        if (pits < 0 || pits > columns) {
            throw new IllegalArgumentException("bad dug column count " + pits);
        }
        int[] entries = new int[pits * PreviewTile.PIT_INTS];
        for (int i = 0; i < entries.length; i += PreviewTile.PIT_INTS) {
            entries[i] = in.readVarInt();
            entries[i + 1] = unZigZag(in.readVarInt());
            entries[i + 2] = entries[i + 1] + in.readVarInt();
            entries[i + 3] = in.readVarInt() - 1;
        }
        t.pits = PreviewTile.sortedPits(entries);
        t.canopySnow = in.readVarInt() - 1;
        if (in.readVarInt() != 0) {
            for (int i = 0; i < t.canopy.length; i++) {
                t.canopy[i] = in.readVarInt();
            }
        }
        return t;
    }

    private static int zigZag(int v) {
        return (v << 1) ^ (v >> 31);
    }

    private static int unZigZag(int v) {
        return (v >>> 1) ^ -(v & 1);
    }
}
