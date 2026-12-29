package net.minecraft.util;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.math.BigInteger;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Random;
import net.minecraft.core.Int1088;
import org.junit.jupiter.api.Test;

class CoordinateFormatTest {
    @Test
    void scientificMatchesDecimalReferenceIncludingNegativeTiesAndExponentCarry() {
        DecimalFormat reference = new DecimalFormat("0.0000000E0", DecimalFormatSymbols.getInstance(Locale.ROOT));
        reference.setRoundingMode(RoundingMode.HALF_UP);
        Random random = new Random(1729);
        for (int i = 0; i < 2000; ++i) {
            BigInteger magnitude = new BigInteger(128 + random.nextInt(959), random).setBit(127);
            checkScientific(reference, magnitude, random.nextDouble());
            checkScientific(reference, magnitude.negate(), random.nextDouble());
        }
        for (String leading : new String[] {"123456745", "999999995", "100000005"}) {
            BigInteger tie = new BigInteger(leading + "0".repeat(40));
            for (int delta = -1; delta <= 1; ++delta) {
                BigInteger value = tie.add(BigInteger.valueOf(delta));
                for (double fraction : new double[] {0, Double.MIN_VALUE, 0.5, Math.nextDown(1.0)}) {
                    checkScientific(reference, value, fraction);
                    checkScientific(reference, value.negate(), fraction);
                }
            }
        }
        checkScientific(reference, new BigInteger(Int1088.MIN.toDecimalString()), 0.5);
        checkScientific(reference, new BigInteger(Int1088.MAX.toDecimalString()), 0.5);
    }

    private static void checkScientific(DecimalFormat reference, BigInteger value, double fraction) {
        Int1088 block = Int1088.parseDecimal(value.toString());
        assertEquals(reference.format(new BigDecimal(value)).replace('E', 'e'), CoordinateFormat.overlayInteger(block));
        BigDecimal exact = new BigDecimal(value).add(BigDecimal.valueOf(fraction));
        assertEquals(reference.format(exact).replace('E', 'e'), CoordinateFormat.overlayCoordinate(block, fraction), () -> value + " + " + fraction);
    }

    @Test
    void exactDisplayFormattingRetainsEveryCoordinateDigit() {
        for (Int1088 block : new Int1088[] {Int1088.MIN, Int1088.MAX, Int1088.ONE.shiftLeftSaturated(512), Int1088.fromLong(-1), Int1088.ZERO}) {
            for (double fraction : new double[] {0, 0.0005, 0.5, 0.9995, Math.nextDown(1.0)}) {
                String expected = new BigDecimal(block.toDecimalString()).add(BigDecimal.valueOf(fraction)).setScale(3, RoundingMode.HALF_UP).toPlainString();
                assertEquals(expected, CoordinateFormat.coordinate(block, fraction));
            }
        }
    }

    @Test
    void cutoffIsStrictAndSymmetric() {
        Int1088 limit = Int1088.ONE.shiftLeftSaturated(127);
        assertFalse(CoordinateFormat.abbreviated(limit));
        assertFalse(CoordinateFormat.abbreviated(limit.negate()));
        assertFalse(CoordinateFormat.abbreviated(limit.negate(), 0.5));
        assertTrue(CoordinateFormat.abbreviated(limit, 0.5));
        assertTrue(CoordinateFormat.abbreviated(limit.addSaturated(Int1088.ONE)));
        assertTrue(CoordinateFormat.abbreviated(limit.negate().subtractSaturated(Int1088.ONE), 0.5));
        assertEquals(limit.toDecimalString(), CoordinateFormat.overlayInteger(limit));
    }

    @Test
    void scientificHasSevenDecimalPlacesAndSupportsBeyondDoubleRange() {
        assertEquals("1.7014118e38", CoordinateFormat.overlayInteger(Int1088.ONE.shiftLeftSaturated(127).addSaturated(Int1088.ONE)));
        assertEquals("5.1231234e40", CoordinateFormat.overlayInteger(Int1088.parseDecimal("51231234000000000000000000000000000000000")));
        assertTrue(CoordinateFormat.overlayInteger(Int1088.MAX).matches("[1-9]\\.[0-9]{7}e[0-9]+"));
        assertTrue(CoordinateFormat.overlayInteger(Int1088.MIN).matches("-[1-9]\\.[0-9]{7}e[0-9]+"));
    }
}
