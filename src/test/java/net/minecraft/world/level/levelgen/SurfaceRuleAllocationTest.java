package net.minecraft.world.level.levelgen;

import static org.junit.jupiter.api.Assertions.*;

import com.google.common.collect.ImmutableList;

import net.minecraft.core.Int1088;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;

class SurfaceRuleAllocationTest {
    private static volatile BlockState sink;

    @Test
    void sequenceRetainsOrderAndShortCircuitsWithoutPerBlockIterators() {
        BlockState stone = Blocks.STONE.defaultBlockState();
        SurfaceRules.SurfaceRule miss = (x, y, z) -> null;
        SurfaceRules.SurfaceRule hit = (x, y, z) -> stone;
        SurfaceRules.SurfaceRule unreachable =
                (x, y, z) -> {
                    throw new AssertionError("sequence did not short circuit");
                };
        var sequence = new SurfaceRules.SequenceRule(ImmutableList.of(miss, miss, hit, unreachable));
        assertSame(stone, sequence.tryApply(Int1088.MIN, 64, Int1088.MAX));
        assertNull(new SurfaceRules.SequenceRule(ImmutableList.of(miss)).tryApply(Int1088.ZERO, 0, Int1088.ZERO));
        var memory = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(memory.isThreadAllocatedMemorySupported());
        memory.setThreadAllocatedMemoryEnabled(true);
        for (int i = 0; i < 100000; ++i) sink = sequence.tryApply(Int1088.MIN, i, Int1088.MAX);
        long thread = Thread.currentThread().getId();
        long before = memory.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 100000; ++i) sink = sequence.tryApply(Int1088.MIN, i, Int1088.MAX);
        long allocated = memory.getThreadAllocatedBytes(thread) - before;
        assertTrue(allocated < 1024, "surface rule traversal allocated " + allocated + " bytes");
    }
}
