package net.minecraft.world.level;

import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Cursor3D;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.SectorAABB;
import net.minecraft.world.phys.SectorPhysicsOrigin;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Block collision iterator for a sector-physics operation.
 *
 * <p>The cursor and block lookup use exact world block coordinates. The returned shapes, and the entity shape used for filtering, are in the small local frame described by {@code origin}; no world coordinate is converted to a double during
 * shape translation. Local spans are bounded by the shared {@link WorldBounds#MAX_SAFE_LOCAL_SPAN}; its precision hard ceiling is {@code (1L << 52) - 1}. Unsafe ranges yield one conservative collision.
 */
public final class SectorBlockCollisions implements Iterator<VoxelShape>, AutoCloseable {
    private static final ThreadLocal<IdleSlot> IDLE = ThreadLocal.withInitial(IdleSlot::new);

    private static final class IdleSlot {
        SectorBlockCollisions value;
    }

    private IdleSlot idleSlot;
    private double queryMinX, queryMinY, queryMinZ, queryMaxX, queryMaxY, queryMaxZ;
    private double boxMinX, boxMinY, boxMinZ, boxMaxX, boxMaxY, boxMaxZ;
    private double sweepX, sweepY, sweepZ;
    private double motionX, motionY, motionZ;
    private final SectorVec3.Offset minEndpoint = new SectorVec3.Offset();
    private final SectorVec3.Offset maxEndpoint = new SectorVec3.Offset();
    private CollisionContext context;
    private final Cursor3D cursor = new Cursor3D(0L, 0, 0L, -1L, -1, -1L);
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private CollisionGetter collisionGetter;
    private int originY;
    private boolean onlySuffocatingBlocks;
    private boolean invalidRange;
    private boolean invalidRangeReported;
    private VoxelShape next;
    private boolean done;
    private boolean computing;
    private boolean leased;
    private final VoxelShape.TranslationPool translations = new VoxelShape.TranslationPool();
    private VoxelShape[] hits = new VoxelShape[16];
    private int hitCount;
    private SectorAABB rangeBox;
    private Int1088 minX, maxX, minZ, maxZ;
    private double localMinX, localMinZ;
    private int minY, maxY;
    // A validated sweep spans at most 65 blocks on either horizontal axis.
    // Materialize addresses once per horizontal block range, not per box identity.
    private final Int1088[] blockXs = new Int1088[65];
    private final Int1088[] blockZs = new Int1088[65];
    private final Int1088[] chunkXs = new Int1088[65];
    private final Int1088[] chunkZs = new Int1088[65];
    private boolean hasRangeCoordinates;
    /*
     * Collision sweeps usually touch only a few chunks, but a boundary sweep
     * can revisit them thousands of times. Four open-addressed slots cache
     * hits and misses; occupancy distinguishes unloaded chunks from empty slots.
     * Larger sweeps evict a home slot and remain exact (with more lookups).
     */
    private final Int1088[] chunkCoordinates = new Int1088[8];
    private final BlockGetter[] chunks = new BlockGetter[4];
    private int occupied;
    private Int1088 cachedX, cachedZ;
    private boolean hasCachedChunk;
    @Nullable
    private BlockGetter cachedChunk;

    public SectorBlockCollisions(CollisionGetter collisionGetter, @Nullable Entity entity, SectorAABB exactBox, AABB localBox, SectorPhysicsOrigin origin) {
        this(collisionGetter, entity, exactBox, localBox, origin, false);
    }

    public SectorBlockCollisions(CollisionGetter collisionGetter, @Nullable Entity entity, SectorAABB exactBox, AABB localBox, SectorPhysicsOrigin origin, boolean onlySuffocatingBlocks) {
        this.reset(collisionGetter, entity, exactBox, localBox, origin, onlySuffocatingBlocks);
    }

    private SectorBlockCollisions() {}

    /**
     * Scoped, thread-confined scratch iterator. Iterator and returned shapes must not be used after close. Always close, including after an early return or exception. Nested queries get independent scratch state; ordinary Iterable queries
     * remain independent.
     */
    public static SectorBlockCollisions acquire(CollisionGetter getter, @Nullable Entity entity, SectorAABB exactBox, AABB localBox, SectorPhysicsOrigin origin, boolean onlySuffocatingBlocks) {
        SectorBlockCollisions collisions = borrow();
        try {
            collisions.reset(getter, entity, exactBox, localBox, origin, onlySuffocatingBlocks);
            return collisions;
        } catch (RuntimeException | Error e) {
            collisions.close();
            throw e;
        }
    }

    /** Block-only movement for particles; neither the starting box nor its sweep escapes as an object. */
    public static SectorBlockCollisions acquireSweep(CollisionGetter getter, SectorVec3.Offset center, double width, double height, double x, double y, double z) {
        SectorBlockCollisions collisions = borrow();
        try {
            collisions.resetSweep(getter, center, width, height, x, y, z);
            return collisions;
        } catch (RuntimeException | Error e) {
            collisions.close();
            throw e;
        }
    }

    private static SectorBlockCollisions borrow() {
        IdleSlot slot = IDLE.get();
        SectorBlockCollisions collisions = slot.value;
        slot.value = null;
        if (collisions == null)
            collisions = new SectorBlockCollisions();
        collisions.idleSlot = slot;
        collisions.leased = true;
        return collisions;
    }

    @Override
    public void close() {
        if (!this.leased)
            return;
        if (this.computing)
            throw new IllegalStateException("Collision query is active");
        this.leased = false;
        this.done = true;
        this.next = null;
        Arrays.fill(this.hits, 0, this.hitCount, null);
        this.hitCount = 0;
        this.translations.clear();
        this.collisionGetter = null;
        this.context = null;
        this.cachedChunk = null;
        Arrays.fill(this.chunks, null);
        this.idleSlot.value = this;
        this.idleSlot = null;
    }

    private void reset(CollisionGetter collisionGetter, @Nullable Entity entity, SectorAABB exactBox, AABB localBox, SectorPhysicsOrigin origin, boolean onlySuffocatingBlocks) {
        this.resetQuery(collisionGetter, entity, onlySuffocatingBlocks, origin.originBlockY());
        this.setQueryBox(localBox.minX, localBox.minY, localBox.minZ, localBox.maxX, localBox.maxY, localBox.maxZ);
        // Retain only immutable geometry, never a level or chunk lookup.
        if (!exactBox.equals(this.rangeBox)) {
            this.setRange(exactBox.minBlockXForCollision(), exactBox.minBlockYForCollision(), exactBox.minBlockZForCollision(),
                    exactBox.maxBlockXForCollision(), exactBox.maxBlockYForCollision(), exactBox.maxBlockZForCollision());
            this.rangeBox = exactBox;
        }
        this.resetCursor(origin.originBlockX(), origin.originBlockZ());
    }

    private void resetSweep(CollisionGetter getter, SectorVec3.Offset center, double width, double height, double x, double y, double z) {
        if (!(width >= 0.0D && height >= 0.0D) || !Double.isFinite(width) || !Double.isFinite(height))
            throw new IllegalArgumentException("Width and height must be finite and non-negative");
        double blockY = Math.floor(center.y());
        if (blockY < Integer.MIN_VALUE || blockY > Integer.MAX_VALUE)
            throw new IllegalStateException("Y coordinate is outside BlockPos's integer range: " + center.y());
        this.resetQuery(getter, null, false, (int) blockY);
        double halfWidth = width * 0.5D;
        Int1088 originX = center.blockX(), originZ = center.blockZ();
        this.minEndpoint.set(originX, center.subX() - halfWidth, center.y(), originZ, center.subZ() - halfWidth);
        this.maxEndpoint.set(originX, center.subX() + halfWidth, center.y() + height, originZ, center.subZ() + halfWidth);
        SectorVec3.Offset min = this.minEndpoint, max = this.maxEndpoint;
        double minX = WorldBounds.signedDifferenceExact(min.blockX(), originX) + min.subX();
        double minY = min.y() - blockY;
        double minZ = WorldBounds.signedDifferenceExact(min.blockZ(), originZ) + min.subZ();
        double maxX = WorldBounds.signedDifferenceExact(max.blockX(), originX) + max.subX();
        double maxY = max.y() - blockY;
        double maxZ = WorldBounds.signedDifferenceExact(max.blockZ(), originZ) + max.subZ();
        if (Double.isNaN(minX + minZ + maxX + maxZ) || WorldBounds.localSpanExceeds(min.blockX(), max.blockX()) || WorldBounds.localSpanExceeds(min.blockZ(), max.blockZ()))
            throw new IllegalArgumentException("Box exceeds safe local physics span");
        this.boxMinX = minX;
        this.boxMinY = minY;
        this.boxMinZ = minZ;
        this.boxMaxX = maxX;
        this.boxMaxY = maxY;
        this.boxMaxZ = maxZ;
        this.sweepX = x;
        this.sweepY = y;
        this.sweepZ = z;
        double dx0 = Math.min(x, 0.0D), dy0 = Math.min(y, 0.0D), dz0 = Math.min(z, 0.0D);
        double dx1 = Math.max(x, 0.0D), dy1 = Math.max(y, 0.0D), dz1 = Math.max(z, 0.0D);
        this.setQueryBox(minX + dx0, minY + dy0, minZ + dz0, maxX + dx1, maxY + dy1, maxZ + dz1);
        // Normalize the sweep from the exact endpoint fractions, not by re-splitting
        // the local doubles: at the world edges the two have different saturation rules.
        min.set(min.blockX(), min.subX() + dx0, min.y() + dy0, min.blockZ(), min.subZ() + dz0);
        max.set(max.blockX(), max.subX() + dx1, max.y() + dy1, max.blockZ(), max.subZ() + dz1);
        this.setRange(SectorAABB.minBlockForCollision(min.blockX(), min.subX()), SectorAABB.minBlockYForCollision(min.y()), SectorAABB.minBlockForCollision(min.blockZ(), min.subZ()),
                SectorAABB.maxBlockForCollision(max.blockX(), max.subX()), SectorAABB.maxBlockYForCollision(max.y()), SectorAABB.maxBlockForCollision(max.blockZ(), max.subZ()));
        this.rangeBox = null;
        this.resetCursor(originX, originZ);
    }

    private void resetQuery(CollisionGetter getter, @Nullable Entity entity, boolean onlySuffocatingBlocks, int originY) {
        this.collisionGetter = getter;
        this.originY = originY;
        this.context = entity == null ? CollisionContext.empty() : CollisionContext.of(entity);
        this.onlySuffocatingBlocks = onlySuffocatingBlocks;
        this.invalidRangeReported = false;
        this.next = null;
        this.done = false;
        this.computing = false;
        this.occupied = 0;
        this.hasCachedChunk = false;
        this.cachedChunk = null;
        Arrays.fill(this.chunks, null);
    }

    private void setQueryBox(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        this.queryMinX = minX;
        this.queryMinY = minY;
        this.queryMinZ = minZ;
        this.queryMaxX = maxX;
        this.queryMaxY = maxY;
        this.queryMaxZ = maxZ;
    }

    private void setRange(Int1088 minX, int minY, Int1088 minZ, Int1088 maxX, int maxY, Int1088 maxZ) {
        this.hasRangeCoordinates &= minX.equals(this.minX) && maxX.equals(this.maxX) && minZ.equals(this.minZ) && maxZ.equals(this.maxZ);
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
    }

    private void resetCursor(Int1088 originX, Int1088 originZ) {
        Int1088 minX = this.minX, maxX = this.maxX, minZ = this.minZ, maxZ = this.maxZ;
        int minY = this.minY, maxY = this.maxY;
        // Validate both the traversal span and its distance from the one local
        // origin. A small box at a distant address is not a safe local sweep.
        this.invalidRange = WorldBounds.localSpanExceeds(minX, originX) || WorldBounds.localSpanExceeds(maxX, originX)
                || WorldBounds.localSpanExceeds(minZ, originZ) || WorldBounds.localSpanExceeds(maxZ, originZ) || !isSafeCursorRange(minX, maxX, minY, maxY, minZ, maxZ);
        // Keep hostile ranges out of the cursor even though it now advances
        // by endpoints rather than by an overflowing linear index.
        if (!this.invalidRange) {
            // Subtract this solve's origin once per axis; cursor offsets are
            // bounded by 64 and retain exact local-double precision.
            this.localMinX = WorldBounds.signedDifference(minX, originX);
            this.localMinZ = WorldBounds.signedDifference(minZ, originZ);
            if (!this.hasRangeCoordinates) {
                fillCoordinates(this.blockXs, this.chunkXs, minX, maxX);
                fillCoordinates(this.blockZs, this.chunkZs, minZ, maxZ);
                this.hasRangeCoordinates = true;
            }
            this.cursor.reset(minX, minY, minZ, maxX, maxY, maxZ);
        }
    }

    private static void fillCoordinates(Int1088[] blocks, Int1088[] chunks, Int1088 min, Int1088 max) {
        Arrays.fill(blocks, null);
        Arrays.fill(chunks, null);
        int span = (int) WorldBounds.signedDifferenceAsLong(max, min);
        for (int i = 0; i <= span; ++i) {
            blocks[i] = WorldBounds.addBlockOffset(min, i);
            // Adjacent blocks share their immutable chunk identity until the
            // next 16-block boundary, including negative coordinates and carries.
            chunks[i] = i == 0 || (blocks[i].lowLimb() & 15L) == 0L ? blocks[i].shiftRight(4) : chunks[i - 1];
        }
    }

    private static boolean isSafeCursorRange(Int1088 minX, Int1088 maxX, int minY, int maxY, Int1088 minZ, Int1088 maxZ) {
        // Preserve the 64-block horizontal sanity limit and int-sized volume
        // budget independently of the shared precision bound.
        if (maxX.compareTo(minX) < 0
                || maxZ.compareTo(minZ) < 0
                || maxY < minY
                || WorldBounds.localSpanExceeds(minX, maxX)
                || WorldBounds.localSpanExceeds(minZ, maxZ)
                || WorldBounds.signedDifferenceAsLong(maxX, minX) > 64L
                || WorldBounds.signedDifferenceAsLong(maxZ, minZ) > 64L) {
            return false;
        }
        long width = WorldBounds.signedDifferenceAsLong(maxX, minX) + 1L;
        long height = (long) maxY - minY + 1L;
        long depth = WorldBounds.signedDifferenceAsLong(maxZ, minZ) + 1L;
        return width <= Integer.MAX_VALUE / Math.max(1L, height) && width * height <= Integer.MAX_VALUE / Math.max(1L, depth);
    }

    @Nullable
    private BlockGetter getChunk(Int1088 chunkX, Int1088 chunkZ) {
        if (this.hasCachedChunk && this.cachedX.equals(chunkX) && this.cachedZ.equals(chunkZ)) {
            return this.cachedChunk;
        }
        this.hasCachedChunk = true;
        this.cachedX = chunkX;
        this.cachedZ = chunkZ;
        int slot = (chunkX.hashCode() ^ (chunkZ.hashCode() * 3)) & 3;
        int insertion = slot;
        for (int probe = 0; probe < 4; ++probe) {
            if ((this.occupied & (1 << slot)) == 0) {
                insertion = slot;
                break;
            }
            if (this.chunkCoordinates[slot << 1].equals(chunkX) && this.chunkCoordinates[(slot << 1) + 1].equals(chunkZ)) {
                return this.cachedChunk = this.chunks[slot];
            }
            slot = (slot + 1) & 3;
        }

        int coordinate = insertion << 1;
        this.chunkCoordinates[coordinate] = chunkX;
        this.chunkCoordinates[coordinate + 1] = chunkZ;
        BlockGetter getter;
        if (this.collisionGetter instanceof ServerLevel serverLevel) {
            // This method is intentionally non-blocking.  In particular, never
            // call Level.getChunk(..., false) here: its old server implementation
            // can wait for generation while the tick thread is processing input.
            getter = serverLevel.getChunkSource().getChunkNow(chunkX, chunkZ);
        } else {
            getter = this.collisionGetter.getChunkForCollisions(chunkX, chunkZ);
        }
        this.chunks[insertion] = getter;
        this.occupied |= 1 << insertion;
        return this.cachedChunk = getter;
    }

    @Override
    public boolean hasNext() {
        if (this.computing)
            throw new IllegalStateException("Recursive iterator access");
        if (this.next != null)
            return true;
        if (this.done)
            return false;
        this.computing = true;
        this.done = true; // Fail closed if block shape computation throws.
        try {
            this.next = this.computeNext();
            this.done = this.next == null;
            return !this.done;
        } finally {
            this.computing = false;
        }
    }

    @Override
    public VoxelShape next() {
        if (!this.hasNext())
            throw new NoSuchElementException();
        VoxelShape shape = this.next;
        this.next = null;
        return shape;
    }

    private boolean overlapsQuery(VoxelShape shape) {
        return shape.intersects(this.queryMinX, this.queryMinY, this.queryMinZ, this.queryMaxX, this.queryMaxY, this.queryMaxZ);
    }

    private boolean overlapsBlock(double x, double y, double z) {
        return this.queryMinX < x + 1.0D && this.queryMaxX > x && this.queryMinY < y + 1.0D && this.queryMaxY > y && this.queryMinZ < z + 1.0D && this.queryMaxZ > z;
    }

    /** Materialize once while leased, then revisit in entity-before-block order for each axis. */
    public void collect(List<VoxelShape> entityShapes) {
        for (int i = 0; i < entityShapes.size(); ++i) this.addHit(entityShapes.get(i));
        while (this.hasNext()) this.addHit(this.next());
    }

    private void addHit(VoxelShape shape) {
        if (this.hitCount == this.hits.length)
            this.hits = Arrays.copyOf(this.hits, this.hitCount * 2);
        this.hits[this.hitCount++] = shape;
    }

    public double collide(Direction.Axis axis, double minX, double minY, double minZ, double maxX, double maxY, double maxZ, double delta) {
        for (int i = 0; i < this.hitCount; ++i) {
            if (Math.abs(delta) < 1.0E-7D)
                return 0.0D;
            delta = this.hits[i].collide(axis, minX, minY, minZ, maxX, maxY, maxZ, delta);
        }
        return delta;
    }

    public void resolveSweep() {
        while (this.hasNext()) this.addHit(this.next());
        this.resolveMovement(this.sweepX, this.sweepY, this.sweepZ, this.boxMinX, this.boxMinY, this.boxMinZ, this.boxMaxX, this.boxMaxY, this.boxMaxZ);
    }

    /** Resolves collected hits in vanilla's Y-first, largest-horizontal-axis-first order. */
    public void resolveMovement(double x, double y, double z, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (y != 0.0D) {
            y = this.collide(Direction.Axis.Y, minX, minY, minZ, maxX, maxY, maxZ, y);
            minY += y;
            maxY += y;
        }
        boolean zFirst = Math.abs(x) < Math.abs(z);
        if (zFirst && z != 0.0D) {
            z = safeCollisionDelta(z, this.collide(Direction.Axis.Z, minX, minY, minZ, maxX, maxY, maxZ, z));
            minZ += z;
            maxZ += z;
        }
        if (x != 0.0D) {
            x = safeCollisionDelta(x, this.collide(Direction.Axis.X, minX, minY, minZ, maxX, maxY, maxZ, x));
            minX += x;
            maxX += x;
        }
        if (!zFirst && z != 0.0D) {
            z = safeCollisionDelta(z, this.collide(Direction.Axis.Z, minX, minY, minZ, maxX, maxY, maxZ, z));
        }
        this.motionX = x;
        this.motionY = y;
        this.motionZ = z;
    }

    public double motionX() { return this.motionX; }
    public double motionY() { return this.motionY; }
    public double motionZ() { return this.motionZ; }

    /** Do not let tiny crossed-face round-off move past the requested point or reverse direction. */
    public static double safeCollisionDelta(double requested, double resolved) {
        return requested > 0.0D ? (resolved < 0.0D ? 0.0D : Math.min(requested, resolved))
                : (resolved > 0.0D ? 0.0D : Math.max(requested, resolved));
    }

    private VoxelShape translate(VoxelShape shape, double x, double y, double z) {
        return this.leased ? this.translations.move(shape, x, y, z) : shape.move(x, y, z);
    }

    @Nullable
    private VoxelShape computeNext() {
        if (this.invalidRange) {
            // A sweep that cannot be represented by Cursor3D is conservative:
            // report an overlap in the current local frame once.  Returning no
            // shape would make the movement resolver accept the entire unsafe
            // delta and teleport across the world.
            if (!this.invalidRangeReported) {
                this.invalidRangeReported = true;
                return this.translate(Shapes.block(), this.queryMinX, this.queryMinY, this.queryMinZ);
            }
            return null;
        }

        while (this.cursor.advance()) {
            // Subtraction modulo 2^64 is exact for these validated <=64 offsets,
            // including a carry across any limb. Full identities are cached above.
            int ix = (int) (this.cursor.nextXLimb(0) - this.minX.lowLimb());
            int iz = (int) (this.cursor.nextZLimb(0) - this.minZ.lowLimb());
            Int1088 x = this.blockXs[ix];
            int blockY = this.cursor.nextY();
            Int1088 z = this.blockZs[iz];
            int type = this.cursor.getNextType();
            // At a world edge the one-block safety margin is saturated onto
            // the last real block. It is not an outer padding face: ordinary
            // blocks there must still contribute collision shapes. Correct each
            // clipped axis independently, including at X/Z world corners.
            if (x.equals(Int1088.MIN) || x.equals(Int1088.MAX)) {
                --type;
            }
            if (z.equals(Int1088.MIN) || z.equals(Int1088.MAX)) {
                --type;
            }
            if (type == Cursor3D.TYPE_CORNER) {
                continue;
            }

            BlockGetter getter = this.getChunk(this.chunkXs[ix], this.chunkZs[iz]);
            if (getter == null) {
                // A non-blocking server lookup can observe a chunk while it is
                // still loading.  Treat it as solid for movement collision.  The
                // old behavior treated it as air, which made the player sink
                // through the edge of an unloaded chunk and then triggered the
                // anticheat teleport.  This is conservative and, importantly,
                // still never waits for chunk generation.
                if (this.onlySuffocatingBlocks) {
                    continue;
                }
                double localX = this.localMinX + ix;
                double localY = (double) blockY - (double) this.originY;
                double localZ = this.localMinZ + iz;
                if (this.overlapsBlock(localX, localY, localZ)) {
                    VoxelShape localShape = this.translate(Shapes.block(), localX, localY, localZ);
                    if (this.overlapsQuery(localShape)) return localShape;
                }
                continue;
            }

            this.pos.set(x, blockY, z);
            BlockState state = getter.getBlockState(this.pos);
            if (this.onlySuffocatingBlocks && !state.isSuffocating(getter, this.pos) || type == Cursor3D.TYPE_FACE && !state.hasLargeCollisionShape() || type == Cursor3D.TYPE_EDGE && !state.is(Blocks.MOVING_PISTON)) {
                continue;
            }

            VoxelShape shape = state.getCollisionShape(this.collisionGetter, this.pos, this.context);
            if (shape.isEmpty()) {
                continue;
            }
            // Exact origin subtraction was performed once when resetting the solve.
            double localX = this.localMinX + ix;
            double localY = (double) blockY - (double) this.originY;
            double localZ = this.localMinZ + iz;
            if (shape == Shapes.block()) {
                if (this.overlapsBlock(localX, localY, localZ)) {
                    return this.translate(shape, localX, localY, localZ);
                }
                continue;
            }
            VoxelShape localShape = this.translate(shape, localX, localY, localZ);
            if (!this.overlapsQuery(localShape)) {
                continue;
            }
            return localShape;
        }

        return null;
    }
}
