package io.lakio.farfield.core.preview;

import io.airlift.compress.zstd.ZstdCompressor;
import io.airlift.compress.zstd.ZstdDecompressor;
import io.lakio.farfield.core.util.ByteReader;
import io.lakio.farfield.core.util.ByteWriter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** A preview tile's file ({@link PreviewStore}): its raw length on four bytes, then its zstd frame. */
final class PreviewTileFile {

    private static final Pattern TILE_FILE = Pattern.compile("t\\.(-?\\d+)\\.(-?\\d+)\\.ffp");
    private static final Pattern LEVEL_DIR = Pattern.compile("L(\\d+)");

    /** Takes a tile read from a store's folder, by its key. */
    @FunctionalInterface
    interface Reader {
        void read(long key, PreviewTile tile);
    }

    private PreviewTileFile() {
    }

    /** Reads every tile of a store's folder; a damaged one is deleted, to be built again. */
    static void readAll(Path dir, Reader reader) throws IOException {
        try (Stream<Path> entries = Files.list(dir)) {
            for (Path f : (Iterable<Path>) entries::iterator) {
                String name = f.getFileName().toString();
                Matcher levelDir = LEVEL_DIR.matcher(name);
                if (TILE_FILE.matcher(name).matches()) {
                    Files.deleteIfExists(f); // a tile of the format before the levels: built again
                } else if (levelDir.matches() && Files.isDirectory(f)) {
                    int level = Integer.parseInt(levelDir.group(1));
                    if (level <= PreviewTile.MAX_LEVEL) {
                        readLevel(f, level, reader);
                    }
                }
            }
        }
    }

    private static void readLevel(Path levelDir, int level, Reader reader) throws IOException {
        try (Stream<Path> files = Files.list(levelDir)) {
            for (Path f : (Iterable<Path>) files::iterator) {
                Matcher m = TILE_FILE.matcher(f.getFileName().toString());
                if (!m.matches()) {
                    continue;
                }
                int x = Integer.parseInt(m.group(1));
                int z = Integer.parseInt(m.group(2));
                try {
                    PreviewTile t = load(f);
                    if (t.level() != level) {
                        throw new IOException("a level-" + t.level() + " tile among level " + level);
                    }
                    reader.read(PreviewStore.key(level, x, z), t);
                } catch (IOException | RuntimeException e) {
                    Files.deleteIfExists(f); // a damaged tile is built again
                }
            }
        }
    }

    static byte[] encode(PreviewTile tile) {
        ByteWriter raw = new ByteWriter(64 * 1024);
        tile.encode(raw);
        ZstdCompressor compressor = new ZstdCompressor();
        byte[] out = new byte[compressor.maxCompressedLength(raw.length()) + 4];
        int n = compressor.compress(raw.array(), 0, raw.length(), out, 4, out.length - 4);
        int length = raw.length();
        out[0] = (byte) length;
        out[1] = (byte) (length >>> 8);
        out[2] = (byte) (length >>> 16);
        out[3] = (byte) (length >>> 24);
        return java.util.Arrays.copyOf(out, n + 4);
    }

    /** Writes a tile's bytes through a temporary file. */
    static void write(Path file, byte[] bytes) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(tmp, bytes);
        replace(tmp, file);
    }

    /**
     * Moves a written file over the old one. On Windows the move fails while
     * another thread reads the old file (a reader of the preview, the
     * streaming): tried again for a moment.
     */
    private static void replace(Path tmp, Path file) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (java.nio.file.AccessDeniedException e) {
                if (attempt == 10) {
                    throw e;
                }
                try {
                    Thread.sleep(10L * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    static PreviewTile load(Path file) throws IOException {
        return decode(Files.readAllBytes(file));
    }

    static PreviewTile decode(byte[] data) throws IOException {
        if (data.length < 4) {
            throw new IOException("truncated preview tile");
        }
        int length = (data[0] & 0xFF) | (data[1] & 0xFF) << 8 | (data[2] & 0xFF) << 16 | (data[3] & 0xFF) << 24;
        byte[] raw = new byte[length];
        new ZstdDecompressor().decompress(data, 4, data.length - 4, raw, 0, length);
        return PreviewTile.decode(new ByteReader().reset(raw, 0, length));
    }
}
