package net.minecraft.world.phys;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.management.ManagementFactory;

import net.minecraft.core.Int1088;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class SectorVec3AllocationTest {
    private static volatile SectorVec3 sink;

    @Test
    void recurringFactoryCallsAllocateNoResultsAfterWarmup() {
        var bean = ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        var allocation = (com.sun.management.ThreadMXBean) bean;
        Assumptions.assumeTrue(allocation.isThreadAllocatedMemorySupported());
        allocation.setThreadAllocatedMemoryEnabled(true);
        Int1088 wide = Int1088.ONE.shiftLeftSaturated(1024);
        for (int i = 0; i < 50000; ++i) sample(i, wide);
        long thread = Thread.currentThread().getId();
        long start = allocation.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 100000; ++i) sample(i, wide);
        long bytes = allocation.getThreadAllocatedBytes(thread) - start;
        System.out.println("SectorVec3 recurring factory: allocated_bytes=" + bytes);
        assertTrue(bytes < 4096, "factory cache hits must not allocate per call: " + bytes);
    }

    private static void sample(int i, Int1088 wide) {
        switch (i & 3) {
            case 0 -> sink = SectorVec3.fromBlockAndFraction(12345L, .5, 64, -54321L, .5);
            case 1 -> sink = SectorVec3.fromBlockAndFraction(wide, 1.25, 65, wide, -.25);
            case 2 -> sink = SectorVec3.fromBlockAndFraction(Int1088.MAX, 0x1.0p100, 66, Int1088.MIN, -0x1.0p100);
            default -> sink = SectorVec3.fromBlockAndFraction(wide, .25, 67, wide, .75);
        }
    }

    @Test
    void normalizedEquivalentInputsReuseImmutableResults() {
        SectorVec3 position = SectorVec3.fromBlockAndFraction(12, .25, 64, -13, .75);
        assertSame(position, SectorVec3.fromBlockAndFraction(11, 1.25, 64, -12, -.25));
        assertSame(SectorVec3.fromBlockAndFraction(12, 0, 0, -13, 0),
                SectorVec3.fromBlockAndFraction(12, -0.0, Double.NaN, -13, Double.POSITIVE_INFINITY));
        SectorVec3 negativeYZero = SectorVec3.fromBlockAndFraction(12, .25, -0.0, -13, .75);
        assertNotEquals(negativeYZero, SectorVec3.fromBlockAndFraction(12, .25, 0.0, -13, .75));
        var block = position.blockPosition();
        var origin = position.physicsOrigin();
        for (int i = 0; i < 20000; ++i) sink = SectorVec3.fromBlockAndFraction(i, .5, i, -i, .5);
        assertEquals(Int1088.fromLong(12), position.blockX());
        assertEquals(.25, position.subX());
        assertEquals(64, position.y());
        assertEquals(Int1088.fromLong(-13), position.blockZ());
        assertEquals(.75, position.subZ());
        assertSame(block, position.blockPosition());
        assertSame(origin, position.physicsOrigin());
        assertEquals(position, SectorVec3.fromBlockAndFraction(12, .25, 64, -13, .75));
    }
}
