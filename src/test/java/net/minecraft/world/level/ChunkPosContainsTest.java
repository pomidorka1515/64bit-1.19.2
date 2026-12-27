package net.minecraft.world.level;

import java.lang.management.ManagementFactory;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChunkPosContainsTest {
    private static volatile boolean sink;

    @Test
    void membershipMatchesConstructedKeysIncludingMutableAndWideAxes() {
        for (Int1088 x : List.of(Int1088.MIN, Int1088.MAX, Int1088.of(-1, 7),
                Int1088.of(0, -8), Int1088.fromLong(Long.MIN_VALUE),
                Int1088.fromLong(Long.MAX_VALUE), Int1088.fromLong(-17), Int1088.ZERO)) {
            for (Int1088 z : List.of(x, x.not(), Int1088.ZERO)) {
                BlockPos.MutableBlockPos block = new BlockPos(x, 0, z).mutable();
                ChunkPos expected = new ChunkPos(block);
                for (int dx = -17; dx <= 17; ++dx) {
                    block.set(WorldBounds.addBlockOffset(x, dx), 0, z);
                    assertEquals(expected.equals(new ChunkPos(block)), expected.contains(block));
                    assertTrue(new ChunkPos(block).contains(block));
                }
            }
        }
    }

    @Test
    void membershipDoesNotAllocateEvenForWideMutablePositions() {
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        for (Int1088 axis : List.of(Int1088.fromLong(1000000), Int1088.of(-1, 123), Int1088.MIN, Int1088.MAX)) {
            BlockPos block = new BlockPos(axis, 0, axis.not()).mutable();
            ChunkPos key = new ChunkPos(block);
            for (int i = 0; i < 200000; ++i) sink = key.contains(block);
            long before = bean.getThreadAllocatedBytes(Thread.currentThread().getId());
            for (int i = 0; i < 100000; ++i) sink = key.contains(block);
            long bytes = bean.getThreadAllocatedBytes(Thread.currentThread().getId()) - before;
            assertTrue(bytes < 200000, "membership allocated " + bytes + " bytes");
        }
    }
}
