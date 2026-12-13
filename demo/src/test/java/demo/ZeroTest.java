package demo;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ZeroTest {
    @Test void acceptsZero() {
        assertEquals(0, new Price(0).cents());
    }
}
