package my.celium.org.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class SearchTest {
    @Test
    void offsetsAreCompleteAndNearestFirst() {
        Set<Integer> seen = new HashSet<>();
        int last = 0;
        for (int packed : BlockUtil.Offsets.NEAREST_FIRST) {
            int x = BlockUtil.Offsets.x(packed);
            int y = BlockUtil.Offsets.y(packed);
            int z = BlockUtil.Offsets.z(packed);
            assertTrue(Math.abs(x) <= 16 && Math.abs(y) <= 16 && Math.abs(z) <= 16);
            int distance = x * x + y * y + z * z;
            assertTrue(distance >= last);
            last = distance;
            assertTrue(seen.add(packed));
        }
        assertEquals(33 * 33 * 33, seen.size());
    }

    @Test
    void radiiAreAlwaysFinite() {
        assertEquals(0, EntityUtil.clamp(-5));
        assertEquals(0, EntityUtil.clamp(Double.NaN));
        assertEquals(8.5, EntityUtil.clamp(8.5));
        assertEquals(1024, EntityUtil.clamp(Double.POSITIVE_INFINITY));
    }
}
