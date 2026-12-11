package io.lakio.farfield.core.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PushedFogTest {

    private static final double ENDLESS = Double.POSITIVE_INFINITY;

    @Test
    void theFogTurnsOpaqueAtTheDistanceNeverCloserThanTheFarPlane() {
        assertEquals(4096f, PushedFog.end(4096, ENDLESS, 128f));
        assertEquals(512f, PushedFog.end(256, ENDLESS, 512f));
    }

    @Test
    void aWrappedWorldsFogTurnsOpaqueWhereItsViewStops() {
        assertEquals(512f, PushedFog.end(4096, 512, 128f));
        assertEquals(256f, PushedFog.end(256, 512, 128f));
        assertEquals(512f, PushedFog.end(4096, 300, 512f));
    }

    @Test
    void theFogStartsAtSixtyPercentOfItsEnd() {
        assertEquals(2457.6f, PushedFog.start(4096f, 128f, false), 0.01f);
        assertEquals(2457.6f, PushedFog.start(4096f, 128f, true), 0.01f);
    }

    @Test
    void theNormalFogNeverStartsBeforeVanillasOwn() {
        // Vanilla's fog over a far plane of 512 blocks starts 51.2 blocks before it.
        assertEquals(460.8f, PushedFog.start(512f, 512f, true), 0.01f);
        assertEquals(307.2f, PushedFog.start(512f, 512f, false), 0.01f);
        // Never less than 4 blocks before it, nor more than 64.
        assertEquals(36f, PushedFog.start(40f, 40f, true), 0.01f);
        assertEquals(2496f, PushedFog.start(2560f, 2560f, true), 0.01f);
    }
}
