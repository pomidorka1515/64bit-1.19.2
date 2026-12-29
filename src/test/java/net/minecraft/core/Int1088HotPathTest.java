package net.minecraft.core;

import static net.minecraft.core.Int1088Test.*;
import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.math.BigInteger;
import java.util.Arrays;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class Int1088HotPathTest {
    private static volatile Int1088 sink;

    @Test
    void warmedTwoLimbArithmeticDoesNotAllocatePerOperation() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        Int1088 base = Int1088.ONE.shiftLeftSaturated(90);
        for (int i = 0; i < 100_000; ++i) pairOperations(base);
        long thread = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 10_000; ++i) pairOperations(base);
        long allocated = bean.getThreadAllocatedBytes(thread) - before;
        assertTrue(allocated < 1024, "Repeated two-limb arithmetic allocated " + allocated + " bytes");
    }

    private static void pairOperations(Int1088 base) {
        sink = base.addSaturated(37);
        sink = base.shiftRight(4);
        sink = base.not();
        sink = base.xor(Int1088.ONE);
    }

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
        int expected = delta.signum() >= 0 && delta.compareTo(BigInteger.valueOf(size)) < 0 ? delta.intValueExact() >>> 4 : -1;
        Int1088 coordinate = value(query);
        assertEquals(expected, coordinate.boundedSectionIndex(first, last, size));
        long[] words = new long[Int1088.LIMBS];
        coordinate.copyFixed(words, 0);
        assertEquals(expected, Int1088.boundedSectionIndex(words, coordinate.limbCount(), first, last, size));
    }

    @Test
    void repeatedArithmeticReusesImmutableSnapshots() {
        assertSame(Int1088.fromLong(12345), Int1088.fromLong(12345));
        for (int bits : new int[] {64, 80, 127, 160, 1024}) {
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

    @Test
    void twoLimbOperationsReuseCanonicalSnapshots() {
        for (int bits : new int[] {63, 64, 80, 126, 127}) {
            for (int sign : new int[] {-1, 1}) {
                Int1088 base = value(BigInteger.ONE.shiftLeft(bits).multiply(BigInteger.valueOf(sign)));
                Int1088 mask = value(BigInteger.ONE.shiftLeft(100).subtract(BigInteger.ONE));
                Int1088 added = base.addSaturated(37);
                assertSame(added, base.addSaturated(37));
                Int1088 shifted = base.shiftRight(1);
                assertSame(shifted, base.shiftRight(1));
                Int1088 inverted = base.not();
                assertSame(inverted, base.not());
                Int1088 and = base.and(mask);
                assertSame(and, base.and(mask));
                Int1088 or = base.or(mask);
                assertSame(or, base.or(mask));
                Int1088 xor = base.xor(mask);
                assertSame(xor, base.xor(mask));
                long[] words = new long[Int1088.LIMBS + 2];
                added.copyFixed(words, 2);
                assertSame(added, Int1088.fromLimbs(words, 2, Int1088.LIMBS));
                Arrays.fill(words, 0L);
                exact(BigInteger.ONE.shiftLeft(bits).multiply(BigInteger.valueOf(sign)).add(BigInteger.valueOf(37)), added);
            }
        }
    }

    @Test
    void wideBitwiseCancellationReusesNarrowConstants() {
        for (int bits : new int[] {127, 160, 1024}) {
            Int1088 base = Int1088.ONE.shiftLeftSaturated(bits);
            assertSame(Int1088.ZERO, base.xor(base));
            assertSame(Int1088.ZERO, base.and(Int1088.ZERO));
            assertSame(Int1088.ONE, base.addSaturated(1).and(Int1088.ONE));
            assertSame(Int1088.fromLong(-1), base.or(Int1088.fromLong(-1)));
        }
    }

    @Test
    void copyingInlineAxesDoesNotMaterializeCoordinateObjects() throws Exception {
        var xValue = Vec3i.class.getDeclaredField("xValue");
        var zValue = Vec3i.class.getDeclaredField("zValue");
        xValue.setAccessible(true);
        zValue.setAccessible(true);
        for (long x : new long[] {0, -1, 123456789, Long.MIN_VALUE, Long.MAX_VALUE}) {
            Vec3i position = new Vec3i(x, 73, ~x);
            long[] words = new long[Int1088.LIMBS + 1];
            words[Int1088.LIMBS] = 73;
            position.copyX(words);
            assertEquals(x, words[0]);
            for (int i = 1; i < Int1088.LIMBS; ++i) assertEquals(x >> 63, words[i]);
            position.copyZ(words);
            assertEquals(~x, words[0]);
            for (int i = 1; i < Int1088.LIMBS; ++i) assertEquals(~x >> 63, words[i]);
            assertEquals(73, words[Int1088.LIMBS]);
            assertNull(xValue.get(position));
            assertNull(zValue.get(position));
            assertThrows(IndexOutOfBoundsException.class, () -> position.copyX(new long[16]));
        }
    }
}
