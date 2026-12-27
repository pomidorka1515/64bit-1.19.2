package net.minecraft.world.level.lighting;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PositionKeyAllocationTest {
    private static volatile Object sink;

    @Test
    void sectionCacheNeverAliasesHighLimbsOrPublishesMutableKeys() {
        SectionPos first = SectionPos.of(17, 5, -19);
        for (int limb = 1; limb < Int1088.LIMBS; ++limb) {
            Int1088 x = Int1088.ONE.shiftLeftSaturated(limb * 64).addSaturated(17);
            SectionPos wide = SectionPos.of(x, 5, Int1088.fromLong(-19));
            assertNotEquals(first, wide);
            assertSame(wide, SectionPos.of(x, 5, Int1088.fromLong(-19)));
            assertFalse(wide instanceof SectionPos.MutableProbe);
            assertEquals(Int1088.fromLong(17), first.x());
            assertEquals(x, wide.x());
        }
    }

    @Test
    void lightingPagesOwnTheirKeysAcrossCarriesCollisionsAndEviction() {
        LightBlockKeyCache cache = new LightBlockKeyCache();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.MIN, Int1088.MAX,
                Int1088.ONE.shiftLeftSaturated(1024), Int1088.fromLong(Long.MAX_VALUE)}) {
            List<BlockPos> keys = new ArrayList<>();
            List<BlockPos> expected = new ArrayList<>();
            for (int i = 0; i < 8192; ++i) {
                cursor.set(base.addSaturated(i & 31), i >> 5 & 31, base.addSaturated(i >> 10));
                BlockPos key = cache.immutable(cursor);
                assertFalse(key instanceof BlockPos.MutableBlockPos);
                assertSame(key, cache.immutable(cursor));
                assertSame(key, cache.immutable(key));
                keys.add(key);
                expected.add(new BlockPos(cursor));
            }
            cursor.set(123, 456, 789);
            assertEquals(expected, keys);
        }
    }

    @Test
    void warmedLightingKeysAndAffectedSectionSetsAllocateNoObjects() {
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        LightBlockKeyCache cache = new LightBlockKeyCache();
        Set<SectionPos> affected = new HashSet<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        // Include narrow and 1024-bit coordinates, section faces, and corners.
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.ONE.shiftLeftSaturated(1024)}) {
            for (int i = 0; i < 100000; ++i) exercise(cache, affected, cursor, base, i);
            long thread = Thread.currentThread().getId();
            long before = bean.getThreadAllocatedBytes(thread);
            for (int i = 0; i < 100000; ++i) exercise(cache, affected, cursor, base, i);
            long bytes = bean.getThreadAllocatedBytes(thread) - before;
            System.out.println("Warmed lighting key + affected sections (" + base.bitLength() + " bits): " + bytes + " bytes / 100000 updates");
            assertTrue(bytes <= 1024, "Steady-state keys/traversal allocated " + bytes + " bytes");
        }
    }

    private static void exercise(LightBlockKeyCache cache, Set<SectionPos> affected,
            BlockPos.MutableBlockPos cursor, Int1088 base, int i) {
        cursor.set(base, i & 15, base);
        sink = cache.immutable(cursor);
        SectionPos.aroundAndAtBlockPos(cursor, affected);
    }
}
