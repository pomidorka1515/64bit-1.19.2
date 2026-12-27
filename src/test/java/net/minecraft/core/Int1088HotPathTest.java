package net.minecraft.core;

import static net.minecraft.core.Int1088Test.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class Int1088HotPathTest {
    @Test
    void boundedIndicesMatchOracleAcrossSignedAndUnsignedSeams() {
        for (BigInteger boundary : boundaries()) {
            BigInteger base = boundary.shiftRight(4).shiftLeft(4);
            Int1088 first = value(base);
            BigInteger end = clamp(base.add(BigInteger.valueOf(63)));
            Int1088 last = value(end);
            long size = end.subtract(base).longValueExact() + 1;
            for (int offset = -17; offset <= 80; ++offset) {
                BigInteger query = clamp(base.add(BigInteger.valueOf(offset)));
                checkIndex(query, base, first, last, size);
                // Same low word is not sufficient evidence of a local coordinate.
                checkIndex(clamp(query.add(BigInteger.ONE.shiftLeft(128))), base, first, last, size);
                checkIndex(clamp(query.subtract(BigInteger.ONE.shiftLeft(128))), base, first, last, size);
            }
        }
    }

    private static void checkIndex(BigInteger query, BigInteger base, Int1088 first, Int1088 last, long size) {
        BigInteger delta = query.subtract(base);
        int expected = delta.signum() >= 0 && delta.compareTo(BigInteger.valueOf(size)) < 0
                ? delta.intValueExact() >>> 4 : -1;
        Int1088 coordinate = value(query);
        assertEquals(expected, coordinate.boundedSectionIndex(first, last, size));
        long[] words = new long[Int1088.LIMBS];
        coordinate.copyFixed(words, 0);
        assertEquals(expected, Int1088.boundedSectionIndex(words, coordinate.limbCount(), first, last, size));
    }

    @Test
    void repeatedArithmeticReusesImmutableSnapshots() {
        assertSame(Int1088.fromLong(12345), Int1088.fromLong(12345));
        for (int bits : new int[] {160, 1024}) {
            Int1088 base = Int1088.ONE.shiftLeftSaturated(bits);
            Int1088 shifted = base.shiftRight(4);
            assertSame(shifted, base.shiftRight(4));
            Int1088 added = base.addSaturated(23);
            assertSame(added, base.addSaturated(23));
            // Reuse and evict the worker's scratch/cache entries at different widths.
            for (int i = 1; i <= 5000; ++i) {
                base.addSaturated(-i);
                base.shiftRight(i % 1088);
            }
            exact(BigInteger.ONE.shiftLeft(bits - 4), shifted);
            exact(BigInteger.ONE.shiftLeft(bits).add(BigInteger.valueOf(23)), added);
            exact(BigInteger.ONE.shiftLeft(bits), base);
        }
    }
}
