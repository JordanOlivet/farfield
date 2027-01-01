package io.lakio.farfield.core.preview;

import io.lakio.farfield.core.util.ByteReader;
import io.lakio.farfield.core.util.ByteWriter;

/**
 * The bytes of a tile of a dimension under a ceiling (ADR-204). A format of
 * its own beside the height tiles' ({@link PreviewTileCodec}): a change to
 * one does not build the other's tiles again.
 */
final class CaveTileCodec {

    static final int FORMAT = 24;
    /** No world reaches farther up or down: more is a damaged file, and would take the memory for its biomes. */
    private static final int MAX_HEIGHT = 4096;

    private CaveTileCodec() {
    }

    /** Everything after the format. */
    static void encode(PreviewTile t, ByteWriter out) {
        CaveTile cave = t.cave;
        out.writeVarInt(t.level);
        out.writeVarInt(t.quarters);
        out.writeVarInt(t.below);
        out.writeVarInt(t.water + 1);
        out.writeInt(t.seaLevel);
        out.writeByte(cave.fluidLight);
        out.writeVarInt(cave.layers());
        for (int y : cave.layers) {
            out.writeInt(y);
        }
        // Layer by layer, each value less its western neighbor's: mostly zeros for the compressor.
        for (int j = 0; j < cave.layers(); j++) {
            for (int k = 0; k < PreviewTile.SAMPLES; k++) {
                int before = 0;
                for (int i = 0; i < PreviewTile.SAMPLES; i++) {
                    int value = cave.value(i, k, j);
                    out.writeByte(value - before);
                    before = value;
                }
            }
        }
        out.writeVarInt(cave.grounds.size());
        for (CaveTile.Ground ground : cave.grounds) {
            out.writeVarInt(ground.floor());
            out.writeVarInt(ground.filler());
            out.writeVarInt(ground.ceiling());
        }
        for (int j = 0; j < cave.boxes(); j++) {
            for (int c = j; c < cave.boxes.length; c += cave.boxes()) {
                out.writeByte(cave.boxes[c]);
            }
        }
        for (int slice = 0; slice < cave.slices(); slice++) {
            for (int c = slice; c < cave.biomes.length; c += cave.slices()) {
                out.writeVarInt(cave.biomes[c] + 1);
            }
        }
    }

    static PreviewTile decode(ByteReader in) {
        PreviewTile t = new PreviewTile();
        t.setLevel(in.readVarInt());
        t.setQuarters(in.readVarInt());
        t.below = in.readVarInt();
        t.water = in.readVarInt() - 1;
        t.seaLevel = in.readInt();
        int fluidLight = in.readByte();
        int layers = in.readVarInt();
        if (layers < 2 || layers > CaveTile.MAX_LAYERS) {
            throw new IllegalArgumentException("bad layer count " + layers);
        }
        int[] heights = new int[layers];
        for (int j = 0; j < layers; j++) {
            heights[j] = in.readInt();
            if (heights[j] < -MAX_HEIGHT || heights[j] > MAX_HEIGHT) {
                throw new IllegalArgumentException("bad layer height " + heights[j]);
            }
        }
        CaveTile cave = new CaveTile(heights);
        cave.setFluidLight(fluidLight);
        for (int j = 0; j < layers; j++) {
            for (int k = 0; k < PreviewTile.SAMPLES; k++) {
                int value = 0;
                for (int i = 0; i < PreviewTile.SAMPLES; i++) {
                    value += (byte) in.readByte();
                    if (Math.abs(value) > CaveTile.MOST) {
                        throw new IllegalArgumentException("bad density " + value);
                    }
                    cave.setValue(i, k, j, value);
                }
            }
        }
        int grounds = in.readVarInt();
        if (grounds < 0 || grounds > CaveTile.MAX_GROUNDS) {
            throw new IllegalArgumentException("bad ground count " + grounds);
        }
        for (int i = 0; i < grounds; i++) {
            cave.grounds.add(new CaveTile.Ground(in.readVarInt(), in.readVarInt(), in.readVarInt()));
        }
        for (int j = 0; j < cave.boxes(); j++) {
            for (int c = j; c < cave.boxes.length; c += cave.boxes()) {
                int index = in.readByte() & 0xFF;
                if (index > grounds) {
                    throw new IllegalArgumentException("no ground " + index + " of " + grounds);
                }
                cave.boxes[c] = (byte) index;
            }
        }
        for (int slice = 0; slice < cave.slices(); slice++) {
            for (int c = slice; c < cave.biomes.length; c += cave.slices()) {
                cave.biomes[c] = in.readVarInt() - 1;
            }
        }
        t.cave = cave;
        return t;
    }
}
