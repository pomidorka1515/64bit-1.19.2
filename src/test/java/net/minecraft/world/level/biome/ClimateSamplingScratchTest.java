package net.minecraft.world.level.biome;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.datafixers.util.Pair;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.Int1088;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class ClimateSamplingScratchTest {
    private static volatile int sink;

    private abstract static class Probe implements DensityFunction.SimpleFunction {
        public double minValue() {
            return -2;
        }

        public double maxValue() {
            return 2;
        }

        public KeyDispatchDataCodec<? extends DensityFunction> codec() {
            throw new UnsupportedOperationException();
        }
    }

    private static Climate.Sampler sampler(DensityFunction function) {
        return new Climate.Sampler(function, function, function, function, function, function, List.of());
    }

    @Test
    void contextMatchesOriginalWideAndLongConversions() {
        Int1088[] coordinates = {
                Int1088.ZERO, Int1088.fromLong(-17), Int1088.fromLong(Long.MAX_VALUE / 4), Int1088.fromLong(Long.MAX_VALUE / 4 + 1), Int1088.fromLong(Long.MIN_VALUE / 4 - 1), Int1088.of(-1, 42), Int1088.of(0, -42), Int1088.MIN, Int1088.MAX};
        for (Int1088 x : coordinates) {
            for (Int1088 z : coordinates) {
                Int1088 bx = x.shiftLeftSaturated(2);
                Int1088 bz = z.shiftLeftSaturated(2);
                Climate.Sampler sampler =
                        sampler(
                                new Probe() {
                                    public double compute(DensityFunction.FunctionContext context) {
                                        assertEquals(bx.limbCount(), context.blockXLimbCount());
                                        assertEquals(bz.limbCount(), context.blockZLimbCount());
                                        assertEquals(-28, context.blockY());
                                        for (int i = 0; i < Int1088.LIMBS; ++i) {
                                            assertEquals(bx.limb(i), context.blockXLimb(i));
                                            assertEquals(bz.limb(i), context.blockZLimb(i));
                                        }
                                        return -0.123456789;
                                    }
                                });
                assertEquals(Climate.target(-0.123456789F, -0.123456789F, -0.123456789F, -0.123456789F, -0.123456789F, -0.123456789F), sampler.sample(x, -7, z));
            }
        }
        Climate.Sampler longs =
                sampler(
                        new Probe() {
                            public double compute(DensityFunction.FunctionContext context) {
                                assertEquals(Long.MAX_VALUE << 2, context.blockXLow());
                                assertEquals(Long.MIN_VALUE << 2, context.blockZLow());
                                assertEquals(1, context.blockXLimbCount());
                                return 0;
                            }
                        });
        longs.sample(Long.MAX_VALUE, 0, Long.MIN_VALUE);
    }

    @Test
    void directSearchMatchesSnapshotsAndBruteForceAcrossThreads() throws Exception {
        List<Pair<Climate.ParameterPoint, Integer>> values = new ArrayList<>();
        Random random = new Random(12345);
        for (int i = 0; i < 100; ++i) {
            values.add(Pair.of(Climate.parameters(random.nextFloat(), random.nextFloat(), random.nextFloat(), random.nextFloat(), random.nextFloat(), random.nextFloat(), random.nextFloat()), i));
        }
        Climate.ParameterList<Integer> parameters = new Climate.ParameterList<>(values);
        Climate.Sampler sampler =
                sampler(
                        new Probe() {
                            public double compute(DensityFunction.FunctionContext context) {
                                return ((context.blockXLow() ^ context.blockZLow() ^ context.blockY()) & 8191) / 8192.0;
                            }
                        });
        var pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int thread = 0; thread < 4; ++thread) {
                final int id = thread;
                tasks.add(() -> {
                    for (int i = 0; i < 1000; ++i) {
                        Int1088 x = Int1088.of(i * 37L, id + 3L);
                        Int1088 z = Int1088.of(-i * 19L, -id - 4L);
                        Climate.TargetPoint snapshot = sampler.sample(x, i, z);
                        assertEquals(parameters.findValueBruteForce(snapshot), sampler.sampleAndFind(x, i, z, parameters));
                        assertEquals(parameters.findValue(snapshot), sampler.sampleAndFind(x, i, z, parameters));
                        assertEquals(parameters.findValue(sampler.sample(i, id, -i)), sampler.sampleAndFind(i, id, -i, parameters));
                    }
                    return null;
                });
            }
            for (var result : pool.invokeAll(tasks)) result.get();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void nestedSamplingAndExceptionsDoNotCorruptScratchOrSnapshots() {
        Climate.Sampler nested = Climate.empty();
        Climate.Sampler outer =
                sampler(
                        new Probe() {
                            public double compute(DensityFunction.FunctionContext context) {
                                long before = context.blockXLow();
                                nested.sample(99, 0, 77);
                                assertEquals(before, context.blockXLow());
                                return before / 1000.0;
                            }
                        });
        Climate.TargetPoint first = outer.sample(12, 0, 0);
        outer.sample(100, 0, 0);
        assertEquals(Climate.quantizeCoord(0.048F), first.temperature());
        Climate.Sampler failing =
                sampler(
                        new Probe() {
                            public double compute(DensityFunction.FunctionContext context) {
                                throw new IllegalStateException();
                            }
                        });
        assertThrows(IllegalStateException.class, () -> failing.sample(1, 2, 3));
        assertEquals(first, outer.sample(12, 0, 0));
    }

    @Test
    void sectionFillPreservesResolverOrderAndSaturatedCoordinates() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var registry = BuiltinRegistries.BIOME;
        var biome = registry.getHolderOrThrow(Biomes.PLAINS);
        for (Int1088 base : new Int1088[] {Int1088.of(-2, 123), Int1088.MIN, Int1088.MAX}) {
            var section = new LevelChunkSection(-4, registry);
            int[] calls = {0};
            BiomeResolver resolver =
                    new BiomeResolver() {
                        public Holder<Biome> getNoiseBiome(long x, int y, long z, Climate.Sampler sampler) {
                            throw new AssertionError("Wide resolver dispatch must be retained");
                        }

                        public Holder<Biome> getNoiseBiome(Int1088 x, int y, Int1088 z, Climate.Sampler sampler) {
                            int call = calls[0]++;
                            assertEquals(base.addSaturated(call / 16), x);
                            assertEquals(-16 + (call / 4) % 4, y);
                            assertEquals(base.addSaturated(call % 4), z);
                            return biome;
                        }
                    };
            section.fillBiomesFromNoise(resolver, Climate.empty(), base, base);
            assertEquals(64, calls[0]);
            for (int x = 0; x < 4; ++x)
                for (int y = 0; y < 4; ++y)
                    for (int z = 0; z < 4; ++z) assertEquals(biome, section.getNoiseBiome(x, y, z));
        }
    }

    @Test
    void warmedDirectSamplingAndObjectSearchAvoidPerQueryAllocation() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        Climate.Sampler sampler = sampler(DensityFunctions.constant(0.25));
        Climate.ParameterList<Integer> parameters = new Climate.ParameterList<>(List.of(Pair.of(Climate.parameters(0, 0, 0, 0, 0, 0, 0), 1), Pair.of(Climate.parameters(1, 1, 1, 1, 1, 1, 0), 2)));
        Int1088 x = Int1088.of(-1, 123);
        Int1088 z = Int1088.of(1, -456);
        Climate.TargetPoint target = sampler.sample(x, 0, z);
        for (int i = 0; i < 100000; ++i) {
            sink = sampler.sampleAndFind(x, i, z, parameters);
            sink = parameters.findValue(target);
        }
        long id = Thread.currentThread().getId();
        long start = bean.getThreadAllocatedBytes(id);
        for (int i = 0; i < 100000; ++i) {
            sink = sampler.sampleAndFind(x, i, z, parameters);
            sink = parameters.findValue(target);
        }
        long allocated = bean.getThreadAllocatedBytes(id) - start;
        assertTrue(allocated < 16384, "Unexpected per-query allocation: " + allocated);
    }
}
