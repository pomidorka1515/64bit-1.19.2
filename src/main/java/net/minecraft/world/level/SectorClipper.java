package net.minecraft.world.level;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.SectorPhysicsOrigin;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Exact X/Z block ray traversal for sector-aware entities.
 *
 * <p>The DDA walks local block offsets while all ray/shape arithmetic happens in a small frame anchored at the ray origin. In particular, no absolute world X/Z double is ever created while selecting a block. Rays exceeding {@link
 * WorldBounds#MAX_SAFE_LOCAL_SPAN} are rejected before traversal.
 */
public final class SectorClipper {
    private SectorClipper() {}

    /** Player-camera ray in an unclamped local frame; space beyond world bounds is air. */
    public static double clipCameraDistance(BlockGetter level, SectorVec3 anchor, Vec3 fromOffset, Vec3 toOffset, Entity entity) {
        SectorPhysicsOrigin origin = SectorPhysicsOrigin.from(anchor);
        Vec3 eye = anchor.toLocal(origin.originBlockX(), origin.originBlockY(), origin.originBlockZ());
        Vec3 from = eye.add(fromOffset);
        Vec3 to = eye.add(toOffset);
        requireSafeRay(from, to);
        ClipContext context = new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, entity);
        if (from.equals(to))
            return Double.POSITIVE_INFINITY;
        ClipScratch scratch = new ClipScratch(context);
        BlockHitResult hit =
                BlockGetter.traverseBlocks(
                        from,
                        safeDdaEnd(from, to),
                        context,
                        (ignored, pos) -> {
                            if (additionOverflows(origin.originBlockX(), pos.getX()) || additionOverflows(origin.originBlockZ(), pos.getZ())) {
                                return null;
                            }
                            return clipBlock(level, context, origin, pos, scratch);
                        },
                        ignored -> null);
        if (hit == null)
            return Double.POSITIVE_INFINITY;
        double x = fromOffset.x + scratch.hitX - from.x;
        double y = fromOffset.y + scratch.hitY - from.y;
        double z = fromOffset.z + scratch.hitZ - from.z;
        return Math.sqrt(x * x + y * y + z * z);
    }

    public static BlockHitResult clip(BlockGetter level, SectorVec3 from, SectorVec3 to, Entity entity, ClipContext.Block blockMode, ClipContext.Fluid fluidMode) {
        SectorPhysicsOrigin origin = SectorPhysicsOrigin.from(from);
        Vec3 localFrom = origin.toLocal(from);
        Vec3 localTo = origin.toLocal(to);
        requireSafeRay(localFrom, localTo);
        ClipContext context = new ClipContext(localFrom, localTo, blockMode, fluidMode, entity);
        if (localFrom.equals(localTo)) {
            return BlockHitResult.missExact(to, Direction.getNearest(localFrom.x - localTo.x, localFrom.y - localTo.y, localFrom.z - localTo.z), to.blockPosition());
        }

        // BlockGetter's DDA divides by each ray component.  A level ray is often
        // exactly horizontal or vertical, so a zero component can turn the first
        // boundary distance into 0 * infinity (or make the DDA keep selecting a
        // zero-length axis).  Use a tiny signed component for traversal only; the
        // ClipContext still contains the unmodified ray, so hit locations remain
        // on the real ray and do not acquire a visible wobble.
        Vec3 ddaTo = safeDdaEnd(localFrom, localTo);
        ClipScratch scratch = new ClipScratch(context);
        return BlockGetter.traverseBlocks(
                localFrom,
                ddaTo,
                context,
                (ignored, localPos) -> clipBlock(level, context, origin, localPos, scratch), ignored -> BlockHitResult.missExact(to, Direction.getNearest(localFrom.x - localTo.x, localFrom.y - localTo.y, localFrom.z - localTo.z), to.blockPosition()));
    }

    private static Vec3 safeDdaEnd(Vec3 from, Vec3 to) {
        return new Vec3(from.x + safeDirection(to.x - from.x), from.y + safeDirection(to.y - from.y), from.z + safeDirection(to.z - from.z));
    }

    private static boolean additionOverflows(Int1088 base, Int1088 offset) {
        // Compare domain headroom without constructing a wrapping coordinate.
        return offset.signum() > 0 ? base.compareTo(Int1088.MAX.subtractSaturated(offset)) > 0 : offset.signum() < 0 && base.compareTo(Int1088.MIN.subtractSaturated(offset)) < 0;
    }

    private static void requireSafeRay(Vec3 from, Vec3 to) {
        double limit = WorldBounds.MAX_SAFE_LOCAL_SPAN;
        if (!safeComponent(from.x, to.x, limit) || !safeComponent(from.y, to.y, limit) || !safeComponent(from.z, to.z, limit))
            throw new IllegalArgumentException("Ray exceeds safe local physics span");
    }

    private static boolean safeComponent(double from, double to, double limit) {
        return Double.isFinite(from) && Double.isFinite(to) && Math.abs(from) <= limit && Math.abs(to) <= limit && Math.abs(to - from) <= limit;
    }

    private static double safeDirection(double direction) {
        if (Math.abs(direction) >= 1.0E-9D)
            return direction;
        return direction < 0.0D ? -1.0E-9D : 1.0E-9D;
    }

    @Nullable
    private static BlockHitResult clipBlock(BlockGetter level, ClipContext context, SectorPhysicsOrigin origin, BlockPos localPos, ClipScratch scratch) {
        // The DDA can step just beyond the last representable block when a ray
        // points out of the world at a coordinate edge. Saturate the
        // horizontal address instead of allowing arithmetic overflow to crash
        // the render thread.
        Int1088 blockX = WorldBounds.addBlockOffset(origin.originBlockX(), localPos.getX());
        Int1088 blockZ = WorldBounds.addBlockOffset(origin.originBlockZ(), localPos.getZ());
        int blockY = origin.originBlockY() + localPos.getY();
        BlockPos.MutableBlockPos worldPos = scratch.worldPos.set(blockX, blockY, blockZ);
        BlockState state = level.getBlockState(worldPos);
        FluidState fluid = level.getFluidState(worldPos);
        double localX = WorldBounds.signedDifference(blockX, origin.originBlockX());
        double localY = (double) localPos.getY();
        double localZ = WorldBounds.signedDifference(blockZ, origin.originBlockZ());

        scratch.clip(context.getBlockShape(state, level, worldPos), localX, localY, localZ, scratch.block);
        Direction direction = scratch.block.direction;
        if (direction != null) {
            scratch.clip(state.getInteractionShape(level, worldPos), localX, localY, localZ, scratch.other);
            if (scratch.other.direction != null && scratch.other.fraction < scratch.block.fraction) {
                direction = scratch.other.direction;
            }
        }

        scratch.clip(context.getFluidShape(fluid, level, worldPos), localX, localY, localZ, scratch.other);
        VoxelShape.RayClip result = scratch.block;
        if (direction == null || (scratch.other.direction != null && scratch.other.fraction < result.fraction)) {
            result = scratch.other;
            direction = result.direction;
        }
        if (direction == null)
            return null;
        scratch.hitX = scratch.from.x + result.fraction * scratch.dx;
        scratch.hitY = scratch.from.y + result.fraction * scratch.dy;
        scratch.hitZ = scratch.from.z + result.fraction * scratch.dz;
        SectorVec3 location = SectorVec3.fromBlockAndFraction(origin.originBlockX(), scratch.hitX, (double) origin.originBlockY() + scratch.hitY, origin.originBlockZ(), scratch.hitZ);
        return new BlockHitResult(location, direction, worldPos.immutable(), result.inside);
    }

    private static final class ClipScratch {
        final BlockPos.MutableBlockPos worldPos = new BlockPos.MutableBlockPos();
        final VoxelShape.RayClip block = new VoxelShape.RayClip();
        final VoxelShape.RayClip other = new VoxelShape.RayClip();
        final Vec3 from;
        final double dx, dy, dz;
        double hitX, hitY, hitZ;

        ClipScratch(ClipContext context) {
            this.from = context.getFrom();
            this.dx = context.getTo().x - this.from.x;
            this.dy = context.getTo().y - this.from.y;
            this.dz = context.getTo().z - this.from.z;
        }

        void clip(VoxelShape shape, double x, double y, double z, VoxelShape.RayClip result) {
            shape.clipLocal(this.from.x, this.from.y, this.from.z, this.dx, this.dy, this.dz, x, y, z, result);
        }
    }
}
