package net.minecraft.world.phys;

import java.util.Random;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Vec3AllocationTest {
    private static volatile Vec3 sink;

    @Test
    void unchangedArithmeticEliminatesMeasuredAllocations() {
        var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        var allocation = (com.sun.management.ThreadMXBean) bean;
        org.junit.jupiter.api.Assumptions.assumeTrue(allocation.isThreadAllocatedMemorySupported());
        allocation.setThreadAllocatedMemoryEnabled(true);
        Vec3 v = new Vec3(1, 2, 3);
        for (int i = 0; i < 30000; ++i) {
            sink = new Vec3(v.x + 0.0, v.y + 0.0, v.z + 0.0);
            sink = v.add(0, 0, 0);
        }
        long thread = Thread.currentThread().getId();
        long start = allocation.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 100000; ++i) sink = new Vec3(v.x + 0.0, v.y + 0.0, v.z + 0.0);
        long before = allocation.getThreadAllocatedBytes(thread) - start;
        start = allocation.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 100000; ++i) sink = v.add(0, 0, 0);
        long after = allocation.getThreadAllocatedBytes(thread) - start;
        System.out.println("Vec3 unchanged add: reference_bytes=" + before + " optimized_bytes=" + after);
        assertTrue(after < before / 10, "unchanged arithmetic should not allocate per call");
    }

    @Test
    void unchangedImmutableResultsAreReused() {
        Vec3 v = new Vec3(1, 2, 3);
        assertSame(v, v.add(0, 0, 0));
        assertSame(v, v.scale(1));
        assertSame(v, v.with(Direction.Axis.X, 1));
        assertSame(v, v.lerp(v, .5));
        assertSame(Vec3.ZERO, new Vec3(1, 2, 3).multiply(0, 0, 0));
        assertSame(Vec3.ZERO, new Vec3(1, 2, 3).cross(new Vec3(1, 2, 3)));
    }

    @Test
    void arithmeticMatchesOriginalFormulasIncludingSpecialValues() {
        Random random = new Random(1734);
        double[] values = {0, -0.0, Double.MIN_VALUE, -Double.MIN_VALUE,
                Double.MAX_VALUE, -Double.MAX_VALUE, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, Double.NaN, 1, -1};
        for (int i = 0; i < 10000; ++i) {
            Vec3 v = new Vec3(values[random.nextInt(values.length)], values[random.nextInt(values.length)], values[random.nextInt(values.length)]);
            double x = values[random.nextInt(values.length)];
            double y = values[random.nextInt(values.length)];
            double z = values[random.nextInt(values.length)];
            bits(new Vec3(v.x + x, v.y + y, v.z + z), v.add(x, y, z));
            bits(new Vec3(v.x * x, v.y * y, v.z * z), v.multiply(x, y, z));
            bits(new Vec3(v.y * z - v.z * y, v.z * x - v.x * z, v.x * y - v.y * x), v.cross(new Vec3(x, y, z)));
            double length = Math.sqrt(v.x * v.x + v.y * v.y + v.z * v.z);
            bits(length < 1.0E-4 ? Vec3.ZERO : new Vec3(v.x / length, v.y / length, v.z / length), v.normalize());
        }
    }

    @Test
    void inheritedArithmeticDoesNotRetainSpecializedPositionData() {
        Vec3 specialized = new Vec3(1, 2, 3) {};
        assertEquals(Vec3.class, specialized.scale(1).getClass());
        ExactVec3 exact = new ExactVec3(SectorVec3.fromBlockAndFraction(1, .25, 2, 3, .5));
        assertEquals(Vec3.class, exact.scale(1).getClass());
        assertInstanceOf(ExactVec3.class, exact.add(0, 0, 0));
    }

    private static void bits(Vec3 expected, Vec3 actual) {
        assertEquals(Double.doubleToLongBits(expected.x), Double.doubleToLongBits(actual.x));
        assertEquals(Double.doubleToLongBits(expected.y), Double.doubleToLongBits(actual.y));
        assertEquals(Double.doubleToLongBits(expected.z), Double.doubleToLongBits(actual.z));
    }
}
