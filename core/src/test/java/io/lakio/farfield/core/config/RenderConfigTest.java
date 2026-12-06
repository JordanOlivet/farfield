package io.lakio.farfield.core.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RenderConfigTest {

    @TempDir
    Path dir;

    @Test
    void missingFileGivesDefaults() throws IOException {
        assertEquals(RenderConfig.DEFAULTS, RenderConfig.read(dir.resolve("absent.properties")));
    }

    @Test
    void roundTrip() throws IOException {
        Path file = dir.resolve("sub").resolve("farfield-client.properties");
        for (RenderConfig config : new RenderConfig[] {
                RenderConfig.DEFAULTS,
                new RenderConfig(false, 2.5f, 0, true, RenderConfig.FOG_OFF, 1024),
                new RenderConfig(true, 12f, 768, false, 512, RenderConfig.FOG_OFF),
                new RenderConfig(true, 6f, 0, false, 4096, RenderConfig.FOG_VANILLA),
                new RenderConfig(true, 6f, 0, false, 4096, RenderConfig.FOG_VANILLA, false),
                new RenderConfig(true, 6f, 0, false, 4096, RenderConfig.FOG_VANILLA, true, 3, RenderConfig.AUTO),
                new RenderConfig(true, 6f, 0, false, 4096, RenderConfig.FOG_VANILLA, true, 3, RenderConfig.AUTO, true),
                new RenderConfig(true, 6f, 0, false, 4096, RenderConfig.FOG_VANILLA, true, 3, RenderConfig.AUTO, true,
                        false, RenderConfig.FEATURE_PLANTS),
                new RenderConfig(true, 6f, 0, false, 4096, RenderConfig.FOG_VANILLA, true, 3, RenderConfig.AUTO, true,
                        true, RenderConfig.FEATURE_TREES | RenderConfig.FEATURE_OTHERS)}) {
            config.write(file);
            assertEquals(config, RenderConfig.read(file));
        }
        assertFalse(Files.exists(file.resolveSibling("farfield-client.properties.tmp")), "temporary file moved");
    }

    @Test
    void theDepthForOtherModsIsAutoOnOrOff() throws IOException {
        Path file = dir.resolve("farfield-client.properties");
        // No key (a file from before ADR-181): automatic.
        Files.writeString(file, "lod_rendering=true\n", StandardCharsets.UTF_8);
        assertEquals(RenderConfig.MOD_DEPTH_AUTO, RenderConfig.read(file).modDepth());
        Files.writeString(file, "depth_for_mods=on\n", StandardCharsets.UTF_8);
        assertEquals(RenderConfig.MOD_DEPTH_ON, RenderConfig.read(file).modDepth());
        Files.writeString(file, "depth_for_mods=false\n", StandardCharsets.UTF_8);
        assertEquals(RenderConfig.MOD_DEPTH_OFF, RenderConfig.read(file).modDepth());
        Files.writeString(file, "depth_for_mods=sometimes\n", StandardCharsets.UTF_8);
        assertEquals(RenderConfig.MOD_DEPTH_AUTO, RenderConfig.read(file).modDepth());
        // Written and read back, and a value out of range is automatic.
        RenderConfig d = RenderConfig.DEFAULTS;
        for (int value : new int[] {RenderConfig.MOD_DEPTH_AUTO, RenderConfig.MOD_DEPTH_ON, RenderConfig.MOD_DEPTH_OFF}) {
            RenderConfig config = new RenderConfig(d.enabled(), d.voxelPixels(), d.textureDistance(), d.levelColors(),
                    d.fogDistance(), d.thickFogDistance(), d.noisePreview(), d.meshThreads(), d.previewThreads(),
                    d.performanceLogs(), d.previewLight(), d.previewFeatures(), d.fog(), d.previewFeaturesDistance(),
                    value);
            config.write(file);
            assertEquals(config, RenderConfig.read(file));
            assertEquals(value, RenderConfig.read(file).modDepth());
        }
        assertEquals(RenderConfig.MOD_DEPTH_AUTO, new RenderConfig(d.enabled(), d.voxelPixels(), d.textureDistance(),
                d.levelColors(), d.fogDistance(), d.thickFogDistance(), d.noisePreview(), d.meshThreads(),
                d.previewThreads(), d.performanceLogs(), d.previewLight(), d.previewFeatures(), d.fog(),
                d.previewFeaturesDistance(), 7).modDepth());
    }

    @Test
    void theFogIsShownOrHiddenApartFromTheDistance() throws IOException {
        Path file = dir.resolve("farfield-client.properties");
        // A file from before ADR-140: off hid the fog and held the LODs to 4,096 blocks.
        Files.writeString(file, "fog_distance=off\n", StandardCharsets.UTF_8);
        RenderConfig config = RenderConfig.read(file);
        assertFalse(config.fog());
        assertEquals(RenderConfig.DEFAULT_DRAW_DISTANCE, config.fogDistance());
        // No fog key: the fog shows.
        Files.writeString(file, "fog_distance=65536\n", StandardCharsets.UTF_8);
        assertTrue(RenderConfig.read(file).fog());
        assertEquals(65536, RenderConfig.read(file).fogDistance());
        // Hidden at a far distance, written and read back.
        RenderConfig far = new RenderConfig(true, 6f, RenderConfig.ALL_DISTANCES, false, 1 << 20,
                RenderConfig.FOG_VANILLA, true, RenderConfig.AUTO, RenderConfig.AUTO, false, true,
                RenderConfig.ALL_FEATURES, false);
        far.write(file);
        assertEquals(far, RenderConfig.read(file));
        assertEquals(1 << 20, RenderConfig.read(file).fogDistance());
        // The thick fog keeps its own off.
        Files.writeString(file, "thick_fog_distance=off\n", StandardCharsets.UTF_8);
        assertEquals(RenderConfig.FOG_OFF, RenderConfig.read(file).thickFogDistance());
        assertTrue(RenderConfig.read(file).fog());
    }

    @Test
    void theFeaturesDistanceInSinglePlayer() throws IOException {
        Path file = dir.resolve("farfield-client.properties");
        assertEquals(ServerConfig.DEFAULT_FEATURES_DISTANCE, RenderConfig.DEFAULTS.previewFeaturesDistance());
        Files.writeString(file, "lod_rendering=true\n", StandardCharsets.UTF_8);
        assertEquals(ServerConfig.DEFAULT_FEATURES_DISTANCE, RenderConfig.read(file).previewFeaturesDistance());
        Files.writeString(file, "preview_features_distance=600\n", StandardCharsets.UTF_8);
        RenderConfig six = RenderConfig.read(file);
        assertEquals(600, six.previewFeaturesDistance());
        six.write(file);
        assertEquals(six, RenderConfig.read(file));
        Files.writeString(file, "preview_features_distance=99999\n", StandardCharsets.UTF_8);
        assertEquals(ServerConfig.MAX_FEATURES_DISTANCE, RenderConfig.read(file).previewFeaturesDistance());
        Files.writeString(file, "preview_features_distance=-5\n", StandardCharsets.UTF_8);
        assertEquals(0, RenderConfig.read(file).previewFeaturesDistance());
        Files.writeString(file, "preview_features_distance=far\n", StandardCharsets.UTF_8);
        assertEquals(ServerConfig.DEFAULT_FEATURES_DISTANCE, RenderConfig.read(file).previewFeaturesDistance());
    }

    @Test
    void threadCounts() throws IOException {
        Path file = dir.resolve("farfield-client.properties");
        Files.writeString(file, "mesh_threads=AUTO\npreview_threads=99\n", StandardCharsets.UTF_8);
        RenderConfig config = RenderConfig.read(file);
        assertEquals(RenderConfig.AUTO, config.meshThreads());
        assertEquals(RenderConfig.MAX_THREADS, config.previewThreads());
        Files.writeString(file, "mesh_threads=-2\npreview_threads=many\n", StandardCharsets.UTF_8);
        config = RenderConfig.read(file);
        assertEquals(RenderConfig.AUTO, config.meshThreads());
        assertEquals(RenderConfig.AUTO, config.previewThreads());
        // Auto: one thread per three logical processors, at least one, no cap below the file's ceiling.
        assertEquals(1, RenderConfig.threads(RenderConfig.AUTO, 2));
        assertEquals(2, RenderConfig.threads(RenderConfig.AUTO, 8));
        assertEquals(5, RenderConfig.threads(RenderConfig.AUTO, 16));
        assertEquals(10, RenderConfig.threads(RenderConfig.AUTO, 32));
        assertEquals(21, RenderConfig.threads(RenderConfig.AUTO, 64));
        assertEquals(RenderConfig.MAX_THREADS, RenderConfig.threads(RenderConfig.AUTO, 1024));
        // A count stands for itself up to the machine's logical processors.
        assertEquals(12, RenderConfig.threads(12, 16));
        assertEquals(4, RenderConfig.threads(6, 4));
        assertEquals(16, RenderConfig.maxThreads(16));
        assertEquals(1, RenderConfig.maxThreads(0));
        assertEquals(RenderConfig.MAX_THREADS, RenderConfig.maxThreads(256));
        // While new chunks come in: half, rounded up, at least one.
        assertEquals(1, RenderConfig.yieldingThreads(1));
        assertEquals(1, RenderConfig.yieldingThreads(2));
        assertEquals(3, RenderConfig.yieldingThreads(5));
        assertEquals(3, RenderConfig.yieldingThreads(6));
        assertEquals(8, RenderConfig.yieldingThreads(16));
    }

    @Test
    void invalidAndOutOfRangeValues() throws IOException {
        Path file = dir.resolve("farfield-client.properties");
        Files.writeString(file, """
                lod_rendering=maybe
                detail_pixels_per_voxel=100
                texture_distance=-5
                level_colors=on
                fog_distance=10
                thick_fog_distance=999999999
                """, StandardCharsets.UTF_8);
        assertEquals(new RenderConfig(true, RenderConfig.MAX_VOXEL_PIXELS, 0, true, RenderConfig.MIN_FOG_DISTANCE,
                RenderConfig.MAX_FOG_DISTANCE), RenderConfig.read(file));

        Files.writeString(file, "noise_preview=off\n", StandardCharsets.UTF_8);
        assertFalse(RenderConfig.read(file).noisePreview());

        // A file from before D.3 shows every kind of feature; one key off leaves the others on.
        assertEquals(RenderConfig.ALL_FEATURES, RenderConfig.read(file).previewFeatures());
        Files.writeString(file, "preview_trees=false\n", StandardCharsets.UTF_8);
        assertEquals(RenderConfig.FEATURE_PLANTS | RenderConfig.FEATURE_OTHERS, RenderConfig.read(file).previewFeatures());

        Files.writeString(file, "fog_distance=OFF\nthick_fog_distance=vanilla\n", StandardCharsets.UTF_8);
        assertEquals(new RenderConfig(true, RenderConfig.DEFAULT_VOXEL_PIXELS, RenderConfig.DEFAULT_TEXTURE_DISTANCE,
                false, RenderConfig.FOG_OFF, RenderConfig.FOG_VANILLA), RenderConfig.read(file));

        // The setting before ADR-034: pushed-back thick fog reads as the LOD horizon.
        Files.writeString(file, "extend_dimension_fog=true\n", StandardCharsets.UTF_8);
        assertEquals(RenderConfig.DEFAULT_DRAW_DISTANCE, RenderConfig.read(file).thickFogDistance());
        Files.writeString(file, "extend_dimension_fog=true\nthick_fog_distance=768\n", StandardCharsets.UTF_8);
        assertEquals(768, RenderConfig.read(file).thickFogDistance());

        Files.writeString(file, """
                detail_pixels_per_voxel=fine
                texture_distance= ALL
                """, StandardCharsets.UTF_8);
        assertEquals(RenderConfig.DEFAULTS, RenderConfig.read(file));

        Files.writeString(file, "texture_distance=99999\ndetail_pixels_per_voxel=NaN\n", StandardCharsets.UTF_8);
        assertEquals(new RenderConfig(true, RenderConfig.DEFAULT_VOXEL_PIXELS, RenderConfig.MAX_TEXTURE_DISTANCE, false,
                        RenderConfig.DEFAULT_FOG_DISTANCE, RenderConfig.DEFAULT_THICK_FOG_DISTANCE),
                RenderConfig.read(file));
    }

    @Test
    void dimensionExclusionsMatchIdsWithStarsAndRoundTrip() throws IOException {
        Path file = dir.resolve("farfield-client.properties");
        Files.writeString(file, "lod_rendering=true\n", StandardCharsets.UTF_8);
        assertEquals("", RenderConfig.read(file).dimensionExclude(), "no dimension left out by default");
        assertFalse(RenderConfig.DEFAULTS.excludesDimension("minecraft:overworld"));
        Files.writeString(file, "dimension_exclude=mymod:mining othermod:*\n", StandardCharsets.UTF_8);
        RenderConfig config = RenderConfig.read(file);
        assertTrue(config.excludesDimension("mymod:mining"));
        assertTrue(config.excludesDimension("othermod:sky_islands"));
        assertFalse(config.excludesDimension("minecraft:the_end"));
        config.write(file);
        assertEquals(config, RenderConfig.read(file));
    }
}
