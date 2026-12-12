package io.lakio.farfield.core.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TintTableTest {

    private static final int STRIDE = 8;
    private static final long PERIOD_NANOS = 1_000;

    /** A tint that names its slot and kind, so a misplaced entry shows. */
    private static int tint(int slot, int kind) {
        return 0xFF000000 | slot << 8 | kind;
    }

    @Test
    void firstUpdateBuildsEverySlotWithWhiteBeyondTheKindsInUse() {
        TintTable table = new TintTable(STRIDE, PERIOD_NANOS);
        assertSame(TintTable.Change.BUILT, table.update(4, 3, TintTableTest::tint, 0));
        assertEquals(4 * STRIDE, table.length());
        for (int slot = 0; slot < 4; slot++) {
            for (int kind = 0; kind < STRIDE; kind++) {
                int expected = kind < 3 ? tint(slot, kind) : 0xFFFFFFFF;
                assertEquals(expected, table.table()[slot * STRIDE + kind], "slot " + slot + " kind " + kind);
            }
        }
    }

    @Test
    void withinThePeriodUnchangedSlotsAskNothing() {
        TintTable table = new TintTable(STRIDE, PERIOD_NANOS);
        table.followChanges();
        table.update(4, 3, TintTableTest::tint, 0);
        assertSame(TintTable.Change.NONE, table.update(4, 3, (slot, kind) -> {
            throw new AssertionError("asked again");
        }, PERIOD_NANOS - 1));
    }

    @Test
    void newSlotsAndResetBuildAgain() {
        TintTable table = new TintTable(STRIDE, PERIOD_NANOS);
        table.update(2, 3, TintTableTest::tint, 0);
        assertSame(TintTable.Change.BUILT, table.update(5, 3, TintTableTest::tint, 1));
        assertEquals(5 * STRIDE, table.length());
        assertEquals(tint(4, 2), table.table()[4 * STRIDE + 2]);

        table.reset();
        assertSame(TintTable.Change.BUILT, table.update(5, 4, (slot, kind) -> 0xFF0000FF, 2));
        assertEquals(0xFF0000FF, table.table()[3 * STRIDE + 3]);
        assertEquals(0xFFFFFFFF, table.table()[3 * STRIDE + 4]);
    }

    /** A seasons mod changes the colors its resolvers give while the biomes stay (Ecliptic Seasons). */
    @Test
    void tintsThatChangeWithTheSameBiomesAreReadAgainAfterThePeriod() {
        int[] season = {0x00AA00};
        TintTable table = new TintTable(STRIDE, PERIOD_NANOS);
        table.followChanges();
        TintTable.Source source = (slot, kind) -> 0xFF000000 | season[0] + slot;
        table.update(3, 2, source, 0);

        season[0] = 0xAA5500;
        assertSame(TintTable.Change.NONE, table.update(3, 2, source, PERIOD_NANOS - 1));
        assertEquals(0xFF00AA02, table.table()[2 * STRIDE + 1]);

        assertSame(TintTable.Change.CHANGED, table.update(3, 2, source, PERIOD_NANOS));
        assertEquals(0xFFAA5502, table.table()[2 * STRIDE + 1]);
        assertEquals(0xFFFFFFFF, table.table()[2 * STRIDE + 2]);
        assertEquals(3 * STRIDE, table.length());
    }

    /** The second change reads into the array the first one swapped out. */
    @Test
    void twoChangesInARowKeepTheLatestTints() {
        int[] season = {0x00AA00};
        TintTable table = new TintTable(STRIDE, PERIOD_NANOS);
        table.followChanges();
        TintTable.Source source = (slot, kind) -> 0xFF000000 | season[0] + kind;
        table.update(2, 3, source, 0);
        season[0] = 0x00BB00;
        assertSame(TintTable.Change.CHANGED, table.update(2, 3, source, PERIOD_NANOS));
        season[0] = 0x00CC00;
        assertSame(TintTable.Change.CHANGED, table.update(2, 3, source, 2 * PERIOD_NANOS));
        assertEquals(0xFF00CC02, table.table()[STRIDE + 2]);
        assertSame(TintTable.Change.NONE, table.update(2, 3, source, 3 * PERIOD_NANOS));
    }

    /** New slots after a change grow the table; the next read must cover them. */
    @Test
    void slotsAddedAfterAChangeAreReadToo() {
        int[] season = {0x00AA00};
        TintTable table = new TintTable(STRIDE, PERIOD_NANOS);
        table.followChanges();
        TintTable.Source source = (slot, kind) -> 0xFF000000 | season[0] + slot;
        table.update(2, 1, source, 0);
        season[0] = 0x00BB00;
        assertSame(TintTable.Change.CHANGED, table.update(2, 1, source, PERIOD_NANOS));
        assertSame(TintTable.Change.BUILT, table.update(9, 1, source, PERIOD_NANOS + 1));
        season[0] = 0x00CC00;
        assertSame(TintTable.Change.CHANGED, table.update(9, 1, source, 2 * PERIOD_NANOS + 1));
        assertEquals(0xFF00CC08, table.table()[8 * STRIDE]);
        assertEquals(9 * STRIDE, table.length());
    }

    @Test
    void tintsThatStayTheSameAfterThePeriodNeedNoUpload() {
        TintTable table = new TintTable(STRIDE, PERIOD_NANOS);
        table.followChanges();
        table.update(3, 2, TintTableTest::tint, 0);
        assertSame(TintTable.Change.NONE, table.update(3, 2, TintTableTest::tint, PERIOD_NANOS));
        assertSame(TintTable.Change.NONE, table.update(3, 2, TintTableTest::tint, 2 * PERIOD_NANOS));
        assertEquals(tint(1, 1), table.table()[STRIDE + 1]);
    }

    /** The game's own resolvers give the same colors for good: no read after the build (ADR-194). */
    @Test
    void tintsNotFollowedAreNeverReadAgainButStillBuilt() {
        TintTable table = new TintTable(STRIDE, PERIOD_NANOS);
        table.update(3, 2, TintTableTest::tint, 0);
        TintTable.Source asked = (slot, kind) -> {
            throw new AssertionError("asked again");
        };
        assertSame(TintTable.Change.NONE, table.update(3, 2, asked, PERIOD_NANOS));
        assertSame(TintTable.Change.NONE, table.update(3, 2, asked, 50 * PERIOD_NANOS));
        assertSame(TintTable.Change.BUILT, table.update(4, 2, TintTableTest::tint, 51 * PERIOD_NANOS));
        table.reset();
        assertSame(TintTable.Change.BUILT, table.update(4, 2, TintTableTest::tint, 52 * PERIOD_NANOS));
        assertEquals(tint(3, 1), table.table()[3 * STRIDE + 1]);
    }

    /** Following starts with a build at the next update, so a deadline set by an unfollowed build never delays it. */
    @Test
    void followingTakesTheTintsAtOnceWhateverTheClock() {
        int[] season = {0x00AA00};
        TintTable table = new TintTable(STRIDE, PERIOD_NANOS);
        TintTable.Source source = (slot, kind) -> 0xFF000000 | season[0];
        table.update(2, 1, source, 0);
        season[0] = 0xAA5500;
        table.followChanges();
        assertSame(TintTable.Change.BUILT, table.update(2, 1, source, -5_000));
        assertEquals(0xFFAA5500, table.table()[STRIDE]);
        season[0] = 0x00BB00;
        assertSame(TintTable.Change.CHANGED, table.update(2, 1, source, -5_000 + PERIOD_NANOS));
    }

    /** The game's resolvers, under their dev and production names (Fabric's intermediary ones), against a mod's. */
    @Test
    void onlyTheGamesOwnClassesAreTheGames() {
        assertTrue(TintTable.isGameClass("net.minecraft.client.renderer.BiomeColors$$Lambda/0x00000000193eccd8"));
        assertTrue(TintTable.isGameClass("net.minecraft.class_1163$$Lambda$12/0x0000015e15e9f060"));
        assertFalse(TintTable.isGameClass(
                "com.teamtea.eclipticseasons.client.color.season.BiomeColorsHandler$$Lambda/0x00000000193eccd8"));
        assertFalse(TintTable.isGameClass("net.minecraftforge.client.SomeResolver"));
    }
}
