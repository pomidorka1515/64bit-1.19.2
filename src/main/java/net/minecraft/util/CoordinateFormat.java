package net.minecraft.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import net.minecraft.core.Int1088;
import net.minecraft.world.phys.SectorVec3;

/** Shared exact chat formatting and bounded debug-overlay formatting. */
public final class CoordinateFormat {
    private static final Int1088 LIMIT = Int1088.ONE.shiftLeftSaturated(127);
    private static final Int1088 NEGATIVE_LIMIT = LIMIT.negate();

    private CoordinateFormat() {}

    public static boolean abbreviated(Int1088 value) {
        return value.compareTo(LIMIT) > 0 || value.compareTo(NEGATIVE_LIMIT) < 0;
    }

    public static boolean abbreviated(Int1088 block, double fraction) {
        return abbreviated(block) || block.equals(LIMIT) && fraction > 0;
    }

    public static String overlayInteger(Int1088 value) {
        return abbreviated(value) ? scientific(value, 0) : value.toDecimalString();
    }

    public static String overlayCoordinate(Int1088 block, double fraction) {
        return abbreviated(block, fraction) ? scientific(block, fraction) : coordinate(block, fraction);
    }

    private static String scientific(Int1088 block, double fraction) {
        // Abbreviated values have at least 39 decimal digits. Their fractional
        // block cannot affect eight significant digits except at a negative tie.
        String decimal = block.toDecimalString();
        boolean negative = decimal.charAt(0) == '-';
        int start = negative ? 1 : 0;
        int exponent = decimal.length() - start - 1;
        int significand = 0;
        for (int i = start; i < start + 8; ++i) significand = significand * 10 + decimal.charAt(i) - '0';
        char next = decimal.charAt(start + 8);
        boolean roundUp = next >= '5';
        if (negative && fraction > 0 && next == '5') {
            // |block + fraction| lies just below the integer magnitude.
            roundUp = false;
            for (int i = start + 9; i < decimal.length(); ++i) {
                if (decimal.charAt(i) != '0') {
                    roundUp = true;
                    break;
                }
            }
        }
        if (roundUp && ++significand == 100000000) {
            significand = 10000000;
            ++exponent;
        }
        String digits = Integer.toString(significand);
        return (negative ? "-" : "") + digits.charAt(0) + "." + digits.substring(1) + "e" + exponent;
    }

    private static BigDecimal decimal(Int1088 block, double fraction) {
        return new BigDecimal(block.toDecimalString()).add(BigDecimal.valueOf(fraction));
    }

    public static String coordinate(Int1088 block, double fraction) {
        return decimal(block, fraction).setScale(3, RoundingMode.HALF_UP).toPlainString();
    }

    public static String y(double value) {
        return BigDecimal.valueOf(value).setScale(5, RoundingMode.HALF_UP).toPlainString();
    }

    private static String fraction(double value) {
        return (Double.doubleToRawLongBits(value) < 0 ? "" : "+") + BigDecimal.valueOf(value).setScale(7, RoundingMode.HALF_UP).toPlainString();
    }

    public static String subPosition(SectorVec3 position) {
        return "SubPos [X: " + fraction(position.subX()) + ", Y: " + fraction(position.subY()) + ", Z: " + fraction(position.subZ()) + "]";
    }
}
