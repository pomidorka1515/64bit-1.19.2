package net.minecraft.world.level.levelgen;

import static org.junit.jupiter.api.Assertions.*;

import com.google.common.collect.ImmutableList;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class SurfaceRuleAllocationTest {
    private static volatile BlockState sink;
    private static volatile Object biomeSink;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void biomeLookupIsLazyMemoizedAndRetainsExactUpdateCoordinates() {
        Holder<Biome> biome = Holder.direct(null);
        int[] calls = {0};
        BlockPos[] seen = {null};
        var context = new SurfaceRules.Context(null, null, null, null, pos -> {
            ++calls[0];
            seen[0] = pos.immutable();
            return biome;
        }, null, null);
        context.updateY(1, 1, Integer.MIN_VALUE, Int1088.MIN, Integer.MAX_VALUE, Int1088.MAX);
        assertEquals(0, calls[0]);
        context.pos.set(Int1088.ZERO, 0, Int1088.ZERO);
        assertSame(biome, context.getBiome());
        assertSame(biome, context.getBiome());
        assertEquals(1, calls[0]);
        assertEquals(new BlockPos(Int1088.MIN, Integer.MAX_VALUE, Int1088.MAX), seen[0]);
        // Invalidation must not depend on a non-overflowing update counter.
        context.lastUpdateY = Long.MAX_VALUE;
        context.updateY(1, 1, Integer.MIN_VALUE, Int1088.MAX, Integer.MIN_VALUE, Int1088.MIN);
        assertEquals(Long.MIN_VALUE, context.lastUpdateY);
        assertEquals(1, calls[0]);
        assertSame(biome, context.getBiome());
        assertEquals(2, calls[0]);
        assertEquals(new BlockPos(Int1088.MAX, Integer.MIN_VALUE, Int1088.MIN), seen[0]);
    }

    @Test
    void updatingSurfaceYDoesNotAllocate() {
        Holder<Biome> biome = Holder.direct(null);
        var context = new SurfaceRules.Context(null, null, null, null, pos -> biome, null, null);
        var memory = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(memory.isThreadAllocatedMemorySupported());
        memory.setThreadAllocatedMemoryEnabled(true);
        for (int i = 0; i < 100000; ++i) {
            context.updateY(1, 1, Integer.MIN_VALUE, Int1088.MIN, i, Int1088.MAX);
            biomeSink = context.getBiome();
        }
        long thread = Thread.currentThread().getId();
        long before = memory.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 100000; ++i) {
            context.updateY(1, 1, Integer.MIN_VALUE, Int1088.MIN, i, Int1088.MAX);
            biomeSink = context.getBiome();
        }
        long allocated = memory.getThreadAllocatedBytes(thread) - before;
        assertTrue(allocated < 1024, "surface Y updates allocated " + allocated + " bytes");
    }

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
        var memory = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(memory.isThreadAllocatedMemorySupported());
        memory.setThreadAllocatedMemoryEnabled(true);
        for (int i = 0; i < 100000; ++i) sink = sequence.tryApply(Int1088.MIN, i, Int1088.MAX);
        long thread = Thread.currentThread().getId();
        long before = memory.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 100000; ++i) sink = sequence.tryApply(Int1088.MIN, i, Int1088.MAX);
        long allocated = memory.getThreadAllocatedBytes(thread) - before;
        assertTrue(allocated < 1024, "surface rule traversal allocated " + allocated + " bytes");
    }
}
