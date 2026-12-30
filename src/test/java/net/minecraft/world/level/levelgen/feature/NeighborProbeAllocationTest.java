package net.minecraft.world.level.levelgen.feature;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Proxy;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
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

    @Test
    void rejectedDungeonScanDoesNotAllocatePerCell() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BlockPos origin = new BlockPos(Int1088.ONE.shiftLeftSaturated(1024), 64, Int1088.MIN);
        BlockState stone = Blocks.STONE.defaultBlockState();
        int[] queries = {0};
        WorldGenLevel level = (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, (proxy, method, args) -> {
            ++queries[0];
            return switch (method.getName()) {
                case "getBlockState" -> stone;
                case "isEmptyBlock" -> false;
                default -> throw new AssertionError(method);
            };
        });
        var context = new FeaturePlaceContext<>(Optional.empty(), level, null, RandomSource.create(42), origin, NoneFeatureConfiguration.INSTANCE);
        var memory = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(memory.isThreadAllocatedMemorySupported());
        memory.setThreadAllocatedMemoryEnabled(true);
        for (int i = 0; i < 3000; ++i) sink = Feature.MONSTER_ROOM.place(context);
        queries[0] = 0;
        long before = memory.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 1000; ++i) sink = Feature.MONSTER_ROOM.place(context);
        long allocated = memory.getCurrentThreadAllocatedBytes() - before;
        assertTrue(queries[0] > 300000);
        // Allow the proxy's one-element argument array, but not a BlockPos per query.
        assertTrue(allocated < 32L * queries[0], "dungeon scan allocated " + allocated + " bytes for " + queries[0] + " queries");
        assertFalse(sink);
    }
}
