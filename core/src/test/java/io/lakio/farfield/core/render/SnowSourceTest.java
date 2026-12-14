package io.lakio.farfield.core.render;

import io.lakio.farfield.api.client.SnowProvider;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SnowSourceTest {

    private static final int SEA = 63;
    private static final int TOP = 319;

    /** Slot 1 is plains, slot 2 a mountain biome; slot 0 the fallback biome, without an id. */
    private static final SnowSource.Biomes WORLD = new SnowSource.Biomes() {
        @Override
        public String key(int slot) {
            return slot == 1 ? "minecraft:plains" : slot == 2 ? "minecraft:windswept_hills" : null;
        }

        @Override
        public IntPredicate snowsAt(int slot) {
            return slot == 2 ? y -> y >= 150 : y -> false;
        }
    };

    private static SnowProvider provider(int cover, int line) {
        return new SnowProvider() {
            @Override
            public int cover(String biomeId) {
                return cover;
            }

            @Override
            public int snowLine(String biomeId) {
                return line;
            }
        };
    }

    @Test
    void withoutAProviderThePrecipitationIsUsed() {
        SnowSource source = new SnowSource(e -> { });
        source.begin(WORLD, SEA, TOP);
        assertEquals(SnowCover.NONE, source.tint(1, 0));
        assertEquals(SnowCover.pack(0, 150), source.tint(2, 0));
    }

    /** Ecliptic Seasons' own values through the API replace the guess. */
    @Test
    void aProvidersValuesAreUsedByBiomeId() {
        List<String> asked = new ArrayList<>();
        SnowSource source = new SnowSource(e -> { });
        source.use(new SnowProvider() {
            @Override
            public int cover(String biomeId) {
                asked.add(biomeId);
                return 40;
            }

            @Override
            public int snowLine(String biomeId) {
                return 200;
            }
        });
        source.begin(WORLD, SEA, TOP);
        assertEquals(SnowCover.pack(40, 200), source.tint(1, 0));
        assertEquals(List.of("minecraft:plains"), asked);
    }

    /** The fallback slot has no id to ask a provider: it takes the guess. */
    @Test
    void theFallbackSlotTakesThePrecipitation() {
        SnowSource source = new SnowSource(e -> { });
        source.use(provider(40, 200));
        source.begin(WORLD, SEA, TOP);
        assertEquals(SnowCover.NONE, source.tint(0, 0));
    }

    /** Another mod's code on Farfield's render thread: a failure is reported once, the guess takes over. */
    @Test
    void aFailingProviderIsReportedOnceThenTheGuessIsUsed() {
        List<Throwable> reported = new ArrayList<>();
        SnowSource source = new SnowSource(reported::add);
        source.use(new SnowProvider() {
            @Override
            public int cover(String biomeId) {
                throw new NoClassDefFoundError("an optional class of the mod");
            }

            @Override
            public int snowLine(String biomeId) {
                return 0;
            }
        });
        source.begin(WORLD, SEA, TOP);
        assertEquals(SnowCover.pack(0, 150), source.tint(2, 0));
        assertEquals(SnowCover.NONE, source.tint(1, 0));
        assertEquals(1, reported.size());
        assertTrue(source.failed());

        source.use(provider(10, SnowProvider.NO_LINE));
        assertFalse(source.failed(), "a provider given again is asked again");
        assertEquals(SnowCover.pack(10, SnowCover.NO_LINE), source.tint(1, 0));
    }
}
