package net.minecraft.core;

import com.google.common.collect.AbstractIterator;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import javax.annotation.concurrent.Immutable;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.ExactVec3;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import org.apache.commons.lang3.Validate;
import org.slf4j.Logger;

@Immutable
public class BlockPos extends Vec3i {
    public static final Codec<BlockPos> CODEC = Vec3i.CODEC.xmap(BlockPos::new, value -> value).stable();
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final BlockPos ZERO = new BlockPos(0, 0, 0);
    // Bound snapshot retention per worker rather than charging every position
    // two references (and retaining derived positions for its entire lifetime).
    private static final class ChunkCache {
        final ChunkPos[] chunks = new ChunkPos[4096];
        final Int1088[] x = new Int1088[4096];
        final Int1088[] z = new Int1088[4096];
    }
    private static final ThreadLocal<ChunkCache> CHUNKS = ThreadLocal.withInitial(ChunkCache::new);

    /** Immutable horizontal snapshot; cache entries never retain mutable positions. */
    public ChunkPos chunkPosition() {
        long x = (this.xLow() >>> 4) | (this.xLimb(1) << 60);
        long z = (this.zLow() >>> 4) | (this.zLimb(1) << 60);
        long hash = x * 0x9e3779b97f4a7c15L + z * 0xc2b2ae3d27d4eb4fL;
        ChunkCache snapshots = CHUNKS.get();
        ChunkPos[] cache = snapshots.chunks;
        int slot = (int) (hash ^ (hash >>> 32)) & (cache.length - 1);
        ChunkPos chunk = cache[slot];
        // Compare immutable unshifted axes using the JVM's vectorized equality,
        // rather than reassembling every shifted word on every cache hit.
        if (this.getClass() == BlockPos.class && (!this.xFitsLong() || !this.zFitsLong())) {
            Int1088 bx = this.getX(), bz = this.getZ();
            if (chunk != null && snapshots.x[slot] != null && snapshots.x[slot].equalsIgnoringLowBits(bx, 4)
                    && snapshots.z[slot].equalsIgnoringLowBits(bz, 4)) return chunk;
            if (chunk == null || !chunk.contains(this)) cache[slot] = chunk = new ChunkPos(bx.shiftRight(4), bz.shiftRight(4));
            snapshots.x[slot] = bx;
            snapshots.z[slot] = bz;
            return chunk;
        }
        if (chunk == null || !chunk.contains(this)) {
            snapshots.x[slot] = snapshots.z[slot] = null;
            cache[slot] = chunk = this.xFitsLong() && this.zFitsLong() ? new ChunkPos(this.xLow() >> 4, this.zLow() >> 4) : new ChunkPos(this.getX().shiftRight(4), this.getZ().shiftRight(4));
        }
        return chunk;
    }

    public BlockPos(long pX, int pY, long pZ) {
        super(pX, pY, pZ);
    }

    public BlockPos(Int1088 pX, int pY, Int1088 pZ) {
        super(pX, pY, pZ);
    }

    private BlockPos(long x, Int1088 wideX, int y, long z, Int1088 wideZ) {
        super(x, y, z);
        this.xValue = wideX;
        this.zValue = wideZ;
    }

    public BlockPos(double pX, double pY, double pZ) {
        super(pX, pY, pZ);
    }

    public BlockPos(Vec3 pVector) {
        this(
                pVector instanceof ExactVec3 ? pVector.exactPosition().blockX() : finiteBlock(pVector.x),
                checkedBlockY(pVector.y),
                pVector instanceof ExactVec3 ? pVector.exactPosition().blockZ() : finiteBlock(pVector.z));
    }

    private static Int1088 finiteBlock(double coordinate) {
        if (!Double.isFinite(coordinate)) throw new IllegalArgumentException("coordinate must be finite: " + coordinate);
        return Int1088.fromDoubleFloorSaturated(coordinate);
    }

    public BlockPos(SectorVec3 position) {
        this(position.blockX(), checkedBlockY(position.y()), position.blockZ());
    }

    private static int checkedBlockY(double y) {
        if (!Double.isFinite(y)) throw new IllegalArgumentException("y must be finite: " + y);
        double floor = Math.floor(y);
        if (floor < Integer.MIN_VALUE || floor > Integer.MAX_VALUE) throw new IllegalStateException("Y coordinate is outside BlockPos's integer range: " + y);
        return (int) floor;
    }

    public BlockPos(Position pPos) {
        this(pPos.exactPosition());
    }

    public BlockPos(Vec3i pVector) {
        super(pVector);
    }

    public BlockPos offset(double dx, double dy, double dz) {
        return dx == 0 && dy == 0 && dz == 0 ? this : new BlockPos(WorldBounds.addDoubleBlockOffset(getX(), dx), Double.isFinite(dy) ? Mth.floor(getY() + dy) : getY(), WorldBounds.addDoubleBlockOffset(getZ(), dz));
    }

    public BlockPos offset(long dx, int dy, long dz) {
        if (dx == 0 && dy == 0 && dz == 0) return this;
        int oldY = this.getY();
        int y = WorldBounds.addSaturated(oldY, dy);
        if (dx == 0 && dz == 0 && y == oldY) return this;
        if (this.xFitsLong() && this.zFitsLong()) {
            long x = this.xLow(), z = this.zLow();
            long nextX = x + dx, nextZ = z + dz;
            // Long overflow promotes to full-width arithmetic; it must never wrap.
            if (((x ^ nextX) & (dx ^ nextX)) >= 0 && ((z ^ nextZ) & (dz ^ nextZ)) >= 0) {
                return new BlockPos(nextX, y, nextZ);
            }
        }
        return this.offsetWide(dx, y, dz);
    }

    private BlockPos offsetWide(long dx, int y, long dz) {
        long x = this.xLow(), z = this.zLow();
        long nextX = x + dx, nextZ = z + dz;
        Int1088 wideX = this.xFitsLong() && ((x ^ nextX) & (dx ^ nextX)) >= 0 ? null : this.getX().addSaturated(dx);
        Int1088 wideZ = this.zFitsLong() && ((z ^ nextZ) & (dz ^ nextZ)) >= 0 ? null : this.getZ().addSaturated(dz);
        // A wide or overflowing axis doesn't require boxing the other axis.
        return new BlockPos(nextX, wideX, y, nextZ, wideZ);
    }

    public BlockPos offset(Vec3i other) {
        if (other.xFitsLong() && other.zFitsLong()) return offset(other.xLow(), other.getY(), other.zLow());
        return offset(other.getX(), other.getY(), other.getZ());
    }

    public BlockPos offset(Int1088 dx, int dy, Int1088 dz) {
        if (dx.fitsLong() && dz.fitsLong()) return this.offset(dx.lowLimb(), dy, dz.lowLimb());
        return new BlockPos(getX().addSaturated(dx), WorldBounds.addSaturated(getY(), dy), getZ().addSaturated(dz));
    }

    public BlockPos subtract(Vec3i other) {
        return new BlockPos(getX().subtractSaturated(other.getX()), (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, (long) getY() - other.getY())), getZ().subtractSaturated(other.getZ()));
    }

    public BlockPos multiply(int pScalar) {
        if (pScalar == 1) {
            return this;
        } else {
            return pScalar == 0 ? ZERO : new BlockPos(WorldBounds.multiplySaturated(this.getX(), pScalar), WorldBounds.multiplySaturated(this.getY(), pScalar), WorldBounds.multiplySaturated(this.getZ(), pScalar));
        }
    }

    public BlockPos above() {
        return this.relative(Direction.UP);
    }

    public BlockPos above(int pDistance) {
        return this.relative(Direction.UP, pDistance);
    }

    public BlockPos below() {
        return this.relative(Direction.DOWN);
    }

    public BlockPos below(int pDistance) {
        return this.relative(Direction.DOWN, pDistance);
    }

    public BlockPos north() {
        return this.relative(Direction.NORTH);
    }

    public BlockPos north(int pDistance) {
        return this.relative(Direction.NORTH, pDistance);
    }

    public BlockPos south() {
        return this.relative(Direction.SOUTH);
    }

    public BlockPos south(int pDistance) {
        return this.relative(Direction.SOUTH, pDistance);
    }

    public BlockPos west() {
        return this.relative(Direction.WEST);
    }

    public BlockPos west(int pDistance) {
        return this.relative(Direction.WEST, pDistance);
    }

    public BlockPos east() {
        return this.relative(Direction.EAST);
    }

    public BlockPos east(int pDistance) {
        return this.relative(Direction.EAST, pDistance);
    }

    public BlockPos relative(Direction pDirection) {
        return this.relative(pDirection, 1);
    }

    public BlockPos relative(Direction pDirection, int pDistance) {
        return pDistance == 0 ? this : this.offset((long) pDirection.getStepX() * pDistance, pDirection.getStepY() * pDistance, (long) pDirection.getStepZ() * pDistance);
    }

    public BlockPos relative(Direction.Axis pAxis, int pAmount) {
        if (pAmount == 0) {
            return this;
        } else {
            int i = pAxis == Direction.Axis.X ? pAmount : 0;
            int j = pAxis == Direction.Axis.Y ? pAmount : 0;
            int k = pAxis == Direction.Axis.Z ? pAmount : 0;
            return this.offset((long) i, j, (long) k);
        }
    }

    public BlockPos rotate(Rotation pRotation) {
        switch (pRotation) {
            case NONE:
            default:
                return this;
            case CLOCKWISE_90:
                return new BlockPos(this.getZ().negate(), this.getY(), this.getX());
            case CLOCKWISE_180:
                return new BlockPos(this.getX().negate(), this.getY(), this.getZ().negate());
            case COUNTERCLOCKWISE_90:
                return new BlockPos(this.getZ(), this.getY(), this.getX().negate());
        }
    }

    public BlockPos cross(Vec3i pVector) {
        return new BlockPos(super.cross(pVector));
    }

    public BlockPos atY(int pY) {
        return new BlockPos(this.getX(), pY, this.getZ());
    }

    public BlockPos immutable() {
        return this;
    }

    public BlockPos.MutableBlockPos mutable() {
        return new BlockPos.MutableBlockPos().set(this);
    }

    public static Iterable<BlockPos> randomInCube(RandomSource pRandom, int pAmount, BlockPos pCenter, int pRadius) {
        return randomBetweenClosed(
                pRandom,
                pAmount,
                WorldBounds.subtractBlockOffset(pCenter.getX(), pRadius),
                pCenter.getY() - pRadius,
                WorldBounds.subtractBlockOffset(pCenter.getZ(), pRadius),
                WorldBounds.addBlockOffset(pCenter.getX(), pRadius),
                pCenter.getY() + pRadius,
                WorldBounds.addBlockOffset(pCenter.getZ(), pRadius));
    }

    public static Iterable<BlockPos> randomBetweenClosed(RandomSource pRandom, int pAmount, long pMinX, int pMinY, long pMinZ, long pMaxX, int pMaxY, long o) {
        return randomBetweenClosed(pRandom, pAmount, Int1088.fromLong(pMinX), pMinY, Int1088.fromLong(pMinZ), Int1088.fromLong(pMaxX), pMaxY, Int1088.fromLong(o));
    }

    public static Iterable<BlockPos> randomBetweenClosed(RandomSource pRandom, int pAmount, Int1088 pMinX, int pMinY, Int1088 pMinZ, Int1088 pMaxX, int pMaxY, Int1088 pMaxZ) {
        if (pAmount <= 0 || pMinX.compareTo(pMaxX) > 0 || pMinY > pMaxY || pMinZ.compareTo(pMaxZ) > 0)
            return Collections::emptyIterator;

        long yWidth = (long) pMaxY - pMinY;
        int yBits = 64 - Long.numberOfLeadingZeros(yWidth);
        if (pMinX.fitsLong() && pMaxX.fitsLong() && pMinZ.fitsLong() && pMaxZ.fitsLong()) {
            long x = pMinX.lowLimb(), z = pMinZ.lowLimb();
            // Signed endpoints can still have an unsigned 64-bit span.
            long xWidth = pMaxX.lowLimb() - x, zWidth = pMaxZ.lowLimb() - z;
            int xBits = 64 - Long.numberOfLeadingZeros(xWidth), zBits = 64 - Long.numberOfLeadingZeros(zWidth);
            return () -> new AbstractIterator<BlockPos>() {
                final MutableBlockPos nextPos = new MutableBlockPos();
                int counter = pAmount;

                protected BlockPos computeNext() {
                    if (this.counter <= 0) return this.endOfData();
                    --this.counter;
                    return this.nextPos.set(x + sampleOffset(pRandom, xWidth, xBits), pMinY + (int) sampleOffset(pRandom, yWidth, yBits), z + sampleOffset(pRandom, zWidth, zBits));
                }
            };
        }

        return () -> new AbstractIterator<BlockPos>() {
            final MutableBlockPos nextPos = new MutableBlockPos();
            final RandomCoordinate x = new RandomCoordinate(pMinX, pMaxX);
            final RandomCoordinate z = new RandomCoordinate(pMinZ, pMaxZ);
            int counter = pAmount;

            protected BlockPos computeNext() {
                if (this.counter <= 0) return this.endOfData();
                --this.counter;
                return this.nextPos.setLimbs(this.x.sample(pRandom), pMinY + (int) sampleOffset(pRandom, yWidth, yBits), this.z.sample(pRandom));
            }
        };
    }

    private static long sampleOffset(RandomSource random, long width, int bits) {
        long sample;
        do {
            // A zero-width axis still consumes one draw, as in the wide sampler.
            long word = random.nextLong();
            sample = bits == 0 ? 0 : word >>> (64 - bits);
        } while (Long.compareUnsigned(sample, width) > 0);
        return sample;
    }

    private static final class RandomCoordinate {
        private final long[] origin;
        private final long[] limit = new long[Int1088.LIMBS];
        private final long[] sample = new long[Int1088.LIMBS];
        private final int top, bits;

        RandomCoordinate(Int1088 min, Int1088 max) {
            this.origin = fixed(min);
            max.copyFixed(this.limit, 0);
            // Unsigned width, not a coordinate: MIN..MAX has width 2^1088-1.
            Int1088Math.subtract(this.limit, 0, Int1088.LIMBS, this.origin, 0, Int1088.LIMBS, this.limit, 0);
            int top = Int1088.LIMBS - 1;
            while (top > 0 && this.limit[top] == 0) --top;
            this.top = top;
            this.bits = 64 - Long.numberOfLeadingZeros(this.limit[top]);
        }

        long[] sample(RandomSource random) {
            Arrays.fill(this.sample, this.top + 1, Int1088.LIMBS, 0);
            boolean greater;
            do {
                for (int i = 0; i <= this.top; ++i) this.sample[i] = random.nextLong();
                if (this.bits < 64) this.sample[this.top] = this.bits == 0 ? 0 : this.sample[this.top] >>> (64 - this.bits);
                greater = false;
                for (int i = this.top; i >= 0; --i) {
                    int comparison = Long.compareUnsigned(this.sample[i], this.limit[i]);
                    if (comparison != 0) {
                        greater = comparison > 0;
                        break;
                    }
                }
            } while (greater);
            // Unsigned offset + origin is proven inside [min,max]; modular limb
            // arithmetic here cannot wrap the resulting coordinate out of range.
            Int1088Math.add(this.origin, 0, Int1088.LIMBS, this.sample, 0, Int1088.LIMBS, this.sample, 0);
            return this.sample;
        }
    }

    public static Iterable<BlockPos> withinManhattan(BlockPos pPos, int pXSize, int pYSize, int pZSize) {
        int i = pXSize + pYSize + pZSize;
        Int1088 j = pPos.getX();
        int k = pPos.getY();
        Int1088 l = pPos.getZ();
        // Snapshot the center once. Each iterator owns its cursor, and offsets
        // write directly into that cursor instead of materializing wide values.
        BlockPos center = new BlockPos(j, k, l);
        return () -> {
            return new AbstractIterator<BlockPos>() {
                private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
                private int currentDepth;
                private int maxX;
                private int maxY;
                private int x;
                private int y;
                private boolean zMirror;
                private int mirrorOffset;

                protected BlockPos computeNext() {
                    if (this.zMirror) {
                        this.zMirror = false;
                        if (canOffset(l, -this.mirrorOffset)) {
                            this.cursor.setZ(l).move(0, 0, -this.mirrorOffset);
                            return this.cursor;
                        }
                    }
                    {
                        BlockPos blockpos;
                        for (blockpos = null; blockpos == null; ++this.y) {
                            if (this.y > this.maxY) {
                                ++this.x;
                                if (this.x > this.maxX) {
                                    ++this.currentDepth;
                                    if (this.currentDepth > i) {
                                        return this.endOfData();
                                    }

                                    this.maxX = Math.min(pXSize, this.currentDepth);
                                    this.x = -this.maxX;
                                }

                                this.maxY = Math.min(pYSize, this.currentDepth - Math.abs(this.x));
                                this.y = -this.maxY;
                            }

                            int i1 = this.x;
                            int j1 = this.y;
                            int k1 = this.currentDepth - Math.abs(i1) - Math.abs(j1);
                            if (k1 <= pZSize && canOffset(j, i1) && (long) k + j1 >= Integer.MIN_VALUE && (long) k + j1 <= Integer.MAX_VALUE) {
                                if (canOffset(l, k1)) {
                                    this.zMirror = k1 != 0;
                                    this.mirrorOffset = k1;
                                    blockpos = this.cursor.setWithOffset(center, i1, j1, k1);
                                } else if (k1 != 0 && canOffset(l, -k1)) {
                                    blockpos = this.cursor.setWithOffset(center, i1, j1, -k1);
                                }
                            }
                        }

                        return blockpos;
                    }
                }
            };
        };
    }

    public static Optional<BlockPos> findClosestMatch(BlockPos pPos, int pWidth, int pHeight, Predicate<BlockPos> pPosFilter) {
        for (BlockPos blockpos : withinManhattan(pPos, pWidth, pHeight, pWidth)) {
            if (pPosFilter.test(blockpos)) {
                return Optional.of(blockpos.immutable());
            }
        }

        return Optional.empty();
    }

    public static Stream<BlockPos> withinManhattanStream(BlockPos pPos, int pXSize, int pYSize, int pZSize) {
        return StreamSupport.stream(withinManhattan(pPos, pXSize, pYSize, pZSize).spliterator(), false);
    }

    public static Iterable<BlockPos> betweenClosed(BlockPos pFirstPos, BlockPos pSecondPos) {
        return betweenClosed(
                min(pFirstPos.getX(), pSecondPos.getX()),
                Math.min(pFirstPos.getY(), pSecondPos.getY()),
                min(pFirstPos.getZ(), pSecondPos.getZ()),
                max(pFirstPos.getX(), pSecondPos.getX()),
                Math.max(pFirstPos.getY(), pSecondPos.getY()),
                max(pFirstPos.getZ(), pSecondPos.getZ()));
    }

    public static Stream<BlockPos> betweenClosedStream(BlockPos pFirstPos, BlockPos pSecondPos) {
        return StreamSupport.stream(betweenClosed(pFirstPos, pSecondPos).spliterator(), false);
    }

    public static Stream<BlockPos> betweenClosedStream(BoundingBox pBox) {
        return betweenClosedStream(min(pBox.minX(), pBox.maxX()), Math.min(pBox.minY(), pBox.maxY()), min(pBox.minZ(), pBox.maxZ()), max(pBox.minX(), pBox.maxX()), Math.max(pBox.minY(), pBox.maxY()), max(pBox.minZ(), pBox.maxZ()));
    }

    public static Stream<BlockPos> betweenClosedStream(AABB pAabb) {
        return betweenClosedStream(
                Int1088.fromDoubleFloorSaturated(pAabb.minX),
                Mth.floor(pAabb.minY),
                Int1088.fromDoubleFloorSaturated(pAabb.minZ),
                Int1088.fromDoubleFloorSaturated(pAabb.maxX),
                Mth.floor(pAabb.maxY),
                Int1088.fromDoubleFloorSaturated(pAabb.maxZ));
    }

    public static Stream<BlockPos> betweenClosedStream(long pMinX, int pMinY, long pMinZ, long pMaxX, int pMaxY, long pMaxZ) {
        return StreamSupport.stream(betweenClosed(pMinX, pMinY, pMinZ, pMaxX, pMaxY, pMaxZ).spliterator(), false);
    }

    public static Iterable<BlockPos> betweenClosed(long pX1, int pY1, long pZ1, long pX2, int pY2, long pZ2) {
        return betweenClosed(Int1088.fromLong(pX1), pY1, Int1088.fromLong(pZ1), Int1088.fromLong(pX2), pY2, Int1088.fromLong(pZ2));
    }

    public static Stream<BlockPos> betweenClosedStream(Int1088 pX1, int pY1, Int1088 pZ1, Int1088 pX2, int pY2, Int1088 pZ2) {
        return StreamSupport.stream(betweenClosed(pX1, pY1, pZ1, pX2, pY2, pZ2).spliterator(), false);
    }

    private static Int1088 min(Int1088 a, Int1088 b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    private static Int1088 max(Int1088 a, Int1088 b) {
        return a.compareTo(b) >= 0 ? a : b;
    }

    private static boolean canOffset(Int1088 coordinate, long offset) {
        if (offset == 0 || coordinate.limbCount() < Int1088.LIMBS)
            return true;
        // A signed-long step can exceed the domain only in the final unsigned
        // low-word interval at MIN/MAX. Inspect those limbs without constructing
        // a full-width threshold for every candidate in a position search.
        if (offset > 0) {
            if (Long.compareUnsigned(coordinate.lowLimb(), -1L - offset) <= 0)
                return true;
            for (int i = 1; i < Int1088.LIMBS - 1; ++i)
                if (coordinate.limb(i) != -1L) return true;
            return coordinate.limb(Int1088.LIMBS - 1) != Int1088.MAX.limb(Int1088.LIMBS - 1);
        }
        if (Long.compareUnsigned(coordinate.lowLimb(), -offset) >= 0)
            return true;
        for (int i = 1; i < Int1088.LIMBS - 1; ++i)
            if (coordinate.limb(i) != 0L) return true;
        return coordinate.limb(Int1088.LIMBS - 1) != Int1088.MIN.limb(Int1088.LIMBS - 1);
    }

    public static Iterable<BlockPos> betweenClosed(Int1088 pX1, int pY1, Int1088 pZ1, Int1088 pX2, int pY2, Int1088 pZ2) {
        if (pX1.compareTo(pX2) > 0 || pY1 > pY2 || pZ1.compareTo(pZ2) > 0) {
            return Collections::emptyIterator;
        }

        if (pX1.fitsLong() && pX2.fitsLong() && pZ1.fitsLong() && pZ2.fitsLong()) {
            return () ->
                    new Iterator<BlockPos>() {
                        private final MutableBlockPos cursor = new MutableBlockPos(pX1, pY1, pZ1);
                        private long x = pX1.lowLimb(), z = pZ1.lowLimb();
                        private int y = pY1;
                        private boolean available = true;
                        private boolean ready;

                        public boolean hasNext() {
                            if (this.available && !this.ready) this.prepare();
                            return this.available;
                        }

                        private void prepare() {
                            this.cursor.set(this.x, this.y, this.z);
                            this.ready = true;
                        }

                        public BlockPos next() {
                            if (!this.hasNext()) throw new NoSuchElementException();
                            this.ready = false;
                            if (this.x != pX2.lowLimb()) {
                                ++this.x;
                            } else if (this.y != pY2) {
                                this.x = pX1.lowLimb();
                                ++this.y;
                            } else if (this.z != pZ2.lowLimb()) {
                                this.x = pX1.lowLimb();
                                this.y = pY1;
                                ++this.z;
                            } else {
                                this.available = false;
                            }
                            return this.cursor;
                        }
                    };
        }

        return () ->
                new AbstractIterator<BlockPos>() {
                    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
                    private final Cursor3D range = new Cursor3D(pX1, pY1, pZ1, pX2, pY2, pZ2);

                    protected BlockPos computeNext() {
                        if (!this.range.advance()) {
                            return this.endOfData();
                        }

                        this.cursor.ensureWide();
                        this.range.copyPosition(this.cursor.mutableX, this.cursor.mutableZ);
                        this.cursor.mutableXLength = Int1088Math.canonicalLength(this.cursor.mutableX, 0, Int1088.LIMBS);
                        this.cursor.mutableZLength = Int1088Math.canonicalLength(this.cursor.mutableZ, 0, Int1088.LIMBS);
                        this.cursor.xValue = null;
                        this.cursor.zValue = null;
                        this.cursor.xHashValid = false;
                        this.cursor.zHashValid = false;
                        this.cursor.setY(this.range.nextY());
                        return this.cursor;
                    }
                };
    }

    private static long[] fixed(Int1088 value) {
        long[] words = new long[Int1088.LIMBS];
        value.copyFixed(words, 0);
        return words;
    }

    public static Iterable<BlockPos.MutableBlockPos> spiralAround(BlockPos p_121936_, int p_121937_, Direction p_121938_, Direction p_121939_) {
        Validate.validState(p_121938_.getAxis() != p_121939_.getAxis(), "The two directions cannot be on the same axis");
        return () -> {
            return new AbstractIterator<BlockPos.MutableBlockPos>() {
                private final Direction[] directions = new Direction[] {p_121938_, p_121939_, p_121938_.getOpposite(), p_121939_.getOpposite()};
                private final BlockPos.MutableBlockPos cursor = p_121936_.mutable();
                private final long legs = 4L * p_121937_;
                private int leg = -1;
                private int legSize;
                private int legIndex;
                private Int1088 lastX = this.cursor.getX();
                private int lastY = this.cursor.getY();
                private Int1088 lastZ = this.cursor.getZ();

                protected BlockPos.MutableBlockPos computeNext() {
                    if (this.leg == -1) {
                        this.leg = 0;
                        this.legSize = 1;
                        this.legIndex = 1;
                        return this.cursor;
                    }
                    Direction step = this.directions[(this.leg + 4) % 4];
                    if (!canOffset(this.lastX, step.getStepX()) || !canOffset(this.lastZ, step.getStepZ())) {
                        return this.endOfData();
                    }
                    this.cursor.set(this.lastX, this.lastY, this.lastZ).move(this.directions[(this.leg + 4) % 4]);
                    this.lastX = this.cursor.getX();
                    this.lastY = this.cursor.getY();
                    this.lastZ = this.cursor.getZ();
                    if (this.legIndex >= this.legSize) {
                        if (this.leg >= this.legs) {
                            return this.endOfData();
                        }

                        ++this.leg;
                        this.legIndex = 0;
                        this.legSize = this.leg / 2 + 1;
                    }

                    ++this.legIndex;
                    return this.cursor;
                }
            };
        };
    }

    public static class MutableBlockPos extends BlockPos {
        private static final ThreadLocal<BlockPos[]> SNAPSHOTS = ThreadLocal.withInitial(() -> new BlockPos[16384]);
        // Ordinary coordinates live inline in Vec3i. Promote only when a write
        // actually needs full-width storage; keep buffers for subsequent reuse.
        private long[] mutableX;
        private long[] mutableZ;
        private long[] scratchX;
        private long[] scratchZ;
        private long[] scratchOther;
        private int mutableXLength = 1;
        private int mutableZLength = 1;
        // Vec3i.xValue/zValue hold immutable snapshots until their axis changes;
        // direct limb writers must invalidate them along with these hash caches.
        private int cachedXHash;
        private int cachedZHash;
        private boolean xHashValid;
        private boolean zHashValid;

        private void ensureWide() {
            if (this.mutableX == null) {
                this.mutableX = new long[Int1088.LIMBS];
                this.mutableZ = new long[Int1088.LIMBS];
                super.copyX(this.mutableX);
                super.copyZ(this.mutableZ);
                this.mutableXLength = super.xLimbCount();
                this.mutableZLength = super.zLimbCount();
            }
        }

        private void ensureScratch() {
            if (this.scratchX == null) {
                this.scratchX = new long[Int1088.LIMBS];
                this.scratchZ = new long[Int1088.LIMBS];
                this.scratchOther = new long[Int1088.LIMBS];
            }
        }

        public MutableBlockPos() {
            this(0, 0, 0);
        }

        public MutableBlockPos(long pX, int pY, long pZ) {
            super(pX, pY, pZ);
        }

        public MutableBlockPos(Int1088 pX, int pY, Int1088 pZ) {
            super(0L, pY, 0L);
            this.set(pX, pY, pZ);
        }

        public MutableBlockPos(double pX, double pY, double pZ) {
            super(0L, 0, 0L);
            this.set(pX, pY, pZ);
        }

        @Override
        public Int1088 getX() {
            if (this.mutableX == null) return super.getX();
            Int1088 value = this.xValue;
            if (value == null) this.xValue = value = Int1088.fromCanonicalLimbs(this.mutableX, 0, this.mutableXLength);
            return value;
        }

        @Override
        public Int1088 getZ() {
            if (this.mutableZ == null) return super.getZ();
            Int1088 value = this.zValue;
            if (value == null) this.zValue = value = Int1088.fromCanonicalLimbs(this.mutableZ, 0, this.mutableZLength);
            return value;
        }

        @Override
        public long xLimb(int index) {
            if (this.mutableX == null) return super.xLimb(index);
            return this.mutableX[Objects.checkIndex(index, Int1088.LIMBS)];
        }

        @Override
        public long zLimb(int index) {
            if (this.mutableZ == null) return super.zLimb(index);
            return this.mutableZ[Objects.checkIndex(index, Int1088.LIMBS)];
        }

        @Override
        public int xLimbCount() {
            if (this.mutableX == null) return super.xLimbCount();
            return this.mutableXLength;
        }

        @Override
        public int zLimbCount() {
            if (this.mutableZ == null) return super.zLimbCount();
            return this.mutableZLength;
        }

        @Override
        public boolean xFitsLong() {
            return xLimbCount() == 1;
        }

        @Override
        public boolean zFitsLong() {
            return zLimbCount() == 1;
        }

        @Override
        public long xLow() {
            if (this.mutableX == null) return super.xLow();
            return this.mutableX[0];
        }

        @Override
        public long zLow() {
            if (this.mutableZ == null) return super.zLow();
            return this.mutableZ[0];
        }

        @Override
        public void copyX(long[] target) {
            if (this.mutableX == null) { super.copyX(target); return; }
            System.arraycopy(this.mutableX, 0, target, 0, Int1088.LIMBS);
        }

        @Override
        public void copyZ(long[] target) {
            if (this.mutableZ == null) { super.copyZ(target); return; }
            System.arraycopy(this.mutableZ, 0, target, 0, Int1088.LIMBS);
        }

        @Override
        public int xSectionIndex(Int1088 first, Int1088 last, long size) {
            if (this.mutableX == null) return super.xSectionIndex(first, last, size);
            return Int1088.boundedSectionIndex(this.mutableX, this.mutableXLength, first, last, size);
        }

        @Override
        public int zSectionIndex(Int1088 first, Int1088 last, long size) {
            if (this.mutableZ == null) return super.zSectionIndex(first, last, size);
            return Int1088.boundedSectionIndex(this.mutableZ, this.mutableZLength, first, last, size);
        }

        @Override
        protected int xHash() {
            if (this.mutableX == null) return super.xHash();
            if (!this.xHashValid) {
                this.cachedXHash = Int1088Math.hashXZ(this.mutableX, 0, this.mutableXLength);
                this.xHashValid = true;
            }
            return this.cachedXHash;
        }

        @Override
        protected int zHash() {
            if (this.mutableZ == null) return super.zHash();
            if (!this.zHashValid) {
                this.cachedZHash = Int1088Math.hashXZ(this.mutableZ, 0, this.mutableZLength);
                this.zHashValid = true;
            }
            return this.cachedZHash;
        }

        // Never materialize Int1088 values when either side of equality is mutable.
        @Override
        protected boolean sameX(Vec3i other) {
            int count = Math.max(this.xLimbCount(), other.xLimbCount());
            for (int i = 0; i < count; ++i) if (this.xLimb(i) != other.xLimb(i)) return false;
            return true;
        }

        @Override
        protected boolean sameZ(Vec3i other) {
            int count = Math.max(this.zLimbCount(), other.zLimbCount());
            for (int i = 0; i < count; ++i) if (this.zLimb(i) != other.zLimb(i)) return false;
            return true;
        }

        @Override
        protected boolean hasX(Int1088 value) {
            int count = Math.max(this.xLimbCount(), value.limbCount());
            for (int i = 0; i < count; ++i) if (this.xLimb(i) != value.limb(i)) return false;
            return true;
        }

        @Override
        protected boolean hasZ(Int1088 value) {
            int count = Math.max(this.zLimbCount(), value.limbCount());
            for (int i = 0; i < count; ++i) if (this.zLimb(i) != value.limb(i)) return false;
            return true;
        }

        private MutableBlockPos setLimbs(long[] x, int y, long[] z) {
            this.ensureWide();
            System.arraycopy(x, 0, this.mutableX, 0, Int1088.LIMBS);
            System.arraycopy(z, 0, this.mutableZ, 0, Int1088.LIMBS);
            this.mutableXLength = Int1088Math.canonicalLength(this.mutableX, 0, Int1088.LIMBS);
            this.mutableZLength = Int1088Math.canonicalLength(this.mutableZ, 0, Int1088.LIMBS);
            this.xValue = null;
            this.zValue = null;
            this.xHashValid = false;
            this.zHashValid = false;
            this.setY(y);
            return this;
        }

        public BlockPos offset(double pDx, double pDy, double pDz) {
            if (pDx == 0 && pDy == 0 && pDz == 0) return this.immutable();
            try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
                return scratch.pos().set(WorldBounds.addDoubleBlockOffset(this.getX(), pDx), Double.isFinite(pDy) ? Mth.floor(this.getY() + pDy) : this.getY(), WorldBounds.addDoubleBlockOffset(this.getZ(), pDz)).immutable();
            }
        }

        public BlockPos offset(int pDx, int pDy, int pDz) {
            return this.offset((long) pDx, pDy, (long) pDz);
        }

        public BlockPos offset(long pDx, int pDy, long pDz) {
            if (pDx == 0 && pDy == 0 && pDz == 0) return this.immutable();
            try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
                return scratch.pos().setWithOffset(this, pDx, pDy, pDz).immutable();
            }
        }

        public BlockPos offset(Int1088 pDx, int pDy, Int1088 pDz) {
            if (pDx.fitsLong() && pDz.fitsLong()) return this.offset(pDx.lowLimb(), pDy, pDz.lowLimb());
            try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
                return scratch.pos().set(this.getX().addSaturated(pDx), WorldBounds.addSaturated(this.getY(), pDy), this.getZ().addSaturated(pDz)).immutable();
            }
        }

        public BlockPos multiply(int pScalar) {
            return super.multiply(pScalar).immutable();
        }

        public BlockPos relative(Direction pDirection, int pDistance) {
            return super.relative(pDirection, pDistance).immutable();
        }

        public BlockPos relative(Direction.Axis pAxis, int pAmount) {
            return super.relative(pAxis, pAmount).immutable();
        }

        public BlockPos rotate(Rotation pRotation) {
            return super.rotate(pRotation).immutable();
        }

        public BlockPos.MutableBlockPos set(long pX, int pY, long pZ) {
            this.setX(pX);
            this.setY(pY);
            this.setZ(pZ);
            return this;
        }

        public BlockPos.MutableBlockPos set(double pX, double pY, double pZ) {
            return this.set(Int1088.fromDoubleFloorSaturated(pX), Mth.floor(pY), Int1088.fromDoubleFloorSaturated(pZ));
        }

        public BlockPos.MutableBlockPos set(Int1088 pX, int pY, Int1088 pZ) {
            this.setX(pX);
            this.setY(pY);
            this.setZ(pZ);
            return this;
        }

        public BlockPos.MutableBlockPos set(Vec3i vector) {
            if (vector == this) return this;
            if (vector.xFitsLong() && vector.zFitsLong()) {
                return this.set(vector.xLow(), vector.getY(), vector.zLow());
            }
            int xLength = vector.xLimbCount(), zLength = vector.zLimbCount();
            this.ensureWide();
            vector.copyX(this.mutableX);
            vector.copyZ(this.mutableZ);
            this.mutableXLength = xLength;
            this.mutableZLength = zLength;
            this.xValue = null;
            this.zValue = null;
            this.xHashValid = false;
            this.zHashValid = false;
            return this.setY(vector.getY());
        }

        public BlockPos.MutableBlockPos set(AxisCycle pCycle, int pX, int pY, int pZ) {
            return this.set(pCycle.cycle(pX, pY, pZ, Direction.Axis.X), pCycle.cycle(pX, pY, pZ, Direction.Axis.Y), pCycle.cycle(pX, pY, pZ, Direction.Axis.Z));
        }

        public BlockPos.MutableBlockPos setWithOffset(Vec3i pPos, Direction pDirection) {
            if (pPos.xFitsLong() && pPos.zFitsLong()) {
                return this.setWithOffset(pPos, pDirection.getStepX(), pDirection.getStepY(), pDirection.getStepZ());
            }
            this.set(pPos);
            switch (pDirection.getAxis()) {
                case X -> {
                    this.mutableXLength = offsetAxis(this.mutableX, this.mutableXLength, pDirection.getStepX());
                    this.xValue = null;
                    this.xHashValid = false;
                }
                case Y -> this.setY(WorldBounds.addSaturated(this.getY(), pDirection.getStepY()));
                case Z -> {
                    this.mutableZLength = offsetAxis(this.mutableZ, this.mutableZLength, pDirection.getStepZ());
                    this.zValue = null;
                    this.zHashValid = false;
                }
            }
            return this;
        }

        public BlockPos.MutableBlockPos setWithOffset(Vec3i vector, long x, int y, long z) {
            if (vector.xFitsLong() && vector.zFitsLong()) {
                long oldX = vector.xLow();
                long oldZ = vector.zLow();
                long newX = oldX + x;
                long newZ = oldZ + z;
                if (((oldX ^ newX) & (x ^ newX)) >= 0 && ((oldZ ^ newZ) & (z ^ newZ)) >= 0) {
                    return this.set(newX, WorldBounds.addSaturated(vector.getY(), y), newZ);
                }
            }
            int newY = WorldBounds.addSaturated(vector.getY(), y);
            int xLength = vector.xLimbCount(), zLength = vector.zLimbCount();
            this.ensureWide();
            vector.copyX(this.mutableX);
            vector.copyZ(this.mutableZ);
            this.mutableXLength = offsetAxis(this.mutableX, xLength, x);
            this.mutableZLength = offsetAxis(this.mutableZ, zLength, z);
            this.xValue = null;
            this.zValue = null;
            this.xHashValid = false;
            this.zHashValid = false;
            this.setY(newY);
            return this;
        }

        private static int offsetAxis(long[] axis, int length, long offset) {
            // Mesh/AO/light neighbors usually stay inside the same section. Only
            // its local nibble changes: no wide addition or canonical-length scan.
            int local = (int) axis[0] & 15;
            if (offset >= -local && offset <= 15 - local) {
                axis[0] += offset;
                return length;
            }
            addLongSaturated(axis, offset, axis);
            return Int1088Math.canonicalLength(axis, 0, Math.min(Int1088.LIMBS, length + 1));
        }

        public BlockPos.MutableBlockPos setWithOffset(Vec3i pos, Vec3i offset) {
            if (offset.xFitsLong() && offset.zFitsLong()) {
                return this.setWithOffset(pos, offset.xLow(), offset.getY(), offset.zLow());
            }
            this.ensureScratch();
            this.ensureWide();
            int y = WorldBounds.addSaturated(pos.getY(), offset.getY());
            for (int i = 0; i < Int1088.LIMBS; ++i) this.scratchX[i] = pos.xLimb(i);
            for (int i = 0; i < Int1088.LIMBS; ++i) this.scratchOther[i] = offset.xLimb(i);
            for (int i = 0; i < Int1088.LIMBS; ++i) this.scratchZ[i] = pos.zLimb(i);
            this.mutableXLength = Int1088Math.addSaturated(this.scratchX, 0, Int1088.LIMBS, this.scratchOther, 0, Int1088.LIMBS, this.mutableX, 0);
            for (int i = 0; i < Int1088.LIMBS; ++i) this.scratchOther[i] = offset.zLimb(i);
            this.mutableZLength = Int1088Math.addSaturated(this.scratchZ, 0, Int1088.LIMBS, this.scratchOther, 0, Int1088.LIMBS, this.mutableZ, 0);
            this.xValue = null;
            this.zValue = null;
            this.xHashValid = false;
            this.zHashValid = false;
            this.setY(y);
            return this;
        }

        private static void addLongSaturated(long[] source, long offset, long[] out) {
            // Both arrays are fixed-width. Copy unchanged high limbs instead of
            // adding seventeen sign-extension words for every neighbor lookup.
            long originalTop = source[Int1088.LIMBS - 1];
            long previous = source[0];
            long result = previous + offset;
            out[0] = result;
            boolean propagate = offset < 0 ? Long.compareUnsigned(result, previous) > 0 : Long.compareUnsigned(result, previous) < 0;
            long step = offset < 0 ? -1L : 1L;
            int i = 1;
            for (; propagate && i < Int1088.LIMBS; ++i) {
                previous = source[i];
                result = previous + step;
                out[i] = result;
                propagate = offset < 0 ? previous == 0L : result == 0L;
            }
            if (i == Int1088.LIMBS && ((originalTop ^ result) & (offset ^ result)) < 0L) {
                Arrays.fill(out, offset < 0 ? 0L : -1L);
                out[i - 1] = offset < 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
            } else {
                System.arraycopy(source, i, out, i, Int1088.LIMBS - i);
            }
        }

        public BlockPos.MutableBlockPos move(Direction direction) {
            return setWithOffset(this, direction);
        }

        public BlockPos.MutableBlockPos move(Direction direction, int distance) {
            return setWithOffset(this, (long) direction.getStepX() * distance, direction.getStepY() * distance, (long) direction.getStepZ() * distance);
        }

        public BlockPos.MutableBlockPos move(int x, int y, int z) {
            return setWithOffset(this, x, y, z);
        }

        public BlockPos.MutableBlockPos move(Vec3i pOffset) {
            return this.setWithOffset(this, pOffset);
        }

        public BlockPos.MutableBlockPos clamp(Direction.Axis pAxis, int pMin, int pMax) {
            switch (pAxis) {
                case X:
                    return this.set(max(Int1088.fromLong(pMin), min(this.getX(), Int1088.fromLong(pMax))), this.getY(), this.getZ());
                case Y:
                    return this.setY(Mth.clamp(this.getY(), pMin, pMax));
                case Z:
                    return this.set(this.getX(), this.getY(), max(Int1088.fromLong(pMin), min(this.getZ(), Int1088.fromLong(pMax))));
                default:
                    throw new IllegalStateException("Unable to clamp axis " + pAxis);
            }
        }

        public BlockPos.MutableBlockPos setX(long pX) {
            if (this.mutableX == null) { super.setX(pX); return this; }
            if (this.mutableXLength == 1 && this.mutableX[0] == pX) return this;
            this.mutableX[0] = pX;
            Arrays.fill(this.mutableX, 1, Int1088.LIMBS, pX >> 63);
            this.mutableXLength = 1;
            this.xValue = null;
            this.xHashValid = false;
            return this;
        }

        public BlockPos.MutableBlockPos setX(Int1088 pX) {
            if (this.mutableX == null && pX.fitsLong()) { super.setX(pX); return this; }
            this.ensureWide();
            pX.copyFixed(this.mutableX, 0);
            this.mutableXLength = pX.limbCount();
            this.xValue = pX;
            this.xHashValid = false;
            return this;
        }

        public BlockPos.MutableBlockPos setY(int pY) {
            super.setY(pY);
            return this;
        }

        public BlockPos.MutableBlockPos setZ(long pZ) {
            if (this.mutableZ == null) { super.setZ(pZ); return this; }
            if (this.mutableZLength == 1 && this.mutableZ[0] == pZ) return this;
            this.mutableZ[0] = pZ;
            Arrays.fill(this.mutableZ, 1, Int1088.LIMBS, pZ >> 63);
            this.mutableZLength = 1;
            this.zValue = null;
            this.zHashValid = false;
            return this;
        }

        public BlockPos.MutableBlockPos setZ(Int1088 pZ) {
            if (this.mutableZ == null && pZ.fitsLong()) { super.setZ(pZ); return this; }
            this.ensureWide();
            pZ.copyFixed(this.mutableZ, 0);
            this.mutableZLength = pZ.limbCount();
            this.zValue = pZ;
            this.zHashValid = false;
            return this;
        }

        public BlockPos immutable() {
            BlockPos[] cache = SNAPSHOTS.get();
            long hash = this.xLow() * 0x9e3779b97f4a7c15L + this.zLow() * 0xc2b2ae3d27d4eb4fL + this.getY() * 0x165667b19e3779f9L;
            int slot = ((int) (hash ^ (hash >>> 32)) & ((cache.length >> 1) - 1)) << 1;
            BlockPos snapshot = cache[slot];
            if (snapshot != null && this.equals(snapshot)) return snapshot;
            BlockPos second = cache[slot + 1];
            if (second == null || !this.equals(second)) second = new BlockPos(this);
            cache[slot + 1] = snapshot;
            cache[slot] = second;
            return second;
        }
    }
}
