package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.api.client.SnowProvider;
import io.lakio.farfield.api.internal.ClientApiState;
import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.core.anvil.KeyRegistry;
import io.lakio.farfield.core.render.SnowSource;
import io.lakio.farfield.core.render.TintTable;
import io.lakio.farfield.lod.RenderSettings;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;

import java.util.function.IntPredicate;

/**
 * A seasons mod's snow for the LODs, per biome slot as {@code SnowCover}
 * packs it (ADR-195): from the mod's {@link SnowProvider} when it gave one,
 * else guessed from the game's precipitation ({@link SnowSource}). On only
 * once a provider was given or a mod's tints are followed
 * ({@link BiomeTints#following}, ADR-194); then read again once a second.
 * Render thread only.
 */
final class SeasonSnow {

    /** As {@link BiomeTints}: a seasons mod's snow builds up over minutes. */
    private static final long READ_AGAIN_NANOS = 1_000_000_000L;

    private final TintTable table = new TintTable(1, READ_AGAIN_NANOS);
    private final SnowSource source = new SnowSource(e -> Farfield.LOG.warn(
            "LOD snow: {}'s snow provider failed, the game's precipitation used instead",
            ClientApiState.snowProviderMod(), e));
    private final WorldBiomes world = new WorldBiomes();
    private boolean on;
    private SnowProvider provider;

    /**
     * Builds or reads the table again when snow is on.
     *
     * @return true if the table changed and must be uploaded
     */
    boolean update(BiomeTints tints, KeyRegistry biomes, Registry<Biome> registry, Biome fallback,
                   ClientLevel level) {
        SnowProvider given = ClientApiState.snowProvider();
        if (given == null && !tints.following()) {
            return false; // no seasons mod: nothing read, the shader's snow off (ADR-194)
        }
        if (!on || given != provider) {
            on = true;
            provider = given;
            source.use(given);
            table.reset();
            table.followChanges();
            if (given != null) {
                Farfield.LOG.info("LOD snow from {}'s snow provider: read again every second",
                        ClientApiState.snowProviderMod());
            } else {
                Farfield.LOG.info("LOD snow guessed from the game's precipitation (a mod's colors seen, no snow"
                        + " provider): read again every second");
            }
        }
        world.begin(biomes, registry, fallback, level);
        source.begin(world, level.getSeaLevel(), level.getMaxBuildHeight() - 1);
        long start = System.nanoTime();
        TintTable.Change change = table.update(biomes.size() + 1, 1, source, start);
        if (change == TintTable.Change.CHANGED && RenderSettings.performanceLogs()) {
            Farfield.LOG.info("LOD snow changed: {} biome slots read again in {} us", biomes.size() + 1,
                    (System.nanoTime() - start) / 1000);
        }
        return change != TintTable.Change.NONE;
    }

    /** Snow is drawn: a provider was given or a mod's tints are followed. */
    boolean on() {
        return on;
    }

    int[] table() {
        return table.table();
    }

    int length() {
        return table.length();
    }

    /** The world's biome slots: slot {@code id + 1}, 0 the fallback biome, as {@link BiomeTints}. */
    private static final class WorldBiomes implements SnowSource.Biomes {

        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        private KeyRegistry biomes;
        private Registry<Biome> registry;
        private Biome fallback;
        @SuppressWarnings("UnusedVariable") // read from 1.21.2 on
        private int seaLevel;

        void begin(KeyRegistry biomes, Registry<Biome> registry, Biome fallback, ClientLevel level) {
            this.biomes = biomes;
            this.registry = registry;
            this.fallback = fallback;
            seaLevel = level.getSeaLevel();
        }

        @Override
        public String key(int slot) {
            return slot == 0 ? null : biomes.key(slot - 1);
        }

        @Override
        public IntPredicate snowsAt(int slot) {
            String key = key(slot);
            ResourceLocation id = key == null ? null : ResourceLocation.tryParse(key);
            Biome found = id == null ? null : Mc.value(registry, id);
            Biome biome = found == null ? fallback : found;
            return y -> snows(biome, y);
        }

        private boolean snows(Biome biome, int y) {
            pos.set(0, y, 0);
            //? if >=1.21.2 {
            /*return biome.getPrecipitationAt(pos, seaLevel) == Biome.Precipitation.SNOW;
            *///?} else {
            return biome.getPrecipitationAt(pos) == Biome.Precipitation.SNOW;
            //?}
        }
    }
}
