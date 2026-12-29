package net.minecraft.world.level;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class ChunkPosEqualsTest {
    private static volatile long sink;

    @Test
    void allEqualityFormsMatchFullCoordinatesIncludingAliasedLowLimbs() {
        List<Int1088> axes = List.of(Int1088.ZERO, Int1088.ONE, Int1088.fromLong(-1), Int1088.fromLong(Long.MIN_VALUE), Int1088.fromLong(Long.MAX_VALUE),
                Int1088.of(0, 1), Int1088.of(1, 1), Int1088.of(-1, -2), Int1088.ONE.shiftLeftSaturated(512),
                WorldBounds.MIN_CHUNK, WorldBounds.MAX_CHUNK);
        List<ChunkPos> positions = new ArrayList<>();
        for (Int1088 x : axes)
            for (Int1088 z : axes) positions.add(new ChunkPos(x, z));
        for (ChunkPos a : positions) {
            assertTrue(a.equals(a));
            assertFalse(a.equals(null));
            assertFalse(a.equals("not a chunk"));
            ChunkPos copy = new ChunkPos(copy(a.x()), copy(a.z()));
            assertEquals(a, copy);
            assertEquals(a.hashCode(), copy.hashCode());
            assertEquals(a, new ChunkPos(new BlockPos(a.getMinBlockX(), 0, a.getMinBlockZ())));
            for (ChunkPos b : positions) {
                boolean expected = a.x().equals(b.x()) && a.z().equals(b.z());
                assertEquals(expected, a.equals(b));
                assertEquals(expected, b.equals(a));
                assertEquals(expected, a.equals(b.x(), b.z()));
                assertEquals(a.xFitsLong() && a.zFitsLong() && a.xLow() == b.xLow() && a.zLow() == b.zLow(), a.equals(b.xLow(), b.zLow()));
                long[] x = new long[Int1088.LIMBS], z = new long[Int1088.LIMBS];
                b.x().copyFixed(x, 0);
                b.z().copyFixed(z, 0);
                assertEquals(expected, a.equals(x, b.xLimbCount(), z, b.zLimbCount()));
            }
        }
    }

    @Test
    void equalLowLimbsStillRequireFullUpperLimbComparison() {
        Int1088 x = Int1088.ONE.shiftLeftSaturated(512);
        Int1088 z = Int1088.ONE.shiftLeftSaturated(768);
        assertNotEquals(new ChunkPos(x, x), new ChunkPos(z, z));
        assertNotEquals(new ChunkPos(x, Int1088.ZERO), new ChunkPos(z, Int1088.ZERO));
        assertNotEquals(new ChunkPos(Int1088.ZERO, x), new ChunkPos(Int1088.ZERO, z));
    }

    @Test
    void comparisonsAndMapProbesAllocateZeroBytes() throws Exception {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        ChunkPos[] keys = new ChunkPos[64], copies = new ChunkPos[64];
        Int1088[] xs = new Int1088[64], zs = new Int1088[64];
        long[][] xWords = new long[64][Int1088.LIMBS], zWords = new long[64][Int1088.LIMBS];
        ChunkPosMap<ChunkPos> map = new ChunkPosMap<>();
        for (int i = 0; i < keys.length; ++i) {
            Int1088 base = (i & 3) == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated((i & 3) * 256);
            xs[i] = base.addSaturated(i);
            zs[i] = base.addSaturated(-i);
            keys[i] = new ChunkPos(xs[i], zs[i]);
            copies[i] = new ChunkPos(copy(xs[i]), copy(zs[i]));
            xs[i].copyFixed(xWords[i], 0);
            zs[i].copyFixed(zWords[i], 0);
            map.put(keys[i], keys[i]);
        }
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread = new Thread(() -> {
            try {
                for (int attempt = 0; attempt < 10; ++attempt) {
                    run(keys, copies, xs, zs, xWords, zWords, map, 200000);
                    long before = bean.getThreadAllocatedBytes(Thread.currentThread().getId());
                    run(keys, copies, xs, zs, xWords, zWords, map, 100000);
                    long bytes = bean.getThreadAllocatedBytes(Thread.currentThread().getId()) - before;
                    if (bytes == 0)
                        return;
                }
                fail("ChunkPos comparisons/probes allocated after warmup");
            } catch (Throwable t) {
                failure.set(t);
            }
        }, "chunk-equals-allocation");
        thread.start();
        thread.join();
        if (failure.get() != null)
            throw new AssertionError(failure.get());
    }

    private static void run(ChunkPos[] keys, ChunkPos[] copies, Int1088[] xs, Int1088[] zs, long[][] x, long[][] z, ChunkPosMap<ChunkPos> map, int count) {
        long sum = 0;
        for (int i = 0; i < count; ++i) {
            int n = i & 63;
            ChunkPos key = keys[n];
            if (key.equals(copies[n]))
                ++sum;
            if (key.equals(copies[(n + 1) & 63]))
                ++sum;
            if (key.equals(xs[n], zs[n]))
                ++sum;
            if (key.equals(xs[n].lowLimb(), zs[n].lowLimb()))
                ++sum;
            if (key.equals(x[n], xs[n].limbCount(), z[n], zs[n].limbCount()))
                ++sum;
            if (map.get(copies[n]) != null)
                ++sum;
            if (map.get(xs[n], zs[n]) != null)
                ++sum;
        }
        sink = sum;
    }

    private static Int1088 copy(Int1088 value) {
        long[] words = new long[Int1088.LIMBS];
        value.copyFixed(words, 0);
        return Int1088.fromFixedLimbs(words);
    }
}
