package net.minecraft.world.level;

import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import net.minecraft.core.Int1088;
import net.minecraft.core.Int1088Math;

/** Insertion-ordered chunk map with borrowed-coordinate, allocation-free reads. */
public class ChunkPosLinkedMap<V> extends Object2ObjectLinkedOpenHashMap<ChunkPos, V> {
    public ChunkPosLinkedMap() {
        super();
    }

    public ChunkPosLinkedMap(int expected, float loadFactor) {
        super(expected, loadFactor);
    }

    /** Removes the stored key, preserving fastutil's linked order and shift bookkeeping. */
    public V remove(Int1088 x, Int1088 z) {
        int slot = HashCommon.mix(ChunkPos.hash(x, z)) & this.mask;
        Object[] keys = this.key;
        ChunkPos current;
        while ((current = (ChunkPos) keys[slot]) != null) {
            if (current.equals(x, z))
                return super.remove(current);
            slot = (slot + 1) & this.mask;
        }
        return this.defRetValue;
    }

    public V get(Int1088 x, Int1088 z) {
        int slot = HashCommon.mix(ChunkPos.hash(x, z)) & this.mask;
        Object[] keys = this.key;
        ChunkPos current;
        while ((current = (ChunkPos) keys[slot]) != null) {
            if (current.equals(x, z))
                return this.value[slot];
            slot = (slot + 1) & this.mask;
        }
        return this.defRetValue;
    }

    public V get(long x, long z) {
        int slot = HashCommon.mix(ChunkPos.hash(x, z)) & this.mask;
        Object[] keys = this.key;
        ChunkPos current;
        while ((current = (ChunkPos) keys[slot]) != null) {
            if (current.equals(x, z))
                return this.value[slot];
            slot = (slot + 1) & this.mask;
        }
        return this.defRetValue;
    }

    public V get(long[] x, int xl, long[] z, int zl) {
        int hash = xl == 1 && zl == 1 ? ChunkPos.hash(x[0], z[0]) : Int1088Math.hashXZ(x, 0, xl) ^ Integer.rotateLeft(Int1088Math.hashXZ(z, 0, zl), 16);
        int slot = HashCommon.mix(hash) & this.mask;
        Object[] keys = this.key;
        ChunkPos current;
        while ((current = (ChunkPos) keys[slot]) != null) {
            if (current.equals(x, xl, z, zl))
                return this.value[slot];
            slot = (slot + 1) & this.mask;
        }
        return this.defRetValue;
    }

    @Override
    public ChunkPosLinkedMap<V> clone() {
        return (ChunkPosLinkedMap<V>) super.clone();
    }
}
