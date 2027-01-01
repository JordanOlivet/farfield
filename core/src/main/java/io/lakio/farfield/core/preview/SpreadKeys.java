package io.lakio.farfield.core.preview;

/** Spreads tile keys over the bins of a hash map. */
public final class SpreadKeys {

    private SpreadKeys() {
    }

    /**
     * A tile key as the maps of tiles hold it (ADR-141): a key's {@code Long} hash is
     * its tile z XOR its tile x, so every tile of a diagonal fell in one bin;
     * the bins turned into trees, and each lookup in them walked a tree and
     * allocated through {@code ConcurrentHashMap.comparableClassFor} (a tenth of
     * the client's garbage in flight). A multiplication by an odd constant is a
     * bijection of the longs that spreads them; {@link #unspread} undoes it.
     */
    public static long spread(long key) {
        return key * SPREAD;
    }

    public static long unspread(long spread) {
        return spread * UNSPREAD;
    }

    private static final long SPREAD = 0x9E3779B97F4A7C15L;
    /** The inverse of {@link #SPREAD} modulo 2^64 (Newton's iteration doubles the bits right each step). */
    private static final long UNSPREAD;

    static {
        long inverse = SPREAD;
        for (int i = 0; i < 6; i++) {
            inverse *= 2 - SPREAD * inverse;
        }
        UNSPREAD = inverse;
    }
}
