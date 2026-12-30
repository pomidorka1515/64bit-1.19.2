package net.minecraft.world.level.material;

import com.google.common.collect.Maps;
import com.mojang.datafixers.util.Pair;
import it.unimi.dsi.fastutil.shorts.Short2BooleanMap;
import it.unimi.dsi.fastutil.shorts.Short2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.shorts.Short2ObjectMap;
import it.unimi.dsi.fastutil.shorts.Short2ObjectOpenHashMap;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPosScratch;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public abstract class FlowingFluid extends Fluid {
    public static final BooleanProperty FALLING = BlockStateProperties.FALLING;
    public static final IntegerProperty LEVEL = BlockStateProperties.LEVEL_FLOWING;
    private static final ThreadLocal<OcclusionCache> OCCLUSION_CACHE = ThreadLocal.withInitial(OcclusionCache::new);
    private final Map<FluidState, VoxelShape> shapes = Maps.newIdentityHashMap();
    private static final ThreadLocal<FlowScratch> FLOW_SCRATCH = ThreadLocal.withInitial(FlowScratch::new);
    private static final ThreadLocal<SlopeScratch> SLOPE_SCRATCH = ThreadLocal.withInitial(SlopeScratch::new);
    private static final Direction[] FLOW_DIRECTIONS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private static final class FlowScratch {
        final BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();
        final BlockPos.MutableBlockPos vertical = new BlockPos.MutableBlockPos();
        FlowScratch nested;
        boolean inUse;
    }

    private static final class SlopeScratch {
        final Short2ObjectMap<Pair<BlockState, FluidState>> blocks = new Short2ObjectOpenHashMap<>();
        final Short2BooleanMap holes = new Short2BooleanOpenHashMap();
        // Vanilla water/lava searches never leave this 11x11 horizontal window.
        // Cache canonical states and edges, not allocating Pair/hash-map entries
        // or rewalking the same paths exponentially on a flat ledge.
        static final int RADIUS = 5, WIDTH = RADIUS * 2 + 1, SIZE = WIDTH * WIDTH;
        final BlockState[] states = new BlockState[SIZE];
        final BlockPos.MutableBlockPos[] positions = new BlockPos.MutableBlockPos[SIZE];
        final byte[] waterHoles = new byte[SIZE], knownEdges = new byte[SIZE], passableEdges = new byte[SIZE];
        final int[] visited = new int[SIZE], queue = new int[SIZE], distances = new int[SIZE];
        final BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();
        final BlockPos.MutableBlockPos below = new BlockPos.MutableBlockPos();
        int search;
        SlopeScratch nested;
        boolean inUse;

        int index(BlockPos origin, BlockPos pos) {
            int x = (int) (pos.xLow() - origin.xLow()) + RADIUS;
            int z = (int) (pos.zLow() - origin.zLow()) + RADIUS;
            return x * WIDTH + z;
        }

        BlockState state(LevelReader level, BlockPos origin, int index) {
            if (this.states[index] == null) {
                BlockPos.MutableBlockPos pos = this.positions[index];
                if (pos == null) this.positions[index] = pos = new BlockPos.MutableBlockPos();
                pos.setWithOffset(origin, index / WIDTH - RADIUS, 0, index % WIDTH - RADIUS);
                this.states[index] = level.getBlockState(pos);
            }
            return this.states[index];
        }

        int nextSearch() {
            if (++this.search == 0) {
                Arrays.fill(this.visited, 0);
                this.search = 1;
            }
            return this.search;
        }

        void clear() {
            Arrays.fill(this.states, null);
            Arrays.fill(this.waterHoles, (byte) 0);
            Arrays.fill(this.knownEdges, (byte) 0);
            Arrays.fill(this.passableEdges, (byte) 0);
        }
    }

    // Static shapes depend only on the two canonical states and the face.
    // Use fixed slots rather than allocating an LRU key for every fluid edge.
    private static final class OcclusionCache {
        private static final int SIZE = 512;
        final BlockState[] from = new BlockState[SIZE], to = new BlockState[SIZE];
        final Direction[] directions = new Direction[SIZE];
        final boolean[] passable = new boolean[SIZE];

        static int slot(BlockState from, BlockState to, Direction direction) {
            int hash = 31 * System.identityHashCode(from) + System.identityHashCode(to);
            return (hash * 31 + direction.ordinal()) & (SIZE - 1);
        }
    }

    protected void createFluidStateDefinition(StateDefinition.Builder<Fluid, FluidState> pBuilder) {
        pBuilder.add(FALLING);
    }

    public Vec3 getFlow(BlockGetter pBlockReader, BlockPos pPos, FluidState pFluidState) {
        FlowScratch scratch = acquireFlowScratch();
        try {
            return this.getFlow(pBlockReader, pPos, pFluidState, scratch);
        } finally {
            scratch.inUse = false;
        }
    }

    private static FlowScratch acquireFlowScratch() {
        FlowScratch scratch = FLOW_SCRATCH.get();
        while (scratch.inUse) {
            if (scratch.nested == null) scratch.nested = new FlowScratch();
            scratch = scratch.nested;
        }
        scratch.inUse = true;
        return scratch;
    }

    private Vec3 getFlow(BlockGetter pBlockReader, BlockPos pPos, FluidState pFluidState, FlowScratch scratch) {
        double d0 = 0.0D;
        double d1 = 0.0D;
        BlockPos.MutableBlockPos blockpos$mutableblockpos = scratch.neighbor;

        for (Direction direction : FLOW_DIRECTIONS) {
            blockpos$mutableblockpos.setWithOffset(pPos, direction);
            FluidState fluidstate = pBlockReader.getFluidState(blockpos$mutableblockpos);
            if (this.affectsFlow(fluidstate)) {
                float f = fluidstate.getOwnHeight();
                float f1 = 0.0F;
                if (f == 0.0F) {
                    if (!pBlockReader.getBlockState(blockpos$mutableblockpos).getMaterial().blocksMotion()) {
                        BlockPos blockpos = scratch.vertical.setWithOffset(blockpos$mutableblockpos, Direction.DOWN);
                        FluidState fluidstate1 = pBlockReader.getFluidState(blockpos);
                        if (this.affectsFlow(fluidstate1)) {
                            f = fluidstate1.getOwnHeight();
                            if (f > 0.0F) {
                                f1 = pFluidState.getOwnHeight() - (f - 0.8888889F);
                            }
                        }
                    }
                } else if (f > 0.0F) {
                    f1 = pFluidState.getOwnHeight() - f;
                }

                if (f1 != 0.0F) {
                    d0 += (double) ((float) direction.getStepX() * f1);
                    d1 += (double) ((float) direction.getStepZ() * f1);
                }
            }
        }

        // Keep both normalization stages scalar; chunk meshing queries this for every fluid face.
        if (d0 == 0.0D && d1 == 0.0D) {
            d0 = 0.0D;
            d1 = 0.0D;
        }
        double flowY = 0.0D;
        if (pFluidState.getValue(FALLING)) {
            for (Direction direction1 : FLOW_DIRECTIONS) {
                blockpos$mutableblockpos.setWithOffset(pPos, direction1);
                if (this.isSolidFace(pBlockReader, blockpos$mutableblockpos, direction1) || this.isSolidFace(pBlockReader, scratch.vertical.setWithOffset(blockpos$mutableblockpos, Direction.UP), direction1)) {
                    double length = Math.sqrt(d0 * d0 + 0.0D + d1 * d1);
                    if (length < 1.0E-4D) {
                        d0 = 0.0D;
                        d1 = 0.0D;
                    } else {
                        d0 = d0 / length + 0.0D;
                        d1 = d1 / length + 0.0D;
                    }
                    flowY = -6.0D;
                    break;
                }
            }
        }

        double length = Math.sqrt(d0 * d0 + flowY * flowY + d1 * d1);
        return length < 1.0E-4D ? Vec3.ZERO : new Vec3(d0 / length, flowY / length, d1 / length);
    }

    private boolean affectsFlow(FluidState pState) {
        return pState.isEmpty() || pState.getType().isSame(this);
    }

    protected boolean isSolidFace(BlockGetter pLevel, BlockPos pNeighborPos, Direction pSide) {
        BlockState blockstate = pLevel.getBlockState(pNeighborPos);
        FluidState fluidstate = pLevel.getFluidState(pNeighborPos);
        if (fluidstate.getType().isSame(this)) {
            return false;
        } else if (pSide == Direction.UP) {
            return true;
        } else {
            return blockstate.getMaterial() == Material.ICE ? false : blockstate.isFaceSturdy(pLevel, pNeighborPos, pSide);
        }
    }

    protected void spread(LevelAccessor pLevel, BlockPos pPos, FluidState pState) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            this.spread(pLevel, pPos, pState, scratch.pos());
        }
    }

    private void spread(LevelAccessor pLevel, BlockPos pPos, FluidState pState, BlockPos.MutableBlockPos below) {
        if (!pState.isEmpty()) {
            BlockState blockstate = pLevel.getBlockState(pPos);
            BlockPos blockpos = below.setWithOffset(pPos, Direction.DOWN);
            BlockState blockstate1 = pLevel.getBlockState(blockpos);
            // Pure liquid directly over its own liquid cannot replace it or
            // spread sideways unless it is a source. Avoid deriving the lower
            // liquid from six more neighbors for every interior water block.
            if ((this instanceof WaterFluid || this instanceof LavaFluid)
                    && blockstate.getBlock() instanceof LiquidBlock
                    && blockstate1.getBlock() instanceof LiquidBlock
                    && blockstate.getFluidState().getType().isSame(this)
                    && blockstate1.getFluidState().getType().isSame(this)
                    && !blockstate1.getFluidState().canBeReplacedWith(pLevel, blockpos, this.getFlowing(), Direction.DOWN)
                    && !blockstate1.getFluidState().canBeReplacedWith(pLevel, blockpos, this.getSource(), Direction.DOWN)) {
                if (pState.isSource()) this.spreadToSides(pLevel, pPos, pState, blockstate);
                return;
            }
            if (!this.canPassThroughWall(Direction.DOWN, pLevel, pPos, blockstate, blockpos, blockstate1)) {
                this.spreadToSides(pLevel, pPos, pState, blockstate);
                return;
            }
            FluidState fluidstate = this.getDownwardLiquid(pLevel, blockstate, blockpos, blockstate1);
            if (this.canSpreadTo(pLevel, pPos, blockstate, Direction.DOWN, blockpos, blockstate1, blockstate1.getFluidState(), fluidstate.getType())) {
                this.spreadTo(pLevel, blockpos, blockstate1, Direction.DOWN, fluidstate);
                // All four source neighbors reject sideways flow. Only the
                // three-source case can actually spread after falling down.
                if (this.sourceNeighborCount(pLevel, pPos) == 3) {
                    this.spreadToSides(pLevel, pPos, pState, blockstate);
                }
            } else if (pState.isSource() || !this.isWaterHole(pLevel, fluidstate.getType(), pPos, blockstate, blockpos, blockstate1)) {
                this.spreadToSides(pLevel, pPos, pState, blockstate);
            }
        }
    }

    private FluidState getDownwardLiquid(LevelReader level, BlockState fromState, BlockPos below, BlockState belowState) {
        if ((this instanceof WaterFluid || this instanceof LavaFluid)
                && belowState.isAir() && fromState.getBlock() instanceof LiquidBlock
                && fromState.getFluidState().getType().isSame(this)) {
            if (!this.canConvertToSource()) return this.getFlowing(8, true);
            // Without support, water cannot become a source even with two
            // source neighbors. The known liquid above therefore wins outright.
            FlowScratch scratch = acquireFlowScratch();
            try {
                BlockState support = level.getBlockState(scratch.vertical.setWithOffset(below, Direction.DOWN));
                if (!support.getMaterial().isSolid() && !this.isSourceBlockOfThisType(support.getFluidState())) {
                    return this.getFlowing(8, true);
                }
            } finally {
                scratch.inUse = false;
            }
        }
        return this.getNewLiquid(level, below, belowState);
    }

    private void spreadToSides(LevelAccessor pLevel, BlockPos pPos, FluidState pFluidState, BlockState pBlockState) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            this.spreadToSides(pLevel, pPos, pFluidState, pBlockState, scratch.pos());
        }
    }

    private void spreadToSides(LevelAccessor pLevel, BlockPos pPos, FluidState pFluidState, BlockState pBlockState, BlockPos.MutableBlockPos neighbor) {
        int i = pFluidState.getAmount() - this.getDropOff(pLevel);
        if (pFluidState.getValue(FALLING)) {
            i = 7;
        }

        if (i > 0) {
            Map<Direction, FluidState> map = this.getSpread(pLevel, pPos, pBlockState);

            for (Map.Entry<Direction, FluidState> entry : map.entrySet()) {
                Direction direction = entry.getKey();
                FluidState fluidstate = entry.getValue();
                BlockPos blockpos = neighbor.setWithOffset(pPos, direction);
                BlockState blockstate = pLevel.getBlockState(blockpos);
                if (this.canSpreadTo(pLevel, pPos, pBlockState, direction, blockpos, blockstate, pLevel.getFluidState(blockpos), fluidstate.getType())) {
                    this.spreadTo(pLevel, blockpos, blockstate, direction, fluidstate);
                }
            }
        }
    }

    protected FluidState getNewLiquid(LevelReader pLevel, BlockPos pPos, BlockState pBlockState) {
        FlowScratch scratch = acquireFlowScratch();
        try {
            return this.getNewLiquid(pLevel, pPos, pBlockState, scratch);
        } finally {
            scratch.inUse = false;
        }
    }

    private FluidState getNewLiquid(LevelReader pLevel, BlockPos pPos, BlockState pBlockState, FlowScratch scratch) {
        int i = 0;
        int j = 0;

        for (Direction direction : FLOW_DIRECTIONS) {
            BlockPos blockpos = scratch.neighbor.setWithOffset(pPos, direction);
            BlockState blockstate = pLevel.getBlockState(blockpos);
            FluidState fluidstate = blockstate.getFluidState();
            if (fluidstate.getType().isSame(this) && this.canPassThroughWall(direction, pLevel, pPos, pBlockState, blockpos, blockstate)) {
                if (fluidstate.isSource()) {
                    ++j;
                }

                i = Math.max(i, fluidstate.getAmount());
            }
        }

        if (this.canConvertToSource() && j >= 2) {
            BlockState blockstate1 = pLevel.getBlockState(scratch.vertical.setWithOffset(pPos, Direction.DOWN));
            FluidState fluidstate1 = blockstate1.getFluidState();
            if (blockstate1.getMaterial().isSolid() || this.isSourceBlockOfThisType(fluidstate1)) {
                return this.getSource(false);
            }
        }

        BlockPos blockpos1 = scratch.vertical.setWithOffset(pPos, Direction.UP);
        BlockState blockstate2 = pLevel.getBlockState(blockpos1);
        FluidState fluidstate2 = blockstate2.getFluidState();
        if (!fluidstate2.isEmpty() && fluidstate2.getType().isSame(this) && this.canPassThroughWall(Direction.UP, pLevel, pPos, pBlockState, blockpos1, blockstate2)) {
            return this.getFlowing(8, true);
        } else {
            int k = i - this.getDropOff(pLevel);
            return k <= 0 ? Fluids.EMPTY.defaultFluidState() : this.getFlowing(k, false);
        }
    }

    private boolean canPassThroughWall(Direction p_76062_, BlockGetter p_76063_, BlockPos p_76064_, BlockState p_76065_, BlockPos p_76066_, BlockState p_76067_) {
        // These vanilla blocks always have an empty collision face for fluid
        // queries. Most open-water searches consist entirely of these edges.
        if (hasEmptyFluidCollision(p_76065_) && hasEmptyFluidCollision(p_76067_)) return true;
        OcclusionCache cache = null;
        int slot = 0;
        if (!p_76065_.getBlock().hasDynamicShape() && !p_76067_.getBlock().hasDynamicShape()) {
            cache = OCCLUSION_CACHE.get();
            slot = OcclusionCache.slot(p_76065_, p_76067_, p_76062_);
            if (cache.from[slot] == p_76065_ && cache.to[slot] == p_76067_ && cache.directions[slot] == p_76062_) return cache.passable[slot];
        }

        VoxelShape voxelshape1 = p_76065_.getCollisionShape(p_76063_, p_76064_);
        VoxelShape voxelshape = p_76067_.getCollisionShape(p_76063_, p_76066_);
        boolean flag = !Shapes.mergedFaceOccludes(voxelshape1, voxelshape, p_76062_);
        if (cache != null) {
            cache.from[slot] = p_76065_;
            cache.to[slot] = p_76067_;
            cache.directions[slot] = p_76062_;
            cache.passable[slot] = flag;
        }

        return flag;
    }

    private static boolean hasEmptyFluidCollision(BlockState state) {
        Block block = state.getBlock();
        return block instanceof AirBlock || block == Blocks.WATER || block == Blocks.LAVA;
    }

    public abstract Fluid getFlowing();

    public FluidState getFlowing(int pLevel, boolean pFalling) {
        return this.getFlowing().defaultFluidState().setValue(LEVEL, Integer.valueOf(pLevel)).setValue(FALLING, Boolean.valueOf(pFalling));
    }

    public abstract Fluid getSource();

    public FluidState getSource(boolean pFalling) {
        return this.getSource().defaultFluidState().setValue(FALLING, Boolean.valueOf(pFalling));
    }

    protected abstract boolean canConvertToSource();

    protected void spreadTo(LevelAccessor pLevel, BlockPos pPos, BlockState pBlockState, Direction pDirection, FluidState pFluidState) {
        if (pBlockState.getBlock() instanceof LiquidBlockContainer) {
            ((LiquidBlockContainer) pBlockState.getBlock()).placeLiquid(pLevel, pPos, pBlockState, pFluidState);
        } else {
            if (!pBlockState.isAir()) {
                this.beforeDestroyingBlock(pLevel, pPos, pBlockState);
            }

            pLevel.setBlock(pPos, pFluidState.createLegacyBlock(), 3);
        }
    }

    protected abstract void beforeDestroyingBlock(LevelAccessor pLevel, BlockPos pPos, BlockState pState);

    private static short getCacheKey(BlockPos p_76059_, BlockPos p_76060_) {
        // The search probes only a few blocks from its origin, even across a
        // limb seam. It needs only the difference modulo 256 for each axis.
        int x = (int) (p_76060_.xLow() - p_76059_.xLow());
        int z = (int) (p_76060_.zLow() - p_76059_.zLow());
        return (short) (((x + 128) & 255) << 8 | (z + 128) & 255);
    }

    protected int getSlopeDistance(LevelReader p_76027_, BlockPos p_76028_, int p_76029_, Direction p_76030_, BlockState p_76031_, BlockPos p_76032_, Short2ObjectMap<Pair<BlockState, FluidState>> p_76033_, Short2BooleanMap p_76034_) {
        // Each recursive level owns distinct cursors; the parent position stays stable.
        try (BlockPosScratch neighbor = BlockPosScratch.acquire(); BlockPosScratch below = BlockPosScratch.acquire()) {
            return this.getSlopeDistance(p_76027_, p_76028_, p_76029_, p_76030_, p_76031_, p_76032_, p_76033_, p_76034_, neighbor.pos(), below.pos());
        }
    }

    private int getSlopeDistance(LevelReader p_76027_, BlockPos p_76028_, int p_76029_, Direction p_76030_, BlockState p_76031_, BlockPos p_76032_, Short2ObjectMap<Pair<BlockState, FluidState>> p_76033_, Short2BooleanMap p_76034_, BlockPos.MutableBlockPos neighbor, BlockPos.MutableBlockPos below) {
        int i = 1000;

        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (direction != p_76030_) {
                BlockPos blockpos = neighbor.setWithOffset(p_76028_, direction);
                short short1 = getCacheKey(p_76032_, blockpos);
                Pair<BlockState, FluidState> pair = cachedSlopeState(p_76027_, blockpos, short1, p_76033_);
                BlockState blockstate = pair.getFirst();
                FluidState fluidstate = pair.getSecond();
                if (this.canPassThrough(p_76027_, this.getFlowing(), p_76028_, p_76031_, direction, blockpos, blockstate, fluidstate)) {
                    boolean flag = this.cachedWaterHole(p_76027_, blockpos, blockstate, below, short1, p_76034_);
                    if (flag) {
                        return p_76029_;
                    }

                    if (i > p_76029_ + 1 && p_76029_ < this.getSlopeFindDistance(p_76027_)) {
                        int j = this.getSlopeDistance(p_76027_, blockpos, p_76029_ + 1, direction.getOpposite(), blockstate, p_76032_, p_76033_, p_76034_);
                        if (j < i) {
                            i = j;
                        }
                    }
                }
            }
        }

        return i;
    }

    private static Pair<BlockState, FluidState> cachedSlopeState(LevelReader level, BlockPos pos, short key, Short2ObjectMap<Pair<BlockState, FluidState>> blocks) {
        Pair<BlockState, FluidState> state = blocks.get(key);
        if (state == blocks.defaultReturnValue() && !blocks.containsKey(key)) {
            BlockState block = level.getBlockState(pos);
            state = Pair.of(block, block.getFluidState());
            blocks.put(key, state);
        }
        return state;
    }

    private boolean cachedWaterHole(LevelReader level, BlockPos pos, BlockState state, BlockPos.MutableBlockPos below, short key, Short2BooleanMap holes) {
        // Only the default value is ambiguous between a cache hit and a miss.
        boolean hole = holes.get(key);
        if (hole != holes.defaultReturnValue() || holes.containsKey(key)) return hole;
        below.setWithOffset(pos, Direction.DOWN);
        hole = this.isWaterHole(level, this.getFlowing(), pos, state, below, level.getBlockState(below));
        holes.put(key, hole);
        return hole;
    }

    private boolean isWaterHole(BlockGetter p_75957_, Fluid p_75958_, BlockPos p_75959_, BlockState p_75960_, BlockPos p_75961_, BlockState p_75962_) {
        if (!this.canPassThroughWall(Direction.DOWN, p_75957_, p_75959_, p_75960_, p_75961_, p_75962_)) {
            return false;
        } else {
            return p_75962_.getFluidState().getType().isSame(this) ? true : this.canHoldFluid(p_75957_, p_75961_, p_75962_, p_75958_);
        }
    }

    private boolean canPassThrough(BlockGetter p_75964_, Fluid p_75965_, BlockPos p_75966_, BlockState p_75967_, Direction p_75968_, BlockPos p_75969_, BlockState p_75970_, FluidState p_75971_) {
        return !this.isSourceBlockOfThisType(p_75971_) && this.canPassThroughWall(p_75968_, p_75964_, p_75966_, p_75967_, p_75969_, p_75970_) && this.canHoldFluid(p_75964_, p_75969_, p_75970_, p_75965_);
    }

    private boolean isSourceBlockOfThisType(FluidState pState) {
        return pState.getType().isSame(this) && pState.isSource();
    }

    protected abstract int getSlopeFindDistance(LevelReader pLevel);

    private int sourceNeighborCount(LevelReader pLevel, BlockPos pPos) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            int i = 0;

            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos blockpos = scratch.pos().setWithOffset(pPos, direction);
                FluidState fluidstate = pLevel.getFluidState(blockpos);
                if (this.isSourceBlockOfThisType(fluidstate)) {
                    ++i;
                }
            }

            return i;
        }
    }

    protected Map<Direction, FluidState> getSpread(LevelReader pLevel, BlockPos pPos, BlockState pState) {
        SlopeScratch scratch = SLOPE_SCRATCH.get();
        while (scratch.inUse) {
            if (scratch.nested == null) scratch.nested = new SlopeScratch();
            scratch = scratch.nested;
        }
        scratch.inUse = true;
        try {
            int distance = this.getSlopeFindDistance(pLevel);
            if (distance >= 0 && distance < SlopeScratch.RADIUS) {
                return this.getSpread(pLevel, pPos, pState, scratch, distance);
            }
            return this.getSpread(pLevel, pPos, pState, scratch.neighbor, scratch.below, scratch.blocks, scratch.holes);
        } finally {
            scratch.clear();
            scratch.blocks.clear();
            scratch.holes.clear();
            scratch.inUse = false;
        }
    }

    private Map<Direction, FluidState> getSpread(LevelReader level, BlockPos origin, BlockState state, SlopeScratch scratch, int maxDistance) {
        int best = 1000;
        Map<Direction, FluidState> result = null;
        for (Direction direction : FLOW_DIRECTIONS) {
            int index = scratch.index(origin, scratch.neighbor.setWithOffset(origin, direction));
            BlockState neighborState = scratch.state(level, origin, index);
            FluidState existing = neighborState.getFluidState();
            // Sources cannot accept side flow, regardless of the derived state.
            if (this.isSourceBlockOfThisType(existing)) continue;
            BlockPos neighbor = scratch.positions[index];
            FluidState incoming = this.getNewLiquid(level, neighbor, neighborState);
            if (!this.canPassThrough(level, incoming.getType(), origin, state, direction, neighbor, neighborState, existing)) continue;
            int distance;
            if (this.isWaterHole(level, scratch, index)) {
                distance = 0;
            } else if (best != 0) {
                distance = this.getSlopeDistance(level, origin, index, direction.getOpposite(), scratch, Math.min(maxDistance, best));
            } else {
                continue;
            }
            if (distance < best && result != null) result.clear();
            if (distance <= best) {
                if (result == null) result = Maps.newEnumMap(Direction.class);
                result.put(direction, incoming);
                best = distance;
            }
        }
        return result == null ? Collections.emptyMap() : result;
    }

    private boolean isWaterHole(LevelReader level, SlopeScratch scratch, int index) {
        byte cached = scratch.waterHoles[index];
        if (cached != 0) return cached == 2;
        BlockPos pos = scratch.positions[index];
        BlockPos below = scratch.below.setWithOffset(pos, Direction.DOWN);
        boolean hole = this.isWaterHole(level, this.getFlowing(), pos, scratch.states[index], below, level.getBlockState(below));
        scratch.waterHoles[index] = (byte) (hole ? 2 : 1);
        return hole;
    }

    private int getSlopeDistance(LevelReader level, BlockPos origin, int start, Direction excluded, SlopeScratch scratch, int maxDistance) {
        // Unit-cost breadth-first search visits a cell once per starting side.
        // Unlike a depth-first walk, cycles on a flat puddle cost O(r^2), not O(3^r).
        // Keep each side independent so equally short routes still all spread.
        int search = scratch.nextSearch();
        scratch.queue[0] = start;
        scratch.distances[0] = 1;
        scratch.visited[start] = search;
        int head = 0, tail = 1;
        while (head < tail) {
            int current = scratch.queue[head];
            int distance = scratch.distances[head++];
            BlockPos pos = scratch.positions[current];
            BlockState state = scratch.states[current];
            for (int d = 0; d < FLOW_DIRECTIONS.length; ++d) {
                Direction direction = FLOW_DIRECTIONS[d];
                if (current == start && direction == excluded) continue;
                // Interior searches use local offsets only. At the two saturated
                // world endpoints fall back to the exact cursor calculation.
                int next;
                if (pos.xLimbCount() < Int1088.LIMBS && pos.zLimbCount() < Int1088.LIMBS) {
                    next = current + (int) direction.getStepX() * SlopeScratch.WIDTH + (int) direction.getStepZ();
                } else {
                    next = scratch.index(origin, scratch.neighbor.setWithOffset(pos, direction));
                }
                if (scratch.visited[next] == search) continue;
                BlockState nextState = scratch.state(level, origin, next);
                int edge = 1 << d;
                if ((scratch.knownEdges[current] & edge) == 0) {
                    if (this.canPassThrough(level, this.getFlowing(), pos, state, direction,
                            scratch.positions[next], nextState, nextState.getFluidState())) {
                        scratch.passableEdges[current] |= edge;
                    }
                    scratch.knownEdges[current] |= edge;
                }
                if ((scratch.passableEdges[current] & edge) == 0) continue;
                scratch.visited[next] = search;
                if (this.isWaterHole(level, scratch, next)) return distance;
                if (distance < maxDistance) {
                    scratch.queue[tail] = next;
                    scratch.distances[tail++] = distance + 1;
                }
            }
        }
        return 1000;
    }

    private Map<Direction, FluidState> getSpread(LevelReader pLevel, BlockPos pPos, BlockState pState, BlockPos.MutableBlockPos neighbor, BlockPos.MutableBlockPos below,
            Short2ObjectMap<Pair<BlockState, FluidState>> short2objectmap, Short2BooleanMap short2booleanmap) {
        int i = 1000;
        Map<Direction, FluidState> map = Maps.newEnumMap(Direction.class);

        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos blockpos = neighbor.setWithOffset(pPos, direction);
            short short1 = getCacheKey(pPos, blockpos);
            Pair<BlockState, FluidState> pair = cachedSlopeState(pLevel, blockpos, short1, short2objectmap);
            BlockState blockstate = pair.getFirst();
            FluidState fluidstate = pair.getSecond();
            FluidState fluidstate1 = this.getNewLiquid(pLevel, blockpos, blockstate);
            if (this.canPassThrough(pLevel, fluidstate1.getType(), pPos, pState, direction, blockpos, blockstate, fluidstate)) {
                boolean flag = this.cachedWaterHole(pLevel, blockpos, blockstate, below, short1, short2booleanmap);
                int j;
                if (flag) {
                    j = 0;
                } else if (i != 0) {
                    j = this.getSlopeDistance(pLevel, blockpos, 1, direction.getOpposite(), blockstate, pPos, short2objectmap, short2booleanmap);
                } else {
                    continue;
                }

                if (j < i) {
                    map.clear();
                }

                if (j <= i) {
                    map.put(direction, fluidstate1);
                    i = j;
                }
            }
        }

        return map;
    }

    private boolean canHoldFluid(BlockGetter pLevel, BlockPos pPos, BlockState pState, Fluid pFluid) {
        Block block = pState.getBlock();
        if (block instanceof LiquidBlockContainer) {
            return ((LiquidBlockContainer) block).canPlaceLiquid(pLevel, pPos, pState, pFluid);
        } else if (!(block instanceof DoorBlock) && !pState.is(BlockTags.SIGNS) && !pState.is(Blocks.LADDER) && !pState.is(Blocks.SUGAR_CANE) && !pState.is(Blocks.BUBBLE_COLUMN)) {
            Material material = pState.getMaterial();
            if (material != Material.PORTAL && material != Material.STRUCTURAL_AIR && material != Material.WATER_PLANT && material != Material.REPLACEABLE_WATER_PLANT) {
                return !material.blocksMotion();
            } else {
                return false;
            }
        } else {
            return false;
        }
    }

    protected boolean canSpreadTo(BlockGetter pLevel, BlockPos pFromPos, BlockState pFromBlockState, Direction pDirection, BlockPos pToPos, BlockState pToBlockState, FluidState pToFluidState, Fluid pFluid) {
        return pToFluidState.canBeReplacedWith(pLevel, pToPos, pFluid, pDirection) && this.canPassThroughWall(pDirection, pLevel, pFromPos, pFromBlockState, pToPos, pToBlockState) && this.canHoldFluid(pLevel, pToPos, pToBlockState, pFluid);
    }

    protected abstract int getDropOff(LevelReader pLevel);

    protected int getSpreadDelay(Level p_75998_, BlockPos p_75999_, FluidState p_76000_, FluidState p_76001_) {
        return this.getTickDelay(p_75998_);
    }

    public void tick(Level pLevel, BlockPos pPos, FluidState pState) {
        if (!pState.isSource()) {
            FluidState fluidstate = this.getNewLiquid(pLevel, pPos, pLevel.getBlockState(pPos));
            int i = this.getSpreadDelay(pLevel, pPos, pState, fluidstate);
            if (fluidstate.isEmpty()) {
                pState = fluidstate;
                pLevel.setBlock(pPos, Blocks.AIR.defaultBlockState(), 3);
            } else if (!fluidstate.equals(pState)) {
                pState = fluidstate;
                BlockState blockstate = fluidstate.createLegacyBlock();
                pLevel.setBlock(pPos, blockstate, 2);
                pLevel.scheduleTick(pPos, fluidstate.getType(), i);
                pLevel.updateNeighborsAt(pPos, blockstate.getBlock());
            }
        }

        this.spread(pLevel, pPos, pState);
    }

    protected static int getLegacyLevel(FluidState pState) {
        return pState.isSource() ? 0 : 8 - Math.min(pState.getAmount(), 8) + (pState.getValue(FALLING) ? 8 : 0);
    }

    private static boolean hasSameAbove(FluidState pFluidState, BlockGetter pLevel, BlockPos pPos) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            return pFluidState.getType().isSame(pLevel.getFluidState(scratch.pos().setWithOffset(pPos, Direction.UP)).getType());
        }
    }

    public float getHeight(FluidState pState, BlockGetter pLevel, BlockPos pPos) {
        return hasSameAbove(pState, pLevel, pPos) ? 1.0F : pState.getOwnHeight();
    }

    public float getOwnHeight(FluidState pState) {
        return (float) pState.getAmount() / 9.0F;
    }

    public abstract int getAmount(FluidState pState);

    public VoxelShape getShape(FluidState pState, BlockGetter pLevel, BlockPos pPos) {
        return pState.getAmount() == 9 && hasSameAbove(pState, pLevel, pPos)
                ? Shapes.block()
                : this.shapes.computeIfAbsent(
                        pState,
                        p_76073_ -> {
                            return Shapes.box(0.0D, 0.0D, 0.0D, 1.0D, (double) p_76073_.getHeight(pLevel, pPos), 1.0D);
                        });
    }
}
