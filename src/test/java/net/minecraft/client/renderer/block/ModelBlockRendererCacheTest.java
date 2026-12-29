package net.minecraft.client.renderer.block;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class ModelBlockRendererCacheTest {
    private static volatile int allocationSink;

    @Test
    void cacheClearsReuseKeysWithoutAllocatingPerRebuild() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        ModelBlockRenderer.Cache cache = ModelBlockRenderer.CACHE.get();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        try {
            for (int i = 0; i < 30; ++i) allocationSink = rebuildCaches(cache, cursor);
            long thread = Thread.currentThread().getId();
            long before = bean.getThreadAllocatedBytes(thread);
            allocationSink = rebuildCaches(cache, cursor);
            long bytes = bean.getThreadAllocatedBytes(thread) - before;
            Assertions.assertTrue(bytes < 1024, "cache rebuilds allocated " + bytes + " bytes");
        } finally {
            cache.disable();
        }
    }

    private static int rebuildCaches(ModelBlockRenderer.Cache cache, BlockPos.MutableBlockPos cursor) {
        int sum = 0;
        for (int rebuild = 0; rebuild < 100; ++rebuild) {
            cache.disable();
            for (int i = 0; i < 150; ++i) {
                cursor.set(i, rebuild, -i);
                cache.cacheLightColor(cursor, i);
                sum += cache.getCachedLightColor(cursor);
            }
            // A duplicate after eviction must not recycle a key still in the map.
            cache.cacheLightColor(cursor, -1);
            sum += cache.getCachedLightColor(cursor);
        }
        return sum;
    }

    @Test
    void recycledKeysStayCorrectAcrossRepeatedEvictionAndDuplicateUpdates() {
        ModelBlockRenderer.Cache cache = ModelBlockRenderer.CACHE.get();
        cache.disable();
        try {
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            Int1088 base = Int1088.ONE.shiftLeftSaturated(1024);
            for (int i = 0; i < 2000; ++i) {
                cursor.set(base.addSaturated(i), 64, base.negate());
                cache.cacheLightColor(cursor, i);
                if (i % 7 == 0)
                    cache.cacheLightColor(cursor, -i);
                assertEquals(i % 7 == 0 ? -i : i, cache.getCachedLightColor(cursor));
                for (int j = Math.max(0, i - 50); j < i; ++j) {
                    cursor.set(base.addSaturated(j), 64, base.negate());
                    assertEquals(j % 7 == 0 ? -j : j, cache.getCachedLightColor(cursor));
                }
            }
            assertEquals(Integer.MAX_VALUE, cache.getCachedLightColor(new BlockPos(base, 64, base.negate())));
        } finally {
            cache.disable();
        }
    }

    @Test
    void cacheKeysRetainBothHighHalvesAndEndpointIdentity() {
        ModelBlockRenderer.Cache cache = ModelBlockRenderer.CACHE.get();
        cache.disable();
        try {
            BlockPos[] positions = {
                    new BlockPos(Int1088.ZERO, 64, Int1088.ZERO),
                    new BlockPos(Int1088.of(0, 1), 64, Int1088.ZERO),
                    new BlockPos(Int1088.ZERO, 64, Int1088.of(0, -1)),
                    new BlockPos(Int1088.MIN, 64, Int1088.MAX),
                    new BlockPos(Int1088.MAX, 64, Int1088.MIN)};
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            for (int i = 0; i < positions.length; ++i) {
                cursor.set(positions[i]);
                cache.cacheLightColor(cursor, i + 100);
            }
            cursor.set(12, 64, 12);
            for (int i = 0; i < positions.length; ++i) {
                assertEquals(i + 100, cache.getCachedLightColor(positions[i]));
            }
            assertEquals(Integer.MAX_VALUE, cache.getCachedLightColor(cursor));
        } finally {
            cache.disable();
        }
    }

    @Test
    void cacheKeysRemainStableWhenMutableInputMoves() {
        ModelBlockRenderer.Cache cache = ModelBlockRenderer.CACHE.get();
        cache.disable();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        for (int x = 0; x < 100; ++x) {
            cursor.set(x, 64, 0);
            cache.cacheLightColor(cursor, x);
        }

        cursor.set(200, 64, 0);

        assertEquals(0, cache.getCachedLightColor(new BlockPos(0, 64, 0)));
        assertEquals(50, cache.getCachedLightColor(new BlockPos(50, 64, 0)));
        assertEquals(99, cache.getCachedLightColor(new BlockPos(99, 64, 0)));
        assertEquals(Integer.MAX_VALUE, cache.getCachedLightColor(cursor));
        cache.disable();
    }
}
