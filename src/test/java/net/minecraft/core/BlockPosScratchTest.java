package net.minecraft.core;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class BlockPosScratchTest {
    private static volatile long sink;

    @Test
    void boundedScanOffsetsCrossEveryLimbSeam() {
        for (int bit = 64; bit <= 1024; bit += 64) {
            for (int sign : new int[] {-1, 1}) {
                Int1088 seam = Int1088.ONE.shiftLeftSaturated(bit).multiplySaturated(sign);
                Int1088 min = seam.addSaturated(-2L), max = seam.addSaturated(2L);
                long span = max.lowLimb() - min.lowLimb();
                assertEquals(4L, span);
                try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
                    var pos = scratch.pos();
                    for (long ix = 0; ix <= span; ++ix) {
                        for (long iz = 0; iz <= span; ++iz) {
                            pos.set(min, 64, min).setWithOffset(pos, ix, 0, iz);
                            assertEquals(min.addSaturated(ix), pos.getX());
                            assertEquals(min.addSaturated(iz), pos.getZ());
                        }
                    }
                }
            }
        }
    }

    @Test
    void nestedBorrowsDoNotAliasAndSnapshotsSurviveReuse() {
        BlockPos expected = new BlockPos(Int1088.MAX, 64, Int1088.MIN);
        BlockPos snapshot;
        try (BlockPosScratch outer = BlockPosScratch.acquire()) {
            outer.pos().set(expected);
            snapshot = outer.pos().immutable();
            var nested = new ArrayList<BlockPosScratch>();
            try {
                for (int i = 0; i < 40; ++i) {
                    BlockPosScratch lease = BlockPosScratch.acquire();
                    nested.add(lease);
                    lease.pos().set(i, i, -i);
                    assertNotSame(outer.pos(), lease.pos());
                    for (int j = 0; j < i; ++j) assertNotSame(nested.get(j).pos(), lease.pos());
                }
                assertEquals(expected, outer.pos());
            } finally {
                for (BlockPosScratch lease : nested) lease.close();
            }
        }
        try (BlockPosScratch reused = BlockPosScratch.acquire()) {
            reused.pos().set(1, 2, 3);
            assertEquals(expected, snapshot);
        }
    }

    @Test
    void exceptionReleasesLeaseAndWrongThreadCannotUseIt() throws InterruptedException {
        BlockPosScratch lease = BlockPosScratch.acquire();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread other =
                new Thread(() -> {
                    try {
                        lease.close();
                    } catch (Throwable error) {
                        failure.set(error);
                    }
                });
        other.start();
        other.join();
        assertInstanceOf(IllegalStateException.class, failure.get());
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    try (lease) {
                        throw new IllegalArgumentException("test");
                    }
                });
        assertThrows(IllegalStateException.class, lease::pos);
        try (BlockPosScratch reused = BlockPosScratch.acquire()) {
            assertSame(lease, reused);
        }
    }

    @Test
    void warmedNestedQueriesDoNotAllocatePositionsOrArrays() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        for (BlockPos origin : new BlockPos[] {new BlockPos(123456, 64, -987654), new BlockPos(Int1088.MAX, Integer.MIN_VALUE, Int1088.MIN)}) {
            for (int i = 0; i < 20; ++i) sink = exercise(origin);
            long before = bean.getThreadAllocatedBytes(Thread.currentThread().getId());
            sink = exercise(origin);
            long bytes = bean.getThreadAllocatedBytes(Thread.currentThread().getId()) - before;
            assertTrue(bytes < 1024, "Scoped positions allocated " + bytes + " bytes");
        }
    }

    private static long exercise(BlockPos origin) {
        long checksum = 0;
        for (int i = 0; i < 10000; ++i) {
            try (BlockPosScratch outer = BlockPosScratch.acquire()) {
                outer.pos().setWithOffset(origin, Direction.EAST);
                try (BlockPosScratch inner = BlockPosScratch.acquire()) {
                    checksum += inner.pos().setWithOffset(outer.pos(), Direction.DOWN).hashCode();
                }
                checksum += outer.pos().hashCode();
            }
        }
        return checksum;
    }
}
