package net.minecraft.world.level.lighting;

import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;

/** Thread-confined level map and FIFO priority queues sharing pooled entries.
 * Buckets never shrink or rehash; collision chains also link entries, not allocations.
 */
final class LightUpdateQueue<T> {
    static final class Entry<T> {
        T key;
        T reusableKey;
        int level;
        int queue = -1;
        int hash;
        Entry<T> bucketNext;
        Entry<T> previous;
        Entry<T> next;
    }

    private final Entry<T>[] buckets;
    private final Entry<T>[] first;
    private final Entry<T>[] last;
    private Entry<T> free;
    private int size;
    private final Supplier<T> keyFactory;

    @SuppressWarnings("unchecked")
    LightUpdateQueue(int levels, int capacity, Supplier<T> keyFactory) {
        this.keyFactory = keyFactory;
        int buckets = 16;
        while (buckets < capacity && buckets < (1 << 30)) buckets <<= 1;
        this.buckets = new Entry[buckets];
        this.first = new Entry[levels];
        this.last = new Entry[levels];
        // Capacity sizes the hash table, not the live frontier. Creating every
        // full-width key here costs megabytes even for a single sky column.
        // acquire() grows the retained pool only to its actual high-water mark.
    }

    private int hash(T key) {
        if (key instanceof BlockPos pos) {
            // A lighting frontier is spatially local. Hash its changing low
            // words, not all 34 coordinate limbs for every edge. Full equality
            // still distinguishes arbitrary distant positions and world edges.
            long hash = pos.xLow() * 0x9e3779b97f4a7c15L
                    + pos.zLow() * 0xc2b2ae3d27d4eb4fL
                    + pos.getY() * 0x165667b19e3779f9L;
            hash ^= hash >>> 32;
            return (int) hash;
        }
        int hash = Objects.hashCode(key);
        return hash ^ (hash >>> 16);
    }

    Entry<T> get(T key) {
        int hash = this.hash(key);
        for (Entry<T> entry = this.buckets[hash & (this.buckets.length - 1)]; entry != null; entry = entry.bucketNext) {
            if (entry.hash == hash && Objects.equals(key, entry.key))
                return entry;
        }
        return null;
    }

    int level(T key) {
        Entry<T> entry = this.get(key);
        return entry == null ? 255 : entry.level;
    }

    Entry<T> acquire() {
        Entry<T> entry = this.free;
        if (entry == null) {
            // Only a new concurrent high-water mark grows the pool.
            entry = new Entry<>();
            entry.reusableKey = this.keyFactory.get();
            return entry;
        }
        this.free = entry.next;
        entry.next = null;
        return entry;
    }

    void insert(Entry<T> entry) {
        entry.hash = this.hash(entry.key);
        int bucket = entry.hash & (this.buckets.length - 1);
        entry.bucketNext = this.buckets[bucket];
        this.buckets[bucket] = entry;
        ++this.size;
    }

    void enqueue(Entry<T> entry, int queue) {
        if (entry.queue == queue)
            return; // Updating a pending level must not change FIFO order.
        if (entry.queue >= 0)
            this.unlink(entry);
        entry.queue = queue;
        entry.previous = this.last[queue];
        if (entry.previous == null)
            this.first[queue] = entry;
        else
            entry.previous.next = entry;
        this.last[queue] = entry;
    }

    void unlink(Entry<T> entry) {
        int queue = entry.queue;
        if (entry.previous == null)
            this.first[queue] = entry.next;
        else
            entry.previous.next = entry.next;
        if (entry.next == null)
            this.last[queue] = entry.previous;
        else
            entry.next.previous = entry.previous;
        entry.previous = entry.next = null;
        entry.queue = -1;
    }

    void remove(Entry<T> entry) {
        if (entry.queue >= 0)
            this.unlink(entry);
        int bucket = entry.hash & (this.buckets.length - 1);
        Entry<T> previous = null;
        for (Entry<T> current = this.buckets[bucket]; current != entry; current = current.bucketNext) previous = current;
        if (previous == null)
            this.buckets[bucket] = entry.bucketNext;
        else
            previous.bucketNext = entry.bucketNext;
        entry.bucketNext = null;
        --this.size;
    }

    void release(Entry<T> entry) {
        entry.key = null;
        entry.next = this.free;
        this.free = entry;
    }

    Entry<T> first(int queue) {
        return this.first[queue];
    }

    boolean isEmpty(int queue) {
        return this.first[queue] == null;
    }

    int size() {
        return this.size;
    }
}
