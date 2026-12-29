package net.minecraft.world.phys;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import net.minecraft.core.Int1088;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class SectorAABBAllocationTest {
    private static volatile SectorAABB sink;

    @Test
    void recurringIdleCollisionAndTargetingQueriesAllocateNoBoxesAfterWarmup() {
        var bean = ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean instanceof ThreadMXBean);
        var allocation = (ThreadMXBean) bean;
        Assumptions.assumeTrue(allocation.isThreadAllocatedMemorySupported());
        allocation.setThreadAllocatedMemoryEnabled(true);
        SectorVec3 position = SectorVec3.fromBlockAndFraction(Int1088.ONE.shiftLeftSaturated(1024), .25, 64, Int1088.ZERO, .75);
        SectorAABB box = SectorAABB.around(position, .6, 1.8);
        for (int i = 0; i < 50000; ++i) sample(i, position, box);
        long thread = Thread.currentThread().getId();
        long start = allocation.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 100000; ++i) sample(i, position, box);
        long bytes = allocation.getThreadAllocatedBytes(thread) - start;
        System.out.println("SectorAABB recurring queries: allocated_bytes=" + bytes);
        assertTrue(bytes < 4096, "Recurring bounds must not allocate per query: " + bytes);
    }

    private static void sample(int i, SectorVec3 position, SectorAABB box) {
        switch (i & 3) {
            case 0 -> sink = SectorAABB.around(position, .6, 1.8).inflate(.2, 0, .2);
            case 1 -> sink = box.move(.5, -.5, -.5).contract(.1, .1, -.1);
            case 2 -> sink = SectorAABB.around(position, 0, 0).expandTowards(3, -1, -4).inflate(1, 1, 1);
            default -> sink = box.inflate(.0625, .0625, .0625).expandTowards(0, -.55, 0);
        }
    }

    @Test
    void factoryMatchesConstructorNormalizationAndWorldEdgeSaturation() {
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX}) {
            for (double fraction : new double[] {-4.75, -1, -0.0, .25, 1, 4.75, Double.NaN, Double.POSITIVE_INFINITY, 0x1.0p70}) {
                SectorAABB expected = new SectorAABB(base, fraction, 70, base, -fraction, base, .75, -5, base, .25);
                SectorAABB actual = SectorAABB.of(base, fraction, 70, base, -fraction, base, .75, -5, base, .25);
                assertEquals(expected, actual);
                assertEquals(expected.hashCode(), actual.hashCode());
                assertSame(actual, SectorAABB.of(actual.minBlockX(), actual.minSubX(), actual.minY(), actual.minBlockZ(), actual.minSubZ(),
                        actual.maxBlockX(), actual.maxSubX(), actual.maxY(), actual.maxBlockZ(), actual.maxSubZ()));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> SectorAABB.of(0, 0, Double.NaN, 0, 0, 0, 1, 1, 0, 1));
    }

    @Test
    void evictionNeverChangesRetainedBoundsOrHashKeys() {
        SectorAABB retained = SectorAABB.of(12, .25, 64, -13, .75, 13, .25, 66, -12, .75);
        SectorAABB expected = new SectorAABB(12, .25, 64, -13, .75, 13, .25, 66, -12, .75);
        var keys = new java.util.HashSet<SectorAABB>();
        keys.add(retained);
        for (int i = 0; i < 20000; ++i)
            sink = SectorAABB.of(i, .25, i, -i, .75, i, .75, i + 2, -i, .9);
        assertEquals(expected, retained);
        assertTrue(keys.contains(expected));
        assertEquals(expected, SectorAABB.of(12, .25, 64, -13, .75, 13, .25, 66, -12, .75));
    }
}
