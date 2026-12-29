package net.minecraft.core;

import java.util.Random;
import net.minecraft.client.renderer.HotspotMeasurement;

/** Deterministic accessor and caller workloads; run with int1088LimbPerformanceProbe. */
public final class Int1088LimbPerformanceProbe {
    private static final int COUNT = 1024;
    private static final int OPS = COUNT * 256;
    private static final Int1088[] VALUES = new Int1088[COUNT];
    private static final Int1088[] NEAR = new Int1088[COUNT];
    private static final long[] OUT = new long[Int1088.LIMBS];

    public static void main(String[] args) {
        Random random = new Random(1088194);
        for (int length : new int[] {1, 2, 3, 9, 17}) {
            for (int i = 0; i < COUNT; ++i) {
                long[] words = new long[length];
                for (int j = 0; j < length; ++j) words[j] = random.nextLong();
                VALUES[i] = Int1088.of(words);
                NEAR[i] = VALUES[i].addSaturated(i - COUNT / 2);
            }
            for (int operation = 0; operation < 8; ++operation) {
                final int op = operation;
                String label = new String[] {"limb scan", "sum", "compare nearby", "distance far", "distance nearby", "shift right", "bitwise", "section match"}[op];
                HotspotMeasurement.measure(label + ", length=" + length, OPS, () -> run(op));
            }
        }
    }

    private static long run(int operation) {
        long sum = 0;
        for (int i = 0; i < OPS; ++i) {
            int slot = i & (COUNT - 1);
            Int1088 a = VALUES[slot], b = VALUES[(slot + 1) & (COUNT - 1)];
            switch (operation) {
                case 0:
                    for (int j = 0; j < Int1088.LIMBS; ++j) sum += a.limbUnchecked(j);
                    break;
                case 1:
                    sum += Int1088Math.addSaturated(a, b, OUT) + OUT[0];
                    break;
                case 2:
                    sum += a.compareTo(NEAR[slot]);
                    break;
                case 3:
                    sum += Int1088Math.signedDifferenceAsLong(a, b);
                    break;
                case 4:
                    sum += Int1088Math.signedDifferenceAsLong(a, NEAR[slot]);
                    break;
                case 5:
                    sum += a.shiftRight(4).lowLimb();
                    break;
                case 6:
                    sum += a.xor(b).lowLimb();
                    break;
                case 7:
                    sum += SectionPos.matchesBlockCoordinate(a.shiftRight(4), new BlockPos(a, 0, a), true) ? 1 : 0;
                    break;
                default:
                    throw new AssertionError();
            }
        }
        return sum;
    }
}
