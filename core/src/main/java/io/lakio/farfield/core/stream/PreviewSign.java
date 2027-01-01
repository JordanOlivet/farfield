package io.lakio.farfield.core.stream;

/**
 * Whether the server of a streaming session builds a preview worth waiting
 * for (ADR-207). The protocol does not say: a server whose preview is off
 * never answers a tile request, and one that leaves this dimension alone
 * answers that it has no tile, as one that has not built it yet does. So the
 * first tile sent or confirmed in the session tells, and a server's first
 * tiles take seconds: until {@link #GRACE_NANOS} the preview is waited for.
 * Not thread-safe.
 */
public final class PreviewSign {

    static final long GRACE_NANOS = 15_000_000_000L;

    private long startNanos;
    private boolean seen;

    /** A session starts: what the last one showed no longer counts. */
    public void restart(long nowNanos) {
        startNanos = nowNanos;
        seen = false;
    }

    /** The server sent a tile, confirmed one or told of a new one. */
    public void tileSeen() {
        seen = true;
    }

    public boolean previewComes(long nowNanos) {
        return seen || nowNanos - startNanos < GRACE_NANOS;
    }
}
