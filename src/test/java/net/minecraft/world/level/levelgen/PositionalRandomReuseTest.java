package net.minecraft.world.level.levelgen;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import net.minecraft.core.Int1088;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class PositionalRandomReuseTest {
    private static volatile long sink;

    @Test
    void changingPositionsDoNotAllocateAfterSamplerSetup() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        for (PositionalRandomFactory factory : new PositionalRandomFactory[] {
                     new LegacyRandomSource.LegacyPositionalRandomFactory(123),
                     new XoroshiroRandomSource.XoroshiroPositionalRandomFactory(123, 456)}) {
            var sampler = factory.reusableAt();
            for (int i = 0; i < 100_000; ++i) sink = sampler.at(i, -64, -i).nextInt(10);
            long thread = Thread.currentThread().getId();
            long before = bean.getThreadAllocatedBytes(thread);
            long hash = 0;
            for (int i = 0; i < 100_000; ++i) hash += sampler.at(i, -64, -i).nextInt(10);
            long allocated = bean.getThreadAllocatedBytes(thread) - before;
            sink = hash;
            assertTrue(allocated < 4096, "Unexpected sampler allocations: " + allocated);
        }
    }

    @Test
    void borrowedRandomMatchesFreshSourcesIncludingGaussianResetAndWideSeeds() {
        for (PositionalRandomFactory factory : new PositionalRandomFactory[] {
                     new LegacyRandomSource.LegacyPositionalRandomFactory(12345),
                     new XoroshiroRandomSource.XoroshiroPositionalRandomFactory(12345, 67890),
                     new XoroshiroRandomSource.XoroshiroPositionalRandomFactory(0, 0)}) {
            var sampler = factory.reusableAt();
            RandomSource previous = null;
            for (Int1088 x : new Int1088[] {Int1088.ZERO, Int1088.fromLong(-17), Int1088.ONE.shiftLeftSaturated(127), Int1088.MIN, Int1088.MAX, Int1088.ZERO}) {
                RandomSource expected = factory.at(x, -64, x.negate());
                RandomSource actual = sampler.at(x, -64, x.negate());
                if (previous != null)
                    assertSame(previous, actual);
                previous = actual;
                for (int i = 0; i < 20; ++i) {
                    assertEquals(expected.nextInt(10), actual.nextInt(10));
                    assertEquals(expected.nextInt(9), actual.nextInt(9));
                    assertEquals(expected.nextLong(), actual.nextLong());
                    assertEquals(expected.nextFloat(), actual.nextFloat());
                    assertEquals(expected.nextDouble(), actual.nextDouble());
                }
                // Leave a cached Gaussian behind; the next position must discard it.
                assertEquals(expected.nextGaussian(), actual.nextGaussian());
            }
        }
    }

    @Test
    void samplersHaveIndependentStateAndSubclassesKeepTheirOverrides() {
        var factory = new XoroshiroRandomSource.XoroshiroPositionalRandomFactory(1, 2);
        var first = factory.reusableAt();
        var second = factory.reusableAt();
        RandomSource a = first.at(1, 2, 3);
        RandomSource b = second.at(1, 2, 3);
        assertNotSame(a, b);
        assertEquals(a.nextLong(), b.nextLong());
        first.at(7, 8, 9);
        RandomSource expected = factory.at(1, 2, 3);
        expected.nextLong();
        assertEquals(expected.nextLong(), b.nextLong());
        RandomSource sentinel = new LegacyRandomSource(7);
        var custom = new XoroshiroRandomSource.XoroshiroPositionalRandomFactory(1, 2) {
            @Override
            public RandomSource at(long x, int y, long z) {
                return sentinel;
            }
        };
        assertSame(sentinel, custom.reusableAt().at(1, 2, 3));
    }
}
