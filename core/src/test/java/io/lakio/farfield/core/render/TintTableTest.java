package io.lakio.farfield.core.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TintTableTest {

    private static final int STRIDE = 8;

    /** A tint that names its slot and kind, so a misplaced entry shows. */
    private static int tint(int slot, int kind) {
        return 0xFF000000 | slot << 8 | kind;
    }

    @Test
    void firstUpdateBuildsEverySlotWithWhiteBeyondTheKindsInUse() {
        TintTable table = new TintTable(STRIDE);
        assertTrue(table.update(4, 3, TintTableTest::tint));
        assertEquals(4 * STRIDE, table.length());
        for (int slot = 0; slot < 4; slot++) {
            for (int kind = 0; kind < STRIDE; kind++) {
                int expected = kind < 3 ? tint(slot, kind) : 0xFFFFFFFF;
                assertEquals(expected, table.table()[slot * STRIDE + kind], "slot " + slot + " kind " + kind);
            }
        }
    }

    @Test
    void unchangedSlotsAskNothing() {
        TintTable table = new TintTable(STRIDE);
        table.update(4, 3, TintTableTest::tint);
        assertFalse(table.update(4, 3, (slot, kind) -> {
            throw new AssertionError("asked again");
        }));
    }

    @Test
    void newSlotsAndResetBuildAgain() {
        TintTable table = new TintTable(STRIDE);
        table.update(2, 3, TintTableTest::tint);
        assertTrue(table.update(5, 3, TintTableTest::tint));
        assertEquals(5 * STRIDE, table.length());
        assertEquals(tint(4, 2), table.table()[4 * STRIDE + 2]);

        table.reset();
        assertTrue(table.update(5, 4, (slot, kind) -> 0xFF0000FF));
        assertEquals(0xFF0000FF, table.table()[3 * STRIDE + 3]);
        assertEquals(0xFFFFFFFF, table.table()[3 * STRIDE + 4]);
    }
}
