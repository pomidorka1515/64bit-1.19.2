package net.minecraft.core;

import net.minecraft.client.renderer.ClientHotspotPerformanceProbe;

/** Escaping immutable coordinates: includes cache hits, misses, and moving cursors. */
public final class MutableCoordinateHotspotProbe {
    private static final int OPERATIONS = 100000;
    private static final Int1088[] RESULTS = new Int1088[256];

    public static void main(String[] args) {
        for (int bits : new int[] {0, 64, 160, 1024})
            for (int sign : new int[] {1, -1}) {
                Int1088 base = (bits == 0 ? Int1088.fromLong(100000) : Int1088.ONE.shiftLeftSaturated(bits)).multiplySaturated(sign);
                BlockPos origin = new BlockPos(base, 64, base.negate());
                BlockPos.MutableBlockPos repeated = origin.mutable();
                BlockPos.MutableBlockPos cursor = origin.mutable();
                long[][] words = new long[256][Int1088.LIMBS];
                for (int i = 0; i < words.length; ++i) base.addSaturated(i).copyFixed(words[i], 0);
                int length = base.limbCount();
                String label = "mutable-coordinate bits=" + bits + " sign=" + sign;
                ClientHotspotPerformanceProbe.measure(
                        label + " repeated-read",
                        OPERATIONS,
                        () -> {
                            long sum = 0;
                            for (int i = 0; i < OPERATIONS; ++i) {
                                Int1088 value = repeated.getX();
                                RESULTS[i & 255] = value;
                                sum += value.lowLimb();
                            }
                            return sum;
                        });
                ClientHotspotPerformanceProbe.measure(
                        label + " moving-neighbors",
                        OPERATIONS,
                        () -> {
                            long sum = 0;
                            for (int i = 0; i < OPERATIONS; ++i) {
                                cursor.setWithOffset(origin, i & 15, 0, (i >>> 4) & 15);
                                Int1088 x = cursor.getX(), z = cursor.getZ();
                                RESULTS[i & 255] = x;
                                RESULTS[(i + 1) & 255] = z;
                                sum += x.lowLimb() + z.lowLimb();
                            }
                            return sum;
                        });
                ClientHotspotPerformanceProbe.measure(
                        label + " fromLimbs-local",
                        OPERATIONS,
                        () -> {
                            long sum = 0;
                            for (int i = 0; i < OPERATIONS; ++i) {
                                Int1088 value = Int1088.fromLimbs(words[i & 255], 0, length);
                                RESULTS[i & 255] = value;
                                sum += value.lowLimb();
                            }
                            return sum;
                        });
                ClientHotspotPerformanceProbe.measure(
                        label + " fromLimbs-stream",
                        OPERATIONS,
                        () -> {
                            long sum = 0;
                            long[] source = words[0];
                            for (int i = 0; i < OPERATIONS; ++i) {
                                source[0] = sign * (100000L + i);
                                Int1088 value = Int1088.fromLimbs(source, 0, length);
                                RESULTS[i & 255] = value;
                                sum += value.lowLimb();
                            }
                            return sum;
                        });
            }
    }
}
