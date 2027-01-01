package io.lakio.farfield.core.stream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreviewSignTest {

    /** nanoTime may be negative. */
    private static final long START = -5_000_000_000L;
    private static final long LATE = START + PreviewSign.GRACE_NANOS;

    private final PreviewSign sign = new PreviewSign();

    @Test
    void aFirstTileIsWaitedForAtTheStartOfASession() {
        sign.restart(START);
        assertTrue(sign.previewComes(START));
        assertTrue(sign.previewComes(LATE - 1));
    }

    @Test
    void aServerWithoutTilesIsNoLongerWaitedForAfterTheGrace() {
        sign.restart(START);
        assertFalse(sign.previewComes(LATE));
    }

    @Test
    void aTileSeenTellsThatThePreviewComesForTheWholeSession() {
        sign.restart(START);
        sign.tileSeen();
        assertTrue(sign.previewComes(LATE));
    }

    @Test
    void aTileOfTheLastSessionSaysNothingOfTheNext() {
        sign.restart(START - PreviewSign.GRACE_NANOS);
        sign.tileSeen();
        sign.restart(START);
        assertFalse(sign.previewComes(LATE));
    }
}
