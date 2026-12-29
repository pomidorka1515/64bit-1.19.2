package net.minecraft.client.multiplayer;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Int1088;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

class BiomeLookupAllocationTest {
    private static volatile long sink;

    @Test
    void loadedClientBiomePathDoesNotAllocateAtAnyWidth() throws Exception {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (!bean.isThreadAllocatedMemoryEnabled())
            bean.setThreadAllocatedMemoryEnabled(true);
        for (Int1088 anchor : new Int1088[] {Int1088.fromLong(-12345), Int1088.fromLong(12345), Int1088.ONE.shiftLeftSaturated(160), Int1088.ONE.shiftLeftSaturated(1024).negate()}) {
            Fixture fixture = fixture(anchor);
            Int1088 block = anchor.shiftLeftSaturated(4).addSaturated(8);
            BlockPos pos = new BlockPos(block, 64, block);
            BlockPos.MutableBlockPos mutable =
                    new BlockPos.MutableBlockPos(block, 64, block) {
                        @Override
                        public Int1088 getX() {
                            throw new AssertionError("boxed X");
                        }

                        @Override
                        public Int1088 getZ() {
                            throw new AssertionError("boxed Z");
                        }
                    };
            for (BlockPos sample : new BlockPos[] {pos, mutable}) {
                for (int i = 0; i < 30000; ++i) fixture.level.getBiome(sample);
                long thread = Thread.currentThread().getId();
                // Other tests load subclasses and invalidate compiled lookup paths.
                // Let tiered compilation settle, requiring three consecutive clean
                // batches rather than treating a fixed iteration count as warmup.
                long allocated = 0;
                int stable = 0;
                for (int attempt = 0; attempt < 10 && stable < 3; ++attempt) {
                    for (int i = 0; i < 30000; ++i) fixture.level.getBiome(sample);
                    long before = bean.getThreadAllocatedBytes(thread);
                    for (int i = 0; i < 10000; ++i) fixture.level.getBiome(sample);
                    allocated = bean.getThreadAllocatedBytes(thread) - before;
                    stable = allocated <= 1024 ? stable + 1 : 0;
                }
                assertEquals(3, stable, "biome lookup allocation did not stabilize");
                assertTrue(allocated <= 1024, "bytes per 10000 lookups: " + allocated);
            }
            assertTrue(fixture.chunk.samples > 0);
            sink = fixture.chunk.samples;
        }
    }

    @Test
    void borrowedChunkLookupRejectsUpperLimbAliasesAndOutOfRangeChunks() throws Exception {
        Int1088 anchor = Int1088.ONE.shiftLeftSaturated(1024).addSaturated(123);
        Fixture fixture = fixture(anchor);
        long[] x = new long[Int1088.LIMBS], z = new long[Int1088.LIMBS];
        anchor.copyFixed(x, 0);
        anchor.copyFixed(z, 0);
        assertSame(fixture.chunk, fixture.cache.getChunk(x, anchor.limbCount(), z, anchor.limbCount(), ChunkStatus.BIOMES, false));
        // Same low word and same ring slot, but a different full-width identity.
        Int1088 alias = anchor.addSaturated(Int1088.fromLong(11).shiftLeftSaturated(64));
        alias.copyFixed(x, 0);
        assertNull(fixture.cache.getChunk(x, alias.limbCount(), z, anchor.limbCount(), ChunkStatus.BIOMES, false));
        anchor.copyFixed(x, 0);
        fixture.cache.updateViewCenter(anchor.addSaturated(100), anchor);
        assertNull(fixture.cache.getChunk(x, anchor.limbCount(), z, anchor.limbCount(), ChunkStatus.BIOMES, false));
    }

    private static Fixture fixture(Int1088 anchor) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        var unsafe = (Unsafe) field.get(null);
        ClientLevel level = (ClientLevel) unsafe.allocateInstance(ClientLevel.class);
        ClientChunkCache cache = (ClientChunkCache) unsafe.allocateInstance(ClientChunkCache.class);
        SampleChunk chunk = (SampleChunk) unsafe.allocateInstance(SampleChunk.class);
        set(ChunkAccess.class, chunk, "chunkPos", new ChunkPos(anchor, anchor));
        set(ChunkAccess.class, chunk, "levelHeightAccessor", LevelHeightAccessor.create(64, 16));
        set(ChunkAccess.class, chunk, "sections", new LevelChunkSection[] {new LevelChunkSection(4, BuiltinRegistries.BIOME)});
        cache.storage = cache.new Storage(5);
        cache.updateViewCenter(anchor, anchor);
        cache.storage.chunks.set(cache.storage.getIndex(anchor, anchor), chunk);
        set(ClientLevel.class, level, "chunkSource", cache);
        set(Level.class, level, "biomeManager", new BiomeManager(level, 1234));
        return new Fixture(level, cache, chunk);
    }

    private static void set(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private record Fixture(ClientLevel level, ClientChunkCache cache, SampleChunk chunk) {}

    private static class SampleChunk extends LevelChunk {
        long samples;

        private SampleChunk() {
            super(null, ChunkPos.ZERO);
        }

        @Override
        public Holder<Biome> getNoiseBiome(long x, int y, long z) {
            ++samples;
            return super.getNoiseBiome(x, y, z);
        }

        @Override
        public Holder<Biome> getNoiseBiome(Int1088 x, int y, Int1088 z) {
            throw new AssertionError("boxed palette coordinates");
        }
    }
}
