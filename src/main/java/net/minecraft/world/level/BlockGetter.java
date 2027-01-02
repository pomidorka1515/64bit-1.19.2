package net.minecraft.world.level;

import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPosScratch;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.ExactVec3;
import net.minecraft.world.phys.SectorPhysicsOrigin;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

public interface BlockGetter extends LevelHeightAccessor {
    /** Prevents an unbounded DDA from monopolizing the server tick thread. */
    int MAX_RAYCAST_STEPS = 4096;

    @Nullable
    BlockEntity getBlockEntity(BlockPos pPos);

    default <T extends BlockEntity> Optional<T> getBlockEntity(BlockPos pPos, BlockEntityType<T> pBlockEntityType) {
        BlockEntity blockentity = this.getBlockEntity(pPos);
        return blockentity != null && blockentity.getType() == pBlockEntityType ? Optional.of((T) blockentity) : Optional.empty();
    }

    BlockState getBlockState(BlockPos p_45571_);

    FluidState getFluidState(BlockPos pPos);

    default int getLightEmission(BlockPos pPos) {
        return this.getBlockState(pPos).getLightEmission();
    }

    default int getMaxLightLevel() {
        return 15;
    }

    default Stream<BlockState> getBlockStates(AABB pArea) {
        return BlockPos.betweenClosedStream(pArea).map(this::getBlockState);
    }

    default BlockHitResult isBlockInLine(ClipBlockStateContext pContext) {
        if (pContext.getFrom() instanceof ExactVec3 || pContext.getTo() instanceof ExactVec3) {
            var from = SectorVec3.fromApproximate(pContext.getFrom());
            var to = SectorVec3.fromApproximate(pContext.getTo());
            var origin = SectorPhysicsOrigin.from(from);
            Vec3 localFrom = origin.toLocal(from);
            Vec3 localTo = origin.toLocal(to);
            if (!from.isLocalTo(to)) throw new IllegalArgumentException("Ray exceeds safe local physics span");
            Vec3 delta = localTo.subtract(localFrom);
            Vec3 ddaTo =
                    localFrom.add(
                            Math.abs(delta.x) < 1.0E-9D ? Math.copySign(1.0E-9D, delta.x) : delta.x,
                            Math.abs(delta.y) < 1.0E-9D ? Math.copySign(1.0E-9D, delta.y) : delta.y,
                             Math.abs(delta.z) < 1.0E-9D ? Math.copySign(1.0E-9D, delta.z) : delta.z);
            try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            return traverseBlocks(
                    localFrom,
                    ddaTo,
                    pContext,
                    (context, local) -> {
                        BlockPos world = scratch.pos().set(origin.originBlockX(), origin.originBlockY(), origin.originBlockZ()).move(local);
                        return context.isTargetBlock().test(this.getBlockState(world)) ? new BlockHitResult(Vec3.atCenterOf(world), Direction.UP, world, false) : null;
                    },
                    context -> BlockHitResult.missExact(to, Direction.UP, to.blockPosition()));
            }
        }
        return traverseBlocks(
                pContext.getFrom(),
                pContext.getTo(),
                pContext,
                (p_151356_, p_151357_) -> {
                    BlockState blockstate = this.getBlockState(p_151357_);
                    Vec3 vec3 = p_151356_.getFrom().subtract(p_151356_.getTo());
                    return p_151356_.isTargetBlock().test(blockstate) ? new BlockHitResult(p_151356_.getTo(), Direction.getNearest(vec3.x, vec3.y, vec3.z), new BlockPos(p_151356_.getTo()), false) : null;
                },
                p_151370_ -> {
                    Vec3 vec3 = p_151370_.getFrom().subtract(p_151370_.getTo());
                    return BlockHitResult.miss(p_151370_.getTo(), Direction.getNearest(vec3.x, vec3.y, vec3.z), new BlockPos(p_151370_.getTo()));
                });
    }

    default BlockHitResult clip(ClipContext pContext) {
        return traverseBlocks(
                pContext.getFrom(),
                pContext.getTo(),
                pContext,
                (p_151359_, p_151360_) -> {
                    BlockState blockstate = this.getBlockState(p_151360_);
                    FluidState fluidstate = this.getFluidState(p_151360_);
                    Vec3 vec3 = p_151359_.getFrom();
                    Vec3 vec31 = p_151359_.getTo();
                    VoxelShape voxelshape = p_151359_.getBlockShape(blockstate, this, p_151360_);
                    BlockHitResult blockhitresult = this.clipWithInteractionOverride(vec3, vec31, p_151360_, voxelshape, blockstate);
                    VoxelShape voxelshape1 = p_151359_.getFluidShape(fluidstate, this, p_151360_);
                    BlockHitResult blockhitresult1 = voxelshape1.clip(vec3, vec31, p_151360_);
                    double d0 = blockhitresult == null ? Double.MAX_VALUE : p_151359_.getFrom().distanceToSqr(blockhitresult.getLocation());
                    double d1 = blockhitresult1 == null ? Double.MAX_VALUE : p_151359_.getFrom().distanceToSqr(blockhitresult1.getLocation());
                    return d0 <= d1 ? blockhitresult : blockhitresult1;
                },
                p_151372_ -> {
                    Vec3 vec3 = p_151372_.getFrom().subtract(p_151372_.getTo());
                    return BlockHitResult.miss(p_151372_.getTo(), Direction.getNearest(vec3.x, vec3.y, vec3.z), new BlockPos(p_151372_.getTo()));
                });
    }

    @Nullable
    default BlockHitResult clipWithInteractionOverride(Vec3 pStartVec, Vec3 pEndVec, BlockPos pPos, VoxelShape pShape, BlockState pState) {
        BlockHitResult blockhitresult = pShape.clip(pStartVec, pEndVec, pPos);
        if (blockhitresult != null) {
            BlockHitResult blockhitresult1 = pState.getInteractionShape(this, pPos).clip(pStartVec, pEndVec, pPos);
            if (blockhitresult1 != null && blockhitresult1.getLocation().distanceToSqr(pStartVec) < blockhitresult.getLocation().distanceToSqr(pStartVec)) {
                return blockhitresult.withDirection(blockhitresult1.getDirection());
            }
        }

        return blockhitresult;
    }

    default double getBlockFloorHeight(VoxelShape pShape, Supplier<VoxelShape> pBelowShapeSupplier) {
        if (!pShape.isEmpty()) {
            return pShape.max(Direction.Axis.Y);
        } else {
            double d0 = pBelowShapeSupplier.get().max(Direction.Axis.Y);
            return d0 >= 1.0D ? d0 - 1.0D : Double.NEGATIVE_INFINITY;
        }
    }

    default double getBlockFloorHeight(BlockPos pPos) {
        VoxelShape shape = this.getBlockState(pPos).getCollisionShape(this, pPos);
        if (!shape.isEmpty()) return shape.max(Direction.Axis.Y);
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            BlockPos below = scratch.pos().setWithOffset(pPos, Direction.DOWN);
            double height = this.getBlockState(below).getCollisionShape(this, below).max(Direction.Axis.Y);
            return height >= 1.0D ? height - 1.0D : Double.NEGATIVE_INFINITY;
        }
    }

    static <T, C> T traverseBlocks(Vec3 pFrom, Vec3 pTo, C pContext, BiFunction<C, BlockPos, T> pTester, Function<C, T> pOnFail) {
        return traverseBlocks(pFrom, pTo, pContext, pTester, pOnFail, null);
    }

    /** The caller may supply a private cursor for synchronous testers that never retain it. */
    static <T, C> T traverseBlocks(Vec3 pFrom, Vec3 pTo, C pContext, BiFunction<C, BlockPos, T> pTester, Function<C, T> pOnFail, @Nullable BlockPos.MutableBlockPos cursor) {
        if (pFrom.equals(pTo)) {
            return pOnFail.apply(pContext);
        } else {
            double d0 = Mth.lerp(-1.0E-7D, pTo.x, pFrom.x);
            double d1 = Mth.lerp(-1.0E-7D, pTo.y, pFrom.y);
            double d2 = Mth.lerp(-1.0E-7D, pTo.z, pFrom.z);
            double d3 = Mth.lerp(-1.0E-7D, pFrom.x, pTo.x);
            double d4 = Mth.lerp(-1.0E-7D, pFrom.y, pTo.y);
            double d5 = Mth.lerp(-1.0E-7D, pFrom.z, pTo.z);
            long i = Mth.lfloor(d3);
            int j = Mth.floor(d4);
            long k = Mth.lfloor(d5);
            BlockPos.MutableBlockPos blockpos$mutableblockpos = cursor == null ? new BlockPos.MutableBlockPos(i, j, k) : cursor.set(i, j, k);
            T t = pTester.apply(pContext, blockpos$mutableblockpos);
            if (t != null) {
                return t;
            } else {
                double d6 = d0 - d3;
                double d7 = d1 - d4;
                double d8 = d2 - d5;
                int l = Mth.sign(d6);
                int i1 = Mth.sign(d7);
                int j1 = Mth.sign(d8);
                double d9 = l == 0 ? Double.MAX_VALUE : (double) l / d6;
                double d10 = i1 == 0 ? Double.MAX_VALUE : (double) i1 / d7;
                double d11 = j1 == 0 ? Double.MAX_VALUE : (double) j1 / d8;
                double d12 = d9 * (l > 0 ? 1.0D - Mth.frac(d3) : Mth.frac(d3));
                double d13 = d10 * (i1 > 0 ? 1.0D - Mth.frac(d4) : Mth.frac(d4));
                double d14 = d11 * (j1 > 0 ? 1.0D - Mth.frac(d5) : Mth.frac(d5));

                int steps = 0;
                while ((d12 <= 1.0D || d13 <= 1.0D || d14 <= 1.0D) && steps++ < MAX_RAYCAST_STEPS) {
                    if (d12 < d13) {
                        if (d12 < d14) {
                            i += l;
                            d12 += d9;
                        } else {
                            k += j1;
                            d14 += d11;
                        }
                    } else if (d13 < d14) {
                        j += i1;
                        d13 += d10;
                    } else {
                        k += j1;
                        d14 += d11;
                    }

                    T t1 = pTester.apply(pContext, blockpos$mutableblockpos.set(i, j, k));
                    if (t1 != null) {
                        return t1;
                    }
                }

                return pOnFail.apply(pContext);
            }
        }
    }
}
