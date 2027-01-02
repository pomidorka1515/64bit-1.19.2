package net.minecraft.client.multiplayer;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

class ClientChunkCacheLookupTest {
    private static volatile long lookupSink;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void fusedIndicesMatchAbsoluteModuloIncludingCarriesAndEndpoints() throws Exception {
        ClientChunkCache cache = cache();
        for (Int1088 center : centers()) {
            cache.storage = cache.new Storage(5);
            cache.updateViewCenter(center, center);
            for (int dx = -6; dx <= 6; ++dx) {
                for (int dz = -6; dz <= 6; ++dz) {
                    Int1088 x = center.addSaturated(dx), z = center.addSaturated(dz);
                    boolean inRange = ClientChunkCache.inTrackingRange(x, z, center, center, 5);
                    int expected = inRange ? cache.storage.getIndex(x, z) : -1;
                    assertEquals(expected, cache.storage.getIndexIfInRange(x, z));
                    long[] xWords = words(x), zWords = words(z);
                    assertEquals(expected, cache.storage.getIndexIfInRange(xWords, x.limbCount(), zWords, z.limbCount()));
                    if (x.fitsLong() && z.fitsLong()) {
                        assertEquals(expected, cache.storage.getIndexIfInRange(x.lowLimb(), z.lowLimb()));
                    }
                }
            }
            for (Int1088 distant : centers()) {
                if (!ClientChunkCache.inTrackingRange(distant, distant, center, center, 5)) {
                    assertEquals(-1, cache.storage.getIndexIfInRange(distant, distant));
                    assertEquals(-1, cache.storage.getIndexIfInRange(words(distant), distant.limbCount(), words(distant), distant.limbCount()));
                }
            }
        }
    }

    @Test
    void lookupObservesSlotReplacementUnloadMovementResizeAndLoadFallback() throws Exception {
        for (Int1088 center : centers()) {
            // ChunkPos clamps to block-addressable chunk bounds.
            if (!WorldBounds.clampChunk(center).equals(center)) continue;
            ClientChunkCache cache = cache();
            cache.storage = cache.new Storage(5);
            cache.updateViewCenter(center, center);
            LevelChunk chunk = chunk(center, center);
            int index = cache.storage.getIndex(center, center);
            cache.storage.chunks.set(index, chunk);
            assertLookup(cache, center, center, chunk);

            LevelChunk replacement = chunk(center, center);
            cache.storage.chunks.set(index, replacement);
            assertLookup(cache, center, center, replacement);
            cache.storage.chunks.set(index, null);
            assertLookup(cache, center, center, null);

            // A different full-width identity can occupy the same ring slot.
            Int1088 alias = center.signum() < 0 ? center.addSaturated(11) : center.addSaturated(-11);
            cache.storage.chunks.set(index, chunk(alias, center));
            assertLookup(cache, center, center, null);
            cache.storage.chunks.set(index, chunk);

            cache.updateViewRadius(8);
            assertLookup(cache, center, center, chunk);
            cache.updateViewRadius(2);
            assertLookup(cache, center, center, chunk);

            Int1088 moved = center.signum() < 0 ? center.addSaturated(100) : center.addSaturated(-100);
            cache.updateViewCenter(moved, moved);
            assertLookup(cache, center, center, null);
            cache.updateViewCenter(center, center);
            assertLookup(cache, center, center, chunk);
        }
    }

    @Test
    void blockLookupHandlesCarriesAndRejectsAliasedCentersAndSlots() throws Exception {
        ClientChunkCache cache = cache();
        cache.storage = cache.new Storage(5);
        for (Int1088 center : centers()) {
            if (!WorldBounds.isValidChunk(center, center)) continue;
            cache.updateViewCenter(center, center);
            for (int offset = -6; offset <= 6; ++offset) {
                Int1088 x = WorldBounds.addChunkOffset(center, offset);
                Int1088 z = WorldBounds.addChunkOffset(center, -offset);
                BlockPos block = new BlockPos(WorldBounds.chunkToBlock(x).addSaturated(15), 64, WorldBounds.chunkToBlock(z));
                LevelChunk loaded = chunk(x, z);
                int index = cache.storage.getIndex(x, z);
                cache.storage.chunks.set(index, loaded);
                LevelChunk expected = cache.getChunk(x, z, ChunkStatus.FULL, false);
                assertSame(expected, cache.getChunkAt(block, false));
                assertSame(expected != null ? expected : cache.getChunk(x, z, ChunkStatus.FULL, true), cache.getChunkAt(block.mutable(), true));
                cache.storage.chunks.set(index, null);
            }
        }

        Int1088 far = Int1088.fromLong(11).shiftLeftSaturated(64);
        BlockPos ordinary = new BlockPos(0, 0, 0);
        BlockPos distant = new BlockPos(WorldBounds.chunkToBlock(far), 0, Int1088.ZERO);
        LevelChunk ordinaryChunk = chunk(Int1088.ZERO, Int1088.ZERO);
        cache.updateViewCenter(Int1088.ZERO, Int1088.ZERO);
        cache.storage.chunks.set(0, ordinaryChunk);
        assertNull(cache.getChunkAt(distant, false));
        cache.updateViewCenter(far, Int1088.ZERO);
        assertNull(cache.getChunkAt(ordinary, false));
        LevelChunk distantChunk = chunk(far, Int1088.ZERO);
        cache.storage.chunks.set(0, distantChunk);
        assertSame(distantChunk, cache.getChunkAt(distant, false));
        assertNull(cache.getChunkAt(ordinary, false));
    }

    @Test
    void movingBlockCursorChunkLookupsDoNotAllocate() throws Exception {
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        ClientChunkCache cache = cache();
        cache.storage = cache.new Storage(5);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos() {
            @Override
            public Int1088 getX() {
                throw new AssertionError("boxed X");
            }

            @Override
            public Int1088 getZ() {
                throw new AssertionError("boxed Z");
            }
        };
        for (Int1088 center : new Int1088[] {Int1088.fromLong(250_000), Int1088.ONE.shiftLeftSaturated(1024), WorldBounds.MAX_CHUNK}) {
            cache.updateViewCenter(center, center);
            cache.storage.chunks.set(cache.storage.getIndex(center, center), chunk(center, center));
            Int1088 block = WorldBounds.chunkToBlock(center);
            for (int i = 0; i < 4; ++i) exerciseBlockLookup(cache, cursor, block);
            long thread = Thread.currentThread().getId();
            long before = bean.getThreadAllocatedBytes(thread);
            exerciseBlockLookup(cache, cursor, block);
            long bytes = bean.getThreadAllocatedBytes(thread) - before;
            assertTrue(bytes <= 1024, "bytes per 65536 block lookups: " + bytes);
            assertEquals(32768L, lookupSink);
        }
    }

    private static void exerciseBlockLookup(ClientChunkCache cache, BlockPos.MutableBlockPos cursor, Int1088 block) {
        long hits = 0;
        for (int i = 0; i < 65536; ++i) {
            cursor.set(block, 64, block).move((i & 31) - 16, 0, i >> 5 & 15);
            if (cache.getChunkAt(cursor, false) != null) ++hits;
        }
        lookupSink = hits;
    }

    private static void assertLookup(ClientChunkCache cache, Int1088 x, Int1088 z, LevelChunk expected) {
        assertSame(expected, cache.getChunk(x, z, ChunkStatus.FULL, false));
        assertSame(expected == null ? cache.getChunk(1234567L, 7654321L, ChunkStatus.FULL, true) : expected,
                cache.getChunk(x, z, ChunkStatus.BIOMES, true));
        assertSame(expected, cache.getChunk(words(x), x.limbCount(), words(z), z.limbCount(), ChunkStatus.FULL, false));
        if (x.fitsLong() && z.fitsLong()) {
            assertSame(expected, cache.getChunk(x.lowLimb(), z.lowLimb(), ChunkStatus.FULL, false));
        }
    }

    static Int1088[] centers() {
        return new Int1088[] {Int1088.ZERO, Int1088.fromLong(-12345), Int1088.fromLong(Long.MIN_VALUE),
                Int1088.fromLong(Long.MAX_VALUE), Int1088.of(-1, 7), Int1088.of(0, -7),
                Int1088.ONE.shiftLeftSaturated(160), Int1088.ONE.shiftLeftSaturated(512).negate(),
                Int1088.ONE.shiftLeftSaturated(1024), WorldBounds.MIN_CHUNK, WorldBounds.MAX_CHUNK, Int1088.MIN, Int1088.MAX};
    }

    static ClientChunkCache cache() throws Exception {
        ClientChunkCache cache = (ClientChunkCache) unsafe().allocateInstance(ClientChunkCache.class);
        set(ClientChunkCache.class, cache, "emptyChunk", chunk(Int1088.ZERO, Int1088.ZERO));
        return cache;
    }

    static LevelChunk chunk(Int1088 x, Int1088 z) throws Exception {
        LevelChunk chunk = (LevelChunk) unsafe().allocateInstance(LevelChunk.class);
        set(ChunkAccess.class, chunk, "chunkPos", new ChunkPos(x, z));
        return chunk;
    }

    static long[] words(Int1088 coordinate) {
        long[] words = new long[Int1088.LIMBS];
        coordinate.copyFixed(words, 0);
        return words;
    }

    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (Unsafe) field.get(null);
    }

    private static void set(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
