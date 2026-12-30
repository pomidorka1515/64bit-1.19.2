package net.minecraft.world.level.levelgen;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import net.minecraft.SharedConstants;
import net.minecraft.core.Int1088;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.synth.*;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class AquiferOverflowTest {
    private static volatile BlockState sink;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void onlyExtrapolatingWaterCentersAreDiscarded() throws Exception {
        Method original = Aquifer.NoiseBasedAquifer.class.getDeclaredMethod("computeFluidUnfiltered", long.class, int.class, long.class);
        Method filtered = Aquifer.NoiseBasedAquifer.class.getDeclaredMethod("computeFluid", long.class, int.class, long.class);
        original.setAccessible(true);
        filtered.setAccessible(true);
        Method output = Aquifer.NoiseBasedAquifer.class.getDeclaredMethod("filterWaterOutput", Aquifer.FluidStatus.class, BlockState.class);
        output.setAccessible(true);
        int healthyWater = 0;
        int lava = 0;
        for (GeneratorMode mode : GeneratorMode.values()) {
            try (var ignored = GenerationContext.open(new GeneratorConfig(mode, CoordinatePrecision.PRECISE))) {
                var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
                var random = RandomState.create(settings, BuiltinRegistries.NOISE, 0L);
                for (String coordinate : new String[] {"0", "2000000000000", "-225214492026149979000000"}) {
                    Int1088 x = Int1088.parseDecimal(coordinate).shiftRight(4).shiftLeftSaturated(4);
                    Aquifer.FluidPicker picker = (px, y, pz) -> y <= -54 ? new Aquifer.FluidStatus(-54, Blocks.LAVA.defaultBlockState()) : new Aquifer.FluidStatus(63, Blocks.WATER.defaultBlockState());
                    var chunk = new NoiseChunk(4, random, x, Int1088.ZERO, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker, Blender.empty());
                    var aquifer = new Aquifer.NoiseBasedAquifer(chunk, new ChunkPos(x.shiftRight(4), Int1088.ZERO), random.router(), random.aquiferRandom(), -64, 384, picker);
                    for (int y = -60; y <= 100; y += 8) {
                        long px = 0;
                        var context = new DensityFunction.SinglePointContext(x, y, Int1088.ZERO);
                        double density = random.router().finalDensity().compute(context);
                        double floodedness = random.router().fluidLevelFloodednessNoise().compute(context);
                        boolean broken = NoiseSampling.hasExtrapolation(() -> random.router().fluidLevelFloodednessNoise().compute(context));
                        var before = (Aquifer.FluidStatus) original.invoke(aquifer, px, y, 0L);
                        var after = (Aquifer.FluidStatus) filtered.invoke(aquifer, px, y, 0L);
                        assertEquals(before.fluidLevel, after.fluidLevel);
                        assertEquals(before.fluidType, after.fluidType, "Pressure inputs must stay unchanged");
                        var emitted = (BlockState) output.invoke(aquifer, after, after.fluidType);
                        if (emitted.isAir() && !before.fluidType.isAir()) {
                            assertTrue(before.fluidType.is(Blocks.WATER));
                            assertNotEquals(DimensionType.WAY_BELOW_MIN_Y, before.fluidLevel);
                            assertTrue(broken);
                            assertFalse(aquifer.shouldScheduleFluidUpdate());
                        } else {
                            assertEquals(before.fluidType, emitted);
                            if (before.fluidType.is(Blocks.WATER) && !broken)
                                healthyWater++;
                            if (before.fluidType.is(Blocks.LAVA))
                                lava++;
                        }
                        assertEquals(Double.doubleToLongBits(density), Double.doubleToLongBits(random.router().finalDensity().compute(context)));
                        assertEquals(Double.doubleToLongBits(floodedness), Double.doubleToLongBits(random.router().fluidLevelFloodednessNoise().compute(context)));
                    }
                }
            }
        }
        assertTrue(healthyWater > 0);
        assertTrue(lava > 0);
    }

    @Test
    void usesActualFloodednessSampleAndPreservesSharedSurfaceWater() throws Exception {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        var random = RandomState.create(settings, BuiltinRegistries.NOISE, 0L);
        var sharedWater = new Aquifer.FluidStatus(63, Blocks.WATER.defaultBlockState());
        Aquifer.FluidPicker picker = (x, y, z) -> sharedWater;
        var chunk =
                new NoiseChunk(4, random, 0L, 0L, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker, Blender.empty()) {
                    @Override
                    public int preliminarySurfaceLevel(Int1088 x, Int1088 z) {
                        return 48;
                    }
                };
        int[] samples = {0};
        var noise = new ImprovedNoise(new XoroshiroRandomSource(0));
        DensityFunction floodedness =
                new DensityFunction.SimpleFunction() {
                    public double compute(DensityFunction.FunctionContext context) {
                        samples[0]++;
                        // Alternate broken and healthy evaluations to catch accidental re-sampling.
                        noise.noise(samples[0] % 2 == 1 ? 1.0E30 : 0.0, 0, 0);
                        return 1.0;
                    }

                    public double minValue() {
                        return -1;
                    }

                    public double maxValue() {
                        return 1;
                    }

                    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
                        throw new UnsupportedOperationException();
                    }
                };
        DensityFunction zero = DensityFunctions.constant(0);
        var router = new NoiseRouter(zero, floodedness, zero, zero, zero, zero, zero, zero, zero, zero, zero, zero, zero, zero, zero);
        var aquifer = new Aquifer.NoiseBasedAquifer(chunk, new ChunkPos(0, 0), router, random.aquiferRandom(), -64, 384, picker);
        Method compute = Aquifer.NoiseBasedAquifer.class.getDeclaredMethod("computeFluid", long.class, int.class, long.class);
        Method output = Aquifer.NoiseBasedAquifer.class.getDeclaredMethod("filterWaterOutput", Aquifer.FluidStatus.class, BlockState.class);
        compute.setAccessible(true);
        output.setAccessible(true);

        var broken = (Aquifer.FluidStatus) compute.invoke(aquifer, 0L, 0, 0L);
        assertEquals(1, samples[0]);
        assertTrue(((BlockState) output.invoke(aquifer, broken, broken.at(0))).isAir());
        var healthy = (Aquifer.FluidStatus) compute.invoke(aquifer, 1L, 0, 0L);
        assertEquals(2, samples[0]);
        assertEquals(Blocks.WATER.defaultBlockState(), output.invoke(aquifer, healthy, healthy.at(0)));

        // y=52 takes the surface-water early return; y=100 takes the above-surface one.
        for (int y : new int[] {52, 100}) {
            var surface = (Aquifer.FluidStatus) compute.invoke(aquifer, 0L, y, 0L);
            assertSame(sharedWater, surface);
            assertEquals(2, samples[0], "Surface returns must not sample floodedness");
            assertEquals(Blocks.WATER.defaultBlockState(), output.invoke(aquifer, surface, surface.at(63)));
        }
    }

    @Test
    void changingWideColumnsReuseAbsoluteCoordinatesWithoutPerBlockCopies() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        var random = RandomState.create(settings, BuiltinRegistries.NOISE, 0);
        var lava = new Aquifer.FluidStatus(63, Blocks.LAVA.defaultBlockState());
        Aquifer.FluidPicker picker = (x, y, z) -> lava;
        for (Int1088 address : new Int1088[] {Int1088.ZERO, Int1088.ONE.shiftLeftSaturated(127), Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX}) {
            Int1088 origin = address.shiftRight(4).shiftLeftSaturated(4);
            var chunk = new NoiseChunk(4, random, origin, origin, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker, Blender.empty());
            var aquifer = new Aquifer.NoiseBasedAquifer(chunk, new ChunkPos(origin.shiftRight(4), origin.shiftRight(4)), random.router(), random.aquiferRandom(), -64, 384, picker);
            chunk.initializeForFirstCellX();
            chunk.advanceCellX(0);
            chunk.selectCellYZ(0, 0);
            for (int i = 0; i < 100_000; ++i) sample(aquifer, chunk, i);
            long thread = Thread.currentThread().getId();
            long before = bean.getThreadAllocatedBytes(thread);
            for (int i = 0; i < 10_000; ++i) sample(aquifer, chunk, i);
            long allocated = bean.getThreadAllocatedBytes(thread) - before;
            assertTrue(allocated < 1024, "Aquifer column path allocated " + allocated + " bytes at " + address);
            assertEquals(Blocks.LAVA.defaultBlockState(), sink);
            chunk.stopInterpolation();
        }
    }

    private static void sample(Aquifer aquifer, NoiseChunk chunk, int index) {
        chunk.forIndex(index & 63);
        sink = aquifer.computeSubstance(chunk, -1);
    }

    @Test
    void nanDensityKeepsFluidAndUpdateDecisionsWithoutPressure() {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var random = RandomState.create(settings, BuiltinRegistries.NOISE, 42L);
        var water = new Aquifer.FluidStatus(63, Blocks.WATER.defaultBlockState());
        var lava = new Aquifer.FluidStatus(-54, Blocks.LAVA.defaultBlockState());
        Aquifer.FluidPicker picker = (x, y, z) -> y < -54 ? lava : water;
        try (var ignored = GenerationContext.open(new GeneratorConfig(GeneratorMode.BIT_64_STABLE_SHIFTS, CoordinatePrecision.PRECISE))) {
            for (Int1088 origin : new Int1088[] {Int1088.ZERO, Int1088.ONE.shiftLeftSaturated(160)}) {
                var chunk = new NoiseChunk(4, random, origin, Int1088.ZERO, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker, Blender.empty());
                var aquifer = chunk.aquifer();
                for (int y = -60; y <= 70; ++y) {
                    for (int x = 0; x < 16; ++x) {
                        var point = new DensityFunction.SinglePointContext(origin.addSaturated(x), y, Int1088.fromLong(15 - x));
                        // Negative infinity still takes the ordinary pressure path,
                        // but no pressure value can make it greater than zero.
                        var expected = aquifer.computeSubstance(point, Double.NEGATIVE_INFINITY);
                        boolean update = aquifer.shouldScheduleFluidUpdate();
                        assertSame(expected, aquifer.computeSubstance(point, Double.NaN));
                        assertEquals(update, aquifer.shouldScheduleFluidUpdate());
                    }
                }
            }
        }
    }

    @Test
    void localCoordinateIdentityCacheRejectsMatchingLowWordAliases() throws Exception {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        var random = RandomState.create(settings, BuiltinRegistries.NOISE, 0L);
        var water = new Aquifer.FluidStatus(63, Blocks.WATER.defaultBlockState());
        Aquifer.FluidPicker picker = (x, y, z) -> water;
        Method local = Aquifer.NoiseBasedAquifer.class.getDeclaredMethod("localCoordinate", Int1088.class, boolean.class);
        local.setAccessible(true);
        Int1088 origin = Int1088.ONE.shiftLeftSaturated(1024);
        var chunk = new NoiseChunk(4, random, origin, origin, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker, Blender.empty());
        var aquifer = new Aquifer.NoiseBasedAquifer(chunk, new ChunkPos(origin.shiftRight(4), origin.shiftRight(4)), random.router(), random.aquiferRandom(), -64, 384, picker);
        for (boolean x : new boolean[] {true, false}) {
            for (int offset = 0; offset < 16; ++offset) {
                Int1088 actual = origin.addSaturated(offset);
                assertEquals((long) offset, local.invoke(aquifer, actual, x));
                assertEquals((long) offset, local.invoke(aquifer, actual, x));
                Int1088 alias = actual.addSaturated(Int1088.ONE.shiftLeftSaturated(160));
                assertNotEquals((long) offset, local.invoke(aquifer, alias, x));
                assertEquals((long) offset, local.invoke(aquifer, actual, x));
            }
        }
    }
}
