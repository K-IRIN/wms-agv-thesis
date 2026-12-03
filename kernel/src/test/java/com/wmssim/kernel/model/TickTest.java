package com.wmssim.kernel.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TickTest {

    @Test
    void rejectsNegativeTick() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> new Tick(-1));
        assertTrue(error.getMessage().contains("-1"), "异常信息应包含非法值");
    }

    @Test
    void nextIncrementsByOne() {
        assertEquals(1, Tick.zero().next().value());
        assertEquals(new Tick(42), new Tick(41).next());
    }

    @Test
    void comparesByValue() {
        assertTrue(new Tick(1).compareTo(new Tick(2)) < 0);
        assertEquals(0, new Tick(7).compareTo(new Tick(7)));
    }
}
