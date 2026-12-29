package net.minecraft.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.Random;
import java.util.stream.IntStream;

class Int1088DecimalFormattingTest {
    @Test
    void matchesBigIntegerAcrossTheSignedDomain() {
        Random random = new Random(1088);
        for (int bits = 1; bits <= 1087; ++bits) {
            BigInteger value = new BigInteger(bits, random);
            check(value);
            check(value.negate());
        }
        check(BigInteger.ONE.shiftLeft(1087).negate());
        check(BigInteger.ONE.shiftLeft(1087).subtract(BigInteger.ONE));
    }

    @Test
    void padsEmptyGroupsAndDoesNotRetainPreviousDigits() {
        for (int exponent = 0; exponent <= 324; exponent += 9) {
            BigInteger power = BigInteger.TEN.pow(exponent);
            for (int delta = -1; delta <= 1; ++delta) {
                BigInteger value = power.add(BigInteger.valueOf(delta));
                check(value);
                check(value.negate());
            }
        }
    }

    @Test
    void sharedValuesCanBeFormattedConcurrently() {
        Int1088 value = Int1088.MAX;
        String expected = BigInteger.ONE.shiftLeft(1087).subtract(BigInteger.ONE).toString();
        IntStream.range(0, 1000).parallel().forEach(i -> assertEquals(expected, value.toDecimalString()));
    }

    private static void check(BigInteger expected) {
        Int1088 value = Int1088.parseDecimal(expected.toString());
        String actual = value.toDecimalString();
        // Exercise buffer reuse with a different length before checking the result.
        Int1088.MIN.toDecimalString();
        assertEquals(expected.toString(), actual);
        assertEquals(actual, value.toString());
    }
}
