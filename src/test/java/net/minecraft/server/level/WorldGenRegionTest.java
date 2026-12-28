package net.minecraft.server.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Int1088;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldBounds;
import org.junit.jupiter.api.Test;

class WorldGenRegionTest {
    private static volatile long lookupChecksum;

    @Test
    void primitiveLookupHandlesSignedLongBoundariesWithoutMaterializingAxes() {
        Int1088[] origins = {Int1088.fromLong(Long.MIN_VALUE).addSaturated(-16),
                Int1088.fromLong(Long.MAX_VALUE).addSaturated(-31), Int1088.fromLong(-32)};
        for (Int1088 origin : origins) {
            ChunkPos center = new ChunkPos(origin.shiftRight(4), origin.shiftRight(4));
            var lookup = new WorldGenRegion.BlockLookup(center,
                    new ChunkPos(center.x().addSaturated(-1), center.z().addSaturated(-1)),
                    new ChunkPos(center.x().addSaturated(1), center.z().addSaturated(1)), 3);
            for (long delta = -32; delta <= 32; ++delta) {
                Int1088 value = origin.addSaturated(delta);
                if (!value.fitsLong()) continue;
                BlockPos primitive = new BlockPos(value.lowLimb(), 0, value.lowLimb());
                BlockPos boxed = new BlockPos(value, 0, value);
                assertEquals(lookup.index(boxed), lookup.index(primitive));
            }
        }
    }

    @Test
    void wideBlockLookupAllocatesNothingInTheHotLoop() {
        ChunkPos center = new ChunkPos(Int1088.ONE.shiftLeftSaturated(1024), Int1088.ONE.shiftLeftSaturated(160).negate());
        var lookup = new WorldGenRegion.BlockLookup(center,
                new ChunkPos(center.x().addSaturated(-8), center.z().addSaturated(-8)),
                new ChunkPos(center.x().addSaturated(8), center.z().addSaturated(8)), 17);
        BlockPos[] positions = new BlockPos[4096];
        for (int i = 0; i < positions.length; ++i)
            positions[i] = new BlockPos(center.getBlockX((i & 255) - 128), i & 255,
                    center.getBlockZ((i >>> 4 & 255) - 128));
        for (int repeat = 0; repeat < 100; ++repeat) lookupChecksum = sumLookup(lookup, positions);
        var memory = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().getId();
        // Initialize management/JIT paths before measuring.
        memory.getThreadAllocatedBytes(thread);
        long before = memory.getThreadAllocatedBytes(thread);
        long start = System.nanoTime();
        for (int repeat = 0; repeat < 256; ++repeat) lookupChecksum = sumLookup(lookup, positions);
        long elapsed = System.nanoTime() - start;
        long allocated = memory.getThreadAllocatedBytes(thread) - before;
        assertEquals(0, allocated, "region lookup must not allocate coordinates or temporary keys");
        System.out.printf("WorldGenRegion wide lookup: %.2f ns/probe, %d bytes%n", elapsed / (256.0 * positions.length), allocated);
        for (int repeat = 0; repeat < 30; ++repeat) lookupChecksum = sumOldLookup(center, positions);
        before = memory.getThreadAllocatedBytes(thread);
        start = System.nanoTime();
        for (int repeat = 0; repeat < 256; ++repeat) lookupChecksum = sumOldLookup(center, positions);
        elapsed = System.nanoTime() - start;
        allocated = memory.getThreadAllocatedBytes(thread) - before;
        System.out.printf("WorldGenRegion old lookup: %.2f ns/probe, %d bytes%n", elapsed / (256.0 * positions.length), allocated);
    }

    private static long sumLookup(WorldGenRegion.BlockLookup lookup, BlockPos[] positions) {
        long sum = 0;
        for (BlockPos pos : positions) sum += lookup.index(pos);
        return sum;
    }

    private static long sumOldLookup(ChunkPos center, BlockPos[] positions) {
        long sum = 0;
        for (BlockPos pos : positions)
            sum += WorldGenRegion.getChunkIndex(center, 17, pos.getX().shiftRight(4), pos.getZ().shiftRight(4));
        return sum;
    }

    @Test
    void reportedCrashCoordinatesSelectTheCenterNotItsWesternNeighbor() {
        assertCacheLookups(new ChunkPos(-576460752303423481L, 576460752303423476L), 8);
    }

    @Test
    void clampedWindowsKeepCorrectIndicesAtEveryEdgeAndCorner() {
        Int1088[] coordinates = {WorldBounds.MIN_CHUNK, WorldBounds.addChunkOffset(WorldBounds.MIN_CHUNK, 1L),
                WorldBounds.addChunkOffset(WorldBounds.MIN_CHUNK, 7L), Int1088.ZERO,
                WorldBounds.addChunkOffset(WorldBounds.MAX_CHUNK, -7L),
                WorldBounds.addChunkOffset(WorldBounds.MAX_CHUNK, -1L), WorldBounds.MAX_CHUNK};
        for (Int1088 x : coordinates) {
            for (Int1088 z : coordinates) {
                assertCacheLookups(new ChunkPos(x, z), 8);
            }
        }
    }

    @Test
    void ordinaryAndSingleChunkWindowsKeepTheirExistingIndices() {
        for (int radius : new int[] {0, 1, 2, 8}) {
            assertCacheLookups(new ChunkPos(0L, 0L), radius);
            assertCacheLookups(new ChunkPos(1L << 54, -(1L << 54)), radius);
            assertCacheLookups(new ChunkPos(Int1088.ONE.shiftLeftSaturated(1024), Int1088.ONE.shiftLeftSaturated(1024).negate()), radius);
        }
    }

    private static void assertCacheLookups(ChunkPos center, int radius) {
        int size = radius * 2 + 1;
        // Match ChunkMap.getChunkRangeFuture: out-of-world slots are clamped,
        // not removed, so the same edge chunk can occupy several slots.
        List<ChunkPos> cache = new ArrayList<>();
        for (int dz = -radius; dz <= radius; ++dz) {
            for (int dx = -radius; dx <= radius; ++dx) {
                cache.add(new ChunkPos(WorldBounds.addChunkOffset(center.x(), dx),
                        WorldBounds.addChunkOffset(center.z(), dz)));
            }
        }

        var lookup = new WorldGenRegion.BlockLookup(center, cache.get(0), cache.get(cache.size() - 1), size);
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        for (ChunkPos requested : cache) {
            int expected = WorldGenRegion.getChunkIndex(center, size, requested.x(), requested.z());
            for (int x : new int[] {0, 15}) for (int z : new int[] {0, 15}) {
                BlockPos block = new BlockPos(requested.getBlockX(x), 12, requested.getBlockZ(z));
                assertEquals(expected, lookup.index(block));
                assertEquals(expected, lookup.index(mutable.set(block)));
            }
        }
        ChunkPos first = cache.get(0), last = cache.get(cache.size() - 1);
        if (!first.x().equals(WorldBounds.MIN_CHUNK))
            assertEquals(-1, lookup.index(new BlockPos(first.getMinBlockX().addSaturated(-1), 0, center.getMinBlockZ())));
        if (!last.z().equals(WorldBounds.MAX_CHUNK))
            assertEquals(-1, lookup.index(new BlockPos(center.getMinBlockX(), 0, last.getMaxBlockZ().addSaturated(1))));
        // Same low word, different high limbs must not alias a region entry.
        Int1088 alias = center.getMinBlockX().xor(Int1088.ONE.shiftLeftSaturated(512));
        assertEquals(-1, lookup.index(new BlockPos(alias, 0, center.getMinBlockZ())));

        assertEquals(cache.size() / 2,
                WorldGenRegion.getChunkIndex(center, size, center.x(), center.z()),
                "the center must use its own slot with the required generation status");
        for (ChunkPos requested : cache) {
            int index = WorldGenRegion.getChunkIndex(center, size, requested.x(), requested.z());
            assertTrue(index >= 0 && index < cache.size());
            assertEquals(requested, cache.get(index), "wrong chunk in window centered at " + center);
            // Edge duplicates must select the slot nearest the center: that
            // slot has the strongest scheduled generation-status dependency.
            int dx = Math.toIntExact(WorldBounds.signedDifferenceAsLong(requested.x(), center.x()));
            int dz = Math.toIntExact(WorldBounds.signedDifferenceAsLong(requested.z(), center.z()));
            assertEquals((dz + radius) * size + dx + radius, index);
        }
    }
}
