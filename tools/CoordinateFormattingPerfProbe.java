package net.minecraft.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import net.minecraft.client.renderer.HotspotMeasurement;
import net.minecraft.util.CoordinateFormat;

/** Decimal formatting allocation probe; no running client required. */
public final class CoordinateFormattingPerfProbe {
    private static volatile String sink;

    public static void main(String[] args) {
        for (int bits : new int[] {32, 160, 512, 1024}) {
            Int1088 value = Int1088.ONE.shiftLeftSaturated(bits).add(Int1088.ONE).negate();
            HotspotMeasurement.measure("decimal-" + bits, 20_000, () -> {
                long checksum = 0;
                for (int i = 0; i < 20_000; ++i) {
                    sink = value.toDecimalString();
                    checksum += sink.hashCode();
                }
                return checksum;
            });
        }
        DecimalFormat reference = new DecimalFormat("0.0000000E0", DecimalFormatSymbols.getInstance(Locale.ROOT));
        reference.setRoundingMode(RoundingMode.HALF_UP);
        for (int bits : new int[] {160, 512, 1024}) {
            Int1088 value = Int1088.ONE.shiftLeftSaturated(bits).negate();
            for (boolean legacy : new boolean[] {true, false}) {
                HotspotMeasurement.measure("overlay-" + bits + (legacy ? "-reference" : "-optimized"), 20_000, () -> {
                    long checksum = 0;
                    for (int i = 0; i < 20_000; ++i) {
                        sink = overlay(value, reference, legacy);
                        checksum += sink.hashCode();
                    }
                    return checksum;
                });
            }
        }
    }

    private static String overlay(Int1088 value, DecimalFormat reference, boolean legacy) {
        return legacy
                ? reference.format(new BigDecimal(value.toDecimalString()).add(BigDecimal.valueOf(0.5))).replace('E', 'e')
                : CoordinateFormat.overlayCoordinate(value, 0.5);
    }
}
