package net.minecraft.core;

import com.mojang.serialization.Codec;
import java.util.Arrays;
import java.util.Objects;
import javax.annotation.concurrent.Immutable;

/**
 * Immutable signed 1088-bit coordinate value, with little-endian significant limbs. Allocate values at identity/API boundaries; use {@link Int1088Math} with caller-owned buffers inside hot loops. World-facing arithmetic must use the
 * saturating variants.
 */
@Immutable
public final class Int1088 implements Comparable<Int1088> {
    public static final int LIMBS = 17;
    public static final int BITS = 1088;
    public static final int SIGN_BIT = 1087;
    public static final Codec<Int1088> CODEC = Int1088Codec.CODEC;
    public static final Int1088 ZERO = new Int1088(new long[] {0});
    public static final Int1088 ONE = new Int1088(new long[] {1});
    public static final Int1088 MAX;
    public static final Int1088 MIN;

    static {
        long[] max = new long[LIMBS];
        Arrays.fill(max, -1L);
        max[LIMBS - 1] = Long.MAX_VALUE;
        MAX = new Int1088(max);
        long[] min = new long[LIMBS];
        min[LIMBS - 1] = Long.MIN_VALUE;
        MIN = new Int1088(min);
    }

    private final byte length;
    // Fits beside length in the object's existing alignment padding. Avoids a
    // dependent array load every time a caller requests a virtual high word.
    private final byte sign;
    private final long l0;
    private final long l1;
    // Wide values retain a canonical primitive view for the arithmetic layer.
    private final long[] rest;
    private volatile long cachedHash;

    // Bound retention per worker. Two ways keep nearby X/Z coordinates from
    // evicting each other; entries always own their immutable limb storage.
    private static final ThreadLocal<LimbCache> LIMB_CACHE = ThreadLocal.withInitial(LimbCache::new);
    // Leaf formatter: no callbacks or nested borrows. String copies the used
    // range, so the thread-confined digit buffer never escapes to callers.
    private static final ThreadLocal<char[]> DECIMAL_DIGITS = ThreadLocal.withInitial(() -> new char[329]);

    private static final class LimbCache {
        private static final int SET_MASK = 2047;
        private final Int1088[] values = new Int1088[(SET_MASK + 1) * 2];
        // Only used by leaf arithmetic below, without callbacks or nested borrows.
        // get() snapshots this storage on a miss; cached values never retain it.
        private final long[] arithmetic = new long[LIMBS];

        Int1088 getLong(long low) {
            int slot = ((int) (low ^ (low >>> 32)) & SET_MASK) * 2;
            Int1088 first = this.values[slot];
            if (first != null && first.l0 == low && first.length == 1)
                return first;
            Int1088 second = this.values[slot + 1];
            if (second != null && second.l0 == low && second.length == 1) {
                this.values[slot] = second;
                this.values[slot + 1] = first;
                return second;
            }
            Int1088 result = new Int1088(low);
            this.values[slot + 1] = first;
            this.values[slot] = result;
            return result;
        }

        Int1088 get(long[] src, int off, int length) {
            long low = src[off];
            if (length == 1)
                return fromLong(low);
            long high = src[off + 1];
            if (length == 2)
                return this.getPair(low, high);
            long top = src[off + length - 1];
            long upper = high * 0x9e3779b97f4a7c15L + top;
            int slot = ((int) (low ^ (low >>> 32) ^ upper ^ (upper >>> 32)) & SET_MASK) * 2;
            Int1088 first = this.values[slot];
            if (matches(first, src, off, length, low, high))
                return first;
            Int1088 second = this.values[slot + 1];
            if (matches(second, src, off, length, low, high)) {
                this.values[slot] = second;
                this.values[slot + 1] = first;
                return second;
            }
            Int1088 result = new Int1088(Arrays.copyOfRange(src, off, off + length));
            this.values[slot + 1] = first;
            this.values[slot] = result;
            return result;
        }

        Int1088 getPair(long low, long high) {
            if (high == (low >> 63))
                return fromLong(low);
            long upper = high * 0x9e3779b97f4a7c15L;
            int slot = ((int) (low ^ (low >>> 32) ^ upper ^ (upper >>> 32)) & SET_MASK) * 2;
            Int1088 first = this.values[slot];
            if (matchesPair(first, low, high))
                return first;
            Int1088 second = this.values[slot + 1];
            if (matchesPair(second, low, high)) {
                this.values[slot] = second;
                this.values[slot + 1] = first;
                return second;
            }
            Int1088 result = new Int1088(low, high);
            this.values[slot + 1] = first;
            this.values[slot] = result;
            return result;
        }

        private static boolean matchesPair(Int1088 value, long low, long high) {
            return value != null && value.length == 2 && value.l0 == low && value.l1 == high;
        }

        private static boolean matches(Int1088 value, long[] src, int off, int length, long low, long high) {
            return value != null && value.l0 == low && value.l1 == high && value.length == length && (length <= 2 || Arrays.equals(value.rest, 2, length, src, off + 2, off + length));
        }
    }

    private Int1088(long[] ownedCanonicalLimbs) {
        this.length = (byte) ownedCanonicalLimbs.length;
        this.sign = (byte) (ownedCanonicalLimbs[this.length - 1] >> 63);
        this.l0 = ownedCanonicalLimbs[0];
        this.l1 = this.length > 1 ? ownedCanonicalLimbs[1] : this.l0 >> 63;
        this.rest = this.length > 2 ? ownedCanonicalLimbs : null;
    }

    private Int1088(long value) {
        this.length = 1;
        this.sign = (byte) (value >> 63);
        this.l0 = value;
        this.l1 = value >> 63;
        this.rest = null;
    }

    private Int1088(long l0, long l1) {
        this.length = 2;
        this.sign = (byte) (l1 >> 63);
        this.l0 = l0;
        this.l1 = l1;
        this.rest = null;
    }

    public static Int1088 of(long... limbs) {
        return fromLimbs(limbs, 0, limbs.length);
    }

    public static Int1088 fromLong(long value) {
        // Only 0 and 1 have no bits set above the lowest bit.
        if ((value & ~1L) == 0)
            return value == 0 ? ZERO : ONE;
        return LIMB_CACHE.get().getLong(value);
    }

    public static Int1088 fromUnsignedLong(long value) {
        return value < 0 ? of(value, 0) : fromLong(value);
    }

    /** Defensive immutable snapshot; recurring values reuse a bounded per-thread cache. */
    public static Int1088 fromLimbs(long[] src, int off, int len) {
        if (len < 1 || len > LIMBS)
            throw new IllegalArgumentException("Int1088 requires 1..17 limbs");
        if (off < 0 || off > src.length - len)
            throw new IndexOutOfBoundsException();
        while (len > 1 && src[off + len - 1] == (src[off + len - 2] >> 63)) --len;
        return fromCanonicalLimbs(src, off, len);
    }

    /** Internal snapshot of an already validated, canonical limb slice. */
    static Int1088 fromCanonicalLimbs(long[] src, int off, int len) {
        if (len == 1) {
            long low = src[off];
            if (low == 0)
                return ZERO;
            if (low == 1)
                return ONE;
            return LIMB_CACHE.get().getLong(low);
        }
        return LIMB_CACHE.get().get(src, off, len);
    }

    public static Int1088 fromFixedLimbs(long[] limbs17) {
        if (limbs17.length != LIMBS)
            throw new IllegalArgumentException("Int1088 requires exactly 17 limbs");
        return fromLimbs(limbs17, 0, LIMBS);
    }

    private static Int1088 fromPair(long low, long high) {
        return high == (low >> 63) ? fromLong(low) : LIMB_CACHE.get().getPair(low, high);
    }

    public int limbCount() {
        return this.length;
    }

    public long limb(int index) {
        // This is deliberately kept on the hot path instead of using Objects.checkIndex.
        // The latter builds a range-check exception message on the cold failure path and
        // is noticeably more expensive in profiles which sample this method heavily.
        if (index < 0 || index >= LIMBS)
            throw new IndexOutOfBoundsException(index);
        return limbUnchecked(index);
    }

    /** Package-private, validated-index form for fixed-width arithmetic loops. */
    long limbUnchecked(int index) {
        if (index == 0)
            return this.l0;
        if (index == 1)
            return this.l1;
        long[] words = this.rest;
        return words != null && index < this.length ? words[index] : this.sign;
    }

    public boolean fitsLong() {
        return this.length == 1;
    }

    /** Number of bits in the unsigned absolute magnitude (MIN has bit length 1088). */
    public int bitLength() {
        // words() used to allocate a short view for the two-limb inline form.
        // Keep this common query entirely in the inline representation.
        if (this.length == 1) {
            long value = this.l0;
            return value == 0 ? 0 : 64 - Long.numberOfLeadingZeros(value < 0 ? -value : value);
        }
        if (this.length == 2) {
            long high = this.l1;
            long low = this.l0;
            if (high == (low >> 63)) {
                return low == 0 ? 0 : 64 - Long.numberOfLeadingZeros(low < 0 ? -low : low);
            }
            if (high < 0) {
                high = ~high;
                low = ~low + 1;
                if (low == 0)
                    ++high;
            }
            return 64 + (high == 0 ? 0 : 64 - Long.numberOfLeadingZeros(high));
        }
        return Int1088Math.magnitudeBits(this.rest, 0, this.length);
    }

    public int signum() {
        return this.sign < 0 ? -1 : this.length == 1 && this.l0 == 0 ? 0
                                                                     : 1;
    }

    /** Low word only; never use this as the identity of a wide coordinate. */
    public long lowLimb() {
        return this.l0;
    }

    /** Common local-distance case; compare the immutable high words in bulk. */
    boolean sameUpperLimbs(Int1088 other) {
        return this == other || this.length == other.length && this.l1 == other.l1 && (this.rest == other.rest || this.rest != null && Arrays.equals(this.rest, 2, this.length, other.rest, 2, other.length));
    }

    /** Compares all bits above the low word with a canonical, sign-extended limb view. */
    boolean sameUpperLimbs(long[] other, int otherLength) {
        if (this.length <= 2 && otherLength <= 2)
            return this.l1 == other[1];
        return this.length == otherLength && (this.length == 1 || this.l1 == other[1] && (this.length == 2 || Arrays.equals(this.rest, 2, this.length, other, 2, otherLength)));
    }

    boolean sameBitsAboveLowWord(Int1088 other) {
        return this.length <= 2 && other.length <= 2 ? this.l1 == other.l1 : this.sameUpperLimbs(other);
    }

    static int boundedSectionIndex(long value, Int1088 first, Int1088 last, long size) {
        long offset = value - first.l0;
        if (offset < 0 || offset >= size)
            return -1;
        Int1088 expected = Long.compareUnsigned(value, first.l0) < 0 ? last : first;
        return expected.length <= 2 && expected.l1 == (value >> 63) ? (int) (offset >>> 4) : -1;
    }

    int boundedSectionIndex(Int1088 first, Int1088 last, long size) {
        long offset = this.l0 - first.l0;
        if (offset < 0 || offset >= size)
            return -1;
        if (this.length == 1 && first.length == 1 && last.length == 1) {
            // Modulo subtraction alone would alias opposite signed endpoints.
            return ((this.l0 ^ first.l0) & (this.l0 ^ offset)) < 0 ? -1 : (int) (offset >>> 4);
        }
        Int1088 expected = Long.compareUnsigned(this.l0, first.l0) < 0 ? last : first;
        return this.sameBitsAboveLowWord(expected) ? (int) (offset >>> 4) : -1;
    }

    static int boundedSectionIndex(long[] words, int length, Int1088 first, Int1088 last, long size) {
        long low = words[0];
        long offset = low - first.l0;
        if (offset < 0 || offset >= size)
            return -1;
        if (length == 1 && first.length == 1 && last.length == 1) {
            return ((low ^ first.l0) & (low ^ offset)) < 0 ? -1 : (int) (offset >>> 4);
        }
        Int1088 expected = Long.compareUnsigned(low, first.l0) < 0 ? last : first;
        return expected.sameUpperLimbs(words, length) ? (int) (offset >>> 4) : -1;
    }

    /** Tests a signed-long subtraction result, including a carry/borrow across the low word. */
    boolean hasLocalDifference(Int1088 origin, long low, long borrow) {
        long step = borrow + (low >> 63);
        if (step == 0)
            return this.sameBitsAboveLowWord(origin);
        if (this.length == origin.length && this.rest != null) {
            // Wide local positions usually differ only by a carry through a
            // run of zero/all-one words. Access canonical arrays directly:
            // limb() would repeat bounds and sign-extension checks per word.
            long word = origin.l1;
            if (this.l1 != word + step)
                return false;
            int i = 2;
            boolean propagate = step > 0 ? word == -1L : word == 0L;
            while (propagate && i < this.length) {
                word = origin.rest[i];
                if (this.rest[i] != word + step)
                    return false;
                propagate = step > 0 ? word == -1L : word == 0L;
                ++i;
            }
            if (i < this.length)
                return Arrays.equals(this.rest, i, this.length, origin.rest, i, this.length);
            return (this.rest[this.length - 1] >> 63) == (origin.rest[this.length - 1] >> 63) + (propagate ? step : 0L);
        }
        int end = Math.max(this.length, origin.length);
        for (int i = 1; i < end; ++i) {
            long word = origin.limb(i);
            long expected = word + step;
            if (this.limbUnchecked(i) != expected)
                return false;
            if (step > 0 ? expected != 0L : word != 0L) {
                // The remaining words are unchanged; use the bulk comparison
                // when both values have the same canonical width.
                if (this.length == origin.length && i + 1 < end) {
                    return this.rest == origin.rest || Arrays.equals(this.rest, i + 1, end, origin.rest, i + 1, end);
                }
                step = 0;
            }
        }
        // Compare a virtual sign word as well: the full-width endpoints must
        // not wrap into an apparently small displacement.
        return (this.limbUnchecked(end - 1) >> 63) == (origin.limbUnchecked(end - 1) >> 63) + step;
    }

    public Int1088 copy() {
        return this.fitsLong() ? new Int1088(this.l0) : this.length == 2 ? new Int1088(this.l0, this.l1)
                                                                         : new Int1088(this.rest.clone());
    }

    public void copyFixed(long[] dst, int offset) {
        Objects.checkFromIndexSize(offset, LIMBS, dst.length);
        if (this.rest != null) {
            System.arraycopy(this.rest, 0, dst, offset, this.length);
        } else {
            dst[offset] = this.l0;
            if (this.length == 2)
                dst[offset + 1] = this.l1;
        }
        Arrays.fill(dst, offset + this.length, offset + LIMBS, this.sign);
    }

    /** Shared object arithmetic with direct access to immutable storage. */
    int sum(Int1088 other, long[] out, boolean subtract, boolean saturate) {
        long x = this.l0, y = subtract ? ~other.l0 : other.l0;
        long s = x + y;
        long r = s + (subtract ? 1L : 0L);
        out[0] = r;
        if (this.length == 1 && other.length == 1) {
            boolean overflow = subtract ? ((x ^ other.l0) & (x ^ r)) < 0 : ((x ^ r) & (other.l0 ^ r)) < 0;
            if (!overflow)
                return 1;
        }
        long carry = Long.compareUnsigned(s, x) < 0 || Long.compareUnsigned(r, s) < 0 ? 1L : 0L;
        x = this.l1;
        y = subtract ? ~other.l1 : other.l1;
        s = x + y;
        r = s + carry;
        carry = Long.compareUnsigned(s, x) < 0 || Long.compareUnsigned(r, s) < 0 ? 1L : 0L;
        out[1] = r;
        int length = Math.min(LIMBS, Math.max(this.length, other.length) + 1);
        long[] a = this.rest, b = other.rest;
        for (int i = 2; i < length; ++i) {
            x = i < this.length ? a[i] : this.sign;
            y = i < other.length ? b[i] : other.sign;
            if (subtract)
                y = ~y;
            s = x + y;
            r = s + carry;
            carry = Long.compareUnsigned(s, x) < 0 || Long.compareUnsigned(r, s) < 0 ? 1L : 0L;
            out[i] = r;
        }
        long top = out[length - 1];
        boolean overflow = subtract ? ((this.sign ^ other.sign) & (this.sign ^ top)) < 0 : ((this.sign ^ top) & (other.sign ^ top)) < 0;
        if (saturate && overflow) {
            (this.sign < 0 ? MIN : MAX).copyFixed(out, 0);
            return LIMBS;
        }
        return Int1088Math.canonicalLength(out, 0, length);
    }

    /** Internal wrapping arithmetic modulo 2^1088; use addSaturated for coordinates. */
    public Int1088 add(Int1088 other) {
        if (this.fitsLong() && other.fitsLong())
            return this.addSaturated(other);
        return this.binaryArithmetic(other, false, false);
    }

    public Int1088 addSaturated(Int1088 other) {
        if (other.fitsLong())
            return this.addSaturated(other.l0);
        if (this.fitsLong())
            return other.addSaturated(this.l0);
        return this.binaryArithmetic(other, false, true);
    }

    /** Adds a local offset without first boxing it as a coordinate. */
    public Int1088 addSaturated(long offset) {
        if (offset == 0)
            return this;
        if (this.fitsLong()) {
            long r = this.l0 + offset;
            if (((this.l0 ^ r) & (offset ^ r)) >= 0)
                return fromLong(r);
            return fromPair(r, this.l0 < 0 ? -1L : 0L);
        }
        if (this.length == 2) {
            long low = this.l0 + offset;
            long high = this.l1;
            if (offset < 0 ? Long.compareUnsigned(low, this.l0) > 0 : Long.compareUnsigned(low, this.l0) < 0)
                high += offset < 0 ? -1 : 1;
            if (((this.l1 ^ high) & (offset ^ high)) >= 0) {
                return fromPair(low, high);
            }
        }
        return this.addLongSaturated(offset);
    }

    private Int1088 addLongSaturated(long offset) {
        LimbCache cache = LIMB_CACHE.get();
        long[] out = cache.arithmetic;
        if (this.rest != null) {
            System.arraycopy(this.rest, 0, out, 0, this.length);
        } else {
            out[0] = this.l0;
            out[1] = this.l1;
        }
        int length = this.length;
        long previous = out[0];
        out[0] = previous + offset;
        // Adding a negative offset propagates a borrow, a positive one a carry.
        boolean propagate = offset < 0 ? Long.compareUnsigned(out[0], previous) > 0 : Long.compareUnsigned(out[0], previous) < 0;
        long step = offset < 0 ? -1L : 1L;
        for (int i = 1; propagate && i < length; ++i) {
            previous = out[i];
            out[i] = previous + step;
            propagate = offset < 0 ? previous == 0L : out[i] == 0L;
        }
        long top = this.rest != null ? this.rest[this.length - 1] : this.l1;
        if (((top ^ out[length - 1]) & (offset ^ out[length - 1])) < 0L) {
            if (this.length == LIMBS)
                return offset < 0 ? MIN : MAX;
            out[length++] = top >> 63;
        }
        length = Int1088Math.canonicalLength(out, 0, length);
        return length == 1 ? fromLong(out[0]) : cache.get(out, 0, length);
    }

    /** Internal wrapping arithmetic modulo 2^1088. */
    public Int1088 subtract(Int1088 other) {
        if (this.fitsLong() && other.fitsLong())
            return this.subtractSaturated(other);
        return this.binaryArithmetic(other, true, false);
    }

    public Int1088 subtractSaturated(Int1088 other) {
        if (other.signum() == 0)
            return this;
        if (this == other)
            return ZERO;
        if (this.fitsLong() && other.fitsLong()) {
            long a = this.lowLimb(), b = other.lowLimb(), r = a - b;
            if (((a ^ b) & (a ^ r)) >= 0)
                return fromLong(r);
        }
        return this.binaryArithmetic(other, true, true);
    }

    /** Only the escaping immutable result owns an allocation; temporary limbs are borrowed. */
    private Int1088 binaryArithmetic(Int1088 other, boolean subtract, boolean saturate) {
        try (Int1088Scratch scratch = Int1088Scratch.acquire()) {
            long[] out = scratch.limbs();
            int length = subtract ? (saturate ? Int1088Math.subtractSaturated(this, other, out) : Int1088Math.subtract(this, other, out)) : (saturate ? Int1088Math.addSaturated(this, other, out) : Int1088Math.add(this, other, out));
            return fromLimbs(out, 0, length);
        }
    }

    public Int1088 negate() {
        if (this.fitsLong() && this.lowLimb() != Long.MIN_VALUE)
            return fromLong(-this.lowLimb());
        return ZERO.subtractSaturated(this);
    }

    public Int1088 absSaturated() {
        return this.signum() < 0 ? this.negate() : this;
    }

    public Int1088 shiftRight(int bits) {
        if (bits < 0)
            throw new IllegalArgumentException("Negative shift count: " + bits);
        if (bits == 0)
            return this;
        if (this.fitsLong())
            return fromLong(bits >= 64 ? this.lowLimb() >> 63 : this.lowLimb() >> bits);
        if (bits >= this.length * 64)
            return fromLong(this.signum() < 0 ? -1L : 0L);
        int words = bits >>> 6, shift = bits & 63;
        int length = this.length - words;
        // A sub-word shift can discard at most one canonical sign word.
        if (length > 1 && this.rightShiftWord(this.length - 1, shift) == (this.rightShiftWord(this.length - 2, shift) >> 63))
            --length;
        if (length == 1)
            return fromLong(this.rightShiftWord(words, shift));
        if (length == 2)
            return fromPair(this.rightShiftWord(words, shift), this.rightShiftWord(words + 1, shift));
        LimbCache cache = LIMB_CACHE.get();
        long[] out = cache.arithmetic;
        long[] source = this.rest;
        if (shift == 0) {
            System.arraycopy(source, words, out, 0, length);
        } else {
            int paired = Math.min(length, this.length - words - 1);
            for (int i = 0; i < paired; ++i) {
                out[i] = (source[i + words] >>> shift) | (source[i + words + 1] << (64 - shift));
            }
            if (paired < length)
                out[paired] = source[this.length - 1] >> shift;
        }
        return cache.get(out, 0, Int1088Math.canonicalLength(out, 0, length));
    }

    private long rightShiftWord(int index, int shift) {
        // Only called with significant indices. Wide storage already includes
        // the two inline words, so no representation dispatch is needed per word.
        long lo = this.rest != null ? this.rest[index] : index == 0 ? this.l0
                                                                    : this.l1;
        if (shift == 0)
            return lo;
        long hi = index + 1 < this.length ? (this.rest != null ? this.rest[index + 1] : this.l1) : this.sign;
        return (lo >>> shift) | (hi << (64 - shift));
    }

    /** Tests this == (other >> bits) without allocating a shifted coordinate. */
    public boolean equalsShiftedRight(Int1088 other, int bits) {
        if (bits <= 0 || bits >= 64)
            throw new IllegalArgumentException("Expected shift in 1..63");
        if (this.sign != other.sign)
            return false;
        if (other.length == 1)
            return this.length == 1 && this.l0 == (other.l0 >> bits);
        int length = other.length;
        long top = other.rest == null ? other.l1 : other.rest[length - 1];
        if ((top >> bits) == (other.rightShiftWord(length - 2, bits) >> 63))
            --length;
        if (this.length != length || this.l0 != other.rightShiftWord(0, bits))
            return false;
        if (length == 1)
            return true;
        if (this.l1 != other.rightShiftWord(1, bits))
            return false;
        long[] source = other.rest;
        for (int i = 2; i < length; ++i) {
            long high = i + 1 < other.length ? source[i + 1] : other.sign;
            if (this.rest[i] != ((source[i] >>> bits) | (high << (64 - bits))))
                return false;
        }
        return true;
    }

    public Int1088 shiftLeftSaturated(int bits) {
        if (bits < 0)
            throw new IllegalArgumentException("Negative shift count: " + bits);
        if (bits == 0)
            return this;
        if (this.fitsLong() && bits < 64) {
            long r = this.lowLimb() << bits;
            if ((r >> bits) == this.lowLimb())
                return fromLong(r);
        }
        try (Int1088Scratch input = Int1088Scratch.acquire();
                Int1088Scratch output = Int1088Scratch.acquire()) {
            input.copyFrom(this);
            long[] out = output.limbs();
            return fromLimbs(out, 0, Int1088Math.shiftLeftSaturated(input.limbs(), 0, this.length, bits, out, 0));
        }
    }

    /** Logical shift of the full 1088-bit pattern, for magnitude helpers only. */
    public Int1088 shiftRightUnsigned(int bits) {
        if (bits < 0)
            throw new IllegalArgumentException("Negative shift count: " + bits);
        if (bits == 0)
            return this;
        if (bits >= BITS)
            return ZERO;
        try (Int1088Scratch scratch = Int1088Scratch.acquire()) {
            long[] out = scratch.limbs();
            int words = bits >>> 6, shift = bits & 63;
            int length = LIMBS - words;
            for (int i = 0; i < length; ++i) {
                long lo = this.limbUnchecked(i + words);
                long hi = i + words + 1 < LIMBS ? this.limbUnchecked(i + words + 1) : 0L;
                out[i] = shift == 0 ? lo : (lo >>> shift) | (hi << (64 - shift));
            }
            for (int i = length; i < LIMBS; ++i) out[i] = 0L;
            return fromLimbs(out, 0, Int1088Math.canonicalLength(out, 0, LIMBS));
        }
    }

    private Int1088 bitwise(Int1088 other, int operation) {
        int length = Math.max(this.limbCount(), other.limbCount());
        long low = operation == 0 ? this.l0 & other.l0 : operation == 1 ? this.l0 | other.l0
                                                                        : this.l0 ^ other.l0;
        if (length == 1)
            return fromLong(low);
        long high = operation == 0 ? this.l1 & other.l1 : operation == 1 ? this.l1 | other.l1
                                                                         : this.l1 ^ other.l1;
        if (length == 2)
            return fromPair(low, high);
        // The cache snapshots wide values before returning, so the borrowed
        // arithmetic buffer is safe here and avoids a per-operation limb array.
        LimbCache cache = LIMB_CACHE.get();
        long[] out = cache.arithmetic;
        out[0] = low;
        out[1] = high;
        long[] aWords = this.rest, bWords = other.rest;
        for (int i = 2; i < length; ++i) {
            long a = i < this.length ? aWords[i] : this.sign;
            long b = i < other.length ? bWords[i] : other.sign;
            out[i] = operation == 0 ? a & b : operation == 1 ? a | b
                                                             : a ^ b;
        }
        return cache.get(out, 0, Int1088Math.canonicalLength(out, 0, length));
    }

    public Int1088 and(Int1088 other) {
        return this.bitwise(other, 0);
    }

    public Int1088 or(Int1088 other) {
        return this.bitwise(other, 1);
    }

    public Int1088 xor(Int1088 other) {
        return this.bitwise(other, 2);
    }

    public Int1088 not() {
        if (this.fitsLong())
            return fromLong(~this.l0);
        if (this.length == 2)
            return fromPair(~this.l0, ~this.l1);
        try (Int1088Scratch scratch = Int1088Scratch.acquire()) {
            long[] out = scratch.limbs();
            for (int i = 0; i < this.length; ++i) out[i] = ~this.rest[i];
            return fromLimbs(out, 0, Int1088Math.canonicalLength(out, 0, this.length));
        }
    }

    public boolean testBit(int bit) {
        Objects.checkIndex(bit, BITS);
        return (this.limbUnchecked(bit >>> 6) & (1L << (bit & 63))) != 0;
    }

    public Int1088 multiplySaturated(int factor) {
        return this.multiplySaturated((long) factor);
    }

    public Int1088 multiplySaturated(long factor) {
        if (factor == 0)
            return ZERO;
        if (factor == 1)
            return this;
        if (this.fitsLong()) {
            long a = this.lowLimb(), r = a * factor;
            if (Math.multiplyHigh(a, factor) == (r >> 63))
                return fromLong(r);
        }
        try (Int1088Scratch input = Int1088Scratch.acquire();
                Int1088Scratch output = Int1088Scratch.acquire()) {
            input.copyFrom(this);
            long[] out = output.limbs();
            return fromLimbs(out, 0, Int1088Math.multiplySaturated(input.limbs(), 0, this.length, factor, out, 0));
        }
    }

    public static Int1088 fromDoubleFloorSaturated(double value) {
        if (Double.isNaN(value))
            return ZERO;
        if (value >= -0x1p63 && value < 0x1p63) {
            long truncated = (long) value;
            return fromLong(value < truncated ? truncated - 1 : truncated);
        }
        try (Int1088Scratch scratch = Int1088Scratch.acquire()) {
            long[] out = scratch.limbs();
            int length = Int1088Math.fromDoubleFloor(value, out, 0);
            return fromLimbs(out, 0, length);
        }
    }

    /** Lossy, ties-to-even projection, clamped to finite double range. */
    public double toDoubleRounded() {
        if (this.fitsLong())
            return (double) this.l0;
        if (this.rest != null)
            return Int1088Math.toDoubleRounded(this.rest, 0, this.length);
        try (Int1088Scratch input = Int1088Scratch.acquire()) {
            input.copyFrom(this);
            return Int1088Math.toDoubleRounded(input.limbs(), 0, this.length);
        }
    }

    public double toDoubleSaturated() {
        return this.toDoubleRounded();
    }

    public float toFloatRounded() {
        if (this.fitsLong())
            return (float) this.l0;
        if (this.rest != null)
            return Int1088Math.toFloatRounded(this.rest, 0, this.length);
        try (Int1088Scratch input = Int1088Scratch.acquire()) {
            input.copyFrom(this);
            return Int1088Math.toFloatRounded(input.limbs(), 0, this.length);
        }
    }

    public Int1088 floorDivideSaturated(int divisor) {
        if (divisor <= 0)
            throw new IllegalArgumentException("Divisor must be positive");
        if (divisor == 1)
            return this;
        if (this.fitsLong())
            return fromLong(Math.floorDiv(this.lowLimb(), (long) divisor));
        try (Int1088Scratch input = Int1088Scratch.acquire();
                Int1088Scratch output = Int1088Scratch.acquire()) {
            input.copyFrom(this);
            long[] out = output.limbs();
            return fromLimbs(out, 0, Int1088Math.floorDivide(input.limbs(), 0, this.length, divisor, out, 0));
        }
    }

    /** Cold signed floor division. Zero is rejected; MIN / -1 saturates to MAX. */
    public Int1088 floorDivideSaturated(Int1088 divisor) {
        if (divisor.signum() == 0)
            throw new ArithmeticException("Division by zero");
        boolean negative = this.signum() != 0 && this.signum() != divisor.signum();
        // This used to allocate four 17-word arrays on every call. Division is
        // cold, but it is also used by command/data conversion paths where a
        // large batch can make those arrays visible in profiles. Borrow the
        // thread-local scratch slots instead; the escaping value snapshots the
        // quotient before the slots are returned.
        try (Int1088Scratch dividendScratch = Int1088Scratch.acquire();
                Int1088Scratch denominatorScratch = Int1088Scratch.acquire();
                Int1088Scratch quotientScratch = Int1088Scratch.acquire();
                Int1088Scratch remainderScratch = Int1088Scratch.acquire()) {
            long[] dividend = dividendScratch.limbs();
            long[] denominator = denominatorScratch.limbs();
            long[] quotient = quotientScratch.limbs();
            long[] rem = remainderScratch.limbs();
            this.copyFixed(dividend, 0);
            divisor.copyFixed(denominator, 0);
            if (this.signum() < 0)
                Int1088Math.negateFixed(dividend, 0);
            if (divisor.signum() < 0)
                Int1088Math.negateFixed(denominator, 0);
            // Scratch is guaranteed zero on acquire, but clear the two
            // accumulators explicitly so this remains correct if the pool
            // implementation changes its clearing policy.
            Arrays.fill(quotient, 0L);
            Arrays.fill(rem, 0L);
            for (int bit = BITS - 1; bit >= 0; --bit) {
                long carry = (dividend[bit >>> 6] >>> (bit & 63)) & 1;
                for (int i = 0; i < LIMBS; ++i) {
                    long next = rem[i] >>> 63;
                    rem[i] = (rem[i] << 1) | carry;
                    carry = next;
                }
                int comparison = 0;
                for (int i = LIMBS - 1; comparison == 0 && i >= 0; --i) comparison = Long.compareUnsigned(rem[i], denominator[i]);
                if (comparison >= 0) {
                    long borrow = 0;
                    for (int i = 0; i < LIMBS; ++i) {
                        long a = rem[i], b = denominator[i], difference = a - b;
                        rem[i] = difference - borrow;
                        borrow = Long.compareUnsigned(a, b) < 0 || Long.compareUnsigned(difference, borrow) < 0 ? 1 : 0;
                    }
                    quotient[bit >>> 6] |= 1L << (bit & 63);
                }
            }
            boolean nonzeroRemainder = false;
            for (int i = 0; i < LIMBS; ++i) nonzeroRemainder |= rem[i] != 0;
            if (negative) {
                if (nonzeroRemainder)
                    for (int i = 0; i < LIMBS; ++i)
                        if (++quotient[i] != 0)
                            break;
                Int1088Math.negateFixed(quotient, 0);
            } else if (quotient[LIMBS - 1] < 0) {
                return MAX;
            }
            return fromLimbs(quotient, 0, LIMBS);
        }
    }

    public int remainder(int divisor) {
        if (divisor <= 0)
            throw new IllegalArgumentException("Divisor must be positive");
        if (this.fitsLong())
            return (int) (this.l0 % divisor);
        boolean negative = this.signum() < 0;
        int firstNonzero = 0;
        if (negative)
            while (this.limbUnchecked(firstNonzero) == 0L) ++firstNonzero;
        long remainder = 0L;
        for (int i = this.length - 1; i >= 0; --i) {
            long word = this.limbUnchecked(i);
            if (negative)
                word = ~word + (i <= firstNonzero ? 1L : 0L);
            remainder = ((remainder << 32) | (word >>> 32)) % divisor;
            remainder = ((remainder << 32) | (word & 0xffffffffL)) % divisor;
        }
        return (int) (negative ? -remainder : remainder);
    }

    public static Int1088 parseDecimal(String text) {
        if (text == null || text.isEmpty())
            throw new NumberFormatException("Empty Int1088 decimal");
        boolean negative = text.charAt(0) == '-';
        int index = negative || text.charAt(0) == '+' ? 1 : 0;
        if (index == text.length())
            throw new NumberFormatException("Missing decimal digits");
        try (Int1088Scratch magnitudeScratch = Int1088Scratch.acquire();
                Int1088Scratch productScratch = Int1088Scratch.acquire()) {
            long[] magnitude = magnitudeScratch.limbs();
            long[] product = productScratch.limbs();
            Arrays.fill(magnitude, 0, LIMBS, 0L);
            while (index < text.length()) {
                int end = index + Math.min(9, text.length() - index);
                long chunk = 0, scale = 1;
                while (index < end) {
                    char c = text.charAt(index++);
                    if (c < '0' || c > '9')
                        throw new NumberFormatException("Invalid Int1088 decimal digit");
                    chunk = chunk * 10 + c - '0';
                    scale *= 10;
                }
                Int1088Math.multiplyUnsigned(magnitude, 0, LIMBS, scale, product, 0);
                long carry = chunk;
                for (int i = 0; i <= LIMBS; ++i) {
                    long a = product[i], r = a + carry;
                    product[i] = r;
                    carry = Long.compareUnsigned(r, a) < 0 ? 1 : 0;
                }
                boolean lowerZero = true;
                for (int i = 0; i < LIMBS - 1; ++i) lowerZero &= product[i] == 0;
                long top = product[LIMBS - 1];
                if (carry != 0 || product[LIMBS] != 0 || top < 0 && !(negative && top == Long.MIN_VALUE && lowerZero)) {
                    throw new NumberFormatException("Int1088 decimal outside signed 1088-bit domain");
                }
                System.arraycopy(product, 0, magnitude, 0, LIMBS);
            }
            if (negative)
                Int1088Math.negateFixed(magnitude, 0);
            return fromLimbs(magnitude, 0, LIMBS);
        }
    }

    public String toDecimalString() {
        if (this.fitsLong())
            return Long.toString(this.lowLimb());
        try (Int1088Scratch scratch = Int1088Scratch.acquire()) {
            long[] magnitude = scratch.limbs();
            this.copyFixed(magnitude, 0);
            if (this.signum() < 0)
                Int1088Math.negateFixed(magnitude, 0);
            char[] digits = DECIMAL_DIGITS.get();
            int start = digits.length;
            boolean nonzero;
            do {
                int chunk = Int1088Math.divideMagnitude(magnitude, 0, 1000000000);
                nonzero = false;
                for (int i = 0; i < LIMBS; ++i) nonzero |= magnitude[i] != 0;
                // Lower groups always occupy nine digits, even when zero.
                // Write directly instead of allocating Integer.toString's byte[].
                int end = start;
                do {
                    digits[--start] = (char) ('0' + chunk % 10);
                    chunk /= 10;
                } while (chunk != 0 || nonzero && end - start < 9);
            } while (nonzero);
            if (this.signum() < 0)
                digits[--start] = '-';
            return new String(digits, start, digits.length - start);
        }
    }

    public static Int1088 parseHex(String text) {
        if (text == null || text.length() != BITS / 4)
            throw new NumberFormatException("Int1088 hex requires 272 digits");
        try (Int1088Scratch scratch = Int1088Scratch.acquire()) {
            long[] out = scratch.limbs();
            Arrays.fill(out, 0, LIMBS, 0L);
            for (int i = 0; i < text.length(); ++i) {
                char c = text.charAt(i);
                int digit = c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10
                        : c >= 'A' && c <= 'F'                                    ? c - 'A' + 10
                                                                                  : -1;
                if (digit < 0)
                    throw new NumberFormatException("Invalid Int1088 hex digit");
                int word = LIMBS - 1 - i / 16;
                out[word] = (out[word] << 4) | digit;
            }
            return fromLimbs(out, 0, LIMBS);
        }
    }

    public String toHex() {
        char[] text = new char[BITS / 4];
        String digits = "0123456789abcdef";
        for (int i = 0; i < text.length; ++i) text[i] = digits.charAt((int) (this.limbUnchecked(LIMBS - 1 - i / 16) >>> ((15 - i % 16) * 4)) & 15);
        return new String(text);
    }

    @Override
    public int compareTo(Int1088 other) {
        if (this == other)
            return 0;
        if (this.fitsLong() && other.fitsLong())
            return Long.compare(this.lowLimb(), other.lowLimb());
        int sign = Integer.compare(this.signum(), other.signum());
        if (sign != 0)
            return sign;
        if (this.length != other.length)
            return this.signum() * Integer.compare(this.length, other.length);
        if (this.length > 2) {
            for (int i = this.length - 1; i >= 2; --i) {
                int comparison = Long.compareUnsigned(this.rest[i], other.rest[i]);
                if (comparison != 0)
                    return comparison;
            }
        }
        int high = Long.compareUnsigned(this.l1, other.l1);
        return high != 0 ? high : Long.compareUnsigned(this.l0, other.l0);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other)
            return true;
        if (!(other instanceof Int1088))
            return false;
        Int1088 value = (Int1088) other;
        if (this.l0 != value.l0 || this.length != value.length || this.l1 != value.l1)
            return false;
        // Canonical lengths make inline values complete here and guarantee equally sized,
        // non-null arrays for wide values. Skip the two limbs already checked above;
        // Arrays.equals uses the JVM's allocation-free vectorized mismatch intrinsic.
        return this.length <= 2 || Arrays.equals(this.rest, 2, this.length, value.rest, 2, value.length);
    }

    public long hash() {
        long cached = this.cachedHash;
        if (cached != 0L)
            return cached;
        long computed = this.computeHash();
        this.cachedHash = computed;
        return computed;
    }

    private long computeHash() {
        if (this.fitsLong())
            return Int1088Math.hash(this.l0);
        if (this.rest != null)
            return Int1088Math.hash(this.rest, 0, this.length);
        return Int1088Math.hash(this.l0, this.l1);
    }

    /** Compares all but the low bits without constructing shifted coordinates. */
    public boolean equalsIgnoringLowBits(Int1088 other, int bits) {
        if (bits <= 0 || bits >= 64)
            throw new IllegalArgumentException("Expected shift in 1..63");
        if (this == other)
            return true;
        if (this.length != other.length || (this.l0 >>> bits) != (other.l0 >>> bits) || this.l1 != other.l1)
            return false;
        return this.length <= 2 || Arrays.equals(this.rest, 2, this.length, other.rest, 2, other.length);
    }

    public int hashXZ() {
        return Long.hashCode(this.hash());
    }

    @Override
    public int hashCode() {
        return Long.hashCode(this.hash());
    }

    @Override
    public String toString() {
        return this.toDecimalString();
    }
}
