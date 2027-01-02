package net.minecraft.world.level;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
    private static final ThreadLocal<ClipScratch> SCRATCH = ThreadLocal.withInitial(ClipScratch::new);

    private SectorClipper() {}

    /** Player-camera ray in an unclamped local frame; space beyond world bounds is air. */
    public static double clipCameraDistance(BlockGetter level, SectorVec3 anchor, Vec3 fromOffset, Vec3 toOffset, Entity entity) {
        SectorPhysicsOrigin origin = SectorPhysicsOrigin.from(anchor);
        Vec3 eye = anchor.toLocal(origin.originBlockX(), origin.originBlockY(), origin.originBlockZ());
        Vec3 from = eye.add(fromOffset);
        Vec3 to = eye.add(toOffset);
        requireSafeRay(from, to);
        if (from.equals(to))
            return Double.POSITIVE_INFINITY;
        ClipContext context = new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, entity);
        try (ClipScratch scratch = acquire(level, context, origin, true)) {
            if (!scratch.trace(from, safeDdaEnd(from, to))) return Double.POSITIVE_INFINITY;
            double x = fromOffset.x + scratch.hitX - from.x;
            double y = fromOffset.y + scratch.hitY - from.y;
            double z = fromOffset.z + scratch.hitZ - from.z;
            return Math.sqrt(x * x + y * y + z * z);
        }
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
        try (ClipScratch scratch = acquire(level, context, origin, false)) {
            if (scratch.trace(localFrom, ddaTo)) {
                SectorVec3 location = SectorVec3.fromBlockAndFraction(origin.originBlockX(), scratch.hitX, (double) origin.originBlockY() + scratch.hitY, origin.originBlockZ(), scratch.hitZ);
                return new BlockHitResult(location, scratch.direction, scratch.worldPos, scratch.inside);
            }
        }
        return BlockHitResult.missExact(to, Direction.getNearest(localFrom.x - localTo.x, localFrom.y - localTo.y, localFrom.z - localTo.z), to.blockPosition());
    }

    private static Vec3 safeDdaEnd(Vec3 from, Vec3 to) {
        return new Vec3(from.x + safeDirection(to.x - from.x), from.y + safeDirection(to.y - from.y), from.z + safeDirection(to.z - from.z));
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

    private static ClipScratch acquire(BlockGetter level, ClipContext context, SectorPhysicsOrigin origin, boolean camera) {
        ClipScratch scratch = SCRATCH.get();
        // Shape/block callbacks may raycast again on this thread.
        if (scratch.level != null) scratch = new ClipScratch();
        scratch.level = level;
        scratch.context = context;
        scratch.camera = camera;
        scratch.base.set(origin.originBlockX(), origin.originBlockY(), origin.originBlockZ());
        // The DDA biases endpoints slightly; leave an extra block beyond the safe span.
        long limit = WorldBounds.MAX_SAFE_LOCAL_SPAN + 1L;
        scratch.minX = WorldBounds.clampMinBlockOffset(origin.originBlockX(), -limit);
        scratch.maxX = WorldBounds.clampMaxBlockOffset(origin.originBlockX(), limit);
        scratch.minZ = WorldBounds.clampMinBlockOffset(origin.originBlockZ(), -limit);
        scratch.maxZ = WorldBounds.clampMaxBlockOffset(origin.originBlockZ(), limit);
        scratch.from = context.getFrom();
        scratch.dx = context.getTo().x - scratch.from.x;
        scratch.dy = context.getTo().y - scratch.from.y;
        scratch.dz = context.getTo().z - scratch.from.z;
        return scratch;
    }

    private static final class ClipScratch implements AutoCloseable {
        final BlockPos.MutableBlockPos base = new BlockPos.MutableBlockPos();
        final BlockPos.MutableBlockPos localPos = new BlockPos.MutableBlockPos();
        final BlockPos.MutableBlockPos worldPos = new BlockPos.MutableBlockPos();
        final VoxelShape.RayClip block = new VoxelShape.RayClip();
        final VoxelShape.RayClip other = new VoxelShape.RayClip();
        BlockGetter level;
        ClipContext context;
        boolean camera;
        long minX, maxX, minZ, maxZ;
        Vec3 from;
        double dx, dy, dz;
        double hitX, hitY, hitZ;
        Direction direction;
        boolean inside;

        boolean trace(Vec3 from, Vec3 ddaTo) {
            return BlockGetter.traverseBlocks(from, ddaTo, this, ClipScratch::test, ignored -> null, this.localPos) != null;
        }

        @Nullable
        private ClipScratch test(BlockPos pos) {
            long x = pos.xLow(), z = pos.zLow();
            int y = pos.getY();
            // Camera rays see air beyond the world; ordinary exact rays retain
            // their historical saturated block address and shape position.
            if (this.camera && (x < this.minX || x > this.maxX || z < this.minZ || z > this.maxZ)) return null;
            x = Math.max(this.minX, Math.min(this.maxX, x));
            z = Math.max(this.minZ, Math.min(this.maxZ, z));
            BlockPos world = this.worldPos.setWithOffset(this.base, x, 0, z).setY(this.base.getY() + y);
            BlockState state = this.level.getBlockState(world);
            FluidState fluid = this.level.getFluidState(world);

            this.clip(this.context.getBlockShape(state, this.level, world), x, y, z, this.block);
            Direction face = this.block.direction;
            if (face != null) {
                this.clip(state.getInteractionShape(this.level, world), x, y, z, this.other);
                if (this.other.direction != null && this.other.fraction < this.block.fraction) face = this.other.direction;
            }

            this.clip(this.context.getFluidShape(fluid, this.level, world), x, y, z, this.other);
            VoxelShape.RayClip result = this.block;
            if (face == null || (this.other.direction != null && this.other.fraction < result.fraction)) {
                result = this.other;
                face = result.direction;
            }
            if (face == null) return null;
            this.hitX = this.from.x + result.fraction * this.dx;
            this.hitY = this.from.y + result.fraction * this.dy;
            this.hitZ = this.from.z + result.fraction * this.dz;
            this.direction = face;
            this.inside = result.inside;
            return this;
        }

        void clip(VoxelShape shape, double x, double y, double z, VoxelShape.RayClip result) {
            shape.clipLocal(this.from.x, this.from.y, this.from.z, this.dx, this.dy, this.dz, x, y, z, result);
        }

        @Override
        public void close() {
            this.level = null;
            this.context = null;
            this.from = null;
            this.base.set(0L, 0, 0L);
            this.worldPos.set(0L, 0, 0L);
        }
    }
}
