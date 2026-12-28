package net.minecraft.world.phys.shapes;

import com.google.common.collect.Lists;
import com.google.common.math.DoubleMath;

import it.unimi.dsi.fastutil.doubles.AbstractDoubleList;
import it.unimi.dsi.fastutil.doubles.DoubleList;

import net.minecraft.Util;
import net.minecraft.core.AxisCycle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.ExactVec3;
import net.minecraft.world.phys.SectorPhysicsOrigin;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.annotation.Nullable;

public abstract class VoxelShape {
    // Immutable for ordinary shapes; only lease-scoped TranslatedShape rebinds this field.
    protected DiscreteVoxelShape shape;
    @Nullable private VoxelShape[] faces;

    VoxelShape(DiscreteVoxelShape pShape) {
        this.shape = pShape;
    }

    public double min(Direction.Axis pAxis) {
        int i = this.shape.firstFull(pAxis);
        return i >= this.shape.getSize(pAxis) ? Double.POSITIVE_INFINITY : this.get(pAxis, i);
    }

    public double max(Direction.Axis pAxis) {
        int i = this.shape.lastFull(pAxis);
        return i <= 0 ? Double.NEGATIVE_INFINITY : this.get(pAxis, i);
    }

    public AABB bounds() {
        if (this.isEmpty()) {
            throw (UnsupportedOperationException) Util.pauseInIde(new UnsupportedOperationException("No bounds for empty shape."));
        } else {
            return new AABB(this.min(Direction.Axis.X), this.min(Direction.Axis.Y), this.min(Direction.Axis.Z), this.max(Direction.Axis.X), this.max(Direction.Axis.Y), this.max(Direction.Axis.Z));
        }
    }

    protected double get(Direction.Axis pAxis, int pIndex) {
        return this.getCoords(pAxis).getDouble(pIndex);
    }

    protected abstract DoubleList getCoords(Direction.Axis pAxis);

    public boolean isEmpty() {
        return this.shape.isEmpty();
    }

    public VoxelShape move(double pXOffset, double pYOffset, double pZOffset) {
        return (VoxelShape)
                (this.isEmpty()
                        ? Shapes.empty()
                        : new ArrayVoxelShape(
                                this.shape,
                                (DoubleList) (new OffsetDoubleList(this.getCoords(Direction.Axis.X), pXOffset)),
                                (DoubleList) (new OffsetDoubleList(this.getCoords(Direction.Axis.Y), pYOffset)),
                                (DoubleList) (new OffsetDoubleList(this.getCoords(Direction.Axis.Z), pZOffset))));
    }

    /** Thread-confined translations, valid only until clear(). Never publish as immutable shapes. */
    public static final class TranslationPool {
        private final List<TranslatedShape> shapes = new ArrayList<>();
        private int used;

        public VoxelShape move(VoxelShape source, double x, double y, double z) {
            if (source.isEmpty()) return Shapes.empty();
            if (this.used == this.shapes.size()) this.shapes.add(new TranslatedShape());
            TranslatedShape translated = this.shapes.get(this.used++);
            translated.shape = source.shape;
            ((VoxelShape) translated).faces = null;
            translated.xs.reset(source.getCoords(Direction.Axis.X), x);
            translated.ys.reset(source.getCoords(Direction.Axis.Y), y);
            translated.zs.reset(source.getCoords(Direction.Axis.Z), z);
            return translated;
        }

        public void clear() {
            for (int i = 0; i < this.used; ++i) {
                TranslatedShape translated = this.shapes.get(i);
                translated.shape = Shapes.empty().shape;
                ((VoxelShape) translated).faces = null;
                translated.xs.reset(null, 0);
                translated.ys.reset(null, 0);
                translated.zs.reset(null, 0);
            }
            this.used = 0;
        }
    }

    private static final class TranslatedShape extends VoxelShape {
        private final TranslatedCoords xs = new TranslatedCoords();
        private final TranslatedCoords ys = new TranslatedCoords();
        private final TranslatedCoords zs = new TranslatedCoords();

        private TranslatedShape() {
            super(Shapes.empty().shape);
        }

        @Override
        protected DoubleList getCoords(Direction.Axis axis) {
            return switch (axis) {
                case X -> this.xs;
                case Y -> this.ys;
                case Z -> this.zs;
            };
        }
    }

    private static final class TranslatedCoords extends AbstractDoubleList {
        private DoubleList delegate;
        private double offset;

        private void reset(@Nullable DoubleList delegate, double offset) {
            this.delegate = delegate;
            this.offset = offset;
        }

        @Override
        public double getDouble(int index) {
            return this.delegate.getDouble(index) + this.offset;
        }

        @Override
        public int size() {
            return this.delegate.size();
        }
    }

    public VoxelShape optimize() {
        VoxelShape[] avoxelshape = new VoxelShape[] {Shapes.empty()};
        this.forAllBoxes((p_83275_, p_83276_, p_83277_, p_83278_, p_83279_, p_83280_) -> {
            avoxelshape[0] = Shapes.joinUnoptimized(avoxelshape[0], Shapes.box(p_83275_, p_83276_, p_83277_, p_83278_, p_83279_, p_83280_), BooleanOp.OR);
        });
        return avoxelshape[0];
    }

    public void forAllEdges(Shapes.DoubleLineConsumer pAction) {
        this.shape.forAllEdges(
                (p_83228_, p_83229_, p_83230_, p_83231_, p_83232_, p_83233_) -> {
                    pAction.consume(
                            this.get(Direction.Axis.X, p_83228_),
                            this.get(Direction.Axis.Y, p_83229_),
                            this.get(Direction.Axis.Z, p_83230_),
                            this.get(Direction.Axis.X, p_83231_),
                            this.get(Direction.Axis.Y, p_83232_),
                            this.get(Direction.Axis.Z, p_83233_));
                },
                true);
    }

    public void forAllBoxes(Shapes.DoubleLineConsumer pAction) {
        DoubleList doublelist = this.getCoords(Direction.Axis.X);
        DoubleList doublelist1 = this.getCoords(Direction.Axis.Y);
        DoubleList doublelist2 = this.getCoords(Direction.Axis.Z);
        this.shape.forAllBoxes(
                (p_83239_, p_83240_, p_83241_, p_83242_, p_83243_, p_83244_) -> {
                    pAction.consume(doublelist.getDouble(p_83239_), doublelist1.getDouble(p_83240_), doublelist2.getDouble(p_83241_), doublelist.getDouble(p_83242_), doublelist1.getDouble(p_83243_), doublelist2.getDouble(p_83244_));
                },
                true);
    }

    public List<AABB> toAabbs() {
        List<AABB> list = Lists.newArrayList();
        this.forAllBoxes((p_83267_, p_83268_, p_83269_, p_83270_, p_83271_, p_83272_) -> {
            list.add(new AABB(p_83267_, p_83268_, p_83269_, p_83270_, p_83271_, p_83272_));
        });
        return list;
    }

    public double min(Direction.Axis pAxis, double pPrimaryPosition, double pSecondaryPosition) {
        Direction.Axis direction$axis = AxisCycle.FORWARD.cycle(pAxis);
        Direction.Axis direction$axis1 = AxisCycle.BACKWARD.cycle(pAxis);
        int i = this.findIndex(direction$axis, pPrimaryPosition);
        int j = this.findIndex(direction$axis1, pSecondaryPosition);
        int k = this.shape.firstFull(pAxis, i, j);
        return k >= this.shape.getSize(pAxis) ? Double.POSITIVE_INFINITY : this.get(pAxis, k);
    }

    public double max(Direction.Axis pAxis, double pPrimaryPosition, double pSecondaryPosition) {
        Direction.Axis direction$axis = AxisCycle.FORWARD.cycle(pAxis);
        Direction.Axis direction$axis1 = AxisCycle.BACKWARD.cycle(pAxis);
        int i = this.findIndex(direction$axis, pPrimaryPosition);
        int j = this.findIndex(direction$axis1, pSecondaryPosition);
        int k = this.shape.lastFull(pAxis, i, j);
        return k <= 0 ? Double.NEGATIVE_INFINITY : this.get(pAxis, k);
    }

    protected int findIndex(Direction.Axis pAxis, double pPosition) {
        return Mth.binarySearch(
                        0,
                        this.shape.getSize(pAxis) + 1,
                        p_166066_ -> {
                            return pPosition < this.get(pAxis, p_166066_);
                        })
                - 1;
    }

    @Nullable
    public BlockHitResult clip(Vec3 pStartVec, Vec3 pEndVec, BlockPos pPos) {
        return this.clip(ExactVec3.position(pStartVec), ExactVec3.position(pEndVec), pPos);
    }

    /** Clips block-local shape coordinates without projecting exact world endpoints to doubles. */
    @Nullable
    public BlockHitResult clip(SectorVec3 pStartVec, SectorVec3 pEndVec, BlockPos pPos) {
        if (this.isEmpty()) {
            return null;
        } else {
            SectorPhysicsOrigin origin = new SectorPhysicsOrigin(pPos.getX(), pPos.getY(), pPos.getZ());
            Vec3 start = origin.toLocal(pStartVec);
            Vec3 end = origin.toLocal(pEndVec);
            double dx = end.x - start.x;
            double dy = end.y - start.y;
            double dz = end.z - start.z;
            double limit = WorldBounds.MAX_SAFE_LOCAL_SPAN;
            if (!Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz) || Math.abs(dx) > limit || Math.abs(dy) > limit || Math.abs(dz) > limit) {
                throw new IllegalArgumentException("Ray exceeds safe local physics span");
            }
            if (dx * dx + dy * dy + dz * dz < 1.0E-7D) {
                return null;
            } else {
                double probeX = start.x + dx * 0.001D;
                double probeY = start.y + dy * 0.001D;
                double probeZ = start.z + dz * 0.001D;
                if (this.shape.isFullWide(this.findIndex(Direction.Axis.X, probeX), this.findIndex(Direction.Axis.Y, probeY), this.findIndex(Direction.Axis.Z, probeZ))) {
                    SectorVec3 location = SectorVec3.fromBlockAndFraction(pPos.getX(), probeX, (double) pPos.getY() + probeY, pPos.getZ(), probeZ);
                    return new BlockHitResult(location, Direction.getNearest(dx, dy, dz).getOpposite(), pPos, true);
                }
                return AABB.clip(this.toAabbs(), pStartVec, pEndVec, pPos);
            }
        }
    }

    /** Clips the discrete cells in an already-local physics frame. The caller owns the reusable result; neither misses nor individual cells allocate objects. Offsets translate coordinates, not the shape or the ray. */
    public void clipLocal(double startX, double startY, double startZ, double deltaX, double deltaY, double deltaZ, double offsetX, double offsetY, double offsetZ, RayClip result) {
        result.reset();
        if (this.isEmpty() || deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ < 1.0E-7D) return;
        double probeX = startX + deltaX * 0.001D;
        double probeY = startY + deltaY * 0.001D;
        double probeZ = startZ + deltaZ * 0.001D;
        if (this.shape.isFullWide(this.findTranslatedIndex(Direction.Axis.X, probeX, offsetX), this.findTranslatedIndex(Direction.Axis.Y, probeY, offsetY), this.findTranslatedIndex(Direction.Axis.Z, probeZ, offsetZ))) {
            result.fraction = 0.001D;
            result.direction = Direction.getNearest(deltaX, deltaY, deltaZ).getOpposite();
            result.inside = true;
            return;
        }
        DoubleList xs = this.getCoords(Direction.Axis.X);
        DoubleList ys = this.getCoords(Direction.Axis.Y);
        DoubleList zs = this.getCoords(Direction.Axis.Z);
        // Match the box visitor's Y/X/Z order. Only exposed entry faces count:
        // subdividing a solid must not introduce artificial internal hits.
        for (int y = 0; y < this.shape.ySize; ++y) {
            double minY = ys.getDouble(y) + offsetY, maxY = ys.getDouble(y + 1) + offsetY;
            for (int x = 0; x < this.shape.xSize; ++x) {
                double minX = xs.getDouble(x) + offsetX, maxX = xs.getDouble(x + 1) + offsetX;
                for (int z = 0; z < this.shape.zSize; ++z) {
                    if (!this.shape.isFull(x, y, z)) continue;
                    double minZ = zs.getDouble(z) + offsetZ, maxZ = zs.getDouble(z + 1) + offsetZ;
                    if (deltaX > 1.0E-7D && !this.shape.isFullWide(x - 1, y, z)) result.face(startX, startY, startZ, deltaX, deltaY, deltaZ, minX, minY, maxY, minZ, maxZ, Direction.WEST);
                    else if (deltaX < -1.0E-7D && !this.shape.isFullWide(x + 1, y, z)) result.face(startX, startY, startZ, deltaX, deltaY, deltaZ, maxX, minY, maxY, minZ, maxZ, Direction.EAST);
                    if (deltaY > 1.0E-7D && !this.shape.isFullWide(x, y - 1, z)) result.face(startY, startZ, startX, deltaY, deltaZ, deltaX, minY, minZ, maxZ, minX, maxX, Direction.DOWN);
                    else if (deltaY < -1.0E-7D && !this.shape.isFullWide(x, y + 1, z)) result.face(startY, startZ, startX, deltaY, deltaZ, deltaX, maxY, minZ, maxZ, minX, maxX, Direction.UP);
                    if (deltaZ > 1.0E-7D && !this.shape.isFullWide(x, y, z - 1)) result.face(startZ, startX, startY, deltaZ, deltaX, deltaY, minZ, minX, maxX, minY, maxY, Direction.NORTH);
                    else if (deltaZ < -1.0E-7D && !this.shape.isFullWide(x, y, z + 1)) result.face(startZ, startX, startY, deltaZ, deltaX, deltaY, maxZ, minX, maxX, minY, maxY, Direction.SOUTH);
                }
            }
        }
    }

    private int findTranslatedIndex(Direction.Axis axis, double position, double offset) {
        int low = 0, high = this.shape.getSize(axis) + 1;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (position < this.get(axis, mid) + offset) high = mid;
            else low = mid + 1;
        }
        return low - 1;
    }

    /** Mutable, invocation-scoped clipping scratch. A null direction denotes a miss. */
    public static final class RayClip {
        public double fraction;
        @Nullable public Direction direction;
        public boolean inside;

        private void reset() {
            this.fraction = 1.0D;
            this.direction = null;
            this.inside = false;
        }

        private void face(double start, double startA, double startB, double delta, double deltaA, double deltaB, double plane, double minA, double maxA, double minB, double maxB, Direction side) {
            double t = (plane - start) / delta;
            double a = startA + t * deltaA, b = startB + t * deltaB;
            if (0.0D < t && t < this.fraction && minA - 1.0E-7D < a && a < maxA + 1.0E-7D && minB - 1.0E-7D < b && b < maxB + 1.0E-7D) {
                this.fraction = t;
                this.direction = side;
            }
        }
    }

    public Optional<Vec3> closestPointTo(Vec3 pPoint) {
        if (this.isEmpty()) {
            return Optional.empty();
        } else {
            Vec3[] avec3 = new Vec3[1];
            this.forAllBoxes((p_166072_, p_166073_, p_166074_, p_166075_, p_166076_, p_166077_) -> {
                double d0 = Mth.clamp(pPoint.x(), p_166072_, p_166075_);
                double d1 = Mth.clamp(pPoint.y(), p_166073_, p_166076_);
                double d2 = Mth.clamp(pPoint.z(), p_166074_, p_166077_);
                if (avec3[0] == null || pPoint.distanceToSqr(d0, d1, d2) < pPoint.distanceToSqr(avec3[0])) {
                    avec3[0] = new Vec3(d0, d1, d2);
                }
            });
            return Optional.of(avec3[0]);
        }
    }

    public VoxelShape getFaceShape(Direction pSide) {
        if (!this.isEmpty() && this != Shapes.block()) {
            if (this.faces != null) {
                VoxelShape voxelshape = this.faces[pSide.ordinal()];
                if (voxelshape != null) {
                    return voxelshape;
                }
            } else {
                this.faces = new VoxelShape[6];
            }

            VoxelShape voxelshape1 = this.calculateFace(pSide);
            this.faces[pSide.ordinal()] = voxelshape1;
            return voxelshape1;
        } else {
            return this;
        }
    }

    private VoxelShape calculateFace(Direction pSide) {
        Direction.Axis direction$axis = pSide.getAxis();
        DoubleList doublelist = this.getCoords(direction$axis);
        if (doublelist.size() == 2 && DoubleMath.fuzzyEquals(doublelist.getDouble(0), 0.0D, 1.0E-7D) && DoubleMath.fuzzyEquals(doublelist.getDouble(1), 1.0D, 1.0E-7D)) {
            return this;
        } else {
            Direction.AxisDirection direction$axisdirection = pSide.getAxisDirection();
            int i = this.findIndex(direction$axis, direction$axisdirection == Direction.AxisDirection.POSITIVE ? 0.9999999D : 1.0E-7D);
            return new SliceShape(this, direction$axis, i);
        }
    }

    /** Allocation-free equivalent of intersecting this shape with a voxelized query box. */
    public boolean intersects(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (this.isEmpty() || maxX - minX < 1.0E-7D || maxY - minY < 1.0E-7D || maxZ - minZ < 1.0E-7D) return false;
        int bx = Shapes.findBits(minX, maxX), by = Shapes.findBits(minY, maxY), bz = Shapes.findBits(minZ, maxZ);
        boolean cube = bx >= 0 && by >= 0 && bz >= 0;
        if (cube) {
            minX = Math.round(minX * (1 << bx)) / (double) (1 << bx);
            maxX = Math.round(maxX * (1 << bx)) / (double) (1 << bx);
            minY = Math.round(minY * (1 << by)) / (double) (1 << by);
            maxY = Math.round(maxY * (1 << by)) / (double) (1 << by);
            minZ = Math.round(minZ * (1 << bz)) / (double) (1 << bz);
            maxZ = Math.round(maxZ * (1 << bz)) / (double) (1 << bz);
        }
        double epsilon = cube && this instanceof CubeVoxelShape ? 0.0D : 1.0E-7D;
        for (int x = 0; x < this.shape.xSize; ++x) {
            if (this.get(Direction.Axis.X, x + 1) <= minX + epsilon || this.get(Direction.Axis.X, x) >= maxX - epsilon) continue;
            for (int y = 0; y < this.shape.ySize; ++y) {
                if (this.get(Direction.Axis.Y, y + 1) <= minY + epsilon || this.get(Direction.Axis.Y, y) >= maxY - epsilon) continue;
                for (int z = 0; z < this.shape.zSize; ++z) {
                    if (this.get(Direction.Axis.Z, z + 1) > minZ + epsilon && this.get(Direction.Axis.Z, z) < maxZ - epsilon && this.shape.isFull(x, y, z)) return true;
                }
            }
        }
        return false;
    }

    public double collide(Direction.Axis pMovementAxis, AABB pCollisionBox, double pDesiredOffset) {
        return this.collideX(AxisCycle.between(pMovementAxis, Direction.Axis.X), pCollisionBox, pDesiredOffset);
    }

    protected double collideX(AxisCycle pMovementAxis, AABB pCollisionBox, double pDesiredOffset) {
        return this.collideX(pMovementAxis, pCollisionBox.minX, pCollisionBox.minY, pCollisionBox.minZ, pCollisionBox.maxX, pCollisionBox.maxY, pCollisionBox.maxZ, pDesiredOffset);
    }

    /** Resolves against primitive local bounds without constructing a translated AABB. */
    public double collide(Direction.Axis axis, double minX, double minY, double minZ, double maxX, double maxY, double maxZ, double offset) {
        return this.collideX(AxisCycle.between(axis, Direction.Axis.X), minX, minY, minZ, maxX, maxY, maxZ, offset);
    }

    private double collideX(AxisCycle pMovementAxis, double minX, double minY, double minZ, double maxX, double maxY, double maxZ, double pDesiredOffset) {
        if (this.isEmpty()) {
            return pDesiredOffset;
        } else if (Math.abs(pDesiredOffset) < 1.0E-7D) {
            return 0.0D;
        } else {
            AxisCycle axiscycle = pMovementAxis.inverse();
            Direction.Axis direction$axis = axiscycle.cycle(Direction.Axis.X);
            Direction.Axis direction$axis1 = axiscycle.cycle(Direction.Axis.Y);
            Direction.Axis direction$axis2 = axiscycle.cycle(Direction.Axis.Z);
            double d0 = direction$axis.choose(maxX, maxY, maxZ);
            double d1 = direction$axis.choose(minX, minY, minZ);
            int i = this.findIndex(direction$axis, d1 + 1.0E-7D);
            int j = this.findIndex(direction$axis, d0 - 1.0E-7D);
            int k = Math.max(0, this.findIndex(direction$axis1, direction$axis1.choose(minX, minY, minZ) + 1.0E-7D));
            int l = Math.min(this.shape.getSize(direction$axis1), this.findIndex(direction$axis1, direction$axis1.choose(maxX, maxY, maxZ) - 1.0E-7D) + 1);
            int i1 = Math.max(0, this.findIndex(direction$axis2, direction$axis2.choose(minX, minY, minZ) + 1.0E-7D));
            int j1 = Math.min(this.shape.getSize(direction$axis2), this.findIndex(direction$axis2, direction$axis2.choose(maxX, maxY, maxZ) - 1.0E-7D) + 1);
            int k1 = this.shape.getSize(direction$axis);
            if (pDesiredOffset > 0.0D) {
                for (int l1 = j + 1; l1 < k1; ++l1) {
                    for (int i2 = k; i2 < l; ++i2) {
                        for (int j2 = i1; j2 < j1; ++j2) {
                            if (this.shape.isFullWide(axiscycle, l1, i2, j2)) {
                                double d2 = this.get(direction$axis, l1) - d0;
                                if (d2 >= -1.0E-7D) {
                                    pDesiredOffset = Math.min(pDesiredOffset, d2);
                                }

                                return pDesiredOffset;
                            }
                        }
                    }
                }
            } else if (pDesiredOffset < 0.0D) {
                for (int k2 = i - 1; k2 >= 0; --k2) {
                    for (int l2 = k; l2 < l; ++l2) {
                        for (int i3 = i1; i3 < j1; ++i3) {
                            if (this.shape.isFullWide(axiscycle, k2, l2, i3)) {
                                double d3 = this.get(direction$axis, k2 + 1) - d1;
                                if (d3 <= 1.0E-7D) {
                                    pDesiredOffset = Math.max(pDesiredOffset, d3);
                                }

                                return pDesiredOffset;
                            }
                        }
                    }
                }
            }

            return pDesiredOffset;
        }
    }

    public String toString() {
        return this.isEmpty() ? "EMPTY" : "VoxelShape[" + this.bounds() + "]";
    }
}
