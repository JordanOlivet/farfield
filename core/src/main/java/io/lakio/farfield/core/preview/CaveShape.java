package io.lakio.farfield.core.preview;

import java.util.Arrays;
import java.util.TreeSet;

/**
 * What a few columns of a dimension under a ceiling settle for all its tiles
 * (ADR-204), so that neighbors agree: how far from the surface a density is
 * told apart ({@code most}, {@link CaveTile#MOST} once stored), and the floor
 * and the roof that stand for its caves from tile level {@link #FLAT_FROM}
 * up, each the median of the columns'.
 *
 * @param layers the density's layers ({@link CaveTile#evenLayers})
 * @param floor  the first free block over the floor; the world's bottom for none
 * @param roof   the first block of the roof; the world's top for none
 */
public record CaveShape(int[] layers, double most, int floor, int roof) {

    /**
     * The first tile level without real caves (decision D.6 of {@code
     * docs/plans/every-dimension.md}): 8,192 blocks away at the usual detail,
     * where a far tile of some mods takes a minute and a voxel is as high as
     * half the Nether.
     */
    public static final int FLAT_FROM = 4;

    /** From the densities of some columns, one value a layer. */
    public static CaveShape of(int[] layers, double[][] columns) {
        double[] sizes = new double[columns.length * layers.length];
        int[] floors = new int[columns.length];
        int[] roofs = new int[columns.length];
        int open = 0;
        int n = 0;
        for (double[] column : columns) {
            int lowest = -1;
            int highest = -1;
            for (int j = 0; j < layers.length; j++) {
                sizes[n++] = Math.abs(column[j]);
                if (column[j] <= 0) {
                    lowest = lowest < 0 ? j : lowest;
                    highest = j;
                }
            }
            if (lowest >= 0) {
                floors[open] = lowest == 0 ? layers[0] : crossing(layers, column, lowest - 1);
                roofs[open++] = highest == layers.length - 1 ? layers[highest] : crossing(layers, column, highest);
            }
        }
        Arrays.sort(sizes);
        double most = sizes.length == 0 || sizes[sizes.length / 2] == 0 ? 1 : sizes[sizes.length / 2];
        if (open == 0) { // rock throughout
            return new CaveShape(layers, most, layers[layers.length - 1], layers[layers.length - 1]);
        }
        Arrays.sort(floors, 0, open);
        Arrays.sort(roofs, 0, open);
        return new CaveShape(layers, most, floors[open / 2], roofs[open / 2]);
    }

    /** The first block past layer j on the other side of the surface than it. */
    private static int crossing(int[] layers, double[] column, int j) {
        for (int y = layers[j] + 1; y < layers[j + 1]; y++) {
            double value = column[j] + (column[j + 1] - column[j]) * (y - layers[j]) / (layers[j + 1] - layers[j]);
            if (value > 0 != column[j] > 0) {
                return y;
            }
        }
        return layers[j + 1];
    }

    /** A density as a tile keeps it. */
    public int stored(double density) {
        return CaveTile.stored(density * CaveTile.MOST / most);
    }

    /** The layers of a tile without real caves: its floor and its roof to the block. */
    public int[] flatLayers() {
        int bottom = layers[0];
        int top = layers[layers.length - 1];
        TreeSet<Integer> heights = new TreeSet<>();
        for (int y : new int[]{bottom, floor - 1, floor, roof - 1, roof, top}) {
            if (y >= bottom && y <= top) {
                heights.add(y);
            }
        }
        return heights.stream().mapToInt(Integer::intValue).toArray();
    }

    /** The stored value of a tile without real caves at a height. */
    public int flat(int y) {
        return y < floor || y >= roof ? CaveTile.MOST : -CaveTile.MOST;
    }
}
