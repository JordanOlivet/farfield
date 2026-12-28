package io.lakio.farfield.core.util;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RenewedTest {

    private final AtomicInteger made = new AtomicInteger();

    @Test
    void aValueServesItsUsesThenAnotherIsMade() {
        Renewed<Integer> renewed = new Renewed<>(3, made::incrementAndGet);
        assertEquals(0, made.get(), "made before its first use");
        int[] seen = new int[7];
        for (int i = 0; i < seen.length; i++) {
            seen[i] = renewed.next();
        }
        assertArrayEquals(new int[]{1, 1, 1, 2, 2, 2, 3}, seen);
    }

    @Test
    void aDroppedValueIsNotHandedOutAgain() {
        Renewed<Integer> renewed = new Renewed<>(3, made::incrementAndGet);
        renewed.next();
        renewed.drop();
        assertEquals(2, renewed.next());
        assertEquals(2, renewed.next());
        assertEquals(2, renewed.next());
        assertEquals(3, renewed.next(), "a new value has all its uses");
    }

    @Test
    void aFailedMakingIsTriedAgain() {
        Renewed<Integer> renewed = new Renewed<>(2, () -> {
            if (made.incrementAndGet() == 1) {
                throw new IllegalStateException("planted");
            }
            return made.get();
        });
        assertThrows(IllegalStateException.class, renewed::next);
        assertEquals(2, renewed.next());
    }
}
