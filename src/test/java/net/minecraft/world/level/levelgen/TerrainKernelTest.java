package net.minecraft.world.level.levelgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.Int1088;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.synth.CoordinatePrecision;
import net.minecraft.world.level.levelgen.synth.GenerationContext;
import net.minecraft.world.level.levelgen.synth.GeneratorConfig;
import net.minecraft.world.level.levelgen.synth.GeneratorMode;
import net.minecraft.world.level.levelgen.synth.NoiseSampling;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TerrainKernelTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void preparedOctavesRetainTheRawSample() {
        for (var dimension : List.of(NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.NETHER, NoiseGeneratorSettings.END)) {
            var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(dimension);
            var terrain = RandomState.create(settings, BuiltinRegistries.NOISE, 42).terrain;
            var base = terrain.base;
            var column = base.new Column();
            for (var mode : GeneratorMode.values()) for (var precision : CoordinatePrecision.values()) {
                var config = new GeneratorConfig(mode, precision);
                try (var ignored = GenerationContext.open(config)) {
                    int step = settings.noiseSettings().getCellHeight();
                    int count = 384 / step + 1;
                    var heights = terrain.verticalSamples(config, -64, step, count);
                    assertTrue(heights == terrain.verticalSamples(config, -64, step, count));
                    for (Int1088 x : List.of(Int1088.fromLong(-103), Int1088.fromLong(12_550_821), Int1088.fromLong(Long.MAX_VALUE), Int1088.of(37L, 1L), Int1088.MIN, Int1088.MAX)) {
                        Int1088 z = x.shiftRight(1).addSaturated(73);
                        column.prepare(x, z, config);
                        for (int layer = 0; layer < count; ++layer) {
                            int y = -64 + layer * step;
                            double expected = base.compute(new DensityFunction.SinglePointContext(x, y, z));
                            assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(column.sample(heights, layer)), dimension + " " + config + " " + x + " y=" + y);
                        }
                        var point = new DensityFunction.SinglePointContext(x, -64, z);
                        assertEquals(NoiseSampling.hasExtrapolation(() -> base.compute(point)), NoiseSampling.hasExtrapolation(() -> column.sample(heights, 0)));
                    }
                }
            }
        }
    }

    @Test
    void sharedClimateShiftsMatchTheRouterAtQuartSeams() {
        for (var preset : List.of(NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.LARGE_BIOMES, NoiseGeneratorSettings.AMPLIFIED, NoiseGeneratorSettings.NETHER)) {
            var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(preset);
            var state = RandomState.create(settings, BuiltinRegistries.NOISE, -1);
            var r = state.router();
            var reference = new Climate.Sampler(r.temperature(), r.vegetation(), r.continents(), r.erosion(), r.depth(), r.ridges(), List.of());
            for (var mode : GeneratorMode.values()) for (var precision : CoordinatePrecision.values()) {
                var config = new GeneratorConfig(mode, precision);
                try (var ignored = GenerationContext.open(config)) {
                    for (Int1088 x : List.of(Int1088.fromLong(-37), Int1088.of(37L, 1L), Int1088.fromLong(Long.MIN_VALUE), Int1088.MIN, Int1088.MAX)) {
                        Int1088 z = x.shiftRight(2).addSaturated(19);
                        assertEquals(reference.sample(x, -13, z), state.sampler().sample(x, -13, z), preset + " " + config + " " + x);
                    }
                }
            }
        }
    }

    @Test
    void endRingsPolicySurvivesDeferredWorkAndRestoresTheCaller() {
        java.util.function.Supplier<Boolean> sample;
        try (var ignored = EndRingsMode.open(false)) {
            sample = GenerationContext.capture(EndRingsMode::isEnabled);
        }
        try (var ignored = EndRingsMode.open(true)) {
            assertEquals(false, sample.get());
            assertEquals(true, EndRingsMode.isEnabled());
        }
    }

    @Test
    void builtInWorldPresetsStillRoundTripThroughTheSaveCodec() {
        var registries = RegistryAccess.BUILTIN.get();
        var presets = registries.registryOrThrow(Registry.WORLD_PRESET_REGISTRY);
        var ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        var readOps = RegistryOps.createAndLoad(JsonOps.INSTANCE, RegistryAccess.builtinCopy(), ResourceManager.Empty.INSTANCE);
        for (var key : List.of(WorldPresets.NORMAL, WorldPresets.AMPLIFIED, WorldPresets.LARGE_BIOMES, WorldPresets.FLAT, WorldPresets.DEBUG, WorldPresets.SINGLE_BIOME_SURFACE)) {
            var settings = presets.getOrThrow(key).createWorldGenSettings(42, true, false);
            var encoded = WorldGenSettings.CODEC.encodeStart(ops, settings).getOrThrow(false, s -> { throw new AssertionError(s); });
            var parsed = WorldGenSettings.CODEC.parse(readOps, encoded);
            assertTrue(parsed.result().isPresent(), () -> key + ": " + parsed);
            assertEquals(Lifecycle.stable(), parsed.lifecycle(), () -> key + " should load without the experimental-world warning");
            assertEquals(encoded, WorldGenSettings.CODEC.encodeStart(readOps, parsed.result().orElseThrow()).result().orElseThrow());
        }
    }

    @Test
    void theWorldCodecRejectsUnknownDimensions() {
        var registries = RegistryAccess.BUILTIN.get();
        var ops = RegistryOps.createAndLoad(JsonOps.INSTANCE, RegistryAccess.builtinCopy(), ResourceManager.Empty.INSTANCE);
        var settings = WorldPresets.createNormalWorldFromPreset(registries, 1234);
        var encodeOps = RegistryOps.create(JsonOps.INSTANCE, registries);
        var json = WorldGenSettings.CODEC.encodeStart(encodeOps, settings).result().orElseThrow().getAsJsonObject();
        var dimensions = json.getAsJsonObject("dimensions");
        dimensions.add("example:custom", dimensions.get("minecraft:overworld").deepCopy());
        var result = WorldGenSettings.CODEC.parse(ops, json);
        assertTrue(result.error().orElseThrow().message().contains("Unsupported world-generation dimension or generator: example:custom"));
    }

    @Test
    void nestedFillsCannotBorrowAnActiveJobsSlices() {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var fluid = new Aquifer.FluidStatus(63, Blocks.WATER.defaultBlockState());
        var a = new NoiseChunk(4, RandomState.create(settings, BuiltinRegistries.NOISE, 42), 0, 0, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, (x, y, z) -> fluid, Blender.empty());
        var b = new NoiseChunk(4, RandomState.create(settings, BuiltinRegistries.NOISE, -1), 16, 16, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, (x, y, z) -> fluid, Blender.empty());
        a.initializeForFirstCellX();
        try {
            a.advanceCellX(0);
            a.selectCellYZ(24, 0);
            long first = Double.doubleToRawLongBits(a.terrainSlices().density(0, 0, 0));
            b.initializeForFirstCellX();
            try {
                b.advanceCellX(0);
                b.selectCellYZ(24, 0);
            } finally {
                b.stopInterpolation();
            }
            a.selectCellYZ(24, 0);
            assertEquals(first, Double.doubleToRawLongBits(a.terrainSlices().density(0, 0, 0)));
        } finally {
            a.stopInterpolation();
        }
    }
}
