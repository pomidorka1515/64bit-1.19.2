package net.minecraft.core;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Random;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class MutableBlockPosAllocationTest {
    private static volatile Object sink;
    private static volatile long checksum;

    @Test
    void offsetOverloadsMatchImmutableArithmeticAcrossWidthsAndCacheCollisions() {
        var random = new Random(0xB10C1088L);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Int1088[] bases = {Int1088.ZERO, Int1088.fromLong(Long.MIN_VALUE), Int1088.fromLong(Long.MAX_VALUE), Int1088.ONE.shiftLeftSaturated(64), Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX};
        for (Int1088 x : bases) {
            for (Int1088 z : bases) {
                BlockPos source = new BlockPos(x, random.nextInt(), z);
                pos.set(source);
                for (int i = 0; i < 100; ++i) {
                    long dx = random.nextLong(), dz = random.nextLong();
                    int dy = random.nextInt();
                    assertEquals(source.offset(dx, dy, dz), pos.offset(dx, dy, dz));
                    assertEquals(source.offset((long) (int) dx, dy, (long) (int) dz), pos.offset((int) dx, dy, (int) dz));
                    BlockPos delta = new BlockPos(bases[i % bases.length], dy, bases[(i + 1) % bases.length]);
                    assertEquals(source.offset(delta), pos.offset(delta));
                    double fx = (double) dx / 3, fz = (double) dz / 3;
                    assertEquals(source.offset(fx, 0.5, fz), pos.offset(fx, 0.5, fz));
                    assertEquals(source, pos);
                }
                BlockPos retained = pos.immutable();
                pos.set(1, 2, 3);
                assertEquals(source, retained);
            }
        }
    }

    @Test
    void narrowConstructionDoesNotAllocateLimbArrays() throws Exception {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(123456, 64, -987654);
        pos.move(1, 2, -1);
        pos.getX();
        pos.getZ();
        pos.hashCode();
        for (String name : new String[] {"mutableX", "mutableZ"}) {
            var field = BlockPos.MutableBlockPos.class.getDeclaredField(name);
            field.setAccessible(true);
            assertNull(field.get(pos));
        }
        var bean = allocationBean();
        for (int i = 0; i < 10; ++i) construct();
        long before = bean.getCurrentThreadAllocatedBytes();
        construct();
        long bytes = bean.getCurrentThreadAllocatedBytes() - before;
        System.out.println("MutableBlockPos construction: " + bytes / 10000.0 + " bytes/op");
        assertTrue(bytes <= 128L * 10000, "construction allocated " + bytes + " bytes");
    }

    @Test
    void repeatedOffsetsReuseImmutableSnapshotsWithoutMutatingSource() {
        var bean = allocationBean();
        for (Int1088 base : new Int1088[] {Int1088.fromLong(123456), Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX}) {
            BlockPos source = new BlockPos(base, Integer.MAX_VALUE, base);
            BlockPos.MutableBlockPos pos = source.mutable();
            for (int i = 0; i < 20; ++i) offsets(pos);
            long before = bean.getCurrentThreadAllocatedBytes();
            offsets(pos);
            long bytes = bean.getCurrentThreadAllocatedBytes() - before;
            System.out.println("MutableBlockPos offsets (" + base.limbCount() + " limbs): " + bytes / 10000.0 + " bytes/op");
            assertTrue(bytes < 1024, "repeated offsets allocated " + bytes + " bytes");
            assertEquals(source, pos);
            BlockPos retained = pos.offset(1, 1, -1);
            assertNotSame(pos, retained);
            assertEquals(source.offset(1L, 1, -1L), retained);
            assertEquals(source, pos.offset(0, 0, 0));
            pos.set(7, 8, 9);
            assertEquals(source.offset(1L, 1, -1L), retained);
        }
    }

    private static ThreadMXBean allocationBean() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        return bean;
    }

    private static void construct() {
        for (int i = 0; i < 10000; ++i) sink = new BlockPos.MutableBlockPos(i, 64, -i);
    }

    private static void offsets(BlockPos.MutableBlockPos pos) {
        long sum = 0;
        for (int i = 0; i < 10000; ++i) {
            BlockPos result = switch (i & 3) {
                case 0 -> pos.offset(1, 1, -1);
                case 1 -> pos.offset(-1L, -1, 1L);
                case 2 -> pos.offset(Int1088.ONE, 0, Int1088.ZERO);
                default -> pos.offset(1.5, 0.5, -0.5);
            };
            sink = result;
            sum += result.xLow() + result.zLow() + result.getY();
        }
        checksum = sum;
    }
}
