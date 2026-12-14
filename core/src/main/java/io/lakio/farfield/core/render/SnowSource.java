package io.lakio.farfield.core.render;

import io.lakio.farfield.api.client.SnowProvider;

import java.util.function.Consumer;
import java.util.function.IntPredicate;

/**
 * The snow of each biome slot for a {@link TintTable} of one kind, packed by
 * {@link SnowCover}: a seasons mod's own values when it gave a
 * {@link SnowProvider}, else the guess from the game's precipitation
 * ({@link SnowCover#fromPrecipitation}), as for the fallback slot, which has
 * no id to ask (ADR-195). A provider that throws is reported once and the
 * guess takes over until a provider is given again.
 */
public final class SnowSource implements TintTable.Source {

    /** The world's biome slots. */
    public interface Biomes {
        /** The biome's id ({@code minecraft:plains}), or null for the fallback slot 0. */
        String key(int slot);

        /** Whether the game's precipitation is snow at a block height in the slot's biome. */
        IntPredicate snowsAt(int slot);
    }

    private final Consumer<Throwable> onFailure;
    private SnowProvider provider;
    private boolean failed;
    private Biomes biomes;
    private int seaLevel;
    private int top;

    /** @param onFailure told of a provider's first failure */
    public SnowSource(Consumer<Throwable> onFailure) {
        this.onFailure = onFailure;
    }

    /** The provider to ask, null for the guess alone; asked again even after a failure. */
    public void use(SnowProvider provider) {
        this.provider = provider;
        failed = false;
    }

    /** Before a table's update: the world's slots and its heights. */
    public void begin(Biomes biomes, int seaLevel, int top) {
        this.biomes = biomes;
        this.seaLevel = seaLevel;
        this.top = top;
    }

    /** The provider failed since it was given. */
    public boolean failed() {
        return failed;
    }

    @Override
    public int tint(int slot, int kind) {
        String key = biomes.key(slot);
        if (provider != null && key != null && !failed) {
            try {
                return SnowCover.pack(provider.cover(key), provider.snowLine(key));
            } catch (RuntimeException | LinkageError e) {
                failed = true;
                onFailure.accept(e);
            }
        }
        return SnowCover.fromPrecipitation(biomes.snowsAt(slot), seaLevel, top);
    }
}
