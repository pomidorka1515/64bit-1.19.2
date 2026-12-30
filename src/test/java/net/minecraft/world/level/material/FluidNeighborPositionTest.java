package net.minecraft.world.level.material;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class FluidNeighborPositionTest {
    @Test
    void directHolesTieAndTickLocalCacheDoesNotRetainChangedBlocks() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        FlowingFluid water = (FlowingFluid) Fluids.WATER;
        BlockPos center = new BlockPos(Int1088.fromLong(Long.MAX_VALUE), 64, Int1088.ONE.shiftLeftSaturated(1024));
        BlockPos east = center.east().below(), west = center.west().below();
        AtomicReference<Set<BlockPos>> holes = new AtomicReference<>(Set.of(east, west));
        LevelReader reader = (LevelReader) Proxy.newProxyInstance(LevelReader.class.getClassLoader(), new Class<?>[] {LevelReader.class}, (proxy, method, args) -> {
            BlockPos pos = (BlockPos) args[0];
            BlockState state = (pos.getY() < 64 && !holes.get().contains(pos) ? Blocks.STONE : Blocks.AIR).defaultBlockState();
            return method.getName().equals("getFluidState") ? state.getFluidState() : state;
        });
        assertEquals(Set.of(Direction.EAST, Direction.WEST), water.getSpread(reader, center, Blocks.WATER.defaultBlockState()).keySet());
        holes.set(Set.of(east));
        assertEquals(Set.of(Direction.EAST), water.getSpread(reader, center, Blocks.WATER.defaultBlockState()).keySet());
        holes.set(Set.of(west));
        assertEquals(Set.of(Direction.WEST), water.getSpread(reader, center, Blocks.WATER.defaultBlockState()).keySet());
    }

    @Test
    void recursiveSlopeSearchKeepsParentPositionsStableAndFindsNearestHole() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        FlowingFluid water = (FlowingFluid) Fluids.WATER;
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE), Int1088.ONE.shiftLeftSaturated(1024)}) {
            BlockPos center = new BlockPos(base, 64, base);
            BlockPos hole = center.east(3).below();
            boolean[] nested = {false};
            LevelReader reader = (LevelReader) Proxy.newProxyInstance(LevelReader.class.getClassLoader(), new Class<?>[] {LevelReader.class}, (proxy, method, args) -> {
                if (!method.getName().equals("getBlockState") && !method.getName().equals("getFluidState"))
                    throw new AssertionError(method.getName());
                BlockPos pos = (BlockPos) args[0];
                BlockPos before = pos.immutable();
                if (!nested[0]) {
                    nested[0] = true;
                    try {
                        water.getSpread((LevelReader) proxy, center, Blocks.WATER.defaultBlockState());
                    } finally {
                        nested[0] = false;
                    }
                }
                assertEquals(before, pos, "Recursive/reentrant spread changed the parent cursor");
                BlockState state = pos.getY() < 64 && !pos.equals(hole) ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
                return method.getName().equals("getFluidState") ? state.getFluidState() : state;
            });
            assertEquals(Set.of(Direction.EAST), water.getSpread(reader, center, Blocks.WATER.defaultBlockState()).keySet());
        }
    }

    @Test
    void scalarFlowMatchesFrozenVectorNormalization() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        FlowingFluid water = (FlowingFluid) Fluids.WATER;
        Random random = new Random(74123);
        Direction[] directions = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        BlockPos center = new BlockPos(Int1088.ONE.shiftLeftSaturated(160), 64, Int1088.ZERO);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        LevelReader reader =
                (LevelReader)
                        Proxy.newProxyInstance(
                                LevelReader.class.getClassLoader(),
                                new Class<?>[] {LevelReader.class},
                                (proxy, method, args) -> {
                                    BlockState state = blocks.getOrDefault(args[0], Blocks.AIR.defaultBlockState());
                                    if (method.getName().equals("getFluidState"))
                                        return state.getFluidState();
                                    if (method.getName().equals("getBlockState"))
                                        return state;
                                    throw new AssertionError(method.getName());
                                });
        for (int run = 0; run < 500; ++run) {
            blocks.clear();
            FluidState current = water.getFlowing(1 + random.nextInt(8), random.nextBoolean());
            double x = 0, z = 0;
            for (Direction direction : directions) {
                BlockState neighbor = random.nextBoolean() ? Blocks.STONE.defaultBlockState() : water.getFlowing(1 + random.nextInt(8), false).createLegacyBlock();
                blocks.put(center.relative(direction), neighbor);
                float height = neighbor.getFluidState().getOwnHeight();
                float difference = height > 0 ? current.getOwnHeight() - height : 0;
                if (difference != 0) {
                    x += (double) ((float) direction.getStepX() * difference);
                    z += (double) ((float) direction.getStepZ() * difference);
                }
            }
            Vec3 expected = x == 0 && z == 0 ? Vec3.ZERO : new Vec3(x, 0, z);
            if (current.getValue(FlowingFluid.FALLING)) {
                for (Direction direction : directions) {
                    BlockPos neighbor = center.relative(direction);
                    if (water.isSolidFace(reader, neighbor, direction) || water.isSolidFace(reader, neighbor.above(), direction)) {
                        expected = expected.normalize().add(0, -6, 0);
                        break;
                    }
                }
            }
            expected = expected.normalize();
            var actual = water.getFlow(reader, center, current);
            assertEquals(Double.doubleToLongBits(expected.x), Double.doubleToLongBits(actual.x));
            assertEquals(Double.doubleToLongBits(expected.y), Double.doubleToLongBits(actual.y));
            assertEquals(Double.doubleToLongBits(expected.z), Double.doubleToLongBits(actual.z));
        }
    }

    @Test
    void liquidNeighborsPreserveSourcesFallingFlowAndReentrantQueries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        FlowingFluid water = (FlowingFluid) Fluids.WATER;
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE), Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX}) {
            BlockPos center = new BlockPos(base, 64, base);
            Map<BlockPos, BlockState> blocks = new HashMap<>();
            boolean[] nested = {false};
            LevelReader reader =
                    (LevelReader)
                            Proxy.newProxyInstance(
                                    LevelReader.class.getClassLoader(),
                                    new Class<?>[] {LevelReader.class},
                                    (proxy, method, args) -> {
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
