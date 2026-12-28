package io.lakio.farfield.core.util;

import java.util.function.Supplier;

/**
 * A value that gathers memory as it is used: made at its first use, handed
 * out a set number of times, then made again. Nothing here holds the one
 * before, which goes once its last user is done with it.
 */
public final class Renewed<T> {

    private final int uses;
    private final Supplier<T> maker;
    private T value;
    private int left;

    public Renewed(int uses, Supplier<T> maker) {
        this.uses = uses;
        this.maker = maker;
    }

    /** The value for one more use. */
    public synchronized T next() {
        if (left == 0) {
            value = null; // a failed or slow making must not keep the old one
            value = maker.get();
            left = uses;
        }
        left--;
        return value;
    }

    /** Lets the value go; the next use makes another. */
    public synchronized void drop() {
        value = null;
        left = 0;
    }
}
