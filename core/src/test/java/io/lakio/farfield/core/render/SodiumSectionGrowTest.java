package io.lakio.farfield.core.render;

import org.junit.jupiter.api.Test;

import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SodiumSectionGrowTest {

    @Test
    void sodium06AddsSixteenSoItsSectionsAreNotGrown() {
        assertEquals(OptionalInt.of(0), SodiumSectionGrow.fromUpperBounds(new int[] {16, 16, 16}));
    }

    @Test
    void sodium08AddsSeventeenSoItsSectionsAreGrownByOneBlock() {
        assertEquals(OptionalInt.of(1), SodiumSectionGrow.fromUpperBounds(new int[] {17, 17, 17}));
    }

    @Test
    void noCallReadsAsUnknown() {
        assertEquals(OptionalInt.empty(), SodiumSectionGrow.fromUpperBounds(new int[0]));
    }

    @Test
    void callsThatDisagreeReadAsUnknown() {
        assertEquals(OptionalInt.empty(), SodiumSectionGrow.fromUpperBounds(new int[] {16, 17, 16}));
    }

    @Test
    void aCallWhoseConstantWasNotReadReadsAsUnknown() {
        assertEquals(OptionalInt.empty(), SodiumSectionGrow.fromUpperBounds(new int[] {SodiumSectionGrow.UNREAD, 17, 17}));
    }

    @Test
    void aConstantOutsideASectionsSizeReadsAsUnknown() {
        assertEquals(OptionalInt.empty(), SodiumSectionGrow.fromUpperBounds(new int[] {48, 48, 48}));
        assertEquals(OptionalInt.empty(), SodiumSectionGrow.fromUpperBounds(new int[] {8, 8, 8}));
    }
}
