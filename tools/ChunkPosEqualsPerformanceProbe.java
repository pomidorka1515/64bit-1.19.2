package net.minecraft.world.level;

import net.minecraft.client.renderer.HotspotMeasurement;
import net.minecraft.core.Int1088;

/** Prebuilt keys only: timing and allocation counters cover comparisons/lookups, not setup. */
public final class ChunkPosEqualsPerformanceProbe {
    private static final int COUNT = 4096;
    private static final int OPS = COUNT * 256;
    private static final ChunkPos[] KEYS = new ChunkPos[COUNT];
    private static final ChunkPos[] QUERIES = new ChunkPos[COUNT];
    private static final ChunkPosMap<ChunkPos> MAP = new ChunkPosMap<>(COUNT);

    public static void main(String[] args) {
        for (int bit : new int[] {0, 64, 512, 1024}) {
            Int1088 base = bit == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bit);
            MAP.clear();
            for (int i = 0; i < COUNT; ++i) {
                KEYS[i] = new ChunkPos(base.addSaturated(i & 63), base.addSaturated(i >>> 6));
                // Independently construct the axes to exercise value, not reference, equality.
                QUERIES[i] = new ChunkPos(Int1088.fromFixedLimbs(words(KEYS[i], true)), Int1088.fromFixedLimbs(words(KEYS[i], false)));
                MAP.put(KEYS[i], KEYS[i]);
            }
            for (int offset : new int[] {0, 1, 64}) {
                HotspotMeasurement.measure("ChunkPos.equals bit=" + bit + " offset=" + offset, OPS, () -> compare(offset));
            }
            HotspotMeasurement.measure("ChunkPos map hit bit=" + bit, OPS, ChunkPosEqualsPerformanceProbe::lookup);
        }
    }

    private static long[] words(ChunkPos pos, boolean x) {
        long[] words = new long[Int1088.LIMBS];
        for (int i = 0; i < words.length; ++i) words[i] = x ? pos.xLimb(i) : pos.zLimb(i);
        return words;
    }

    private static long compare(int offset) {
        long sum = 0;
        for (int i = 0; i < OPS; ++i) {
            if (KEYS[i & (COUNT - 1)].equals(QUERIES[(i + offset) & (COUNT - 1)]))
                ++sum;
        }
        return sum;
    }

    private static long lookup() {
        long sum = 0;
        for (int i = 0; i < OPS; ++i)
            if (MAP.get(QUERIES[i & (COUNT - 1)]) != null)
                ++sum;
        return sum;
    }
}
