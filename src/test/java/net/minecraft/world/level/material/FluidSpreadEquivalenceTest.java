package net.minecraft.world.level.material;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.shorts.Short2BooleanMap;
import it.unimi.dsi.fastutil.shorts.Short2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.shorts.Short2ObjectMap;
import it.unimi.dsi.fastutil.shorts.Short2ObjectOpenHashMap;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Random;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class FluidSpreadEquivalenceTest {
    private static Method referenceSpread;
    private static Method waterHole;
    private static TestFluidTags tags;

    @BeforeAll
    static void bootstrap() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        tags = new TestFluidTags();
        // Keep exercising the original recursive implementation, including its
        // original hash caches, as an independent oracle for the bounded search.
        referenceSpread = FlowingFluid.class.getDeclaredMethod("getSpread", LevelReader.class,
                BlockPos.class, BlockState.class, BlockPos.MutableBlockPos.class, BlockPos.MutableBlockPos.class,
                Short2ObjectMap.class, Short2BooleanMap.class);
        referenceSpread.setAccessible(true);
        waterHole = FlowingFluid.class.getDeclaredMethod("isWaterHole", BlockGetter.class,
                Fluid.class, BlockPos.class, BlockState.class, BlockPos.class, BlockState.class);
        waterHole.setAccessible(true);
    }

    @AfterAll
    static void restoreTags() {
        tags.close();
    }

    @Test
    void boundedSearchMatchesRecursiveSearchAcrossRandomObstaclesAndWideSeams() throws Exception {
        FlowingFluid water = (FlowingFluid) Fluids.WATER;
        BlockState[] palette = {
                Blocks.AIR.defaultBlockState(), Blocks.STONE.defaultBlockState(), Blocks.WATER.defaultBlockState(),
                water.getFlowing(4, false).createLegacyBlock(), water.getFlowing(8, true).createLegacyBlock(),
                Blocks.LAVA.defaultBlockState(), Blocks.OAK_SLAB.defaultBlockState(),
                Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP),
                Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
                Blocks.OAK_DOOR.defaultBlockState(), Blocks.OAK_TRAPDOOR.defaultBlockState(),
                Blocks.OAK_FENCE.defaultBlockState(), Blocks.ICE.defaultBlockState(), Blocks.BUBBLE_COLUMN.defaultBlockState()
        };
        Random random = new Random(719462);
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE),
                Int1088.ONE.shiftLeftSaturated(160), Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX}) {
            BlockPos origin = new BlockPos(base, 64, base);
            Map<BlockPos, BlockState> blocks = new HashMap<>();
            LevelReader level = reader(blocks);
            for (int trial = 0; trial < 80; ++trial) {
                blocks.clear();
                for (int x = -6; x <= 6; ++x) {
                    for (int z = -6; z <= 6; ++z) {
                        blocks.put(origin.offset(x, 0, z), palette[random.nextInt(palette.length)]);
                        blocks.put(origin.offset(x, -1, z), random.nextInt(6) == 0 ? Blocks.AIR.defaultBlockState() : Blocks.STONE.defaultBlockState());
                    }
                }
                blocks.put(origin, Blocks.WATER.defaultBlockState());
                assertEquals(reference(water, level, origin, blocks.get(origin)), water.getSpread(level, origin, blocks.get(origin)),
                        "trial=" + trial + " base=" + base);
            }
        }
    }

    @Test
    void flatLedgeVisitsBoundedCellsRatherThanAllRecursivePaths() {
        FlowingFluid water = (FlowingFluid) Fluids.WATER;
        int[] queries = {0};
        LevelReader level = (LevelReader) Proxy.newProxyInstance(LevelReader.class.getClassLoader(), new Class<?>[] {LevelReader.class},
                (proxy, method, args) -> {
                    ++queries[0];
                    BlockState state = (((BlockPos) args[0]).getY() < 64 ? Blocks.STONE : Blocks.AIR).defaultBlockState();
                    return method.getName().equals("getFluidState") ? state.getFluidState() : state;
                });
        var spread = water.getSpread(level, BlockPos.ZERO.above(64), Blocks.WATER.defaultBlockState());
        assertEquals(4, spread.size());
        assertTrue(queries[0] < 180, "Redundant level queries: " + queries[0]);
    }

    @Test
    void longDrySearchesAndLavaInBothDimensionsKeepNearestHoleTies() throws Exception {
        Random random = new Random(872193);
        for (boolean warm : new boolean[] {false, true}) {
            DimensionType dimension = new DimensionType(OptionalLong.empty(), true, false, warm, true,
                    1.0, true, false, -64, 384, 384, null, BuiltinDimensionTypes.OVERWORLD_EFFECTS, 0.0F, null);
            for (FlowingFluid fluid : new FlowingFluid[] {(FlowingFluid) Fluids.WATER, (FlowingFluid) Fluids.LAVA}) {
                for (Int1088 axis : new Int1088[] {Int1088.ZERO, Int1088.fromLong(Long.MIN_VALUE),
                        Int1088.ONE.shiftLeftSaturated(1024), Int1088.MAX.subtractSaturated(Int1088.fromLong(2)), Int1088.MIN}) {
                    BlockPos origin = new BlockPos(axis, 64, axis);
                    Map<BlockPos, BlockState> blocks = new HashMap<>();
                    LevelReader level = (LevelReader) Proxy.newProxyInstance(LevelReader.class.getClassLoader(), new Class<?>[] {LevelReader.class},
                            (proxy, method, args) -> {
                                if (method.getName().equals("dimensionType")) return dimension;
                                BlockState state = blocks.getOrDefault(args[0], Blocks.AIR.defaultBlockState());
                                return method.getName().equals("getFluidState") ? state.getFluidState() : state;
                            });
                    for (int trial = 0; trial < 60; ++trial) {
                        blocks.clear();
                        for (int x = -6; x <= 6; ++x) {
                            for (int z = -6; z <= 6; ++z) {
                                blocks.put(origin.offset(x, -1, z), random.nextInt(40) == 0 ? Blocks.AIR.defaultBlockState() : Blocks.STONE.defaultBlockState());
                                blocks.put(origin.offset(x, 0, z), random.nextInt(8) == 0 ? Blocks.OAK_SLAB.defaultBlockState() : Blocks.AIR.defaultBlockState());
                            }
                        }
                        BlockState source = fluid.getSource(false).createLegacyBlock();
                        blocks.put(origin, source);
                        assertEquals(reference(fluid, level, origin, source), fluid.getSpread(level, origin, source),
                                "warm=" + warm + " fluid=" + fluid + " trial=" + trial + " axis=" + axis);
                    }
                }
            }
        }
    }

    @Test
    void pureWaterInteriorDoesNotDeriveEveryNeighborLiquid() {
        FlowingFluid water = (FlowingFluid) Fluids.WATER;
        int[] reads = {0}, writes = {0};
        LevelAccessor level = (LevelAccessor) Proxy.newProxyInstance(LevelAccessor.class.getClassLoader(), new Class<?>[] {LevelAccessor.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("setBlock")) {
                        ++writes[0];
                        return true;
                    }
                    ++reads[0];
                    return method.getName().equals("getFluidState") ? Fluids.WATER.defaultFluidState() : Blocks.WATER.defaultBlockState();
                });
        water.spread(level, new BlockPos(Int1088.ONE.shiftLeftSaturated(1024), 64, Int1088.ZERO), water.getSource(false));
        assertEquals(0, writes[0]);
        assertTrue(reads[0] <= 6, "Interior source performed " + reads[0] + " reads");
    }

    @Test
    void optimizedDownwardAndInteriorPathsKeepEveryWriteAndItsOrder() throws Exception {
        FlowingFluid water = (FlowingFluid) Fluids.WATER;
        BlockState[] palette = {Blocks.AIR.defaultBlockState(), Blocks.STONE.defaultBlockState(),
                Blocks.WATER.defaultBlockState(), water.getFlowing(5, false).createLegacyBlock(),
                Blocks.OAK_SLAB.defaultBlockState(), Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true)};
        Random random = new Random(42918);
        for (Int1088 axis : new Int1088[] {Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE), Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX}) {
            BlockPos origin = new BlockPos(axis, 64, axis);
            for (int trial = 0; trial < 100; ++trial) {
                Map<BlockPos, BlockState> blocks = new HashMap<>();
                for (int x = -5; x <= 5; ++x)
                    for (int z = -5; z <= 5; ++z)
                        for (int y = -2; y <= 0; ++y) blocks.put(origin.offset(x, y, z), palette[random.nextInt(palette.length)]);
                FluidState state = trial % 3 == 0 ? water.getSource(false) : water.getFlowing(trial % 7 + 1, trial % 3 == 1);
                blocks.put(origin, state.createLegacyBlock());
                Map<BlockPos, BlockState> expected = new HashMap<>(blocks), actual = new HashMap<>(blocks);
                List<String> expectedWrites = new ArrayList<>(), actualWrites = new ArrayList<>();
                referenceSpread(water, writable(expected, expectedWrites), origin, state);
                water.spread(writable(actual, actualWrites), origin, state);
                assertEquals(expected, actual, "Block difference at trial=" + trial + " axis=" + axis);
                assertEquals(expectedWrites, actualWrites, "Write-order difference at trial=" + trial + " axis=" + axis);
            }
        }
    }

    private static LevelAccessor writable(Map<BlockPos, BlockState> blocks, List<String> writes) {
        return (LevelAccessor) Proxy.newProxyInstance(LevelAccessor.class.getClassLoader(), new Class<?>[] {LevelAccessor.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("setBlock")) {
                        BlockPos pos = ((BlockPos) args[0]).immutable();
                        blocks.put(pos, (BlockState) args[1]);
                        writes.add(pos + ":" + args[1] + ":" + args[2]);
                        return true;
                    }
                    if (method.getName().equals("scheduleTick")) return null;
                    if (method.getName().equals("isClientSide")) return false;
                    BlockState state = blocks.getOrDefault(args[0], Blocks.AIR.defaultBlockState());
                    return method.getName().equals("getFluidState") ? state.getFluidState() : state;
                });
    }

    private static void referenceSpread(FlowingFluid fluid, LevelAccessor level, BlockPos origin, FluidState state) throws Exception {
        BlockState block = level.getBlockState(origin);
        BlockPos below = origin.below();
        BlockState belowBlock = level.getBlockState(below);
        FluidState next = fluid.getNewLiquid(level, below, belowBlock);
        if (fluid.canSpreadTo(level, origin, block, Direction.DOWN, below, belowBlock, level.getFluidState(below), next.getType())) {
            fluid.spreadTo(level, below, belowBlock, Direction.DOWN, next);
            int sources = 0;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                FluidState neighbor = level.getFluidState(origin.relative(direction));
                if (neighbor.isSource() && neighbor.getType().isSame(fluid)) ++sources;
            }
            if (sources < 3) return;
        } else if (!state.isSource() && (boolean) waterHole.invoke(fluid, level, next.getType(), origin, block, below, belowBlock)) {
            return;
        }
        if (state.getAmount() - fluid.getDropOff(level) <= 0 && !state.getValue(FlowingFluid.FALLING)) return;
        for (var entry : reference(fluid, level, origin, block).entrySet()) {
            BlockPos pos = origin.relative(entry.getKey());
            BlockState target = level.getBlockState(pos);
            if (fluid.canSpreadTo(level, origin, block, entry.getKey(), pos, target, target.getFluidState(), entry.getValue().getType())) {
                fluid.spreadTo(level, pos, target, entry.getKey(), entry.getValue());
            }
        }
    }

    private static LevelReader reader(Map<BlockPos, BlockState> blocks) {
        return (LevelReader) Proxy.newProxyInstance(LevelReader.class.getClassLoader(), new Class<?>[] {LevelReader.class},
                (proxy, method, args) -> {
                    BlockState state = blocks.getOrDefault(args[0], Blocks.AIR.defaultBlockState());
                    return method.getName().equals("getFluidState") ? state.getFluidState() : state;
                });
    }

    @SuppressWarnings("unchecked")
    private static Map<Direction, FluidState> reference(FlowingFluid fluid, LevelReader level, BlockPos origin, BlockState state) throws Exception {
        return (Map<Direction, FluidState>) referenceSpread.invoke(fluid, level, origin, state,
                new BlockPos.MutableBlockPos(), new BlockPos.MutableBlockPos(),
                new Short2ObjectOpenHashMap<>(), new Short2BooleanOpenHashMap());
    }
}
