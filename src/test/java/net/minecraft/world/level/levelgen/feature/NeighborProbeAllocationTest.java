package net.minecraft.world.level.levelgen.feature;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class NeighborProbeAllocationTest {
    private static volatile boolean sink;

    @Test
    void repeatedNeighborQueriesReuseFullWidthScratch() {
        BlockPos origin = new BlockPos(Int1088.ONE.shiftLeftSaturated(1024), 64, Int1088.MIN);
        BlockState stone = Blocks.STONE.defaultBlockState();
        Function<BlockPos, BlockState> accessor = pos -> stone;
        Predicate<BlockState> never = state -> false;
        var memory = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(memory.isThreadAllocatedMemorySupported());
        memory.setThreadAllocatedMemoryEnabled(true);
        for (int i = 0; i < 20000; ++i) sink = Feature.checkNeighbors(accessor, origin, never);
        long thread = Thread.currentThread().getId();
        long before = memory.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 10000; ++i) sink = Feature.checkNeighbors(accessor, origin, never);
        long allocated = memory.getThreadAllocatedBytes(thread) - before;
        // Direction.values() still returns a small array; the much larger mutable
        // coordinate and limb buffers must not be allocated for each probe.
        assertTrue(allocated < 64L * 10000, "neighbor probes allocated " + allocated + " bytes");
        assertFalse(sink);
    }
}
