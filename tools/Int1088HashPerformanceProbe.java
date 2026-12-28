package net.minecraft.core;

import net.minecraft.client.renderer.HotspotMeasurement;

import java.util.Random;

/** Run via ./gradlew int1088HashPerformanceProbe, or as part of the hotspot suite. */
public final class Int1088HashPerformanceProbe {
    private static final int COUNT = 4096;
    private static final int OPS = COUNT * 128;
    private static final long[][] WORDS = new long[COUNT][17];

    public static void main(String[] args) {
        Random random = new Random(1088);
        for (int length : new int[] {1, 2, 3, 9, 17}) {
            for (long[] words : WORDS) {
                for (int i = 0; i < length; ++i) words[i] = random.nextLong();
                for (int i = length; i < 17; ++i) words[i] = words[length - 1] >> 63;
            }
            if (length == 1)
                HotspotMeasurement.measure(
                        "hash(long)",
                        OPS,
                        () -> {
                            long sum = 0;
                            for (int i = 0; i < OPS; ++i) sum += Int1088Math.hash(WORDS[i & (COUNT - 1)][0]);
                            return sum;
                        });
            HotspotMeasurement.measure("hash(view), length=" + length, OPS, () -> run(length));
            HotspotMeasurement.measure("hash(padded), significant=" + length, OPS, () -> run(17));
        }
    }

    private static long run(int length) {
        long sum = 0;
        for (int i = 0; i < OPS; ++i) sum += Int1088Math.hash(WORDS[i & (COUNT - 1)], 0, length);
        return sum;
    }
}
