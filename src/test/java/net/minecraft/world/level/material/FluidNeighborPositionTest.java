package net.minecraft.world.level.material;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FluidNeighborPositionTest {
    @Test
    void liquidNeighborsPreserveSourcesFallingFlowAndReentrantQueries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        FlowingFluid water = (FlowingFluid) Fluids.WATER;
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE),
                Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX}) {
            BlockPos center = new BlockPos(base, 64, base);
            Map<BlockPos, BlockState> blocks = new HashMap<>();
            boolean[] nested = {false};
            LevelReader reader = (LevelReader) Proxy.newProxyInstance(LevelReader.class.getClassLoader(),
                    new Class<?>[] {LevelReader.class}, (proxy, method, args) -> {
                        if (method.getName().equals("getFluidState")) {
                            return blocks.getOrDefault(args[0], Blocks.AIR.defaultBlockState()).getFluidState();
                        }
                        if (method.getName().equals("getBlockState")) {
                            BlockPos pos = (BlockPos) args[0];
                            BlockPos before = new BlockPos(pos);
                            if (!nested[0]) {
                                nested[0] = true;
                                try {
                                    water.getNewLiquid((LevelReader) proxy, center, Blocks.AIR.defaultBlockState());
                                } finally {
                                    nested[0] = false;
                                }
                            }
                            assertEquals(before, pos, "Nested lookup changed the outer scratch cursor");
                            return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
                        }
                        throw new AssertionError("Unexpected level call: " + method.getName());
                    });
            assertTrue(water.getNewLiquid(reader, center, Blocks.AIR.defaultBlockState()).isEmpty());
            // Choose inward neighbors at the saturated world endpoints.
            Direction x = base.equals(Int1088.MAX) ? Direction.WEST : Direction.EAST;
            Direction z = base.equals(Int1088.MAX) ? Direction.NORTH : Direction.SOUTH;
            blocks.put(center.relative(x), Blocks.WATER.defaultBlockState());
            assertEquals(water.getFlowing(7, false), water.getNewLiquid(reader, center, Blocks.AIR.defaultBlockState()));
            blocks.put(center.relative(z), Blocks.WATER.defaultBlockState());
            blocks.put(center.below(), Blocks.STONE.defaultBlockState());
            assertEquals(water.getSource(false), water.getNewLiquid(reader, center, Blocks.AIR.defaultBlockState()));
            blocks.clear();
            blocks.put(center.above(), Blocks.WATER.defaultBlockState());
            assertEquals(water.getFlowing(8, true), water.getNewLiquid(reader, center, Blocks.AIR.defaultBlockState()));
        }
    }
}
