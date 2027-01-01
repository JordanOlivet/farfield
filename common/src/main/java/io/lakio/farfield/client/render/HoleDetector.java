package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.client.StreamClient;
import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.debug.ColumnFlicker;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.lod.RenderSettings;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * The hole detector (ADR-077): chunk columns near the camera, beyond the
 * game's own render distance, where no drawn section has a quad, and for how
 * long; with the frame probe on, what draws each of these columns too
 * (ADR-099). A diagnostic, render thread.
 */
final class HoleDetector {

    private static final long HOLE_SCAN_NANOS = 250_000_000L;
    private static final int HOLE_RADIUS_CHUNKS = 32;
    private static final int HOLE_EXAMPLES = 3;

    private final SelectionTrigger reselect;
    private final DrawnSections drawn;
    private final ResidentSections resident;
    private final StaleSections stale;
    private final MeshRequests requests;
    private final SectionSource source;
    private final PreviewLayer previewLayer;
    /** The holes open now, and since when. */
    private final Long2LongOpenHashMap holeSince =
            new Long2LongOpenHashMap();
    private long nextHoleScan;
    // Since the last stat line.
    private int maxHoles;
    private int holesClosed;
    private long holeNanos;
    private long holeMaxNanos;
    private int holeExamples;

    HoleDetector(SelectionTrigger reselect, DrawnSections drawn, ResidentSections resident, StaleSections stale,
                 MeshRequests requests, SectionSource source, PreviewLayer previewLayer) {
        this.reselect = reselect;
        this.drawn = drawn;
        this.resident = resident;
        this.stale = stale;
        this.requests = requests;
        this.source = source;
        this.previewLayer = previewLayer;
    }

    /** The holes open now. */
    int open() {
        return holeSince.size();
    }

    /** Scans when it is time to; {@code stream} is null without a server's streaming. */
    void update(long frameStart, int renderDistance, LodWorld world, StreamClient stream) {
        // The hole detector is a diagnostic: it runs only with the performance logs on.
        if (!RenderSettings.performanceLogs()) {
            holeSince.clear(); // turned on again later, old holes would be timed from back then
        } else if (frameStart > nextHoleScan) {
            nextHoleScan = frameStart + HOLE_SCAN_NANOS;
            scanHoles(frameStart, renderDistance, world, stream);
        }
    }

    /**
     * Counts the holes around the last selection's camera, times how long
     * each lasted, and logs a few new ones with what every level knows there.
     */
    private void scanHoles(long now, int renderDistance, LodWorld world, StreamClient stream) {
        int cx0 = reselect.chunkX();
        int cz0 = reselect.chunkZ();
        int r = HOLE_RADIUS_CHUNKS;
        int count = 0;
        LongOpenHashSet seen = new LongOpenHashSet();
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > r * r || Math.max(Math.abs(dx), Math.abs(dz)) <= renderDistance) {
                    continue; // the game's own chunks: its renderer draws them
                }
                int cx = cx0 + dx;
                int cz = cz0 + dz;
                if (drawn.columnDrawn(cx, cz)) {
                    continue;
                }
                long chunk = (long) cx << 32 | (cz & 0xFFFFFFFFL);
                seen.add(chunk);
                count++;
                if (!holeSince.containsKey(chunk)) {
                    holeSince.put(chunk, now);
                    if (holeExamples < HOLE_EXAMPLES) {
                        holeExamples++;
                        Farfield.LOG.info("LOD hole at chunk {} {} ({} blocks away), nothing drawn there:\n{}", cx, cz,
                                (int) Math.sqrt(d2) * 16, describeColumn(cx, cz, world, stream));
                    }
                }
            }
        }
        var it = holeSince.long2LongEntrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            long chunk = e.getLongKey();
            if (seen.contains(chunk)) {
                continue;
            }
            int dx = (int) (chunk >> 32) - cx0;
            int dz = (int) chunk - cz0;
            if (dx * dx + dz * dz <= r * r && Math.max(Math.abs(dx), Math.abs(dz)) > renderDistance) {
                // Filled in where it was looked for; one the camera left behind is not timed.
                long lasted = now - e.getLongValue();
                holesClosed++;
                holeNanos += lasted;
                holeMaxNanos = Math.max(holeMaxNanos, lasted);
            }
            it.remove();
        }
        maxHoles = Math.max(maxHoles, count);
    }

    /** What every level, real and preview, knows of a chunk column, for the hole detector. */
    private String describeColumn(int chunkX, int chunkZ, LodWorld world, StreamClient stream) {
        StringBuilder out = new StringBuilder();
        for (int level = 0; level < LodWorld.LEVELS; level++) {
            int size = LodSection.SIZE << level;
            int x = chunkX >> (level + 1);
            int z = chunkZ >> (level + 1);
            out.append("  level ").append(level).append(':');
            boolean any = false;
            for (int y = Math.floorDiv(drawn.minY(), size); y <= Math.floorDiv(drawn.maxY() - 1, size); y++) {
                long key = LodKey.pack(level, x, y, z);
                long preview = PreviewLayer.toPreview(key);
                boolean exists = stream != null ? stream.exists(source.fold(key)) : source.storeHas(world, key);
                if (!exists && !resident.containsKey(key) && !resident.containsKey(preview) && !drawn.contains(preview)) {
                    continue;
                }
                any = true;
                out.append(" [y ").append(y).append(exists ? " real" : " no real");
                appendState(out, key, level, chunkX, chunkZ);
                if (resident.containsKey(preview) || drawn.contains(preview)) {
                    out.append("; preview");
                    appendState(out, preview, level, chunkX, chunkZ);
                }
                if (stream != null && exists) {
                    out.append("; ").append(stream.describe(source.fold(key)));
                }
                out.append(']');
            }
            out.append(any ? "" : " nothing").append('\n');
        }
        out.append("  preview chunk: ").append(previewLayer.masks().describeChunk(chunkX, chunkZ));
        return out.toString();
    }

    private void appendState(StringBuilder out, long key, int level, int chunkX, int chunkZ) {
        Resident r = resident.get(key);
        out.append(drawn.contains(key) ? ", drawn" : "");
        if (r == null) {
            out.append(", not meshed");
        } else {
            out.append(", ").append(r.quadCount).append(" quads")
                    .append(drawn.drawsColumn(r, level, chunkX, chunkZ) ? ", some here" : ", none here");
        }
        out.append(stale.contains(key) ? ", stale" : "").append(requests.contains(key) ? ", meshing" : "");
    }

    /**
     * With the frame probe on (ADR-099): what draws each chunk column the hole
     * detector watches, this frame, for its flicker watch.
     */
    void watchColumns(int renderDistance) {
        ColumnFlicker watch = FrameProbe.beginColumns();
        if (watch == null) {
            return;
        }
        int cx0 = reselect.chunkX();
        int cz0 = reselect.chunkZ();
        int r = HOLE_RADIUS_CHUNKS;
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                if (dx * dx + dz * dz > r * r || Math.max(Math.abs(dx), Math.abs(dz)) <= renderDistance) {
                    continue; // the game's own chunks
                }
                watch.set(cx0 + dx, cz0 + dz, drawn.columnState(cx0 + dx, cz0 + dz));
            }
        }
        FrameProbe.endColumns();
    }

    /** The stat line of the holes, with the counts of {@link MeshSwaps} and {@link PreviewHandOver}. */
    void logStats(long[] swapCounts, long[] handOvers) {
        if (RenderSettings.performanceLogs()) {
            Farfield.LOG.info("LOD holes: at most {} chunk columns without anything drawn within {} chunks;"
                            + " {} closed in 10 s, {} ms on average, {} ms at most; {} open now; {}", maxHoles,
                    HOLE_RADIUS_CHUNKS, holesClosed, holesClosed == 0 ? 0 : holeNanos / holesClosed / 1_000_000,
                    holeMaxNanos / 1_000_000, holeSince.size(), previewLayer.masks().heldReport()
                            + "; " + swapCounts[0] + " preview swaps put in whole, " + swapCounts[1] + " at the "
                            + MeshSwaps.SWAP_TIMEOUT_NANOS / 1_000_000 + " ms limit, " + swapCounts[2] / 1_000_000 + " ms at most"
                            + "; preview hidden over " + handOvers[0] + " handed-over column frames, "
                            + handOvers[1] + " columns still under it after " + PreviewHandOver.HAND_OVER_NANOS / 1_000_000_000L + " s");
        } else {
            previewLayer.masks().heldReport();
        }
        maxHoles = 0;
        holesClosed = 0;
        holeNanos = 0;
        holeMaxNanos = 0;
        holeExamples = 0;
    }
}
