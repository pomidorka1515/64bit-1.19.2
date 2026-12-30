package net.minecraft.world.level.biome;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mojang.datafixers.util.Pair;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class ClimateSearchTest {
    private static volatile long sink;
    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void warmedSearchAndZoomAllocateZeroBytesIncludingCacheMisses() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        List<Pair<Climate.ParameterPoint, Integer>> entries = new ArrayList<>();
        new OverworldBiomeBuilder().addBiomes(pair -> entries.add(Pair.of(pair.getFirst(), entries.size())));
        Climate.ParameterList<Integer> parameters = new Climate.ParameterList<>(entries);
        Climate.TargetPoint[] targets = new Climate.TargetPoint[256];
        BlockPos[] positions = new BlockPos[256];
        Random random = new Random(67);
        for (int i = 0; i < targets.length; ++i) {
            targets[i] = Climate.target(random.nextFloat(), random.nextFloat(), random.nextFloat(), random.nextFloat(), random.nextFloat(), random.nextFloat());
            positions[i] = new BlockPos(Int1088.of(random.nextLong(), 123), i, Int1088.of(random.nextLong(), -456));
        }
        BiomeManager manager = new BiomeManager(new BiomeManager.NoiseBiomeSource() {
            public Holder<Biome> getNoiseBiome(Int1088 x, int y, Int1088 z) {
                throw new AssertionError("materialized coordinates");
            }
            public Holder<Biome> getNoiseBiome(long[] x, int xl, int y, long[] z, int zl) {
                sink = x[0] ^ z[0] ^ y;
                return null;
            }
        }, 1234);
        for (int i = 0; i < 200000; ++i) {
            sink = parameters.findValue(targets[i & 255]);
            manager.getBiome(positions[i & 255]);
        }
        long thread = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 100000; ++i) {
            sink = parameters.findValue(targets[i & 255]);
            manager.getBiome(positions[i & 255]);
        }
        long allocated = bean.getThreadAllocatedBytes(thread) - before;
        assertEquals(0L, allocated, "steady-state allocated bytes");
    }
    @Test
    void flatSearchMatchesRecursiveIncludingTiesAndOverflow() {
        List<Pair<Climate.ParameterPoint, Integer>> entries = new ArrayList<>();
        new OverworldBiomeBuilder().addBiomes(pair -> entries.add(Pair.of(pair.getFirst(), entries.size())));
        Climate.ParameterList<Integer> flat = new Climate.ParameterList<>(entries);
        Climate.ParameterList<Integer> recursive = new Climate.ParameterList<>(entries);
        Random random = new Random(7788);
        long[] extremes = {Long.MIN_VALUE, Long.MAX_VALUE, 0, -1, 1, 3037000500L, -3037000500L};
        for (int i = 0; i < 30000; ++i) {
            long[] values = new long[6];
            for (int axis = 0; axis < 6; ++axis) {
                values[axis] = i % 3 == 0 ? random.nextLong()
                        : i % 3 == 1      ? extremes[random.nextInt(extremes.length)]
                                          : random.nextInt(40001) - 20000;
            }
            Climate.TargetPoint target = new Climate.TargetPoint(values[0], values[1], values[2], values[3], values[4], values[5]);
            assertEquals(recursive.findValueIndex(target, Climate.RTree.Node::distance), flat.findValue(target), "query " + i);
        }
    }

    @Test
    void zeroDistanceKeepsTheCachedLeafOnATie() {
        var zero = Climate.Parameter.point(0.0F);
        var left = new Climate.ParameterPoint(Climate.Parameter.span(-1.0F, 0.0F), zero, zero, zero, zero, zero, 0);
        var right = new Climate.ParameterPoint(Climate.Parameter.span(0.0F, 1.0F), zero, zero, zero, zero, zero, 0);
        var entries = new Climate.ParameterList<>(List.of(Pair.of(left, "left"), Pair.of(right, "right")));
        assertEquals("left", entries.findValue(Climate.target(-1, 0, 0, 0, 0, 0)));
        assertEquals("left", entries.findValue(Climate.target(0, 0, 0, 0, 0, 0)));
        assertEquals("right", entries.findValue(Climate.target(1, 0, 0, 0, 0, 0)));
        assertEquals("right", entries.findValue(Climate.target(0, 0, 0, 0, 0, 0)));
    }

    @Test
    void wrappedDistanceCanBeatAnExactMatchInAnUnboundedTree() {
        var zero = Climate.Parameter.point(0.0F);
        var exact = new Climate.ParameterPoint(zero, zero, zero, zero, zero, zero, 0);
        var distant = new Climate.Parameter(3_037_000_500L, 3_037_000_500L);
        var wrapped = new Climate.ParameterPoint(distant, distant, zero, zero, zero, zero, 0);
        var entries = new Climate.ParameterList<>(List.of(Pair.of(exact, "exact"), Pair.of(wrapped, "wrapped")));
        assertEquals("exact", entries.findValue(new Climate.TargetPoint(1_000_000_000L, 1_000_000_000L, 0, 0, 0, 0)));
        assertEquals("wrapped", entries.findValue(Climate.target(0, 0, 0, 0, 0, 0)));
    }
}
