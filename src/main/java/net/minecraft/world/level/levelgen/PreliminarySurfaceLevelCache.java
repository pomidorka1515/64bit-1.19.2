package net.minecraft.world.level.levelgen;

import java.util.Arrays;
import net.minecraft.core.Int1088;

/** Chunk-owned, append-only cache. Keys share pages of limb storage and never straddle a page. */
final class PreliminarySurfaceLevelCache {
    // All int results, including Integer.MAX_VALUE (no surface), are cacheable.
    static final long MISS = Long.MIN_VALUE;
    private static final int LENGTH_BITS = 5;
    private static final int LENGTH_MASK = (1 << LENGTH_BITS) - 1;
    private static final int PAGE_BITS = 8;
    private static final int PAGE_SIZE = 1 << PAGE_BITS;
    private static final int PAGE_MASK = PAGE_SIZE - 1;
    // Store offset + 1 so zero marks an empty slot.
    private int[] offsets = new int[16];
    private int[] values = new int[16];
    private short[] lengths = new short[16];
    private long[][] pages;
    private int pageIndex;
    private int pageUsed;
    private int size;

    long get(Column column) {
        int slot = find(column);
        return this.offsets[slot] == 0 ? MISS : this.values[slot];
    }

    void put(Column column, int value) {
        int hash = hash(column.x, 0, column.xLength, column.z, 0, column.zLength);
        int slot = find(column, hash);
        if (this.offsets[slot] == 0) {
            if ((this.size + 1) * 4 >= this.offsets.length * 3) {
                grow();
                slot = emptySlot(hash);
            }
            int count = column.xLength + column.zLength;
            int start = appendKey(column, count);
            this.offsets[slot] = start + 1;
            this.lengths[slot] = (short) (column.xLength | (column.zLength << LENGTH_BITS));
            ++this.size;
        }
        this.values[slot] = value;
    }

    private int find(Column column) {
        return find(column, hash(column.x, 0, column.xLength, column.z, 0, column.zLength));
    }

    private int find(Column column, int hash) {
        int xl = column.xLength, zl = column.zLength;
        int length = xl | (zl << LENGTH_BITS);
        int mask = this.offsets.length - 1;
        int slot = hash & mask;
        for (int start; (start = this.offsets[slot] - 1) >= 0; slot = (slot + 1) & mask) {
            if (this.lengths[slot] == length) {
                long[] words = this.pages[start >>> PAGE_BITS];
                int x = start & PAGE_MASK, z = x + xl;
                if (words[x] == column.x[0] && words[z] == column.z[0]
                        && (xl == 1 || Arrays.equals(words, x + 1, z, column.x, 1, xl))
                        && (zl == 1 || Arrays.equals(words, z + 1, z + zl, column.z, 1, zl)))
                    return slot;
            }
        }
        return slot;
    }

    private int emptySlot(int hash) {
        int mask = this.offsets.length - 1;
        int slot = hash & mask;
        while (this.offsets[slot] != 0) slot = (slot + 1) & mask;
        return slot;
    }

    private int appendKey(Column column, int count) {
        if (this.pages == null) {
            this.pages = new long[2][];
            // Small caches only pay for the first few columns, at their actual width.
            this.pages[0] = new long[Math.min(PAGE_SIZE, Math.max(32, count * 8))];
        }
        long[] words = this.pages[this.pageIndex];
        if (this.pageUsed + count > words.length) {
            if (++this.pageIndex == this.pages.length) this.pages = Arrays.copyOf(this.pages, this.pageIndex * 2);
            this.pages[this.pageIndex] = words = new long[Math.min(PAGE_SIZE, words.length * 2)];
            this.pageUsed = 0;
        }
        System.arraycopy(column.x, 0, words, this.pageUsed, column.xLength);
        System.arraycopy(column.z, 0, words, this.pageUsed + column.xLength, column.zLength);
        int start = (this.pageIndex << PAGE_BITS) + this.pageUsed;
        this.pageUsed += count;
        return start;
    }

    private static int hash(long[] x, int xo, int xl, long[] z, int zo, int zl) {
        long hash = xl * 31L + zl;
        for (int i = 0; i < xl; ++i) hash = (hash ^ x[xo + i]) * 0x9e3779b97f4a7c15L;
        for (int i = 0; i < zl; ++i) hash = (hash ^ z[zo + i]) * 0x9e3779b97f4a7c15L;
        hash ^= hash >>> 33;
        hash *= 0xc4ceb9fe1a85ec53L;
        return (int) (hash ^ (hash >>> 32));
    }

    private void grow() {
        int[] oldOffsets = this.offsets;
        int[] oldValues = this.values;
        short[] oldLengths = this.lengths;
        this.offsets = new int[oldOffsets.length * 2];
        this.values = new int[this.offsets.length];
        this.lengths = new short[this.offsets.length];
        for (int i = 0; i < oldOffsets.length; ++i) {
            int start = oldOffsets[i] - 1;
            if (start < 0)
                continue;
            int xl = oldLengths[i] & LENGTH_MASK, zl = oldLengths[i] >>> LENGTH_BITS;
            long[] words = this.pages[start >>> PAGE_BITS];
            int x = start & PAGE_MASK;
            int slot = emptySlot(hash(words, x, xl, words, x + xl, zl));
            this.offsets[slot] = oldOffsets[i];
            this.values[slot] = oldValues[i];
            this.lengths[slot] = oldLengths[i];
        }
    }

    /** Reused for probes and the synchronous vertical scan; only Y changes during a scan. */
    static final class Column implements DensityFunction.FunctionContext {
        private final long[] x = new long[Int1088.LIMBS];
        private final long[] z = new long[Int1088.LIMBS];
        private int xLength = 1;
        private int zLength = 1;
        int y;

        void set(long x, long z) {
            this.x[0] = x;
            this.z[0] = z;
            this.xLength = this.zLength = 1;
        }

        void setQuart(Int1088 x, Int1088 z) {
            this.xLength = x.limbCount();
            this.zLength = z.limbCount();
            for (int i = 0; i < this.xLength; ++i) this.x[i] = x.limb(i);
            for (int i = 0; i < this.zLength; ++i) this.z[i] = z.limb(i);
            // Arithmetic >> 2 followed by << 2 only clears the two low bits.
            this.x[0] &= ~3L;
            this.z[0] &= ~3L;
        }

        public int blockXLimbCount() {
            return this.xLength;
        }

        public long blockXLimb(int index) {
            return index < this.xLength ? this.x[index] : this.x[this.xLength - 1] >> 63;
        }

        public int blockZLimbCount() {
            return this.zLength;
        }

        public long blockZLimb(int index) {
            return index < this.zLength ? this.z[index] : this.z[this.zLength - 1] >> 63;
        }

        public int blockY() {
            return this.y;
        }
    }
}
