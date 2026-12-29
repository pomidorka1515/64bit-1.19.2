package net.minecraft.core;

import static net.minecraft.core.Int1088Test.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import java.util.Random;
import org.junit.jupiter.api.Test;

class Int1088LimbRegressionTest {
    @Test
    void localDifferenceAcrossInlineWidthTransitionUsesVirtualSignWords() {
        Int1088 narrow = Int1088.fromLong(Long.MAX_VALUE);
        Int1088 wide = narrow.addSaturated(2);
        assertEquals(-2, Int1088Math.signedDifferenceAsLong(narrow, wide));
        assertEquals(2, Int1088Math.signedDifferenceAsLong(wide, narrow));
        // These share the high word despite having different canonical widths.
        Int1088 unsignedLow = Int1088.of(Long.MIN_VALUE, 0);
        assertEquals(Long.MIN_VALUE + 1, Int1088Math.signedDifferenceAsLong(Int1088.ONE, unsignedLow));
        assertEquals(Long.MAX_VALUE, Int1088Math.signedDifferenceAsLong(unsignedLow, Int1088.ONE));
    }

    @Test
    void accessorAndCallerOperationsMatchBigIntegerAtEveryWidth() {
        Random random = new Random(1088194);
        for (int length = 1; length <= Int1088.LIMBS; ++length) {
            for (int iteration = 0; iteration < 100; ++iteration) {
                long[] words = new long[length];
                for (int i = 0; i < length; ++i) words[i] = random.nextLong();
                Int1088 a = Int1088.of(words);
                BigInteger expected = new BigInteger(a.toDecimalString());
                for (int i = 0; i < Int1088.LIMBS; ++i) {
                    assertEquals(expected.shiftRight(i * 64).longValue(), a.limbUnchecked(i));
                    assertEquals(a.limbUnchecked(i), a.limb(i));
                }
                Int1088 copy = a.copy();
                assertEquals(0, a.compareTo(copy));
                for (int shift : new int[] {1, 4, 63, 64, 65, 127, 128, 129, 1024, 1087, 1088}) {
                    exact(expected.shiftRight(shift), a.shiftRight(shift));
                    if (shift < 64) {
                        Int1088 shifted = value(expected.shiftRight(shift));
                        assertTrue(shifted.equalsShiftedRight(a, shift));
                        assertFalse(shifted.addSaturated(1).equalsShiftedRight(a, shift));
                    }
                }
                for (int width : new int[] {1, 2, length, Int1088.LIMBS}) {
                    long[] other = new long[width];
                    for (int i = 0; i < width; ++i) other[i] = random.nextLong();
                    Int1088 b = Int1088.of(other);
                    BigInteger rhs = new BigInteger(b.toDecimalString());
                    assertEquals(Integer.signum(expected.compareTo(rhs)), Integer.signum(a.compareTo(b)));
                    exact(expected.and(rhs), a.and(b));
                    exact(expected.or(rhs), a.or(b));
                    exact(expected.xor(rhs), a.xor(b));
                    long[] out = new long[Int1088.LIMBS];
                    int size = Int1088Math.addSaturated(a, b, out);
                    exact(clamp(expected.add(rhs)), Int1088.fromLimbs(out, 0, size));
                    size = Int1088Math.subtractSaturated(a, b, out);
                    exact(clamp(expected.subtract(rhs)), Int1088.fromLimbs(out, 0, size));
                }
            }
        }
    }

    @Test
    void sectionMatchingRetainsHighWordsAndSignedWidthTransitions() {
        for (int bit = 63; bit < Int1088.BITS - 1; ++bit) {
            for (int sign : new int[] {-1, 1}) {
                for (int offset : new int[] {-17, -1, 0, 1, 17}) {
                    Int1088 block = value(BigInteger.ONE.shiftLeft(bit).multiply(BigInteger.valueOf(sign)).add(BigInteger.valueOf(offset)));
                    Int1088 section = block.shiftRight(4);
                    BlockPos pos = new BlockPos(block, 0, block);
                    assertTrue(SectionPos.matchesBlockCoordinate(section, pos, true));
                    assertTrue(SectionPos.matchesBlockCoordinate(section, pos.mutable(), false));
                    assertFalse(SectionPos.matchesBlockCoordinate(section.addSaturated(1), pos, true));
                }
            }
        }
    }
}
