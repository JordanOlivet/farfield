package io.lakio.farfield.core.preview;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;

/**
 * The noise preview tiles of one dimension (ADR-039), one zstd-compressed
 * file each, in a folder per level of the pyramid (ADR-126:
 * {@code L<level>/t.<x>.<z>.ffp}). The summary of every tile stays in
 * memory (which sections hold something), the last decoded tiles in small
 * caches.
 *
 * <p>Readers see level-0 tiles only, the views: {@link #read(int, int)} and
 * {@link #summary(int, int)} give, for each quarter of the place (ADR-127),
 * the finest tile over it with that quarter built, a coarser one cut to it
 * ({@link PreviewTile#expand}); a view exists once every quarter has one.
 * View listeners hear the level-0 places whose view a write changed; tile
 * listeners hear every tile written, by its key ({@link #key(int, int, int)}).
 * Thread-safe.
 */
public final class PreviewStore {

    private static final int CACHED_TILES = 64;
    /** Tiles kept decoded as stored: caves of every level, and coarse tiles, which the far sections read so (E.3b), about 20 a level to 32,768 blocks. */
    private static final int CACHED_COARSE = 64;

    private final Path dir;
    private final io.lakio.farfield.core.storage.SectionStore.BeforeWrite beforeWrite;
    /** Every stored tile's summary, by key (any level). */
    private final Map<Long, PreviewTile.Summary> summaries = new ConcurrentHashMap<>();
    /** Summaries of the views cut from a coarser tile, by level-0 key; dropped when a tile over them is written. */
    private final Map<Long, PreviewTile.Summary> viewSummaries = new ConcurrentHashMap<>();
    /** Bit per level holding a tile. */
    private volatile int levels;
    /** {@link #seaLevel}. */
    private volatile int sea = Integer.MIN_VALUE;
    private volatile boolean caves;
    /** Counts writes: a view made across one is not cached. */
    private final AtomicLong writes = new AtomicLong();
    /** Views by level-0 key. */
    private final Map<Long, PreviewTile> cache = lru(CACHED_TILES);
    /** Tiles as stored, by key ({@link #CACHED_COARSE}). */
    private final Map<Long, PreviewTile> coarse = lru(CACHED_COARSE);
    private final List<LongConsumer> listeners = new CopyOnWriteArrayList<>();
    private final List<LongConsumer> tileListeners = new CopyOnWriteArrayList<>();

    /** Opens the store, reading the summary of every tile already there. */
    public PreviewStore(Path dir) throws IOException {
        this(dir, () -> {
        });
    }

    /**
     * Like {@link #PreviewStore(Path)}; {@code beforeWrite} runs before a
     * tile is written, to persist the key tables its material and biome ids
     * refer to (ADR-080: tiles grown with the world's features name blocks
     * no section of the store had written yet, and those ids were lost at
     * the next start).
     */
    public PreviewStore(Path dir, io.lakio.farfield.core.storage.SectionStore.BeforeWrite beforeWrite)
            throws IOException {
        this.dir = dir;
        this.beforeWrite = beforeWrite;
        Files.createDirectories(dir);
        PreviewTileFile.readAll(dir, (key, tile) -> {
            PreviewTile.Summary summary = tile.summary();
            summaries.put(SpreadKeys.spread(key), summary);
            levels |= 1 << level(key);
            caves |= summary.caves() != null;
            sea = Math.max(sea, summary.sea()); // a client may hold tiles from before the sea's height was read (ADR-201)
        });
    }

    /** The key of the tile of level {@code level} at tile coordinates (tileX, tileZ) of that level. */
    public static long key(int level, int tileX, int tileZ) {
        return (long) level << 58 | ((long) tileX & 0x3FFFFFFL) << 32 | (tileZ & 0xFFFFFFFFL);
    }

    /** The key of a level-0 tile. */
    public static long key(int tileX, int tileZ) {
        return key(0, tileX, tileZ);
    }

    public static int level(long key) {
        return (int) (key >>> 58);
    }

    public static int tileX(long key) {
        return (int) (key << 6 >> 38);
    }

    public static int tileZ(long key) {
        return (int) key;
    }

    /** Blocks a side of a tile of that level. */
    public static int blocks(int level) {
        return PreviewTile.BLOCKS << level;
    }

    /** The store's folder: the server keeps its biome profiles there too (ADR-130). */
    public Path dir() {
        return dir;
    }

    /** Persists the key tables the store's ids refer to, as before a tile is written (ADR-080). */
    public void persistKeys() throws IOException {
        beforeWrite.run();
    }

    /** Forgets every tile and deletes its file ({@link PreviewSource}). */
    void clear() throws IOException {
        List<Long> stored = List.copyOf(summaries.keySet());
        summaries.clear();
        levels = 0;
        caves = false;
        sea = Integer.MIN_VALUE;
        writes.incrementAndGet(); // a tile read before this is not cached after the lines below
        viewSummaries.clear();
        for (Map<Long, PreviewTile> decoded : List.of(cache, coarse)) {
            synchronized (decoded) {
                decoded.clear();
            }
        }
        for (long spread : stored) {
            Files.deleteIfExists(file(SpreadKeys.unspread(spread)));
        }
    }

    /**
     * The first free block above the dimension's sea as its tiles hold it, the last written first;
     * {@code Integer.MIN_VALUE} before the first tile with a sea.
     */
    public int seaLevel() {
        return sea;
    }

    /** Whether the dimension's tiles hold caves, not heights (ADR-204). */
    public boolean holdsCaves() {
        return caves;
    }

    /** Tiles stored, every level. */
    public int size() {
        return summaries.size();
    }

    /** Whether a level-0 view exists there: each of its quarters built in a tile of some level. */
    public boolean contains(int tileX, int tileZ) {
        return sources(tileX, tileZ) != null;
    }

    /** Whether that very tile is stored. */
    public boolean contains(int level, int tileX, int tileZ) {
        return summaries.containsKey(SpreadKeys.spread(key(level, tileX, tileZ)));
    }

    /** The summary of a stored tile, or null. */
    public PreviewTile.Summary summary(int level, int tileX, int tileZ) {
        return summaries.get(SpreadKeys.spread(key(level, tileX, tileZ)));
    }

    /** The summary of the level-0 view there, or null. */
    public PreviewTile.Summary summary(int tileX, int tileZ) {
        long view = key(tileX, tileZ);
        PreviewTile.Summary cached = viewSummaries.get(SpreadKeys.spread(view));
        if (cached != null) {
            return cached;
        }
        long before = writes.get();
        long[] sources = sources(tileX, tileZ);
        if (sources == null) {
            return null;
        }
        PreviewTile.Summary s;
        try {
            if (sources[0] == sources[1] && sources[0] == sources[2] && sources[0] == sources[3]) {
                s = sourceSummary(sources[0], tileX, tileZ);
            } else {
                PreviewTile.Summary[] parts = new PreviewTile.Summary[4];
                for (int q = 0; q < 4; q++) {
                    parts[q] = sourceSummary(sources[q], tileX, tileZ);
                    if (parts[q] == null) {
                        return null;
                    }
                }
                s = PreviewTileQuarters.summary(parts, sources);
            }
        } catch (IOException e) {
            return null;
        }
        if (s != null && writes.get() == before) {
            viewSummaries.put(SpreadKeys.spread(view), s);
            if (writes.get() != before) {
                viewSummaries.remove(SpreadKeys.spread(view)); // written or removed in between
            }
        }
        return s;
    }

    /** The summary of a source tile cut to level-0 place (tileX, tileZ). */
    private PreviewTile.Summary sourceSummary(long source, int tileX, int tileZ) throws IOException {
        int level = level(source);
        PreviewTile.Summary whole = summaries.get(SpreadKeys.spread(source));
        if (level == 0 || whole == null) {
            return whole;
        }
        if (whole.caves() != null) {
            return CaveSlices.expand(whole, level, tileX - (tileX(source) << level), tileZ - (tileZ(source) << level));
        }
        PreviewTile tile = coarse(source);
        return tile == null ? null
                : tile.expandedSummary(tileX - (tileX(source) << level), tileZ - (tileZ(source) << level));
    }

    /** A source tile cut to level-0 place (tileX, tileZ), its canopy grown into runs. */
    private PreviewTile sourceView(long source, int tileX, int tileZ) throws IOException {
        int level = level(source);
        if (level == 0) {
            PreviewTile stored = PreviewTileFile.load(file(source));
            return stored.hasCanopy() ? stored.expand(0, 0) : stored;
        }
        PreviewTile stored = coarse(source);
        return stored == null ? null
                : stored.expand(tileX - (tileX(source) << level), tileZ - (tileZ(source) << level));
    }

    /** The level-0 view there, each quarter from the finest tile with it built, or null; of heights only. */
    public PreviewTile read(int tileX, int tileZ) throws IOException {
        long view = key(tileX, tileZ);
        synchronized (cache) {
            PreviewTile t = cache.get(SpreadKeys.spread(view));
            if (t != null) {
                return t;
            }
        }
        long before = writes.get();
        long[] sources = sources(tileX, tileZ);
        if (sources == null) {
            return null;
        }
        PreviewTile t;
        if (sources[0] == sources[1] && sources[0] == sources[2] && sources[0] == sources[3]) {
            t = sourceView(sources[0], tileX, tileZ);
        } else {
            t = new PreviewTile();
            java.util.Map<Long, PreviewTile> parts = new java.util.HashMap<>();
            boolean values = false;
            // The finest source first: its tile-wide values (sea, ground) stand for the view.
            for (int pass = 0; pass < 2; pass++) {
                for (int q = 0; q < 4; q++) {
                    boolean fine = level(sources[q]) == 0;
                    if (pass == 0 != fine) {
                        continue;
                    }
                    PreviewTile part = parts.get(sources[q]);
                    if (part == null) {
                        part = sourceView(sources[q], tileX, tileZ);
                        if (part == null) {
                            return null;
                        }
                        parts.put(sources[q], part);
                    }
                    if (!values) {
                        PreviewTileQuarters.copyTileValues(t, part);
                        values = true;
                    }
                    PreviewTileQuarters.copyQuarter(t, part, q);
                }
            }
        }
        synchronized (cache) {
            if (t != null && writes.get() == before) {
                cache.put(SpreadKeys.spread(view), t);
            }
        }
        return t;
    }

    /**
     * The key of the finest stored tile of level {@code minLevel} or coarser
     * over block (bx, bz) whose quarter there is built; -1 for none. The far
     * sections read it as stored, not cut into level-0 views (E.3b).
     */
    public long coarseSource(int minLevel, int bx, int bz) {
        int held = levels >>> minLevel << minLevel;
        while (held != 0) {
            int level = Integer.numberOfTrailingZeros(held);
            held &= held - 1;
            int size = blocks(level);
            long key = key(level, Math.floorDiv(bx, size), Math.floorDiv(bz, size));
            PreviewTile.Summary s = summaries.get(SpreadKeys.spread(key));
            int q = (Math.floorMod(bz, size) >= size / 2 ? 2 : 0) + (Math.floorMod(bx, size) >= size / 2 ? 1 : 0);
            if (s != null && s.built(q)) {
                return key;
            }
        }
        return -1;
    }

    /** The summary of a stored tile by its key, or null. */
    public PreviewTile.Summary summary(long key) {
        return summaries.get(SpreadKeys.spread(key));
    }

    /** A stored tile by its key, as written, or null. */
    public PreviewTile read(long key) throws IOException {
        return read(level(key), tileX(key), tileZ(key));
    }

    /** A stored tile as written (a coarse one not cut), or null. */
    public PreviewTile read(int level, int tileX, int tileZ) throws IOException {
        long key = key(level, tileX, tileZ);
        if (!summaries.containsKey(SpreadKeys.spread(key))) {
            return null;
        }
        return level == 0 && !caves ? PreviewTileFile.load(file(key)) : coarse(key);
    }

    /** Per quarter of level-0 place (tileX, tileZ), the key of the finest tile with it built; null when one has none. */
    private long[] sources(int tileX, int tileZ) {
        long[] out = new long[4];
        for (int q = 0; q < 4; q++) {
            out[q] = source(tileX, tileZ, q);
            if (out[q] < 0) {
                return null;
            }
        }
        return out;
    }

    /**
     * The coarsest tile a level-0 view is cut from (ADR-145): a level-15
     * tile, a sample every 131,072 blocks, cut down to a near section made a
     * flat plateau of stone or dirt with cliffs at its edges, shown around a
     * new world's spawn for a minute. Up to this level a write tells every
     * place under it ({@link #WALK_LEVEL}), so a view waiting here shows as
     * soon as its tile is built.
     */
    public static final int VIEW_MAX_LEVEL = 5;

    /**
     * The key of the finest tile with quarter {@code q} of level-0 place
     * (tileX, tileZ) built, of {@link #VIEW_MAX_LEVEL} at most; -1 for none.
     */
    private long source(int tileX, int tileZ, int q) {
        int held = levels & ((1 << (VIEW_MAX_LEVEL + 1)) - 1);
        while (held != 0) {
            int level = Integer.numberOfTrailingZeros(held);
            held &= held - 1;
            long key = key(level, tileX >> level, tileZ >> level);
            PreviewTile.Summary s = summaries.get(SpreadKeys.spread(key));
            if (s != null && s.built(TilePlaces.quarterIn(level, tileX, tileZ, q))) {
                return key;
            }
        }
        return -1;
    }

    private PreviewTile coarse(long key) throws IOException {
        synchronized (coarse) {
            PreviewTile t = coarse.get(SpreadKeys.spread(key));
            if (t != null) {
                return t;
            }
        }
        long before = writes.get();
        PreviewTile t = load(level(key), tileX(key), tileZ(key));
        synchronized (coarse) {
            if (t != null && writes.get() == before) {
                coarse.put(SpreadKeys.spread(key), t);
            }
        }
        return t;
    }

    /** Writes a level-0 tile. */
    public void write(int tileX, int tileZ, PreviewTile tile) throws IOException {
        write(0, tileX, tileZ, tile);
    }

    /** Writes a tile whose quarters may all have changed. */
    public void write(int level, int tileX, int tileZ, PreviewTile tile) throws IOException {
        write(level, tileX, tileZ, tile, 0xF);
    }

    /**
     * Writes a tile of its level through a temporary file, then tells the
     * tile listeners, and the view listeners of the level-0 places where a
     * quarter of {@code changed} (bit q) is now the finest over a quarter of
     * theirs. The tile is not changed, nor kept: the caller may go on with it.
     */
    public void write(int level, int tileX, int tileZ, PreviewTile tile, int changed) throws IOException {
        if (tile.level() != level) {
            throw new IllegalArgumentException("a level-" + tile.level() + " tile written at level " + level);
        }
        beforeWrite.run();
        byte[] file = PreviewTileFile.encode(tile);
        long key = key(level, tileX, tileZ);
        PreviewTileFile.write(file(key), file);
        // The cached copy is decoded from the bytes written: the caller's tile goes on changing.
        PreviewTile stored = PreviewTileFile.decode(file);
        writes.incrementAndGet();
        PreviewTile.Summary summary = stored.summary();
        summaries.put(SpreadKeys.spread(key), summary);
        if (summary.sea() != Integer.MIN_VALUE) {
            sea = summary.sea();
        }
        levels |= 1 << level;
        caves |= summary.caves() != null;
        long[] places = placesUnder(level, tileX, tileZ);
        if (level > 0 || stored.cave() != null) {
            synchronized (coarse) {
                coarse.put(SpreadKeys.spread(key), stored);
            }
        }
        writes.incrementAndGet(); // first: a view made from the old tile goes below, or is not kept
        forgetViews(places);
        if (level == 0 && (stored.quarters() & 0xF) == 0xF) {
            PreviewTile view = stored.hasCanopy() ? stored.expand(0, 0) : stored;
            synchronized (cache) {
                cache.put(SpreadKeys.spread(key), view);
            }
        }
        tileListeners.forEach(l -> l.accept(key));
        for (long place : places) {
            if (shows(key, place, changed)) {
                listeners.forEach(l -> l.accept(place));
            }
        }
    }

    private void forgetViews(long[] places) {
        synchronized (cache) {
            for (long place : places) {
                cache.remove(SpreadKeys.spread(place));
            }
        }
        for (long place : places) {
            viewSummaries.remove(SpreadKeys.spread(place));
        }
    }

    /** Whether a level-0 place has a view that reads a quarter of {@code changed} (bit q) from the tile of a key. */
    private boolean shows(long key, long place, int changed) {
        int x = tileX(place);
        int z = tileZ(place);
        for (int q = 0; q < 4; q++) {
            if ((changed >> TilePlaces.quarterIn(level(key), x, z, q) & 1) != 0 && source(x, z, q) == key) {
                return sources(x, z) != null;
            }
        }
        return false;
    }

    /**
     * Forgets a tile and deletes its file, then tells the tile listeners,
     * and the view listeners of the places it showed in: they take a coarser
     * tile, or none.
     *
     * @return whether it was stored
     */
    public boolean remove(int level, int tileX, int tileZ) throws IOException {
        long key = key(level, tileX, tileZ);
        if (!summaries.containsKey(SpreadKeys.spread(key))) {
            return false;
        }
        long[] places = placesUnder(level, tileX, tileZ);
        long[] shown = java.util.Arrays.stream(places).filter(place -> shows(key, place, 0xF)).toArray();
        summaries.remove(SpreadKeys.spread(key));
        writes.incrementAndGet(); // a tile read before this is not cached after the lines below
        forgetViews(places);
        synchronized (coarse) {
            coarse.remove(SpreadKeys.spread(key));
        }
        Files.deleteIfExists(file(key));
        tileListeners.forEach(l -> l.accept(key));
        for (long place : shown) {
            listeners.forEach(l -> l.accept(place));
        }
        return true;
    }

    /**
     * Above this level a tile spans too many level-0 places to visit each
     * at a write (a level-15 tile, a billion, E.3d): only the places read
     * are, the views cached or summed up; the far sections, which read the
     * coarse tiles as stored, hear the tile listeners.
     */
    private static final int WALK_LEVEL = 5;

    /** The level-0 places of a tile a write tells about: all of them up to {@link #WALK_LEVEL}, else those read. */
    private long[] placesUnder(int level, int tileX, int tileZ) {
        if (level <= WALK_LEVEL) {
            return TilePlaces.under(level, tileX, tileZ);
        }
        java.util.Set<Long> read = new java.util.HashSet<>();
        for (long spread : viewSummaries.keySet()) {
            read.add(SpreadKeys.unspread(spread));
        }
        synchronized (cache) {
            for (long spread : cache.keySet()) {
                read.add(SpreadKeys.unspread(spread));
            }
        }
        return TilePlaces.under(level, tileX, tileZ, read);
    }

    /** A stored tile decoded from its file, never shared with the caches: a builder adds a quarter to it. */
    public PreviewTile load(int level, int tileX, int tileZ) throws IOException {
        long key = key(level, tileX, tileZ);
        if (!summaries.containsKey(SpreadKeys.spread(key))) {
            return null;
        }
        try {
            return PreviewTileFile.load(file(key));
        } catch (java.nio.file.NoSuchFileException e) {
            return null;
        }
    }

    /** A stored level-0 tile's file, or null ({@link #readFile(int, int, int)}). */
    public byte[] readFile(int tileX, int tileZ) throws IOException {
        return readFile(0, tileX, tileZ);
    }

    /**
     * A stored tile's file as it is on disk (raw length, then its zstd
     * frame), or null: sent as is to clients (ADR-068).
     */
    public byte[] readFile(int level, int tileX, int tileZ) throws IOException {
        long key = key(level, tileX, tileZ);
        if (!summaries.containsKey(SpreadKeys.spread(key))) {
            return null;
        }
        try {
            return Files.readAllBytes(file(key));
        } catch (java.nio.file.NoSuchFileException e) {
            return null;
        }
    }

    /** Version of a tile file {@link #readFile} returned: its CRC32C, never negative. */
    public static long version(byte[] file) {
        java.util.zip.CRC32C crc = new java.util.zip.CRC32C();
        crc.update(file, 0, file.length);
        return crc.getValue();
    }

    /**
     * The tile of a file {@link #readFile} returned, from another store
     * (ADR-068): its ids are that store's until {@link PreviewTile#remapIds}.
     */
    public static PreviewTile decodeFile(byte[] file) throws IOException {
        try {
            return PreviewTileFile.decode(file);
        } catch (RuntimeException e) {
            throw new IOException("bad preview tile file", e);
        }
    }

    /** Hears the level-0 places whose view changed, by their key. */
    public void addListener(LongConsumer onViewChanged) {
        listeners.add(onViewChanged);
    }

    public void removeListener(LongConsumer onViewChanged) {
        listeners.remove(onViewChanged);
    }

    /** Hears every tile written or removed, by its key ({@link #key(int, int, int)}). */
    public void addTileListener(LongConsumer onTileWritten) {
        tileListeners.add(onTileWritten);
    }

    public void removeTileListener(LongConsumer onTileWritten) {
        tileListeners.remove(onTileWritten);
    }

    private Path file(long key) {
        return dir.resolve("L" + level(key)).resolve("t." + tileX(key) + "." + tileZ(key) + ".ffp");
    }

    private static Map<Long, PreviewTile> lru(int size) {
        return new LinkedHashMap<>(size, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, PreviewTile> eldest) {
                return size() > size;
            }
        };
    }
}
