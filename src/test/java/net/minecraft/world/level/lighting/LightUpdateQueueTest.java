package net.minecraft.world.level.lighting;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;

import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;

class LightUpdateQueueTest {
    @Test
    void processingKeyIsNotRecycledDuringNeighborCallbacks() {
        PooledGraph graph = new PooledGraph(1) {
            @Override
            protected void checkNeighborsAfterUpdate(BlockPos pos, int level, boolean decreasing) {
                if (pos.xLow() == 1) {
                    this.checkEdge(null, new BlockPos(2, 3, 4), 5, true);
                    assertEquals(new BlockPos(1, 3, 4), pos);
                }
            }
        };
        graph.checkEdge(null, new BlockPos(1, 3, 4), 5, true);
        graph.runUpdates(10);
        assertEquals(2, graph.updates);
        assertEquals(0, graph.getQueueSize());
    }

    @Test
    void collisionsMovesAndPoolGrowthPreserveFifo() {
        LightUpdateQueue<Integer> queue = new LightUpdateQueue<>(16, 1, () -> null);
        List<LightUpdateQueue.Entry<Integer>> entries = new ArrayList<>();
        for (int i = 0; i < 10000; ++i) {
            var entry = queue.acquire();
            entry.key = i * 16; // Heavy bucket collisions, beyond the original capacity.
            entry.level = i & 15;
            queue.insert(entry);
            queue.enqueue(entry, 4);
            entries.add(entry);
        }
        for (var entry : entries) {
            assertSame(entry, queue.get(entry.key));
            queue.enqueue(entry, 4);
        }
        for (int i = 0; i < entries.size(); i += 2) queue.enqueue(entries.get(i), 2);
        for (int level : new int[] {2, 4}) {
            for (int i = level == 2 ? 0 : 1; i < entries.size(); i += 2) {
                var entry = entries.get(i);
                assertSame(entry, queue.first(level));
                queue.remove(entry);
                assertNull(queue.get(entry.key));
                queue.release(entry);
            }
            assertTrue(queue.isEmpty(level));
        }
        assertEquals(0, queue.size());
    }

    @Test
    void newTerrainCoordinatesAndQueueOscillationAllocateNothingAfterConstruction() {
        var bean = ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        var allocations = (com.sun.management.ThreadMXBean) bean;
        org.junit.jupiter.api.Assumptions.assumeTrue(allocations.isThreadAllocatedMemorySupported());
        allocations.setThreadAllocatedMemoryEnabled(true);
        PooledGraph graph = new PooledGraph();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos base = new BlockPos(Int1088.ONE.shiftLeftSaturated(1024), 32, Int1088.MIN);
        for (int batch = 0; batch < 100; ++batch) exercise(graph, cursor, base, batch);
        long thread = Thread.currentThread().getId();
        long before = allocations.getThreadAllocatedBytes(thread);
        for (int batch = 100; batch < 200; ++batch) exercise(graph, cursor, base, batch);
        long bytes = allocations.getThreadAllocatedBytes(thread) - before;
        assertEquals(0, graph.getQueueSize());
        assertEquals(819200, graph.updates);
        assertTrue(bytes < 4096, "New coordinates/priority moves/drains allocated " + bytes + " bytes");
    }

    private static void exercise(PooledGraph graph, BlockPos.MutableBlockPos cursor, BlockPos base, int batch) {
        for (int i = 0; i < 4096; ++i) {
            cursor.setWithOffset(base, (long) batch * 8192 + i, 0, batch);
            graph.checkEdge(null, cursor, 10, true);
            graph.checkEdge(null, cursor, 5, true); // Move the same owned key to a different FIFO.
        }
        graph.runUpdates(8192);
    }

    private static class PooledGraph extends DynamicGraphMinFixedPoint<BlockPos> {
        int updates;

        PooledGraph() { super(16, 256, 8192); }
        PooledGraph(int capacity) { super(16, capacity, capacity); }
        protected BlockPos createQueuedKey() { return new BlockPos.MutableBlockPos(); }
        protected boolean reuseQueuedKeys() { return true; }
        protected BlockPos queuedKey(BlockPos pos, BlockPos reusable) {
            return ((BlockPos.MutableBlockPos) reusable).set(pos);
        }
        protected boolean isSource(BlockPos pos) { return pos == null; }
        protected int getComputedLevel(BlockPos pos, BlockPos excluded, int level) { return level; }
        protected void checkNeighborsAfterUpdate(BlockPos pos, int level, boolean decreasing) {}
        protected int getLevel(BlockPos pos) { return 15; }
        protected void setLevel(BlockPos pos, int level) { ++this.updates; }
        protected int computeLevelFromNeighbor(BlockPos from, BlockPos to, int level) { return level; }
    }
}
