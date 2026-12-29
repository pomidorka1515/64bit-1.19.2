package net.minecraft.world.level.pathfinder;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import net.minecraft.core.Int1088;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class WalkNodeAllocationTest {
    private static volatile Object sink;

    private static class Evaluator extends WalkNodeEvaluator {
        int computations;

        @Override
        public BlockPathTypes getBlockPathType(BlockGetter level, Int1088 x, int y, Int1088 z, Mob mob, int width, int height, int depth, boolean openDoors, boolean passDoors) {
            ++this.computations;
            return (x.lowLimb() & 1) == 0 ? BlockPathTypes.WALKABLE : BlockPathTypes.BLOCKED;
        }

        BlockPathTypes lookup(Int1088 x, int y, Int1088 z) {
            return this.getCachedBlockType(null, x, y, z);
        }
    }

    @Test
    void cacheOwnsImmutableKeysAndDistinguishesHighLimbs() {
        Evaluator evaluator = new Evaluator();
        for (int limb = 0; limb < Int1088.LIMBS; ++limb) {
            Int1088 coordinate = Int1088.ONE.shiftLeftSaturated(limb * 64);
            assertEquals(limb == 0 ? BlockPathTypes.BLOCKED : BlockPathTypes.WALKABLE, evaluator.lookup(coordinate, 64, coordinate));
        }
        assertEquals(Int1088.LIMBS, evaluator.computations);
        for (int limb = 0; limb < Int1088.LIMBS; ++limb) {
            Int1088 coordinate = Int1088.ONE.shiftLeftSaturated(limb * 64);
            evaluator.lookup(coordinate, 64, coordinate);
        }
        assertEquals(Int1088.LIMBS, evaluator.computations);
    }

    @Test
    void cacheHitsAllocateNeitherImmutableNorMutablePositions() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        Evaluator evaluator = new Evaluator();
        Int1088 wide = Int1088.ONE.shiftLeftSaturated(1024);
        for (int i = 0; i < 100000; ++i) sink = evaluator.lookup(wide, i & 15, wide);
        long before = bean.getThreadAllocatedBytes(Thread.currentThread().getId());
        for (int i = 0; i < 100000; ++i) sink = evaluator.lookup(wide, i & 15, wide);
        long bytes = bean.getThreadAllocatedBytes(Thread.currentThread().getId()) - before;
        assertEquals(16, evaluator.computations);
        assertTrue(bytes < 1024, "Path type cache hits allocated " + bytes + " bytes");
    }
}
