package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.platform.Services;

/**
 * The sizes the renderer's GPU buffers reached in the last session, their
 * start in this one (ADR-144), in a small file of the config folder.
 */
final class RememberedSizes {

    static final long INITIAL_QUADS = 8L << 20;
    static final long MAX_QUADS = 128L << 20;
    /** The quad buffer's size reached in the last session, its start in this one (ADR-144). */
    private static final String QUADS_FILE = "farfield-quad-buffer.txt";

    /** The quad buffer's size, in quads. */
    private long quads = INITIAL_QUADS;
    /** Section slots, a power of two; kept as this session passes them. */
    private int slots;

    /**
     * Reads what the last session needed, so a view that needs 256 MB of
     * quads does not stall on two growths, each a copy of the whole buffer
     * (89 and 178 ms frames while the first view loaded).
     */
    void read() {
        try {
            java.nio.file.Path file = Services.PLATFORM.getConfigDir().resolve(QUADS_FILE);
            if (java.nio.file.Files.exists(file)) {
                String[] parts = java.nio.file.Files.readString(file).trim().split("\\s+");
                long mb = Long.parseLong(parts[0]);
                if (parts.length > 1) {
                    slots = Math.max(0, Math.min(1 << 20, Integer.parseInt(parts[1])));
                }
                quads = Math.max(INITIAL_QUADS, Math.min(MAX_QUADS, (mb << 20) / 8));
                Farfield.LOG.info("LOD quad buffer starts at {} MB and {} section slots, what the last session needed",
                        quads * 8 >> 20, slots());
            }
        } catch (java.io.IOException | RuntimeException e) {
            // A missing or unreadable file starts small, as before.
        }
    }

    long quads() {
        return quads;
    }

    /** The slots the per-slot buffers start with: each doubling of theirs is a copy. */
    int slots() {
        return Math.max(1024, slots);
    }

    /** The quad buffer grew or shrank to this many quads. */
    void quads(long now) {
        quads = now;
        write();
    }

    /** This many slots are in use: the per-slot buffers double past a power of two, the next session starts at the one reached. */
    void slotsUsed(int count) {
        if (count > slots) {
            slots = Integer.highestOneBit(count - 1) << 1;
            write();
        }
    }

    private void write() {
        try {
            java.nio.file.Files.writeString(Services.PLATFORM.getConfigDir().resolve(QUADS_FILE),
                    (quads * 8 >> 20) + " " + slots);
        } catch (java.io.IOException | RuntimeException e) {
            // The next session grows again.
        }
    }
}
