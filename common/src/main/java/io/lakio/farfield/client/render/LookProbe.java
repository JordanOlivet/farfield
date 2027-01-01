package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.client.StreamClient;
import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.lod.LodSection;
import io.lakio.farfield.core.mesh.MaterialClassifier;
import io.lakio.farfield.core.preview.PreviewStore;
import io.lakio.farfield.core.preview.PreviewTile;
import io.lakio.farfield.core.world.LodWorld;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;

/**
 * {@code /farfieldclient debug here}: follows the view from the camera to
 * the first stored opaque voxel or the preview's surface, and logs what
 * each level, the stream, the preview and the game know there, so a hole
 * can be reported by pointing at it.
 */
final class LookProbe {

    /** How far the probe follows the view. */
    private static final int LOOK_DISTANCE = 4096;

    private LookProbe() {
    }

    /** The line for the chat; the details go to the log. Client thread. */
    static String report(Minecraft mc, LodWorld w, StreamClient stream, SectionSource source, LodRenderer renderer) {
        if (w == null || mc.level == null) {
            return "No LOD world is attached.";
        }
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 from = camera.getPosition();
        org.joml.Vector3fc look = camera.getLookVector();
        MaterialClassifier classes = w.materials();
        int minY = mc.level.getMinBuildHeight();
        int maxY = mc.level.getMaxBuildHeight();
        Long2ObjectOpenHashMap<LodSection> sections = new Long2ObjectOpenHashMap<>();
        LongOpenHashSet absent = new LongOpenHashSet();
        Long2ObjectOpenHashMap<PreviewTile> tiles = new Long2ObjectOpenHashMap<>();
        int hx = 0;
        int hy = 0;
        int hz = 0;
        int realLevel = -1;
        double distance = -1;
        int lastX = Integer.MIN_VALUE;
        int lastY = 0;
        int lastZ = 0;
        try {
            for (double t = 0; t < LOOK_DISTANCE; t += 0.25) {
                int x = Mth.floor(from.x + look.x() * t);
                int y = Mth.floor(from.y + look.y() * t);
                int z = Mth.floor(from.z + look.z() * t);
                if (x == lastX && y == lastY && z == lastZ) {
                    continue;
                }
                lastX = x;
                lastY = y;
                lastZ = z;
                if (y >= maxY && look.y() >= 0 || y < minY && look.y() <= 0) {
                    break;
                }
                if (y < minY || y >= maxY) {
                    continue;
                }
                // The finest stored level decides: a coarse voxel is far bigger than what it holds.
                for (int level = 0; level < LodWorld.LEVELS && realLevel < 0; level++) {
                    long key = LodKey.pack(level, x >> (5 + level), y >> (5 + level), z >> (5 + level));
                    LodSection s = sections.get(key);
                    if (s == null && !absent.contains(key)) {
                        s = w.exists(source.fold(key)) ? w.read(source.fold(key)) : null;
                        if (s == null) {
                            absent.add(key);
                        } else {
                            sections.put(key, s);
                        }
                    }
                    if (s != null) {
                        int c = classes.classOf(s.material((x >> level) & 31, (y >> level) & 31, (z >> level) & 31));
                        if (c != MaterialClassifier.AIR && c != MaterialClassifier.TRANSLUCENT
                                && c != MaterialClassifier.PLANT) {
                            realLevel = level;
                        }
                        break;
                    }
                }
                int tileX = Math.floorDiv(x, PreviewTile.BLOCKS);
                int tileZ = Math.floorDiv(z, PreviewTile.BLOCKS);
                long tileKey = PreviewStore.key(tileX, tileZ);
                if (!tiles.containsKey(tileKey)) {
                    tiles.put(tileKey, w.preview().read(tileX, tileZ));
                }
                PreviewTile tile = tiles.get(tileKey);
                boolean previewHit = tile != null
                        && y < tile.height(Math.floorMod(x, PreviewTile.BLOCKS), Math.floorMod(z, PreviewTile.BLOCKS));
                if (realLevel >= 0 || previewHit) {
                    hx = x;
                    hy = y;
                    hz = z;
                    distance = t;
                    break;
                }
            }
        } catch (IOException e) {
            return "Could not read the LODs: " + e.getMessage();
        }
        if (distance < 0) {
            return "Nothing stored and no preview surface along the view within " + LOOK_DISTANCE + " blocks.";
        }
        String what = realLevel >= 0 ? "stored terrain (level " + realLevel + ")" : "the preview's surface, no stored terrain";
        String head = "Here: " + hx + " " + hy + " " + hz + ", " + Math.round(distance) + " blocks away, " + what;
        StringBuilder log = new StringBuilder(head).append(" (camera ").append(Math.round(from.x)).append(' ')
                .append(Math.round(from.y)).append(' ').append(Math.round(from.z)).append(')');
        for (int level = 0; level < LodWorld.LEVELS; level++) {
            long key = LodKey.pack(level, hx >> (5 + level), hy >> (5 + level), hz >> (5 + level));
            LodSection s = sections.get(key);
            String voxel;
            if (s == null) {
                voxel = absent.contains(key) ? "no stored section" : "section not read";
            } else {
                int m = s.material((hx >> level) & 31, (hy >> level) & 31, (hz >> level) & 31);
                voxel = "voxel " + w.blockStates().key(m) + " (class " + classes.classOf(m) + ")";
            }
            log.append("\n  level ").append(level).append(' ').append(LodKey.x(key)).append(',').append(LodKey.y(key))
                    .append(',').append(LodKey.z(key)).append(": ").append(voxel)
                    .append("; stream: ").append(stream != null ? stream.describe(source.fold(key)) : "none (single player)")
                    .append("; renderer: ").append(renderer.rendererState(key))
                    .append("; preview section: ").append(renderer.rendererState(PreviewLayer.toPreview(key)));
        }
        log.append("\n  preview chunk: ").append(renderer.previewLayer.masks().describeChunk(hx >> 4, hz >> 4));
        log.append("\n  game: ").append(renderer.compiled.gameState(mc, hx >> 4, hy >> 4, hz >> 4, from));
        Farfield.LOG.info("LOD debug here: {}", log);
        return head + " (details in the log).";
    }
}
