package net.minecraft.world.phys;

import net.minecraft.core.Int1088;
import net.minecraft.world.level.WorldBounds;

/** An X/Z exact world-space axis-aligned box. X and Z endpoints are stored as block coordinate plus a normalized local fraction; Y remains an ordinary double. This type deliberately does not replace {@link AABB}. */
public final class SectorAABB {
    private static final double EPSILON = 1.0E-7D;
    private static final ThreadLocal<BoundsCache> BOUNDS_CACHE = ThreadLocal.withInitial(BoundsCache::new);

    /** Bounded per-thread immutable reuse. No temporary keys or escaping mutable boxes. */
    private static final class BoundsCache {
        private static final int SET_MASK = 2047;
        private static final int WAYS = 4;
        private final SectorAABB[] values = new SectorAABB[(SET_MASK + 1) * WAYS];

        SectorAABB get(Int1088 x0, double fx0, double y0, Int1088 z0, double fz0, Int1088 x1, double fx1, double y1, Int1088 z1, double fz1) {
            int hash = boundsHash(x0, fx0, y0, z0, fz0, x1, fx1, y1, z1, fz1);
            hash ^= hash >>> 16;
            int slot = (hash & SET_MASK) * WAYS;
            for (int way = 0; way < WAYS; ++way) {
                SectorAABB value = this.values[slot + way];
                if (value != null && same(value.minBlockX, value.minSubX, x0, fx0) && same(value.maxBlockX, value.maxSubX, x1, fx1)
                        && same(value.minBlockZ, value.minSubZ, z0, fz0) && same(value.maxBlockZ, value.maxSubZ, z1, fz1)
                        && Double.compare(value.minY, y0) == 0 && Double.compare(value.maxY, y1) == 0) {
                    for (int i = way; i > 0; --i)
                        this.values[slot + i] = this.values[slot + i - 1];
                    this.values[slot] = value;
                    return value;
                }
            }
            SectorAABB result = new SectorAABB(x0, fx0, y0, z0, fz0, x1, fx1, y1, z1, fz1);
            for (int i = WAYS - 1; i > 0; --i)
                this.values[slot + i] = this.values[slot + i - 1];
            this.values[slot] = result;
            return result;
        }
    }

    // Keep the endpoint components in the box itself. A box must not require four
    // separately allocated coordinate carriers, including during normalization.
    private final Int1088 minBlockX;
    private final double minSubX;
    private final double minY;
    private final Int1088 minBlockZ;
    private final double minSubZ;
    private final Int1088 maxBlockX;
    private final double maxSubX;
    private final double maxY;
    private final Int1088 maxBlockZ;
    private final double maxSubZ;

    public SectorAABB(long minBlockX, double minSubX, double minY, long minBlockZ, double minSubZ, long maxBlockX, double maxSubX, double maxY, long maxBlockZ, double maxSubZ) {
        this(Int1088.fromLong(minBlockX), minSubX, minY, Int1088.fromLong(minBlockZ), minSubZ, Int1088.fromLong(maxBlockX), maxSubX, maxY, Int1088.fromLong(maxBlockZ), maxSubZ);
    }

    public SectorAABB(Int1088 minBlockX, double minSubX, double minY, Int1088 minBlockZ, double minSubZ, Int1088 maxBlockX, double maxSubX, double maxY, Int1088 maxBlockZ, double maxSubZ) {
        if (!Double.isFinite(minY) || !Double.isFinite(maxY))
            throw new IllegalArgumentException("Y endpoints must be finite");
        Int1088 x0 = normalizedBlock(minBlockX, minSubX);
        Int1088 x1 = normalizedBlock(maxBlockX, maxSubX);
        Int1088 z0 = normalizedBlock(minBlockZ, minSubZ);
        Int1088 z1 = normalizedBlock(maxBlockZ, maxSubZ);
        double fx0 = normalizedFraction(minBlockX, x0, minSubX);
        double fx1 = normalizedFraction(maxBlockX, x1, maxSubX);
        double fz0 = normalizedFraction(minBlockZ, z0, minSubZ);
        double fz1 = normalizedFraction(maxBlockZ, z1, maxSubZ);
        boolean xOrdered = compare(x0, fx0, x1, fx1) <= 0;
        boolean zOrdered = compare(z0, fz0, z1, fz1) <= 0;
        this.minBlockX = xOrdered ? x0 : x1;
        this.minSubX = xOrdered ? fx0 : fx1;
        this.maxBlockX = xOrdered ? x1 : x0;
        this.maxSubX = xOrdered ? fx1 : fx0;
        this.minBlockZ = zOrdered ? z0 : z1;
        this.minSubZ = zOrdered ? fz0 : fz1;
        this.maxBlockZ = zOrdered ? z1 : z0;
        this.maxSubZ = zOrdered ? fz1 : fz0;
        this.minY = Math.min(minY, maxY);
        this.maxY = Math.max(minY, maxY);
    }

    /** Reuses equal normalized bounds, including boxes constructed by unrelated query paths. */
    public static SectorAABB of(Int1088 minBlockX, double minSubX, double minY, Int1088 minBlockZ, double minSubZ, Int1088 maxBlockX, double maxSubX, double maxY, Int1088 maxBlockZ, double maxSubZ) {
        if (!Double.isFinite(minY) || !Double.isFinite(maxY))
            throw new IllegalArgumentException("Y endpoints must be finite");
        Int1088 x0 = normalizedBlock(minBlockX, minSubX);
        Int1088 x1 = normalizedBlock(maxBlockX, maxSubX);
        Int1088 z0 = normalizedBlock(minBlockZ, minSubZ);
        Int1088 z1 = normalizedBlock(maxBlockZ, maxSubZ);
        double fx0 = normalizedFraction(minBlockX, x0, minSubX);
        double fx1 = normalizedFraction(maxBlockX, x1, maxSubX);
        double fz0 = normalizedFraction(minBlockZ, z0, minSubZ);
        double fz1 = normalizedFraction(maxBlockZ, z1, maxSubZ);
        boolean xOrdered = compare(x0, fx0, x1, fx1) <= 0;
        boolean zOrdered = compare(z0, fz0, z1, fz1) <= 0;
        return BOUNDS_CACHE.get().get(xOrdered ? x0 : x1, xOrdered ? fx0 : fx1, Math.min(minY, maxY), zOrdered ? z0 : z1, zOrdered ? fz0 : fz1,
                xOrdered ? x1 : x0, xOrdered ? fx1 : fx0, Math.max(minY, maxY), zOrdered ? z1 : z0, zOrdered ? fz1 : fz0);
    }

    public static SectorAABB of(long minBlockX, double minSubX, double minY, long minBlockZ, double minSubZ, long maxBlockX, double maxSubX, double maxY, long maxBlockZ, double maxSubZ) {
        return of(Int1088.fromLong(minBlockX), minSubX, minY, Int1088.fromLong(minBlockZ), minSubZ, Int1088.fromLong(maxBlockX), maxSubX, maxY, Int1088.fromLong(maxBlockZ), maxSubZ);
    }

    private static Int1088 normalizedBlock(Int1088 block, double fraction) {
        if (fraction >= 0.0D && fraction < 1.0D)
            return block;
        if (!Double.isFinite(fraction))
            return block;
        double floor = Math.floor(fraction);
        return floor >= -0x1.0p63 && floor < 0x1.0p63
                ? block.addSaturated((long) floor)
                : block.addSaturated(Int1088.fromDoubleFloorSaturated(floor));
    }

    private static double normalizedFraction(Int1088 block, Int1088 result, double fraction) {
        if (fraction >= 0.0D && fraction < 1.0D)
            return fraction == 0.0D ? 0.0D : fraction;
        if (!Double.isFinite(fraction))
            return 0.0D;
        double floor = Math.floor(fraction);
        if (floor >= -0x1.0p63 && floor < 0x1.0p63)
            return SectorVec3.carriedFraction(block, result, (long) floor, fraction - floor);
        // Only exceptionally large offsets require full-width overflow thresholds.
        Int1088 carry = Int1088.fromDoubleFloorSaturated(floor);
        if (carry.signum() > 0 && result.equals(Int1088.MAX) && block.compareTo(Int1088.MAX.subtract(carry)) > 0)
            return Math.nextDown(1.0D);
        if (carry.signum() < 0 && result.equals(Int1088.MIN) && block.compareTo(Int1088.MIN.subtract(carry)) < 0)
            return 0.0D;
        double local = fraction - floor;
        return local == 0.0D ? 0.0D : local;
    }

    private static int compare(Int1088 a, double fa, Int1088 b, double fb) {
        int order = a.compareTo(b);
        return order != 0 ? order : Double.compare(fa, fb);
    }

    public static SectorAABB around(SectorVec3 position, double width, double height) {
        if (position == null)
            throw new NullPointerException("position");
        if (!Double.isFinite(width) || !Double.isFinite(height) || width < 0.0D || height < 0.0D)
            throw new IllegalArgumentException("Width and height must be finite and non-negative");
        double halfWidth = width * 0.5D;
        if (!position.isInsideWorld())
            position = SectorVec3.fromBlockAndFraction(position.blockX(), position.subX(), position.y(), position.blockZ(), position.subZ());
        return of(position.blockX(), position.subX() - halfWidth, position.y(), position.blockZ(), position.subZ() - halfWidth,
                position.blockX(), position.subX() + halfWidth, position.y() + height, position.blockZ(), position.subZ() + halfWidth);
    }

    public SectorAABB intersect(SectorAABB other) {
        boolean x0 = compare(this.minBlockX, this.minSubX, other.minBlockX, other.minSubX) >= 0;
        boolean x1 = compare(this.maxBlockX, this.maxSubX, other.maxBlockX, other.maxSubX) <= 0;
        boolean z0 = compare(this.minBlockZ, this.minSubZ, other.minBlockZ, other.minSubZ) >= 0;
        boolean z1 = compare(this.maxBlockZ, this.maxSubZ, other.maxBlockZ, other.maxSubZ) <= 0;
        return this.withBounds(x0 ? this.minBlockX : other.minBlockX, x0 ? this.minSubX : other.minSubX, Math.max(this.minY, other.minY), z0 ? this.minBlockZ : other.minBlockZ, z0 ? this.minSubZ : other.minSubZ,
                x1 ? this.maxBlockX : other.maxBlockX, x1 ? this.maxSubX : other.maxSubX, Math.min(this.maxY, other.maxY), z1 ? this.maxBlockZ : other.maxBlockZ, z1 ? this.maxSubZ : other.maxSubZ);
    }

    public SectorAABB minmax(SectorAABB other) {
        boolean x0 = compare(this.minBlockX, this.minSubX, other.minBlockX, other.minSubX) <= 0;
        boolean x1 = compare(this.maxBlockX, this.maxSubX, other.maxBlockX, other.maxSubX) >= 0;
        boolean z0 = compare(this.minBlockZ, this.minSubZ, other.minBlockZ, other.minSubZ) <= 0;
        boolean z1 = compare(this.maxBlockZ, this.maxSubZ, other.maxBlockZ, other.maxSubZ) >= 0;
        return this.withBounds(x0 ? this.minBlockX : other.minBlockX, x0 ? this.minSubX : other.minSubX, Math.min(this.minY, other.minY), z0 ? this.minBlockZ : other.minBlockZ, z0 ? this.minSubZ : other.minSubZ,
                x1 ? this.maxBlockX : other.maxBlockX, x1 ? this.maxSubX : other.maxSubX, Math.max(this.maxY, other.maxY), z1 ? this.maxBlockZ : other.maxBlockZ, z1 ? this.maxSubZ : other.maxSubZ);
    }

    public boolean intersects(SectorAABB other) {
        return compare(this.minBlockX, this.minSubX, other.maxBlockX, other.maxSubX) < 0 && compare(this.maxBlockX, this.maxSubX, other.minBlockX, other.minSubX) > 0
                && this.minY<other.maxY&& this.maxY> other.minY
                && compare(this.minBlockZ, this.minSubZ, other.maxBlockZ, other.maxSubZ) < 0 && compare(this.maxBlockZ, this.maxSubZ, other.minBlockZ, other.minSubZ) > 0;
    }

    /** Includes the lower endpoint and excludes the upper endpoint, like AABB. */
    public boolean contains(SectorVec3 position) {
        return compare(this.minBlockX, this.minSubX, position.blockX(), position.subX()) <= 0 && compare(this.maxBlockX, this.maxSubX, position.blockX(), position.subX()) > 0
                && this.minY <= position.y() && this.maxY > position.y()
                && compare(this.minBlockZ, this.minSubZ, position.blockZ(), position.subZ()) <= 0 && compare(this.maxBlockZ, this.maxSubZ, position.blockZ(), position.subZ()) > 0;
    }

    public double getXsize() {
        return WorldBounds.signedDifference(this.maxBlockX, this.minBlockX) + (this.maxSubX - this.minSubX);
    }

    public double getYsize() {
        return this.maxY - this.minY;
    }

    public double getZsize() {
        return WorldBounds.signedDifference(this.maxBlockZ, this.minBlockZ) + (this.maxSubZ - this.minSubZ);
    }

    public double getSize() {
        return (this.getXsize() + this.getYsize() + this.getZsize()) / 3.0D;
    }

    public SectorVec3 getCenter() {
        double dx = WorldBounds.signedDifferenceExact(this.maxBlockX, this.minBlockX);
        double dz = WorldBounds.signedDifferenceExact(this.maxBlockZ, this.minBlockZ);
        // Ordinary entity/query boxes need no full-width bitwise intermediates.
        // Keep the fractional arithmetic identical to the full-domain average.
        Int1088 x = Double.isNaN(dx) ? midpointBlock(this.minBlockX, this.maxBlockX) : this.minBlockX.addSaturated(((long) dx) >> 1);
        Int1088 z = Double.isNaN(dz) ? midpointBlock(this.minBlockZ, this.maxBlockZ) : this.minBlockZ.addSaturated(((long) dz) >> 1);
        double fx = ((this.minBlockX.limb(0) ^ this.maxBlockX.limb(0)) & 1L) * 0.5D + this.minSubX * 0.5D + this.maxSubX * 0.5D;
        double fz = ((this.minBlockZ.limb(0) ^ this.maxBlockZ.limb(0)) & 1L) * 0.5D + this.minSubZ * 0.5D + this.maxSubZ * 0.5D;
        return SectorVec3.fromBlockAndFraction(x, fx, this.minY * 0.5D + this.maxY * 0.5D, z, fz);
    }

    private static Int1088 midpointBlock(Int1088 a, Int1088 b) {
        return a.and(b).addSaturated(a.xor(b).shiftRight(1));
    }

    public Int1088 minBlockX() {
        return this.minBlockX;
    }
    public double minSubX() {
        return this.minSubX;
    }
    public double minY() {
        return this.minY;
    }
    public Int1088 minBlockZ() {
        return this.minBlockZ;
    }
    public double minSubZ() {
        return this.minSubZ;
    }
    public Int1088 maxBlockX() {
        return this.maxBlockX;
    }
    public double maxSubX() {
        return this.maxSubX;
    }
    public double maxY() {
        return this.maxY;
    }
    public Int1088 maxBlockZ() {
        return this.maxBlockZ;
    }
    public double maxSubZ() {
        return this.maxSubZ;
    }

    /** Block range with the same one-block safety margin used by BlockCollisions. */
    public Int1088 minBlockXForCollision() {
        return minBlockForCollision(this.minBlockX, this.minSubX);
    }

    public Int1088 maxBlockXForCollision() {
        return maxBlockForCollision(this.maxBlockX, this.maxSubX);
    }

    public int minBlockYForCollision() {
        return minBlockYForCollision(this.minY);
    }
    public int maxBlockYForCollision() {
        return maxBlockYForCollision(this.maxY);
    }

    public Int1088 minBlockZForCollision() {
        return minBlockForCollision(this.minBlockZ, this.minSubZ);
    }

    public Int1088 maxBlockZForCollision() {
        return maxBlockForCollision(this.maxBlockZ, this.maxSubZ);
    }

    public static Int1088 minBlockForCollision(Int1088 block, double fraction) {
        return block.addSaturated(fraction == 0.0D ? -2L : -1L);
    }

    public static Int1088 maxBlockForCollision(Int1088 block, double fraction) {
        return block.addSaturated(fraction >= 1.0D - EPSILON ? 2L : 1L);
    }

    public static int minBlockYForCollision(double y) {
        return WorldBounds.addSaturated(floorMinusEpsilon(y), -1);
    }

    public static int maxBlockYForCollision(double y) {
        return WorldBounds.addSaturated(floorPlusEpsilon(y), 1);
    }

    /** Exact equivalent of floor(minX), used by fluid and inside-block scans. */
    public Int1088 minBlockXForRange() {
        return this.minBlockX;
    }
    /** Exact exclusive equivalent of ceil(maxX), used by fluid and inside-block scans. */
    public Int1088 maxBlockXExclusive() {
        return this.maxSubX == 0.0D ? this.maxBlockX : this.maxBlockX.addSaturated(1L);
    }
    /** Inclusive upper bound for scans; unlike an exclusive bound it is defined at the world edge. */
    public Int1088 maxBlockXForRangeInclusive() {
        return this.maxSubX != 0.0D ? this.maxBlockX : this.maxBlockX.addSaturated(-1L);
    }
    public Int1088 minBlockZForRange() {
        return this.minBlockZ;
    }
    public Int1088 maxBlockZExclusive() {
        return this.maxSubZ == 0.0D ? this.maxBlockZ : this.maxBlockZ.addSaturated(1L);
    }
    public Int1088 maxBlockZForRangeInclusive() {
        return this.maxSubZ != 0.0D ? this.maxBlockZ : this.maxBlockZ.addSaturated(-1L);
    }
    public int minBlockYForRange() {
        return floorToInt(this.minY);
    }
    public int maxBlockYExclusive() {
        return ceilToInt(this.maxY);
    }

    /** Range of {@code inflate(-inset, -inset, -inset)} without constructing a box or endpoints. Insets are local (at most one block); inverted endpoints of very small boxes are reordered just as they are by {@link #inflate}. */
    public Int1088 minBlockXForRange(double inset) {
        return insetRangeEndpoint(this.minBlockX, this.minSubX, this.maxBlockX, this.maxSubX, inset, false);
    }
    public Int1088 maxBlockXForRangeInclusive(double inset) {
        return insetRangeEndpoint(this.minBlockX, this.minSubX, this.maxBlockX, this.maxSubX, inset, true);
    }
    public Int1088 minBlockZForRange(double inset) {
        return insetRangeEndpoint(this.minBlockZ, this.minSubZ, this.maxBlockZ, this.maxSubZ, inset, false);
    }
    public Int1088 maxBlockZForRangeInclusive(double inset) {
        return insetRangeEndpoint(this.minBlockZ, this.minSubZ, this.maxBlockZ, this.maxSubZ, inset, true);
    }

    public int minBlockYForRange(double inset) {
        checkLocalInset(inset);
        return floorToInt(Math.min(this.minY + inset, this.maxY - inset));
    }

    public int maxBlockYExclusive(double inset) {
        checkLocalInset(inset);
        return ceilToInt(Math.max(this.minY + inset, this.maxY - inset));
    }

    private static void checkLocalInset(double inset) {
        if (!(inset >= 0.0D && inset <= 1.0D))
            throw new IllegalArgumentException("Inset must be finite and between zero and one");
    }

    private static Int1088 insetRangeEndpoint(Int1088 min, double minFraction, Int1088 max, double maxFraction, double inset, boolean upper) {
        checkLocalInset(inset);
        double low = minFraction + inset, high = maxFraction - inset;
        long lowCarry = (long) Math.floor(low), highCarry = (long) Math.floor(high);
        Int1088 lowBlock = min.addSaturated(lowCarry);
        Int1088 highBlock = max.addSaturated(highCarry);
        double lowFraction = SectorVec3.carriedFraction(min, lowBlock, lowCarry, low - lowCarry);
        double highFraction = SectorVec3.carriedFraction(max, highBlock, highCarry, high - highCarry);
        int order = compare(lowBlock, lowFraction, highBlock, highFraction);
        boolean useLow = upper ? order > 0 : order <= 0;
        Int1088 block = useLow ? lowBlock : highBlock;
        double fraction = useLow ? lowFraction : highFraction;
        return upper && fraction == 0.0D ? block.addSaturated(-1L) : block;
    }

    private static int floorToInt(double value) {
        if (value < Integer.MIN_VALUE || value >= (double) Integer.MAX_VALUE + 1.0D)
            throw new ArithmeticException("Y range overflow: " + value);
        return (int) Math.floor(value);
    }

    private static int ceilToInt(double value) {
        if (value < (double) Integer.MIN_VALUE || value > (double) Integer.MAX_VALUE)
            throw new ArithmeticException("Y range overflow: " + value);
        return (int) Math.ceil(value);
    }

    public SectorAABB move(double dx, double dy, double dz) {
        requireFiniteHorizontal(dx, dz);
        return this.withBounds(this.minBlockX, shifted(this.minSubX, dx), this.minY + dy, this.minBlockZ, shifted(this.minSubZ, dz),
                this.maxBlockX, shifted(this.maxSubX, dx), this.maxY + dy, this.maxBlockZ, shifted(this.maxSubZ, dz));
    }

    public SectorAABB contract(double dx, double dy, double dz) {
        // As with AABB, NaN contraction/expansion components are ignored.
        if (Double.isInfinite(dx) || Double.isInfinite(dz))
            throw new IllegalArgumentException("Endpoint delta must be finite");
        return this.withBounds(this.minBlockX, dx < 0.0D ? shifted(this.minSubX, -dx) : this.minSubX, dy < 0.0D ? this.minY - dy : this.minY,
                this.minBlockZ, dz < 0.0D ? shifted(this.minSubZ, -dz) : this.minSubZ,
                this.maxBlockX, dx > 0.0D ? shifted(this.maxSubX, -dx) : this.maxSubX, dy > 0.0D ? this.maxY - dy : this.maxY,
                this.maxBlockZ, dz > 0.0D ? shifted(this.maxSubZ, -dz) : this.maxSubZ);
    }

    public SectorAABB expandTowards(double dx, double dy, double dz) {
        if (Double.isInfinite(dx) || Double.isInfinite(dz))
            throw new IllegalArgumentException("Endpoint delta must be finite");
        return this.withBounds(this.minBlockX, dx < 0.0D ? shifted(this.minSubX, dx) : this.minSubX, dy < 0.0D ? this.minY + dy : this.minY,
                this.minBlockZ, dz < 0.0D ? shifted(this.minSubZ, dz) : this.minSubZ,
                this.maxBlockX, dx > 0.0D ? shifted(this.maxSubX, dx) : this.maxSubX, dy > 0.0D ? this.maxY + dy : this.maxY,
                this.maxBlockZ, dz > 0.0D ? shifted(this.maxSubZ, dz) : this.maxSubZ);
    }

    public SectorAABB inflate(double x, double y, double z) {
        requireFiniteHorizontal(x, z);
        return this.withBounds(this.minBlockX, shifted(this.minSubX, -x), this.minY - y, this.minBlockZ, shifted(this.minSubZ, -z),
                this.maxBlockX, shifted(this.maxSubX, x), this.maxY + y, this.maxBlockZ, shifted(this.maxSubZ, z));
    }

    private static void requireFiniteHorizontal(double x, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(z))
            throw new IllegalArgumentException("Endpoint delta must be finite");
    }

    private static double shifted(double fraction, double delta) {
        // Endpoint.add(0) preserved the original fraction, including its bits.
        return delta == 0.0D ? fraction : fraction + delta;
    }

    private SectorAABB withBounds(Int1088 x0, double fx0, double y0, Int1088 z0, double fz0, Int1088 x1, double fx1, double y1, Int1088 z1, double fz1) {
        // Reuse immutable boxes for idle/no-op queries, without a temporary key,
        // result, or thread-local mutable scratch object.
        if (same(this.minBlockX, this.minSubX, x0, fx0) && same(this.maxBlockX, this.maxSubX, x1, fx1)
                && same(this.minBlockZ, this.minSubZ, z0, fz0) && same(this.maxBlockZ, this.maxSubZ, z1, fz1)
                && Double.doubleToLongBits(this.minY) == Double.doubleToLongBits(y0) && Double.doubleToLongBits(this.maxY) == Double.doubleToLongBits(y1))
            return this;
        return of(x0, fx0, y0, z0, fz0, x1, fx1, y1, z1, fz1);
    }

    private static boolean same(Int1088 a, double fa, Int1088 b, double fb) {
        return Double.compare(fa, fb) == 0 && a.equals(b);
    }

    /** Converts this exact box into the small local coordinate frame for one physics operation. */
    public AABB toLocalAABB(SectorPhysicsOrigin origin) {
        if (origin == null)
            throw new NullPointerException("origin");
        this.requireSafeLocalSpan();
        Int1088 x = origin.originBlockX(), z = origin.originBlockZ();
        return new AABB(relativeTo(this.minBlockX, this.minSubX, x, 0.0D), this.minY - origin.originBlockY(), relativeTo(this.minBlockZ, this.minSubZ, z, 0.0D),
                relativeTo(this.maxBlockX, this.maxSubX, x, 0.0D), this.maxY - origin.originBlockY(), relativeTo(this.maxBlockZ, this.maxSubZ, z, 0.0D));
    }

    /** Converts this exact box into coordinates relative to an exact entity or camera position, preserving sub-block extent beyond the precision range of an absolute double. */
    public AABB toLocalAABB(SectorVec3 origin) {
        if (origin == null)
            throw new NullPointerException("origin");
        this.requireSafeLocalSpan();
        return new AABB(relativeTo(this.minBlockX, this.minSubX, origin.blockX(), origin.subX()), this.minY - origin.y(), relativeTo(this.minBlockZ, this.minSubZ, origin.blockZ(), origin.subZ()),
                relativeTo(this.maxBlockX, this.maxSubX, origin.blockX(), origin.subX()), this.maxY - origin.y(), relativeTo(this.maxBlockZ, this.maxSubZ, origin.blockZ(), origin.subZ()));
    }

    private static double relativeTo(Int1088 block, double fraction, Int1088 originBlock, double originFraction) {
        double difference = WorldBounds.signedDifferenceExact(block, originBlock);
        if (Double.isNaN(difference))
            throw new IllegalArgumentException("Box endpoint exceeds safe local physics span");
        return difference + (fraction - originFraction);
    }

    private void requireSafeLocalSpan() {
        if (WorldBounds.localSpanExceeds(this.minBlockX, this.maxBlockX) || WorldBounds.localSpanExceeds(this.minBlockZ, this.maxBlockZ))
            throw new IllegalArgumentException("Box exceeds safe local physics span");
    }

    /** Immutable structural keys for pathfinding's per-search collision cache. */
    @Override
    public boolean equals(Object object) {
        if (this == object)
            return true;
        if (!(object instanceof SectorAABB))
            return false;
        SectorAABB other = (SectorAABB) object;
        return same(this.minBlockX, this.minSubX, other.minBlockX, other.minSubX) && Double.compare(this.minY, other.minY) == 0
                && same(this.minBlockZ, this.minSubZ, other.minBlockZ, other.minSubZ) && same(this.maxBlockX, this.maxSubX, other.maxBlockX, other.maxSubX)
                && Double.compare(this.maxY, other.maxY) == 0 && same(this.maxBlockZ, this.maxSubZ, other.maxBlockZ, other.maxSubZ);
    }

    @Override
    public int hashCode() {
        return boundsHash(this.minBlockX, this.minSubX, this.minY, this.minBlockZ, this.minSubZ, this.maxBlockX, this.maxSubX, this.maxY, this.maxBlockZ, this.maxSubZ);
    }

    private static int boundsHash(Int1088 x0, double fx0, double y0, Int1088 z0, double fz0, Int1088 x1, double fx1, double y1, Int1088 z1, double fz1) {
        // Preserve the old endpoint-based hash without creating endpoint objects.
        int result = 31 * x0.hashCode() + Double.hashCode(fx0);
        result = 31 * result + Double.hashCode(y0);
        result = 31 * result + (31 * z0.hashCode() + Double.hashCode(fz0));
        result = 31 * result + (31 * x1.hashCode() + Double.hashCode(fx1));
        result = 31 * result + Double.hashCode(y1);
        return 31 * result + (31 * z1.hashCode() + Double.hashCode(fz1));
    }

    private static int floorMinusEpsilon(double value) {
        double adjusted = value - EPSILON;
        if (adjusted < Integer.MIN_VALUE || adjusted > Integer.MAX_VALUE)
            throw new ArithmeticException("Y collision range overflow: " + value);
        return (int) Math.floor(adjusted);
    }

    private static int floorPlusEpsilon(double value) {
        double adjusted = value + EPSILON;
        if (adjusted < Integer.MIN_VALUE || adjusted > Integer.MAX_VALUE)
            throw new ArithmeticException("Y collision range overflow: " + value);
        return (int) Math.floor(adjusted);
    }
}
