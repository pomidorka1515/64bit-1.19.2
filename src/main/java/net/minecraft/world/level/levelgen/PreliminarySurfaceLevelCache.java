package net.minecraft.world.level.levelgen;

import java.util.Arrays;
import net.minecraft.core.Int1088;

/** Chunk-owned, append-only cache. Probes borrow limb storage; entries own their keys. */
final class PreliminarySurfaceLevelCache {
    // All int results, including Integer.MAX_VALUE (no surface), are cacheable.
    static final long MISS = Long.MIN_VALUE;
    private long[][] keys = new long[16][];
    private int[] values = new int[16];
    private byte[] xLengths = new byte[16];
    private int size;

    long get(Column column) {
        int slot = find(column);
        return this.keys[slot] == null ? MISS : this.values[slot];
    }

    void put(Column column, int value) {
        if ((this.size + 1) * 4 >= this.keys.length * 3)
            grow();
        int slot = find(column);
        if (this.keys[slot] == null) {
            long[] key = Arrays.copyOf(column.x, column.xLength + column.zLength);
            System.arraycopy(column.z, 0, key, column.xLength, column.zLength);
            this.keys[slot] = key;
            this.xLengths[slot] = (byte) column.xLength;
            ++this.size;
        }
        this.values[slot] = value;
    }

    private int find(Column column) {
        int slot = hash(column.x, column.xLength, column.z, 0, column.zLength) & (this.keys.length - 1);
        while (this.keys[slot] != null) {
            long[] key = this.keys[slot];
            if (this.xLengths[slot] == column.xLength
                    && key.length == column.xLength + column.zLength
                    && Arrays.equals(key, 0, column.xLength, column.x, 0, column.xLength)
                    && Arrays.equals(key, column.xLength, key.length, column.z, 0, column.zLength))
                return slot;
            slot = (slot + 1) & (this.keys.length - 1);
        }
        return slot;
    }

    private static int hash(long[] x, int xl, long[] z, int zo, int zl) {
        long hash = xl * 31L + zl;
        for (int i = 0; i < xl; ++i) hash = (hash ^ x[i]) * 0x9e3779b97f4a7c15L;
        for (int i = 0; i < zl; ++i) hash = (hash ^ z[zo + i]) * 0x9e3779b97f4a7c15L;
        hash ^= hash >>> 33;
        hash *= 0xc4ceb9fe1a85ec53L;
        return (int) (hash ^ (hash >>> 32));
    }

    private void grow() {
        long[][] oldKeys = this.keys;
        int[] oldValues = this.values;
        byte[] oldLengths = this.xLengths;
        this.keys = new long[oldKeys.length * 2][];
        this.values = new int[this.keys.length];
        this.xLengths = new byte[this.keys.length];
        for (int i = 0; i < oldKeys.length; ++i) {
            long[] key = oldKeys[i];
            if (key == null)
                continue;
            int xl = oldLengths[i];
            int slot = hash(key, xl, key, xl, key.length - xl) & (this.keys.length - 1);
            while (this.keys[slot] != null) slot = (slot + 1) & (this.keys.length - 1);
            this.keys[slot] = key;
            this.values[slot] = oldValues[i];
            this.xLengths[slot] = oldLengths[i];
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
