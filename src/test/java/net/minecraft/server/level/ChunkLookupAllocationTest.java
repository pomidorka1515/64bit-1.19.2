package net.minecraft.server.level;

import com.mojang.datafixers.util.Either;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.util.concurrent.CompletableFuture;
import net.minecraft.SharedConstants;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ChunkPosLinkedMap;
import net.minecraft.world.level.chunk.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChunkLookupAllocationTest {
    private static volatile ChunkAccess sink;

    @Test
    void loadedUnloadedAndCacheMissQueriesDoNotAllocate() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        var unsafe = (sun.misc.Unsafe) field.get(null);
        ServerChunkCache cache = (ServerChunkCache) unsafe.allocateInstance(ServerChunkCache.class);
        ServerLevel level = (ServerLevel) unsafe.allocateInstance(TestLevel.class);
        ChunkMap map = (ChunkMap) unsafe.allocateInstance(ChunkMap.class);
        ChunkPosLinkedMap<ChunkHolder> visible = new ChunkPosLinkedMap<>();
        set(cache, ServerChunkCache.class, "mainThread", Thread.currentThread());
        set(cache, ServerChunkCache.class, "level", level);
        set(cache, ServerChunkCache.class, "chunkMap", map);
        set(cache, ServerChunkCache.class, "lastChunkPos", new ChunkPos[4]);
        set(cache, ServerChunkCache.class, "lastChunkStatus", new ChunkStatus[4]);
        set(cache, ServerChunkCache.class, "lastChunk", new ChunkAccess[4]);
        set(map, ChunkMap.class, "visibleChunkMap", visible);
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        bean.setThreadAllocatedMemoryEnabled(true);
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.ONE.shiftLeftSaturated(160),
                Int1088.ONE.shiftLeftSaturated(1024).negate()}) {
            Int1088[] xs = new Int1088[16];
            long[][] limbs = new long[16][Int1088.LIMBS];
            for (int i = 0; i < xs.length; ++i) {
                xs[i] = base.addSaturated(i);
                xs[i].copyFixed(limbs[i], 0);
                ChunkPos pos = new ChunkPos(xs[i], base);
                LevelChunk chunk = (LevelChunk) unsafe.allocateInstance(LevelChunk.class);
                set(chunk, ChunkAccess.class, "chunkPos", pos);
                Holder holder = (Holder) unsafe.allocateInstance(Holder.class);
                holder.future = CompletableFuture.completedFuture(Either.left(chunk));
                visible.put(pos, holder);
            }
            long[] z = new long[Int1088.LIMBS];
            base.copyFixed(z, 0);
            Int1088 missing = base.addSaturated(1000);
            for (int i = 0; i < 200000; ++i) {
                int n = i & 15;
                sink = cache.getChunkNow(xs[n], base, ChunkStatus.FULL);
                sink = cache.getChunkNow(limbs[n], xs[n].limbCount(), z, base.limbCount(), ChunkStatus.FULL);
                sink = cache.getChunkNow(missing, base, ChunkStatus.FULL);
                if (base.fitsLong()) sink = cache.getChunkNow(xs[n].lowLimb(), base.lowLimb());
            }
            // Let the lookup shapes reach steady state before taking the allocation
            // sample.  The first compilation/deoptimization of a hot overload can
            // otherwise be charged to the sample and make this zero-allocation
            // regression test order-dependent.
            for (int i = 0; i < 10000; ++i) {
                int n = i & 15;
                sink = cache.getChunkNow(xs[n], base, ChunkStatus.FULL);
                sink = cache.getChunkNow(limbs[n], xs[n].limbCount(), z, base.limbCount(), ChunkStatus.FULL);
                sink = cache.getChunkNow(missing, base, ChunkStatus.FULL);
                if (base.fitsLong()) sink = cache.getChunkNow(xs[n].lowLimb(), base.lowLimb());
            }
            long before = bean.getThreadAllocatedBytes(Thread.currentThread().getId());
            for (int i = 0; i < 100000; ++i) {
                int n = i & 15;
                sink = cache.getChunkNow(xs[n], base, ChunkStatus.FULL);
                sink = cache.getChunkNow(limbs[n], xs[n].limbCount(), z, base.limbCount(), ChunkStatus.FULL);
                sink = cache.getChunkNow(missing, base, ChunkStatus.FULL);
                if (base.fitsLong()) sink = cache.getChunkNow(xs[n].lowLimb(), base.lowLimb());
            }
            long bytes = bean.getThreadAllocatedBytes(Thread.currentThread().getId()) - before;
            System.out.printf("chunk now hits + misses limbs=%d: %.2f B/iteration%n", base.limbCount(), bytes / 100000.0);
            assertTrue(bytes < 100000 * 2L, "chunk lookup allocations: " + bytes);
            assertNull(cache.getChunkNow(missing, base, ChunkStatus.FULL));
            assertNotNull(cache.getChunkNow(xs[0], base));
            assertNull(CompletableFuture.supplyAsync(() -> cache.getChunkNow(xs[0], base)).join());
            assertNull(CompletableFuture.supplyAsync(() -> cache.getChunkNow(0L, 0L)).join());
        }
    }

    private static void set(Object object, Class<?> owner, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    private static class Holder extends ChunkHolder {
        CompletableFuture<Either<ChunkAccess, ChunkLoadingFailure>> future;
        Holder() { super(null, 33, null, null, null, null); }
        @Override public CompletableFuture<Either<ChunkAccess, ChunkLoadingFailure>> getFutureIfPresent(ChunkStatus status) {
            return future;
        }
    }

    private static class TestLevel extends ServerLevel {
        TestLevel() { super(null, null, null, null, null, null, null, false, 0, null, false); }
        @Override public ProfilerFiller getProfiler() { return InactiveProfiler.INSTANCE; }
    }
}
