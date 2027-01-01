package io.lakio.farfield.core.preview;

/** The level-0 places under a tile of any level of {@link PreviewStore}. */
final class TilePlaces {

    private TilePlaces() {
    }

    /** The quarter of the level-{@code level} tile over level-0 place (tileX, tileZ) its quarter {@code q} lies in. */
    static int quarterIn(int level, int tileX, int tileZ, int q) {
        if (level == 0) {
            return q;
        }
        int scale = 1 << level;
        // Half blocks of the coarse tile, in level-0 quarters: its own quarters are scale of them wide.
        int ux = Math.floorMod(tileX, scale) * 2 + (q & 1);
        int uz = Math.floorMod(tileZ, scale) * 2 + (q >> 1);
        return (uz >= scale ? 2 : 0) + (ux >= scale ? 1 : 0);
    }

    /** The keys of every level-0 place under a tile. */
    static long[] under(int level, int tileX, int tileZ) {
        int scale = 1 << level;
        int x0 = tileX << level;
        int z0 = tileZ << level;
        long[] out = new long[scale * scale];
        int i = 0;
        for (int z = z0; z < z0 + scale; z++) {
            for (int x = x0; x < x0 + scale; x++) {
                out[i++] = PreviewStore.key(x, z);
            }
        }
        return out;
    }

    /** The keys among {@code places}, level-0 ones, that lie under a tile. */
    static long[] under(int level, int tileX, int tileZ, java.util.Set<Long> places) {
        return places.stream().mapToLong(Long::longValue).filter(place -> PreviewStore.tileX(place) >> level == tileX
                && PreviewStore.tileZ(place) >> level == tileZ).toArray();
    }
}
