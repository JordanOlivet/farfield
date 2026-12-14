package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.api.client.SnowProvider;
import io.lakio.farfield.api.internal.ClientApiState;
import io.lakio.farfield.compat.Mc;
import io.lakio.farfield.core.anvil.KeyRegistry;
import io.lakio.farfield.core.render.SnowCover;
import io.lakio.farfield.core.render.TintTable;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;

/**
 * A seasons mod's snow for the LODs, per biome slot as {@link SnowCover}
 * packs it (ADR-195): from the mod's {@link SnowProvider} when it gave one,
 * else guessed from the game's precipitation, which a seasons mod turns to
 * snow in its snowy terms. On only once a provider was given or a mod's
 * tints are followed ({@link BiomeTints#following}, ADR-194); read again
 * once a second. Render thread only.
 */
final class SeasonSnow {

    /** As {@link BiomeTints}: a seasons mod's snow builds up over minutes. */
    private static final long READ_AGAIN_NANOS = 1_000_000_000L;

    private final TintTable table = new TintTable(1, READ_AGAIN_NANOS);
    private final SlotSnow source = new SlotSnow();
    private boolean on;
    private SnowProvider provider;
    private boolean providerFailed;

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
            providerFailed = false;
            table.reset();
            table.followChanges();
            if (given != null) {
                Farfield.LOG.info("LOD snow from {}'s snow provider: read again every second",
                        ClientApiState.snowProviderMod());
            } else {
                Farfield.LOG.info("LOD snow guessed from the game's precipitation (a mod's seasons seen, no snow"
                        + " provider): read again every second");
            }
        }
        source.begin(biomes, registry, fallback, level);
        long start = System.nanoTime();
        TintTable.Change change = table.update(biomes.size() + 1, 1, source, start);
        if (change == TintTable.Change.CHANGED) {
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

    /** A slot's snow: the provider's, or the precipitation's when there is none or it failed. */
    private final class SlotSnow implements TintTable.Source {

        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        private KeyRegistry biomes;
        private Registry<Biome> registry;
        private Biome fallback;
        private int seaLevel;
        private int top;

        void begin(KeyRegistry biomes, Registry<Biome> registry, Biome fallback, ClientLevel level) {
            this.biomes = biomes;
            this.registry = registry;
            this.fallback = fallback;
            seaLevel = level.getSeaLevel();
            top = level.getMaxBuildHeight() - 1;
        }

        @Override
        public int tint(int slot, int kind) {
            String key = slot == 0 ? null : biomes.key(slot - 1);
            SnowProvider p = provider;
            if (p != null && key != null && !providerFailed) {
                try {
                    return SnowCover.pack(p.cover(key), p.snowLine(key));
                } catch (RuntimeException e) {
                    providerFailed = true;
                    Farfield.LOG.warn("LOD snow: {}'s snow provider failed, the game's precipitation used instead",
                            ClientApiState.snowProviderMod(), e);
                }
            }
            Biome biome = key == null ? null : lookup(key);
            Biome b = biome == null ? fallback : biome;
            return SnowCover.fromPrecipitation(y -> snowsAt(b, y), seaLevel, top);
        }

        private boolean snowsAt(Biome biome, int y) {
            pos.set(0, y, 0);
            //? if >=1.21.2 {
            /*return biome.getPrecipitationAt(pos, seaLevel) == Biome.Precipitation.SNOW;
            *///?} else {
            return biome.getPrecipitationAt(pos) == Biome.Precipitation.SNOW;
            //?}
        }

        private Biome lookup(String key) {
            ResourceLocation id = ResourceLocation.tryParse(key);
            return id == null ? null : Mc.value(registry, id);
        }
    }
}
