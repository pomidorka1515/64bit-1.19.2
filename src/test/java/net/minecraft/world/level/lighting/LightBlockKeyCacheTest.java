package net.minecraft.world.level.lighting;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LightBlockKeyCacheTest {
    private static volatile BlockPos sink;

    @Test
    void collidingSectionsKeepTheirPagesAndEvictionNeverMutatesKeys() {
        LightBlockKeyCache cache = new LightBlockKeyCache();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        List<BlockPos> positions = new ArrayList<>();
        for (long x = 0; positions.size() < 5; ++x) {
            long hash = x * 0x9e3779b97f4a7c15L;
            if (((int) (hash ^ (hash >>> 32)) & 63) == 0) positions.add(new BlockPos(x << 4, 0, 0));
        }
        BlockPos[] keys = new BlockPos[4];
        for (int i = 0; i < 4; ++i) keys[i] = cache.immutable(cursor.set(positions.get(i)));
        for (int repeat = 0; repeat < 100; ++repeat) {
            for (int i = 0; i < 4; ++i) assertSame(keys[i], cache.immutable(cursor.set(positions.get(i))));
        }
        cache.immutable(cursor.set(positions.get(4)));
        cursor.set(100, 200, 300);
        for (int i = 0; i < 4; ++i) assertEquals(positions.get(i), keys[i]);
        assertNull(cache.immutable(null));
    }

    @Test
    void highLimbsAndLocalAddressesNeverAlias() {
        LightBlockKeyCache cache = new LightBlockKeyCache();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.MIN, Int1088.MAX,
                Int1088.ONE.shiftLeftSaturated(160), Int1088.ONE.shiftLeftSaturated(1024).negate()}) {
            for (int local = 0; local < 4096; ++local) {
                BlockPos expected = new BlockPos(base, 0, base).offset(local >> 8, local & 15, local >> 4 & 15);
                BlockPos actual = cache.immutable(cursor.set(expected));
                assertEquals(expected, actual);
                assertSame(actual, cache.immutable(cursor));
                assertSame(actual, cache.immutable(actual));
            }
        }
    }

    @Test
    void warmedLightingPageLookupsAllocateNoPositionsOrCoordinates() {
        var bean = ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        var allocations = (com.sun.management.ThreadMXBean) bean;
        org.junit.jupiter.api.Assumptions.assumeTrue(allocations.isThreadAllocatedMemorySupported());
        allocations.setThreadAllocatedMemoryEnabled(true);
        LightBlockKeyCache cache = new LightBlockKeyCache();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos base = new BlockPos(Int1088.ONE.shiftLeftSaturated(1024), 32, Int1088.MIN);
        for (int i = 0; i < 200000; ++i) sink = cache.immutable(cursor.setWithOffset(base, i & 15, i >> 4 & 15, i >> 8 & 15));
        long thread = Thread.currentThread().getId();
        long before = allocations.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 200000; ++i) sink = cache.immutable(cursor.setWithOffset(base, i & 15, i >> 4 & 15, i >> 8 & 15));
        long bytes = allocations.getThreadAllocatedBytes(thread) - before;
        assertTrue(bytes < 4096, "Warmed lighting key lookups allocated " + bytes + " bytes");
    }
}
