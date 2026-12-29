package net.minecraft.world.level.block;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class CropPositionAllocationTest {
    private static volatile float sink;

    @Test
    void warmedGrowthQueriesDoNotAllocatePerTick() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        BlockGetter reader = new BlockGetter() {
            public BlockEntity getBlockEntity(BlockPos pos) {
                return null;
            }
            public BlockState getBlockState(BlockPos pos) {
                return Blocks.AIR.defaultBlockState();
            }
            public FluidState getFluidState(BlockPos pos) {
                return Fluids.EMPTY.defaultFluidState();
            }
            public int getHeight() {
                return 384;
            }
            public int getMinBuildHeight() {
                return -64;
            }
        };
        BlockPos origin = new BlockPos(Int1088.ONE.shiftLeftSaturated(1024), 64, Int1088.MIN);
        for (int warmup = 0; warmup < 20; ++warmup) sink = growthLoop(reader, origin);
        long before = bean.getThreadAllocatedBytes(Thread.currentThread().getId());
        sink = growthLoop(reader, origin);
        long bytes = bean.getThreadAllocatedBytes(Thread.currentThread().getId()) - before;
        assertTrue(bytes < 4096, "Growth queries allocated " + bytes + " bytes");
    }

    private static float growthLoop(BlockGetter reader, BlockPos origin) {
        float result = 0;
        for (int i = 0; i < 10000; ++i) result += CropBlock.getGrowthSpeed(Blocks.WHEAT, reader, origin);
        return result;
    }

    @Test
    void growthSpeedMatchesImmutableQueriesIncludingWorldEdgesAndReentry() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Random random = new Random(734321);
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE), Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX}) {
            BlockPos origin = new BlockPos(base, 64, base);
            Map<BlockPos, BlockState> blocks = new HashMap<>();
            boolean[] nested = {false};
            BlockGetter reader = (BlockGetter) Proxy.newProxyInstance(BlockGetter.class.getClassLoader(), new Class<?>[] {BlockGetter.class}, (proxy, method, args) -> {
                if (!method.getName().equals("getBlockState"))
                    throw new AssertionError(method.getName());
                BlockPos pos = (BlockPos) args[0];
                BlockPos snapshot = pos.immutable();
                if (!nested[0]) {
                    nested[0] = true;
                    try {
                        CropBlock.getGrowthSpeed(Blocks.WHEAT, (BlockGetter) proxy, origin);
                    } finally {
                        nested[0] = false;
                    }
                }
                assertEquals(snapshot, pos, "Reentrant query mutated its caller's cursor");
                return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
            });
            for (int run = 0; run < 100; ++run) {
                blocks.clear();
                for (int x = -1; x <= 1; ++x) {
                    for (int z = -1; z <= 1; ++z) {
                        blocks.put(origin.offset(x, -1, z), random.nextBoolean() ? Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, random.nextInt(8)) : Blocks.DIRT.defaultBlockState());
                        if (random.nextBoolean())
                            blocks.put(origin.offset(x, 0, z), Blocks.WHEAT.defaultBlockState());
                    }
                }
                assertEquals(legacyGrowth(blocks, origin), CropBlock.getGrowthSpeed(Blocks.WHEAT, reader, origin));
            }
        }
    }

    private static float legacyGrowth(Map<BlockPos, BlockState> blocks, BlockPos origin) {
        float speed = 1;
        for (int x = -1; x <= 1; ++x) {
            for (int z = -1; z <= 1; ++z) {
                BlockState state = blocks.getOrDefault(origin.below().offset(x, 0, z), Blocks.AIR.defaultBlockState());
                float contribution = state.is(Blocks.FARMLAND) ? state.getValue(FarmBlock.MOISTURE) > 0 ? 3 : 1 : 0;
                speed += x != 0 || z != 0 ? contribution / 4 : contribution;
            }
        }
        boolean x = isCrop(blocks, origin.west()) || isCrop(blocks, origin.east());
        boolean z = isCrop(blocks, origin.north()) || isCrop(blocks, origin.south());
        if (x && z || isCrop(blocks, origin.west().north()) || isCrop(blocks, origin.east().north()) || isCrop(blocks, origin.east().south()) || isCrop(blocks, origin.west().south()))
            speed /= 2;
        return speed;
    }

    private static boolean isCrop(Map<BlockPos, BlockState> blocks, BlockPos pos) {
        return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()).is(Blocks.WHEAT);
    }
}
