package net.minecraft.world.level.levelgen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.Int1088;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.synth.CoordinatePrecision;
import net.minecraft.world.level.levelgen.synth.GenerationContext;
import net.minecraft.world.level.levelgen.synth.GeneratorConfig;
import net.minecraft.world.level.levelgen.synth.GeneratorMode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TerrainAirCellTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void overworldAirUsesTheLocalSurfaceInsteadOfTheTopSlide() throws Exception {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
        var chunk = new NoiseChunk(4, state, 0, 0, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker(settings), Blender.empty()) {
            @Override
            public int preliminarySurfaceLevel(Int1088 x, Int1088 z) {
                return 48;
            }
        };
        chunk.initializeForFirstCellX();
        try {
            chunk.advanceCellX(0);
            negativeTerrain(chunk.terrainSlices());
            chunk.selectCellYZ((104 + 64) / 8, 0);
            assertEquals(TerrainSlices.CELL_AIR, chunk.terrainCellKind());
        } finally {
            chunk.stopInterpolation();
        }
    }

    @Test
    void netherAndEndAirDoNotRequireCavesAndStillAllowPointDensityQueries() throws Exception {
        for (var preset : List.of(NoiseGeneratorSettings.NETHER, NoiseGeneratorSettings.END)) {
            var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(preset);
            var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
            int count = 16 / settings.noiseSettings().getCellWidth();
            var chunk = new NoiseChunk(count, state, 0, 0, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker(settings), Blender.empty());
            chunk.initializeForFirstCellX();
            try {
                chunk.advanceCellX(0);
                negativeTerrain(chunk.terrainSlices());
                chunk.selectCellYZ(preset == NoiseGeneratorSettings.END ? 0 : 8, 0);
                assertEquals(TerrainSlices.CELL_AIR, chunk.terrainCellKind(), preset.toString());
                assertEquals(TerrainKernel.squeeze(-1), chunk.terrainSlices().density(1, 1, 1));
                if (preset == NoiseGeneratorSettings.NETHER) {
                    chunk.selectCellYZ(settings.seaLevel() / chunk.cellHeight, 0);
                    assertEquals(TerrainSlices.CELL_NONE, chunk.terrainCellKind(), "Sea level is inclusive");
                }
            } finally {
                chunk.stopInterpolation();
            }
        }
    }

    @Test
    void surfaceCeilingIncludesEveryCandidateQuartAndIsComputedOnlyOnce() {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
        for (Int1088 origin : List.of(Int1088.ZERO, Int1088.fromLong(-16), Int1088.fromLong(Long.MAX_VALUE - 15),
                Int1088.ONE.shiftLeftSaturated(160), Int1088.MIN, Int1088.MAX.addSaturated(-15))) {
            var sampled = new HashSet<List<Int1088>>();
            int[] calls = {0};
            var chunk = new NoiseChunk(4, state, origin, origin, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker(settings), Blender.empty()) {
                @Override
                public int preliminarySurfaceLevel(Int1088 x, Int1088 z) {
                    ++calls[0];
                    sampled.add(List.of(x.shiftRight(2), z.shiftRight(2)));
                    return 48;
                }
            };
            assertEquals(92, chunk.fluidCeiling());
            assertEquals(81, calls[0]);
            assertEquals(92, chunk.fluidCeiling());
            assertEquals(81, calls[0]);
            for (int gx = -1; gx <= 1; ++gx) for (int gz = -1; gz <= 1; ++gz) {
                for (int dx = 0; dx < 10; ++dx) for (int dz = 0; dz < 10; ++dz) {
                    assertTrue(sampled.contains(List.of(origin.addSaturated(gx * 16 + dx).shiftRight(2), origin.addSaturated(gz * 16 + dz).shiftRight(2))),
                            "Missing center quart at " + origin + " + " + gx + "," + gz + ":" + dx + "," + dz);
                }
            }
        }
    }

    @Test
    void structuresAndBlendingKeepTheOrdinaryPathWithoutScanningSurfaces() throws Exception {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
        for (boolean structures : new boolean[] {false, true}) {
            var chunk = new NoiseChunk(4, state, 0, 0, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker(settings), Blender.empty()) {
                @Override
                boolean hasNoBeardifier() { return !structures; }

                @Override
                boolean hasNoBlending() { return structures; }

                @Override
                public int preliminarySurfaceLevel(Int1088 x, Int1088 z) {
                    throw new AssertionError("Fluid ceiling should not be needed");
                }
            };
            chunk.initializeForFirstCellX();
            try {
                chunk.advanceCellX(0);
                negativeTerrain(chunk.terrainSlices());
                chunk.selectCellYZ((280 + 64) / 8, 0);
                assertEquals(TerrainSlices.CELL_NONE, chunk.terrainCellKind());
            } finally {
                chunk.stopInterpolation();
            }
        }
    }

    @Test
    void pointColumnsDoNotScanTheBulkFluidCeiling() {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
        var chunk = new NoiseChunk(1, state, 0, 0, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker(settings), Blender.empty()) {
            @Override
            public int preliminarySurfaceLevel(Int1088 x, Int1088 z) {
                throw new AssertionError("Point density queries do not use the bulk shortcut");
            }
        };
        chunk.initializeForFirstCellX();
        try {
            chunk.advanceCellX(0);
            for (int y = chunk.cellCountY - 1; y >= 0; --y) {
                chunk.selectCellYZ(y, 0);
                chunk.terrainSlices().density(1, 1, 1);
            }
        } finally {
            chunk.stopInterpolation();
        }
    }

    @Test
    void generatedChunksKeepBlocksHeightmapsLightsAndFluidPostprocessing() {
        for (var preset : List.of(NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.LARGE_BIOMES, NoiseGeneratorSettings.AMPLIFIED,
                NoiseGeneratorSettings.NETHER, NoiseGeneratorSettings.END)) {
            var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getHolderOrThrow(preset);
            var layout = settings.value().noiseSettings();
            var state = RandomState.create(settings.value(), BuiltinRegistries.NOISE, 42);
            var biomes = new FixedBiomeSource(BuiltinRegistries.BIOME.getHolderOrThrow(Biomes.PLAINS));
            var generator = new NoiseBasedChunkGenerator(BuiltinRegistries.STRUCTURE_SETS, BuiltinRegistries.NOISE, biomes, settings);
            for (Int1088 origin : List.of(Int1088.fromLong(-112), Int1088.ONE.shiftLeftSaturated(160))) {
                var pos = new ChunkPos(origin.shiftRight(4), origin.shiftRight(4));
                var bounds = LevelHeightAccessor.create(layout.minY(), layout.height());
                var actual = new ProtoChunk(pos, UpgradeData.EMPTY, bounds, BuiltinRegistries.BIOME, null);
                var expected = new ProtoChunk(pos, UpgradeData.EMPTY, bounds, BuiltinRegistries.BIOME, null);
                actual.getOrCreateNoiseChunk(c -> NoiseChunk.forChunk(c, state, DensityFunctions.BeardifierMarker.INSTANCE, settings.value(), picker(settings.value()), Blender.empty()));
                expected.getOrCreateNoiseChunk(c -> new NoiseChunk(16 / layout.getCellWidth(), state, origin, origin, layout,
                        DensityFunctions.BeardifierMarker.INSTANCE, settings.value(), picker(settings.value()), Blender.empty()) {
                    @Override
                    boolean hasNoBeardifier() { return false; }
                });
                generator.fillFromNoise(Runnable::run, Blender.empty(), state, null, expected).join();
                generator.fillFromNoise(Runnable::run, Blender.empty(), state, null, actual).join();
                for (int section = 0; section < actual.getSections().length; ++section) {
                    var a = actual.getSection(section);
                    var e = expected.getSection(section);
                    assertEquals(e.hasOnlyAir(), a.hasOnlyAir());
                    for (int x = 0; x < 16; ++x) for (int y = 0; y < 16; ++y) for (int z = 0; z < 16; ++z) {
                        assertSame(e.getBlockState(x, y, z), a.getBlockState(x, y, z));
                    }
                }
                for (var type : List.of(Heightmap.Types.OCEAN_FLOOR_WG, Heightmap.Types.WORLD_SURFACE_WG)) {
                    assertArrayEquals(expected.getOrCreateHeightmapUnprimed(type).getRawData(), actual.getOrCreateHeightmapUnprimed(type).getRawData());
                }
                assertArrayEquals(expected.getPostProcessing(), actual.getPostProcessing());
                assertArrayEquals(expected.getPackedLights(), actual.getPackedLights());
            }
        }
    }

    @Test
    void skippingAirPreservesLaterBlocksAndFluidPostprocessing() {
        for (var preset : List.of(NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.AMPLIFIED, NoiseGeneratorSettings.NETHER, NoiseGeneratorSettings.END)) {
            var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(preset);
            for (long seed : new long[] {0, -1, 42}) {
                var state = RandomState.create(settings, BuiltinRegistries.NOISE, seed);
                for (var mode : GeneratorMode.values()) for (var precision : CoordinatePrecision.values()) {
                    try (var ignored = GenerationContext.open(new GeneratorConfig(mode, precision))) {
                        for (Int1088 origin : List.of(Int1088.fromLong(-112), Int1088.fromLong(12_550_816), Int1088.fromLong(Long.MAX_VALUE - 15),
                                Int1088.ONE.shiftLeftSaturated(160), Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX.addSaturated(-15))) {
                            int count = 16 / settings.noiseSettings().getCellWidth();
                            var actual = new NoiseChunk(count, state, origin, origin, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker(settings), Blender.empty());
                            var expected = new NoiseChunk(count, state, origin, origin, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker(settings), Blender.empty()) {
                                @Override
                                boolean hasNoBeardifier() { return false; }
                            };
                            actual.initializeForFirstCellX();
                            expected.initializeForFirstCellX();
                            try {
                                for (int x = 0; x < count; ++x) {
                                    actual.advanceCellX(x);
                                    expected.advanceCellX(x);
                                    for (int z = 0; z < count; ++z) for (int y = actual.cellCountY - 1; y >= 0; --y) {
                                        actual.selectCellYZ(y, z);
                                        expected.selectCellYZ(y, z);
                                        boolean air = actual.terrainCellKind() == TerrainSlices.CELL_AIR;
                                        int blocks = actual.cellWidth * actual.cellWidth * actual.cellHeight;
                                        for (int index = 0; index < blocks; ++index) {
                                            actual.forIndex(index);
                                            expected.forIndex(index);
                                            BlockState reference = expected.sampleBlock(expected.aquifer());
                                            BlockState value = air ? Blocks.AIR.defaultBlockState() : actual.sampleBlock(actual.aquifer());
                                            assertSame(reference, value, () -> preset + " " + seed + " " + mode + " " + precision + " " + origin + " y=" + expected.blockY());
                                            if (value != null && !value.getFluidState().isEmpty()) {
                                                assertEquals(expected.aquifer().shouldScheduleFluidUpdate(), actual.aquifer().shouldScheduleFluidUpdate());
                                            }
                                        }
                                    }
                                    actual.swapSlices();
                                    expected.swapSlices();
                                }
                            } finally {
                                expected.stopInterpolation();
                                actual.stopInterpolation();
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void unknownAndHighNeighborSurfacesKeepTheNormalPath() throws Exception {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
        for (int high : new int[] {176, Integer.MAX_VALUE}) {
            var chunk = new NoiseChunk(4, state, 0, 0, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker(settings), Blender.empty()) {
                @Override
                public int preliminarySurfaceLevel(Int1088 x, Int1088 z) {
                    return x.equals(Int1088.fromLong(24)) && z.equals(Int1088.fromLong(-8)) ? high : 48;
                }
            };
            assertEquals(high == Integer.MAX_VALUE ? high : high + 44, chunk.fluidCeiling());
            chunk.initializeForFirstCellX();
            try {
                chunk.advanceCellX(0);
                negativeTerrain(chunk.terrainSlices());
                chunk.selectCellYZ((104 + 64) / 8, 0);
                assertEquals(TerrainSlices.CELL_NONE, chunk.terrainCellKind());
            } finally {
                chunk.stopInterpolation();
            }
        }
    }

    @Test
    void everySkippedCellMatchesTheOrdinaryBlockAndFluidOutput() {
        for (var preset : List.of(NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.LARGE_BIOMES, NoiseGeneratorSettings.AMPLIFIED,
                NoiseGeneratorSettings.NETHER, NoiseGeneratorSettings.END)) {
            var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(preset);
            var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
            int skipped = 0, newlySkipped = 0;
            for (var mode : GeneratorMode.values()) for (var precision : CoordinatePrecision.values()) {
                try (var ignored = GenerationContext.open(new GeneratorConfig(mode, precision))) {
                    for (Int1088 origin : List.of(Int1088.fromLong(-112), Int1088.fromLong(12_550_816), Int1088.ONE.shiftLeftSaturated(160),
                            Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX.addSaturated(-15))) {
                        int count = 16 / settings.noiseSettings().getCellWidth();
                        var chunk = new NoiseChunk(count, state, origin, origin, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, picker(settings), Blender.empty());
                        chunk.initializeForFirstCellX();
                        try {
                            for (int x = 0; x < count; ++x) {
                                chunk.advanceCellX(x);
                                for (int z = 0; z < count; ++z) for (int y = chunk.cellCountY - 1; y >= 0; --y) {
                                    chunk.selectCellYZ(y, z);
                                    if (chunk.terrainCellKind() != TerrainSlices.CELL_AIR) continue;
                                    ++skipped;
                                    if (state.terrain.caves == null || chunk.cellStartBlockY <= state.terrain.topTo) ++newlySkipped;
                                    String message = preset + " " + mode + " " + precision + " " + origin + " cell=" + x + "," + y + "," + z;
                                    int blocks = chunk.cellWidth * chunk.cellWidth * chunk.cellHeight;
                                    for (int index = 0; index < blocks; ++index) {
                                        chunk.forIndex(index);
                                        BlockState actual = chunk.sampleBlock(chunk.aquifer());
                                        assertSame(Blocks.AIR.defaultBlockState(), actual, message + " index=" + index);
                                        assertTrue(actual.getFluidState().isEmpty());
                                    }
                                }
                                chunk.swapSlices();
                            }
                        } finally {
                            chunk.stopInterpolation();
                        }
                    }
                }
            }
            assertTrue(skipped > 0, preset.toString());
            assertTrue(newlySkipped > 0, "Cutoff was not improved for " + preset);
        }
    }

    private static void negativeTerrain(TerrainSlices slices) throws Exception {
        Field terrain = TerrainSlices.class.getDeclaredField("terrain");
        terrain.setAccessible(true);
        Object value = terrain.get(slices);
        for (String face : List.of("left", "right")) {
            Field field = value.getClass().getDeclaredField(face);
            field.setAccessible(true);
            Arrays.fill((double[]) field.get(value), -1);
        }
    }

    private static Aquifer.FluidPicker picker(NoiseGeneratorSettings settings) {
        var water = new Aquifer.FluidStatus(settings.seaLevel(), settings.defaultFluid());
        var lava = new Aquifer.FluidStatus(-54, Blocks.LAVA.defaultBlockState());
        return (x, y, z) -> y < Math.min(-54, settings.seaLevel()) ? lava : water;
    }
}
