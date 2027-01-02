package net.minecraft.world.phys;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.world.level.WorldBounds;

/**
 * An exact X/Z position split into a block coordinate and a local fraction.
 *
 * <p>{@link Vec3} remains the ordinary (and deliberately inexact at very large coordinates) vector type. This type must be used whenever a player's exact world X/Z coordinates participate in physics. {@link #toExactVec3()} retains the
 * split position when crossing a Vec3 API boundary.
 */
public final class SectorVec3 {
    public static final Codec<SectorVec3> CODEC =
            RecordCodecBuilder.create(instance -> instance.group(Int1088.CODEC.fieldOf("block_x").forGetter(SectorVec3::blockX), Codec.DOUBLE.fieldOf("sub_x").forGetter(SectorVec3::subX), Codec.DOUBLE.fieldOf("y").forGetter(SectorVec3::y), Int1088.CODEC.fieldOf("block_z").forGetter(SectorVec3::blockZ), Codec.DOUBLE.fieldOf("sub_z").forGetter(SectorVec3::subZ)).apply(instance, SectorVec3::fromBlockAndFraction));
    private static final double TWO_TO_THE_63 = 0x1.0p63;
    private static final ThreadLocal<PositionCache> POSITION_CACHE = ThreadLocal.withInitial(PositionCache::new);

    /** Bounded immutable reuse, never a mutable scratch vector that can escape to callers. */
    private static final class PositionCache {
        private static final int SET_MASK = 2047;
        private final SectorVec3[] values = new SectorVec3[(SET_MASK + 1) * 2];

        SectorVec3 get(Int1088 x, double subX, double y, Int1088 z, double subZ) {
            int hash = x.hashCode();
            hash = 31 * hash + Double.hashCode(subX);
            hash = 31 * hash + Double.hashCode(y);
            hash = 31 * hash + z.hashCode();
            hash = 31 * hash + Double.hashCode(subZ);
            hash ^= hash >>> 16;
            int slot = (hash & SET_MASK) * 2;
            SectorVec3 first = this.values[slot];
            if (matches(first, x, subX, y, z, subZ))
                return first;
            SectorVec3 second = this.values[slot + 1];
            if (matches(second, x, subX, y, z, subZ)) {
                this.values[slot] = second;
                this.values[slot + 1] = first;
                return second;
            }
            SectorVec3 result = new SectorVec3(x, subX, y, z, subZ);
            this.values[slot + 1] = first;
            this.values[slot] = result;
            return result;
        }

        private static boolean matches(SectorVec3 value, Int1088 x, double subX, double y, Int1088 z, double subZ) {
            return value != null && value.subX == subX && value.subZ == subZ
                    && Double.doubleToLongBits(value.y) == Double.doubleToLongBits(y)
                    && value.blockX.equals(x) && value.blockZ.equals(z);
        }
    }

    private final Int1088 blockX;
    private final double subX;
    private final double y;
    private final Int1088 blockZ;
    private final double subZ;
    private BlockPos cachedBlockPosition;
    private SectorPhysicsOrigin cachedPhysicsOrigin;

    private SectorVec3(Int1088 blockX, double subX, double y, Int1088 blockZ, double subZ) {
        this.blockX = blockX;
        this.subX = subX;
        this.y = y;
        this.blockZ = blockZ;
        this.subZ = subZ;
    }

    public static SectorVec3 fromBlockAndFraction(long blockX, double subX, double y, long blockZ, double subZ) {
        return fromBlockAndFraction(Int1088.fromLong(blockX), subX, y, Int1088.fromLong(blockZ), subZ);
    }

    public static SectorVec3 fromBlockAndFraction(Int1088 blockX, double subX, double y, Int1088 blockZ, double subZ) {
        if (subX >= 0.0D && subX < 1.0D && subZ >= 0.0D && subZ < 1.0D) {
            return POSITION_CACHE.get().get(blockX, subX == 0.0D ? 0.0D : subX, Double.isFinite(y) ? y : 0.0D, blockZ, subZ == 0.0D ? 0.0D : subZ);
        }
        // Local carries need no Axis carriers, even when this factory cannot
        // be inlined by the caller (for example, entity position updates).
        subX = finiteFractionOrZero(subX);
        subZ = finiteFractionOrZero(subZ);
        double floorX = Math.floor(subX), floorZ = Math.floor(subZ);
        if (floorX >= -TWO_TO_THE_63 && floorX < TWO_TO_THE_63 && floorZ >= -TWO_TO_THE_63 && floorZ < TWO_TO_THE_63) {
            long carryX = (long) floorX, carryZ = (long) floorZ;
            Int1088 x = blockX.addSaturated(carryX), z = blockZ.addSaturated(carryZ);
            return POSITION_CACHE.get().get(x, carriedFraction(blockX, x, carryX, subX - floorX), Double.isFinite(y) ? y : 0.0D, z, carriedFraction(blockZ, z, carryZ, subZ - floorZ));
        }
        Int1088 x = normalizedBlock(blockX, floorX);
        Int1088 z = normalizedBlock(blockZ, floorZ);
        return POSITION_CACHE.get().get(x, normalizedFraction(blockX, x, subX, floorX), Double.isFinite(y) ? y : 0.0D,
                z, normalizedFraction(blockZ, z, subZ, floorZ));
    }

    private static Int1088 normalizedBlock(Int1088 block, double floor) {
        return floor >= -TWO_TO_THE_63 && floor < TWO_TO_THE_63
                ? block.addSaturated((long) floor)
                : block.addSaturated(Int1088.fromDoubleFloorSaturated(floor));
    }

    private static double normalizedFraction(Int1088 block, Int1088 result, double fraction, double floor) {
        if (floor >= -TWO_TO_THE_63 && floor < TWO_TO_THE_63)
            return carriedFraction(block, result, (long) floor, fraction - floor);
        Int1088 carry = Int1088.fromDoubleFloorSaturated(floor);
        if (carry.signum() > 0 && result.equals(Int1088.MAX) && block.compareTo(Int1088.MAX.subtract(carry)) > 0)
            return Math.nextDown(1.0D);
        if (carry.signum() < 0 && result.equals(Int1088.MIN) && block.compareTo(Int1088.MIN.subtract(carry)) < 0)
            return 0.0D;
        return clampFraction(fraction - floor);
    }

    /** Caller-owned scratch for a split point. Copy to an immutable position before retaining it. */
    public static final class Offset {
        private Int1088 blockX, blockZ;
        private double subX, y, subZ;

        public void set(SectorVec3 origin, double dx, double dy, double dz) {
            this.setMoved(origin.blockX, origin.subX, origin.y, origin.blockZ, origin.subZ, dx, dy, dz);
        }

        /** Scratch equivalent of offsetCamera, including displacement outside the world. */
        public void setCamera(SectorVec3 origin, double dx, double dy, double dz) {
            this.set(origin, dx, dy, dz);
            this.subX += dx - this.relativeX(origin);
            this.subZ += dz - this.relativeZ(origin);
        }

        public boolean isInsideWorld() {
            return this.subX >= 0.0D && this.subX < 1.0D && this.subZ >= 0.0D && this.subZ < 1.0D;
        }

        public BlockPos.MutableBlockPos writeBlockPosition(BlockPos.MutableBlockPos target) {
            return target.set(this.blockX, checkedBlockY(this.y), this.blockZ);
        }

        public void move(double dx, double dy, double dz) {
            this.setMoved(this.blockX, this.subX, this.y, this.blockZ, this.subZ, dx, dy, dz);
        }

        private void setMoved(Int1088 blockX, double subX, double y, Int1088 blockZ, double subZ, double dx, double dy, double dz) {
            requireFinite(dy, "dy");
            requireFinite(y + dy, "normalized y movement");
            this.set(blockX, subX + (Double.isNaN(dx) ? 0.0D : dx), y + dy, blockZ, subZ + (Double.isNaN(dz) ? 0.0D : dz));
        }

        /** The horizontal fractions may carry across block boundaries. */
        public void set(Int1088 blockX, double x, double y, Int1088 blockZ, double z) {
            if (Double.isInfinite(x)) {
                blockX = x > 0.0D ? Int1088.MAX : Int1088.MIN;
                x = x > 0.0D ? Math.nextDown(1.0D) : 0.0D;
            }
            if (Double.isInfinite(z)) {
                blockZ = z > 0.0D ? Int1088.MAX : Int1088.MIN;
                z = z > 0.0D ? Math.nextDown(1.0D) : 0.0D;
            }
            double floorX = Math.floor(x), floorZ = Math.floor(z);
            this.blockX = normalizedBlock(blockX, floorX);
            this.subX = normalizedFraction(blockX, this.blockX, x, floorX);
            this.y = y;
            this.blockZ = normalizedBlock(blockZ, floorZ);
            this.subZ = normalizedFraction(blockZ, this.blockZ, z, floorZ);
        }

        public Int1088 blockX() { return this.blockX; }
        public Int1088 blockZ() { return this.blockZ; }
        public double subX() { return this.subX; }
        public double y() { return this.y; }
        public double subZ() { return this.subZ; }

        public double relativeX(SectorVec3 origin) {
            return signedDifference(this.blockX, origin.blockX) + (this.subX - origin.subX);
        }

        public double relativeZ(SectorVec3 origin) {
            return signedDifference(this.blockZ, origin.blockZ) + (this.subZ - origin.subZ);
        }

        public double deltaXTo(Offset target) {
            return signedDifference(target.blockX, this.blockX) + (target.subX - this.subX);
        }

        public double deltaZTo(Offset target) {
            return signedDifference(target.blockZ, this.blockZ) + (target.subZ - this.subZ);
        }

        public double lerpRelativeX(Offset target, double amount, SectorVec3 origin) {
            return this.relativeX(origin) + this.deltaXTo(target) * amount;
        }

        public double lerpRelativeZ(Offset target, double amount, SectorVec3 origin) {
            return this.relativeZ(origin) + this.deltaZTo(target) * amount;
        }
    }

    private record Axis(Int1088 block, double fraction) {}

    private static Axis normalize(Int1088 block, double fraction) {
        // Most physics coordinates are already normalized, or cross a single
        // block boundary. Avoid constructing full-width saturation thresholds
        // for these common cases.
        if (fraction >= 0.0D && fraction < 1.0D)
            return new Axis(block, fraction == 0.0D ? 0.0D : fraction);
        if (fraction >= 1.0D && fraction < 2.0D) {
            if (block.equals(Int1088.MAX))
                return new Axis(Int1088.MAX, Math.nextDown(1.0D));
            return new Axis(block.addSaturated(Int1088.ONE), clampFraction(fraction - 1.0D));
        }
        if (fraction >= -1.0D && fraction < 0.0D) {
            if (block.equals(Int1088.MIN))
                return new Axis(Int1088.MIN, 0.0D);
            return new Axis(block.addSaturated(Int1088.fromLong(-1L)), clampFraction(fraction + 1.0D));
        }
        double floor = Math.floor(fraction);
        if (floor >= -TWO_TO_THE_63 && floor < TWO_TO_THE_63) {
            long carry = (long) floor;
            Int1088 result = block.addSaturated(carry);
            return new Axis(result, carriedFraction(block, result, carry, fraction - floor));
        }
        Int1088 carry = Int1088.fromDoubleFloorSaturated(floor);
        if (carry.signum() > 0 && block.compareTo(Int1088.MAX.subtract(carry)) > 0)
            return new Axis(Int1088.MAX, Math.nextDown(1.0D));
        if (carry.signum() < 0 && block.compareTo(Int1088.MIN.subtract(carry)) < 0)
            return new Axis(Int1088.MIN, 0.0D);
        return new Axis(block.addSaturated(carry), clampFraction(fraction - floor));
    }

    static double carriedFraction(Int1088 block, Int1088 result, long carry, double fraction) {
        // Only a saturated endpoint needs an overflow check. Ordinary local
        // movement never constructs MAX - carry / MIN - carry thresholds.
        if (carry > 0 && result == Int1088.MAX && WorldBounds.signedDifferenceAsLong(result, block) < carry)
            return Math.nextDown(1.0D);
        if (carry < 0 && result == Int1088.MIN && (carry == Long.MIN_VALUE ? block.lowLimb() >= 0L : WorldBounds.signedDifferenceAsLong(block, result) < -carry))
            return 0.0D;
        return clampFraction(fraction);
    }

    private static double finiteFractionOrZero(double fraction) {
        return Double.isNaN(fraction) || Double.isInfinite(fraction) ? 0.0D : fraction;
    }

    /** Keeps round-off at a voxel boundary from escaping the split-coordinate invariant. */
    private static double clampFraction(double fraction) {
        if (!(fraction >= 0.0D))
            return 0.0D;
        if (fraction >= 1.0D)
            return Math.nextDown(1.0D);
        return fraction == 0.0D ? 0.0D : fraction;
    }

    /** Creates an exact split position from decimal text without passing through a double. */
    public static SectorVec3 fromDecimal(String x, double y, String z) {
        if (!Double.isFinite(y))
            throw new IllegalArgumentException("y must be finite: " + y);
        DecimalCoordinate decimalX = DecimalCoordinate.parse(x);
        DecimalCoordinate decimalZ = DecimalCoordinate.parse(z);
        return fromBlockAndFraction(decimalX.block, decimalX.fraction, y, decimalZ.block, decimalZ.fraction);
    }

    /** Creates an exact split position from decimal text for one horizontal coordinate. */
    public static SectorVec3 fromDecimal(String x, String z) {
        return fromDecimal(x, 0.0D, z);
    }

    private static final class DecimalCoordinate {
        private final Int1088 block;
        private final double fraction;

        private DecimalCoordinate(Int1088 block, double fraction) {
            this.block = block;
            this.fraction = fraction;
        }

        private static DecimalCoordinate parse(String text) {
            try {
                boolean negative = text.startsWith("-");
                int start = text.startsWith("-") || text.startsWith("+") ? 1 : 0;
                int point = text.indexOf('.', start);
                String integer = point < 0 ? text.substring(start) : text.substring(start, point);
                String digits = point < 0 ? "" : text.substring(point + 1);
                if (integer.isEmpty() && digits.isEmpty())
                    throw new NumberFormatException(text);
                for (int i = 0; i < integer.length(); i++)
                    if (integer.charAt(i) < '0' || integer.charAt(i) > '9')
                        throw new NumberFormatException(text);
                for (int i = 0; i < digits.length(); i++)
                    if (digits.charAt(i) < '0' || digits.charAt(i) > '9')
                        throw new NumberFormatException(text);
                Int1088 block = Int1088.parseDecimal((negative ? "-" : "") + (integer.isEmpty() ? "0" : integer));
                double fraction = digits.isEmpty() ? 0.0D : Double.parseDouble("0." + digits);
                if (negative && fraction != 0.0D) {
                    if (block.equals(Int1088.MIN))
                        throw new ArithmeticException("coordinate below minimum");
                    block = block.subtractSaturated(Int1088.ONE);
                    fraction = 1.0D - fraction;
                } else if (fraction >= 1.0D) {
                    block = block.addSaturated(Int1088.ONE);
                    fraction = 0.0D;
                }
                return new DecimalCoordinate(block, fraction);
            } catch (NumberFormatException | ArithmeticException exception) {
                throw new IllegalArgumentException("coordinate is not representable: " + text, exception);
            }
        }
    }

    /** Creates an exact split position from an ordinary double position. This is necessarily limited by the input doubles. */
    public static SectorVec3 fromApproximate(Vec3 position) {
        if (position instanceof ExactVec3) {
            return ExactVec3.position(position);
        }
        return fromApproximate(position.x, position.y, position.z);
    }

    public static SectorVec3 fromApproximate(double x, double y, double z) {
        requireFinite(x, "x");
        requireFinite(y, "y");
        requireFinite(z, "z");
        return fromBlockAndFraction(Int1088.fromDoubleFloorSaturated(x), approximateFraction(x), y, Int1088.fromDoubleFloorSaturated(z), approximateFraction(z));
    }

    /**
     * Splits a legacy absolute double at the nearest representable world edge. Legacy particle and sound code still supplies these doubles, so rejecting a finite coordinate here can crash the render thread before it can use the exact
     * sector-relative path.
     */
    private static double approximateFraction(double coordinate) {
        double clamped = WorldBounds.clampAbsoluteDouble(coordinate);
        return clamped - Math.floor(clamped);
    }

    public Int1088 blockX() {
        return this.blockX;
    }

    public Int1088 blockZ() {
        return this.blockZ;
    }

    /** The integral block component of the ordinary Y coordinate. */
    public long sectorY() {
        double blockY = Math.floor(this.y);
        if (blockY < -TWO_TO_THE_63 || blockY >= TWO_TO_THE_63) {
            throw new IllegalStateException("Y coordinate is outside the representable sector range: " + this.y);
        }
        return (long) blockY;
    }

    public double subX() {
        return this.subX;
    }

    /** The fractional component of the ordinary Y coordinate. */
    public double subY() {
        return this.y - (double) this.sectorY();
    }

    /** Formats a split coordinate without first reconstructing it as a double. This is important for coordinates beyond the 53-bit precision of doubles. */
    public static String formatCoordinate(long sector, double sub, int fractionalDigits) {
        return formatCoordinate(Int1088.fromLong(sector), sub, fractionalDigits);
    }

    public static String formatCoordinate(Int1088 sector, double sub, int fractionalDigits) {
        if (!Double.isFinite(sub)) {
            throw new IllegalArgumentException("sub-coordinate must be finite: " + sub);
        }
        if (fractionalDigits < 0) {
            throw new IllegalArgumentException("fractionalDigits must not be negative");
        }
        Axis axis = normalize(sector, sub);
        boolean negative = axis.block.signum() < 0;
        // Work on decimal digits, not 1 - fraction in floating point: that
        // subtraction loses tiny fractions and rounding ties at negative blocks.
        String decimal = Double.toString(axis.fraction);
        int exponentAt = decimal.indexOf('E');
        int exponent = exponentAt < 0 ? 0 : Integer.parseInt(decimal.substring(exponentAt + 1));
        String significand = exponentAt < 0 ? decimal : decimal.substring(0, exponentAt);
        int point = significand.indexOf('.');
        String digits = significand.replace(".", "");
        int decimalPoint = point + exponent;
        int length = Math.max(fractionalDigits + 1, digits.length() - decimalPoint);
        char[] fraction = new char[length];
        Arrays.fill(fraction, '0');
        for (int i = 0; i < digits.length(); ++i) {
            int index = i - decimalPoint;
            if (index >= 0 && index < length)
                fraction[index] = digits.charAt(i);
        }
        String magnitude;
        if (negative && axis.fraction != 0.0D) {
            magnitude = axis.block.not().toDecimalString(); // abs(block) - 1, even at MIN
            for (int i = 0; i < length; ++i) fraction[i] = (char) ('9' - fraction[i] + '0');
            incrementDigits(fraction);
        } else {
            String whole = axis.block.toDecimalString();
            magnitude = negative ? whole.substring(1) : whole;
        }
        boolean roundUp = fraction[fractionalDigits] >= '5';
        char[] rounded = Arrays.copyOf(fraction, fractionalDigits);
        if (roundUp && incrementDigits(rounded))
            magnitude = incrementMagnitude(magnitude);
        boolean zero = magnitude.equals("0");
        for (char digit : rounded) zero &= digit == '0';
        return (negative && !zero ? "-" : "") + magnitude + (fractionalDigits == 0 ? "" : "." + new String(rounded));
    }

    private static boolean incrementDigits(char[] digits) {
        for (int i = digits.length - 1; i >= 0; --i) {
            if (digits[i] != '9') {
                ++digits[i];
                return false;
            }
            digits[i] = '0';
        }
        return true;
    }

    private static String incrementMagnitude(String magnitude) {
        char[] digits = magnitude.toCharArray();
        return incrementDigits(digits) ? "1" + new String(digits) : new String(digits);
    }

    public String formatX(int fractionalDigits) {
        return formatCoordinate(this.blockX, this.subX, fractionalDigits);
    }

    public String formatZ(int fractionalDigits) {
        return formatCoordinate(this.blockZ, this.subZ, fractionalDigits);
    }

    public double subZ() {
        return this.subZ;
    }

    public double y() {
        return this.y;
    }

    public BlockPos blockPosition() {
        BlockPos cached = this.cachedBlockPosition;
        if (cached != null)
            return cached;
        return this.cachedBlockPosition = new BlockPos(this.blockX, this.blockY(), this.blockZ);
    }

    public int blockY() {
        return checkedBlockY(this.y);
    }

    private static int checkedBlockY(double y) {
        double blockY = Math.floor(y);
        if (blockY < Integer.MIN_VALUE || blockY > (double) Integer.MAX_VALUE) {
            throw new IllegalStateException("Y coordinate is outside BlockPos's integer range: " + y);
        }
        return (int) blockY;
    }

    /** Immutable local frame shared by repeated operations on this position. */
    public SectorPhysicsOrigin physicsOrigin() {
        SectorPhysicsOrigin origin = this.cachedPhysicsOrigin;
        if (origin == null) {
            this.cachedPhysicsOrigin = origin = new SectorPhysicsOrigin(this.blockX, this.blockY(), this.blockZ);
        }
        return origin;
    }

    /** Writes a local traversal sample without allocating an intermediate world vector or block. */
    public BlockPos.MutableBlockPos blockPositionAfterOffset(double dx, double dy, double dz, BlockPos.MutableBlockPos target) {
        return this.blockPositionAfterOffset(dx, dy, dz, 0.0D, target);
    }

    /** Like blockPositionAfterOffset, with a second Y offset applied after the first. */
    public BlockPos.MutableBlockPos blockPositionAfterOffset(double dx, double dy, double dz, double extraY, BlockPos.MutableBlockPos target) {
        requireFinite(dy, "dy");
        requireFinite(extraY, "extraY");
        double x = Math.floor(this.subX + dx), z = Math.floor(this.subZ + dz);
        double y = (this.y + dy) + extraY;
        double blockY = Math.floor(y);
        if (blockY < Integer.MIN_VALUE || blockY > Integer.MAX_VALUE)
            throw new IllegalStateException("Y coordinate is outside BlockPos's integer range: " + y);
        if (x >= -TWO_TO_THE_63 && x < TWO_TO_THE_63 && z >= -TWO_TO_THE_63 && z < TWO_TO_THE_63) {
            target.set(this.blockX, (int) blockY, this.blockZ);
            if (x == 0.0D && z == 0.0D) return target;
            return target.setWithOffset(target, (long) x, 0, (long) z);
        }
        SectorVec3 position = this.add(dx, dy, dz);
        if (extraY != 0.0D) position = position.add(0.0D, extraY, 0.0D);
        return target.set(position.blockPosition());
    }

    /** Adds a local movement delta; no large global double is ever reconstructed. */
    public SectorVec3 add(double dx, double dy, double dz) {
        if (Double.isNaN(dx))
            dx = 0.0D;
        requireFinite(dy, "dy");
        if (Double.isNaN(dz))
            dz = 0.0D;
        double newSubX = this.subX + dx;
        double newSubZ = this.subZ + dz;
        double newY = this.y + dy;
        requireFinite(newY, "normalized y movement");
        if (this.isInsideWorld() && newSubX == this.subX && newSubZ == this.subZ && Double.doubleToLongBits(newY) == Double.doubleToLongBits(this.y))
            return this;
        // Keep the hot path primitive: Axis carriers in a shared, general
        // normalizer otherwise escape when the JIT cannot inline that method.
        double floorX = Math.floor(newSubX);
        double floorZ = Math.floor(newSubZ);
        if (floorX >= -TWO_TO_THE_63 && floorX < TWO_TO_THE_63 && floorZ >= -TWO_TO_THE_63 && floorZ < TWO_TO_THE_63) {
            long carryX = (long) floorX;
            long carryZ = (long) floorZ;
            Int1088 x = this.blockX.addSaturated(carryX);
            Int1088 z = this.blockZ.addSaturated(carryZ);
            return new SectorVec3(x, carriedFraction(this.blockX, x, carryX, newSubX - floorX), newY, z, carriedFraction(this.blockZ, z, carryZ, newSubZ - floorZ));
        }
        Axis x = Double.isInfinite(newSubX) ? new Axis(newSubX > 0 ? Int1088.MAX : Int1088.MIN, newSubX > 0 ? Math.nextDown(1.0D) : 0.0D) : normalize(this.blockX, newSubX);
        Axis z = Double.isInfinite(newSubZ) ? new Axis(newSubZ > 0 ? Int1088.MAX : Int1088.MIN, newSubZ > 0 ? Math.nextDown(1.0D) : 0.0D) : normalize(this.blockZ, newSubZ);
        return new SectorVec3(x.block, x.fraction, newY, z.block, z.fraction);
    }

    public SectorVec3 withY(double y) {
        requireFinite(y, "y");
        if (Double.doubleToLongBits(this.y) == Double.doubleToLongBits(y))
            return this;
        return new SectorVec3(this.blockX, this.subX, y, this.blockZ, this.subZ);
    }

    /** Render-only displacement. Retains any displacement beyond the world edge in the local component; never use this to move an entity. */
    public SectorVec3 offsetCamera(double dx, double dy, double dz) {
        SectorVec3 bounded = this.add(dx, dy, dz);
        return new SectorVec3(bounded.blockX, bounded.subX + (dx - bounded.relativeX(this)), bounded.y, bounded.blockZ, bounded.subZ + (dz - bounded.relativeZ(this)));
    }

    /** Whether this render-only position has a representable block address. */
    public boolean isInsideWorld() {
        return this.subX >= 0.0D && this.subX < 1.0D && this.subZ >= 0.0D && this.subZ < 1.0D;
    }

    /** Returns this position with an independently supplied normalized X component. */
    public SectorVec3 withX(long blockX, double subX) {
        return this.withX(Int1088.fromLong(blockX), subX);
    }

    public SectorVec3 withX(Int1088 blockX, double subX) {
        Axis x = normalize(blockX, finiteFractionOrZero(subX));
        return new SectorVec3(x.block, x.fraction, this.y, this.blockZ, this.subZ);
    }

    /** Replaces X from its decimal command spelling without reconstructing the other axis. */
    public SectorVec3 withXDecimal(String coordinate) {
        DecimalCoordinate value = DecimalCoordinate.parse(coordinate);
        return withX(value.block, value.fraction);
    }

    /** Returns this position with an independently supplied normalized Z component. */
    public SectorVec3 withZ(long blockZ, double subZ) {
        return this.withZ(Int1088.fromLong(blockZ), subZ);
    }

    public SectorVec3 withZ(Int1088 blockZ, double subZ) {
        Axis z = normalize(blockZ, finiteFractionOrZero(subZ));
        return new SectorVec3(this.blockX, this.subX, this.y, z.block, z.fraction);
    }

    /** Replaces Z from its decimal command spelling without reconstructing the other axis. */
    public SectorVec3 withZDecimal(String coordinate) {
        DecimalCoordinate value = DecimalCoordinate.parse(coordinate);
        return withZ(value.block, value.fraction);
    }

    /** Interpolates in split-coordinate space. The interpolation delta is formed before any conversion to an absolute double, so rendering cannot turn a large-coordinate player into a staircase of representable doubles. */
    public SectorVec3 lerpTo(SectorVec3 target, double amount) {
        if (target == null)
            throw new NullPointerException("target");
        if (!Double.isFinite(amount))
            throw new IllegalArgumentException("amount must be finite");
        return this.add(target.relativeX(this) * amount, target.relativeY(this) * amount, target.relativeZ(this) * amount);
    }

    /** Render interpolation in a local frame, without allocating or normalizing a world position. Callers must use local endpoints and an amount in [0, 1]; extrapolation requiring world-edge saturation must use {@link #lerpTo}. */
    public double lerpRelativeX(SectorVec3 target, double amount, SectorVec3 origin) {
        return this.relativeX(origin) + target.relativeX(this) * amount;
    }

    public double lerpRelativeY(SectorVec3 target, double amount, SectorVec3 origin) {
        return this.relativeY(origin) + target.relativeY(this) * amount;
    }

    public double lerpRelativeZ(SectorVec3 target, double amount, SectorVec3 origin) {
        return this.relativeZ(origin) + target.relativeZ(this) * amount;
    }

    public double relativeX(SectorVec3 other) {
        if (other == null)
            throw new NullPointerException("other");
        return signedDifference(this.blockX, other.blockX) + (this.subX - other.subX);
    }

    public double relativeY(SectorVec3 other) {
        if (other == null)
            throw new NullPointerException("other");
        return this.y - other.y;
    }

    public double relativeZ(SectorVec3 other) {
        if (other == null)
            throw new NullPointerException("other");
        return signedDifference(this.blockZ, other.blockZ) + (this.subZ - other.subZ);
    }

    /** Returns this position minus {@code other}, in the small/local Vec3 representation. */
    public Vec3 relativeTo(SectorVec3 other) {
        return new Vec3(this.relativeX(other), this.relativeY(other), this.relativeZ(other));
    }

    /** Squared distance without a temporary local vector or an absolute double. */
    public double distanceToSqr(SectorVec3 other) {
        double dx = this.relativeX(other);
        double dy = this.relativeY(other);
        double dz = this.relativeZ(other);
        return dx * dx + dy * dy + dz * dz;
    }

    /** Converts an exact position to a local physics frame. Integer subtraction precedes conversion to double. */
    public Vec3 toLocal(long originBlockX, int originBlockY, long originBlockZ) {
        return this.toLocal(Int1088.fromLong(originBlockX), originBlockY, Int1088.fromLong(originBlockZ));
    }

    public Vec3 toLocal(Int1088 originBlockX, int originBlockY, Int1088 originBlockZ) {
        return new Vec3(signedDifference(this.blockX, originBlockX) + this.subX, this.y - (double) originBlockY, signedDifference(this.blockZ, originBlockZ) + this.subZ);
    }

    /** Compatibility carrier that retains the authoritative split position. */
    public Vec3 toExactVec3() {
        return new ExactVec3(this);
    }

    private static double signedDifference(Int1088 value, Int1088 origin) {
        return WorldBounds.signedDifference(value, origin);
    }

    /** Precision guard for local physics; the shared limit is span-based, not high-word-based. */
    public boolean localSpanExceeds(SectorVec3 other) {
        return WorldBounds.localSpanExceeds(this.blockX, other.blockX) || WorldBounds.localSpanExceeds(this.blockZ, other.blockZ);
    }

    public boolean isLocalTo(SectorVec3 other) {
        return !this.localSpanExceeds(other);
    }

    public boolean isFinite() {
        return Double.isFinite(this.subX) && Double.isFinite(this.subZ) && Double.isFinite(this.y);
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite: " + value);
        }
    }

    @Override
    public boolean equals(Object object) {
        if (this == object)
            return true;
        if (!(object instanceof SectorVec3))
            return false;
        SectorVec3 other = (SectorVec3) object;
        return this.blockX.equals(other.blockX) && Double.compare(this.subX, other.subX) == 0 && Double.compare(this.y, other.y) == 0 && this.blockZ.equals(other.blockZ) && Double.compare(this.subZ, other.subZ) == 0;
    }

    @Override
    public int hashCode() {
        int result = this.blockX.hashCode();
        result = 31 * result + Double.hashCode(this.subX);
        result = 31 * result + Double.hashCode(this.y);
        result = 31 * result + this.blockZ.hashCode();
        return 31 * result + Double.hashCode(this.subZ);
    }

    @Override
    public String toString() {
        return "SectorVec3[blockX=" + this.blockX + ", subX=" + this.subX + ", y=" + this.y + ", blockZ=" + this.blockZ + ", subZ=" + this.subZ + "]";
    }
}
