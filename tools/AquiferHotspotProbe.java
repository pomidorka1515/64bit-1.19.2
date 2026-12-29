package net.minecraft.world.level.levelgen;

import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.HotspotMeasurement;
import net.minecraft.core.Int1088;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.synth.*;

/** Aquifer-only CPU/allocation workload; setup is excluded from warm measurements. */
public final class AquiferHotspotProbe {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        verify();
        for (GeneratorMode mode : new GeneratorMode[] {GeneratorMode.PATCHED, GeneratorMode.BIT_64_STABLE_SHIFTS}) {
            try (var ignored = GenerationContext.open(new GeneratorConfig(mode, CoordinatePrecision.PRECISE))) {
                for (int bits : new int[] {0, 127, 1024})
                    for (boolean underground : new boolean[] {false, true}) {
                        var workload = new Workload(bits, underground);
                        var warm = workload.create();
                        String label = "aquifer " + mode + " bits=" + bits + (underground ? " underground" : " terrain");
                        HotspotMeasurement.measure(label + " warm", workload.points.length, () -> workload.run(warm));
                        HotspotMeasurement.measure(label + " cold incl setup", workload.points.length, () -> workload.run(workload.create()));
                    }
            }
        }
    }

    /** Baseline fingerprints include pressure outcomes, update flags and saturated world edges. */
    private static void verify() {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        var water = new Aquifer.FluidStatus(63, Blocks.WATER.defaultBlockState());
        var lava = new Aquifer.FluidStatus(-54, Blocks.LAVA.defaultBlockState());
        Aquifer.FluidPicker picker = (x, y, z) -> y <= -54 ? lava : water;
        double[] densities = {-1, -0.01, 0, 0.1};
        for (GeneratorMode mode : GeneratorMode.values()) {
            try (var ignored = GenerationContext.open(new GeneratorConfig(mode, CoordinatePrecision.PRECISE))) {
                long hash = 1;
                for (Int1088 origin : new Int1088[] {Int1088.ZERO, Int1088.fromLong(-160), Int1088.ONE.shiftLeftSaturated(127), Int1088.MIN, Int1088.MAX.shiftRight(4).shiftLeftSaturated(4)}) {
                    var random = RandomState.create(settings, BuiltinRegistries.NOISE, 12345);
                    var chunk = new NoiseChunk(4, random, origin, origin, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker, Blender.empty());
                    var aquifer = new Aquifer.NoiseBasedAquifer(chunk, new ChunkPos(origin.shiftRight(4), origin.shiftRight(4)), random.router(), random.aquiferRandom(), -64, 384, picker);
                    for (int y = -64; y < 128; ++y)
                        for (int x = 0; x < 16; x += 3)
                            for (int z = 0; z < 16; z += 3) {
                                var point = new DensityFunction.SinglePointContext(origin.addSaturated(x), y, origin.addSaturated(z));
                                for (double density : densities) hash = accumulate(hash, aquifer, point, density);
                            }
                }
                long expected = mode == GeneratorMode.PATCHED ? 2563513346468366964L : -6061001231969750482L;
                if (hash != expected)
                    throw new AssertionError("Aquifer baseline mismatch: " + mode + " " + hash);
            }
        }
    }

    private static long accumulate(long hash, Aquifer aquifer, DensityFunction.FunctionContext point, double density) {
        var state = aquifer.computeSubstance(point, density);
        int value = state == null ? 0 : state.isAir() ? 1
                : state.is(Blocks.WATER)              ? 2
                : state.is(Blocks.LAVA)               ? 3
                                                      : 4;
        return hash * 31 + value * 2 + (aquifer.shouldScheduleFluidUpdate() ? 1 : 0);
    }

    private static final class Workload {
        final NoiseGeneratorSettings settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        final RandomState random = RandomState.create(settings, BuiltinRegistries.NOISE, 12345);
        final Aquifer.FluidStatus water = new Aquifer.FluidStatus(63, Blocks.WATER.defaultBlockState());
        final Aquifer.FluidStatus lava = new Aquifer.FluidStatus(-54, Blocks.LAVA.defaultBlockState());
        final Aquifer.FluidPicker picker = (x, y, z) -> y <= -54 ? lava : water;
        final Int1088 origin;
        final boolean underground;
        final DensityFunction.SinglePointContext[] points = new DensityFunction.SinglePointContext[16 * 16 * 128];

        Workload(int bits, boolean underground) {
            this.underground = underground;
            origin = bits == 0 ? Int1088.fromLong(-160) : Int1088.ONE.shiftLeftSaturated(bits);
            // Descending Y matches the generator's traversal; alternate columns/cells.
            int index = 0;
            for (int x = 0; x < 16; ++x)
                for (int z = 0; z < 16; ++z)
                    for (int y = 63; y >= -64; --y) {
                        points[index++] = new DensityFunction.SinglePointContext(origin.addSaturated(x), y, origin.addSaturated(z));
                    }
        }

        Aquifer create() {
            var chunk =
                    underground
                    ? new NoiseChunk(4, random, origin, origin, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker, Blender.empty()) {
                          @Override
                          public int preliminarySurfaceLevel(Int1088 x, Int1088 z) {
                              return 200;
                          }
                      }
                    : new NoiseChunk(4, random, origin, origin, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker, Blender.empty());
            return new Aquifer.NoiseBasedAquifer(chunk, new ChunkPos(origin.shiftRight(4), origin.shiftRight(4)), random.router(), random.aquiferRandom(), -64, 384, picker);
        }

        long run(Aquifer aquifer) {
            long hash = 1;
            for (int i = 0; i < points.length; ++i) {
                hash = accumulate(hash, aquifer, points[i], (i & 7) == 0 ? 0.1 : (i & 1) == 0 ? -0.01
                                                                                              : -1);
            }
            return hash;
        }
    }
}
