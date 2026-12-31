package net.minecraft.world.level.levelgen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.Int1088;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.synth.CoordinatePrecision;
import net.minecraft.world.level.levelgen.synth.GenerationContext;
import net.minecraft.world.level.levelgen.synth.GeneratorConfig;
import net.minecraft.world.level.levelgen.synth.GeneratorMode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TerrainSlicesParityTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void recycledFaceColumnsReuseTheirNoiseOnlyForTheSameCaves() throws Exception {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
        var other = RandomState.create(settings, BuiltinRegistries.NOISE, -1);
        var fluid = new Aquifer.FluidStatus(63, Blocks.WATER.defaultBlockState());
        for (int count : new int[] {1, 4}) {
            CaveFields.Column[] left = null, right = null, savedLeft = null, savedRight = null;
            for (int pass = 0; pass < 3; ++pass) {
                var current = pass == 2 ? other : state;
                int origin = pass * 16;
                var chunk = new NoiseChunk(count, current, origin, origin, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, (x, y, z) -> fluid, Blender.empty());
                chunk.initializeForFirstCellX();
                try {
                    chunk.advanceCellX(0);
                    var slices = chunk.terrainSlices();
                    var currentLeft = faceColumns(slices, "left");
                    var currentRight = faceColumns(slices, "right");
                    if (pass == 0) {
                        left = currentLeft;
                        right = currentRight;
                        savedLeft = left.clone();
                        savedRight = right.clone();
                    } else if (pass == 1) {
                        assertSame(left, currentLeft);
                        assertSame(right, currentRight);
                        assertArrayEquals(savedLeft, currentLeft);
                        assertArrayEquals(savedRight, currentRight);
                    } else {
                        assertNotSame(left, currentLeft);
                        assertNotSame(right, currentRight);
                    }
                    // Warm seed-bound noise leaves, then check that reuse resets their coordinates.
                    for (int face = 0; face < 2; ++face) {
                        var columns = face == 0 ? currentLeft : currentRight;
                        for (int z = 0; z <= count; ++z) {
                            var point = new DensityFunction.SinglePointContext(origin + face * 4, 16, origin + z * 4);
                            columns[z].atY(16);
                            sameBits(current.terrain.caves.noodle.compute(point), current.terrain.caves.noodle.compute(columns[z]), "noodle pass=" + pass);
                            sameBits(current.terrain.caves.vein.compute(point), current.terrain.caves.vein.compute(columns[z]), "vein pass=" + pass);
                        }
                    }
                    // Recycling after an odd swap must retain both original arrays.
                    chunk.swapSlices();
                } finally {
                    chunk.stopInterpolation();
                }
            }
        }
    }

    private static CaveFields.Column[] faceColumns(TerrainSlices slices, String face) throws Exception {
        Field field = TerrainSlices.class.getDeclaredField(face + "Columns");
        field.setAccessible(true);
        return (CaveFields.Column[]) field.get(slices);
    }

    @Test
    void gatesLeaveUnusedCornersUnsampledAndRetainBoundaryMargins() throws Exception {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
        var fluid = new Aquifer.FluidStatus(63, Blocks.WATER.defaultBlockState());
        var chunk = new NoiseChunk(4, state, 0, 0, settings.noiseSettings(), DensityFunctions.BeardifierMarker.INSTANCE, settings, (x, y, z) -> fluid, Blender.empty());
        chunk.initializeForFirstCellX();
        try {
            chunk.advanceCellX(0);
            var slices = chunk.terrainSlices();
            int y = 10;
            for (String face : List.of("left", "right")) {
                Arrays.fill(flags(slices, face), (byte) 1);
                Arrays.fill(values(slices, "terrain", face), 0.5);
                Arrays.fill(values(slices, "toggle", face), -0.5);
                Arrays.fill(values(slices, "vein", face), 0.1);
            }
            slices.select(y, 0);
            assertCorners(slices, y, 1);

            values(slices, "toggle", "right")[y] = -0.5E-12;
            slices.select(y, 0);
            assertCorners(slices, y, 3);

            // Just below the threshold is included for interpolation rounding.
            values(slices, "vein", "left")[y] = -0.4 + 0.5E-12;
            slices.select(y, 0);
            assertCorners(slices, y, 7);

            int skyY = 41;
            for (String face : List.of("left", "right")) {
                Arrays.fill(flags(slices, face), (byte) 0);
                Arrays.fill(values(slices, "terrain", face), -1);
            }
            slices.select(skyY, 0);
            assertCorners(slices, skyY, 0);
            assertEquals(TerrainSlices.CELL_AIR, slices.cellKind());
            assertEquals(TerrainKernel.squeeze(-1), slices.density(2, 4, 2));

            for (String face : List.of("left", "right")) Arrays.fill(values(slices, "terrain", face), Double.NaN);
            slices.select(y, 0);
            assertCorners(slices, y, 0);
            assertTrue(Double.isNaN(slices.density(2, 4, 2)));
        } finally {
            chunk.stopInterpolation();
        }
    }

    private static void assertCorners(TerrainSlices slices, int y, int expected) throws Exception {
        for (String face : List.of("left", "right")) for (int dz = 0; dz <= 1; ++dz) for (int dy = 0; dy <= 1; ++dy) {
            assertEquals(expected, flags(slices, face)[dz * 49 + y + dy]);
        }
    }

    private static byte[] flags(TerrainSlices slices, String face) throws Exception {
        Field field = TerrainSlices.class.getDeclaredField(face + "Sampled");
        field.setAccessible(true);
        return (byte[]) field.get(slices);
    }

    private static double[] values(TerrainSlices slices, String name, String face) throws Exception {
        Field field = TerrainSlices.class.getDeclaredField(name);
        field.setAccessible(true);
        Object value = field.get(slices);
        field = value.getClass().getDeclaredField(face);
        field.setAccessible(true);
        return (double[]) field.get(value);
    }

    @Test
    void lazySlicesMatchEagerCornersAcrossFacesAndClippedHeights() {
        for (var preset : List.of(NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.AMPLIFIED)) {
            var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(preset);
            var state = RandomState.create(settings, BuiltinRegistries.NOISE, 42);
            for (var mode : GeneratorMode.values()) for (var precision : CoordinatePrecision.values()) {
                var config = new GeneratorConfig(mode, precision);
                try (var ignored = GenerationContext.open(config)) {
                    for (Int1088 origin : List.of(Int1088.fromLong(-112), Int1088.fromLong(12_550_816), Int1088.fromLong(Long.MAX_VALUE - 15),
                            Int1088.ONE.shiftLeftSaturated(160), Int1088.ONE.shiftLeftSaturated(1024), Int1088.MIN, Int1088.MAX.addSaturated(-15))) {
                        for (int count : new int[] {1, 4}) {
                            NoiseSettings layout = count == 1 ? NoiseSettings.create(-32, 192, 1, 2) : settings.noiseSettings();
                            var fluid = new Aquifer.FluidStatus(63, Blocks.WATER.defaultBlockState());
                            var chunk = new NoiseChunk(count, state, origin, origin, layout, DensityFunctions.BeardifierMarker.INSTANCE, settings, (x, y, z) -> fluid, Blender.empty());
                            double[][][][] reference = eager(state, settings, layout, origin, count);
                            chunk.initializeForFirstCellX();
                            try {
                                for (int x = 0; x < count; ++x) {
                                    chunk.advanceCellX(x);
                                    // Reverse Y/Z order exercises corners first reached by different neighbours.
                                    for (int z = count - 1; z >= 0; --z) for (int y = chunk.cellCountY - 1; y >= 0; --y) {
                                        chunk.selectCellYZ(y, z);
                                        var slices = chunk.terrainSlices();
                                        double[][] corners = corners(reference, x, y, z);
                                        String message = preset + " " + config + " " + origin + " cell=" + x + "," + y + "," + z;
                                        for (int dy = 0; dy < 8; ++dy) for (int dx = 0; dx < 4; ++dx) for (int dz = 0; dz < 4; ++dz) {
                                            double fx = dx / 4.0, fy = dy / 8.0, fz = dz / 4.0;
                                            double density = TerrainKernel.squeeze(interpolate(corners[0], fx, fy, fz, false));
                                            double t = interpolate(corners[1], fx, fy, fz, false);
                                            double a = Math.abs(interpolate(corners[3], fx, fy, fz, false));
                                            double ridge = a > state.terrain.caves.noodleB.maxValue() ? a : Math.max(a, Math.abs(interpolate(corners[4], fx, fy, fz, false)));
                                            double noodle = t >= -1000000 && t < 0 ? 64 : interpolate(corners[2], fx, fy, fz, false) + ridge * 1.5;
                                            double expected = density < state.terrain.caves.minNoodle ? density : Math.min(density, noodle);
                                            sameBits(expected, slices.density(dx, dy, dz), message);
                                            // Vein ridges have an on-demand fallback even when terrain is all air.
                                            if (!Double.isNaN(density) && layout.minY() + y * 8 + dy <= 50 && dx == 2 && dz == 2) {
                                                slices.oreX(fx);
                                                slices.oreY(fy);
                                                slices.oreZ(fz);
                                                double vein = interpolate(corners[5], fx, fy, fz, true);
                                                sameBits(vein, slices.vein(), "vein " + message);
                                                if (Math.abs(vein) >= 0.4) {
                                                    a = Math.abs(interpolate(corners[6], fx, fy, fz, true));
                                                    double ridged = (a > state.terrain.caves.veinB.maxValue() ? a : Math.max(a, Math.abs(interpolate(corners[7], fx, fy, fz, true)))) + (double) -0.08F;
                                                    sameBits(ridged, slices.ridges(), "ridges " + message);
                                                }
                                            }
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
            }
        }
    }

    private static double[][][][] eager(RandomState state, NoiseGeneratorSettings settings, NoiseSettings layout, Int1088 origin, int count) {
        var kernel = state.terrain;
        var caves = kernel.caves;
        var fluid = new Aquifer.FluidStatus(63, Blocks.WATER.defaultBlockState());
        var context = new NoiseChunk(count, state, origin, origin, layout, DensityFunctions.BeardifierMarker.INSTANCE, settings, (x, y, z) -> fluid, Blender.empty());
        var columns = kernel.new Columns(context);
        int rows = layout.height() / 8 + 1;
        double[][][][] values = new double[count + 1][count + 1][rows][8];
        // Flat-cache column values have the same exact lattice positions here.
        for (int x = 0; x <= count; ++x) for (int z = 0; z <= count; ++z) {
            Int1088 bx = origin.addSaturated(x * 4L), bz = origin.addSaturated(z * 4L);
            var horizontal = new DensityFunction.SinglePointContext(bx, 0, bz);
            double offset = columns.offset.compute(horizontal), factor = columns.factor.compute(horizontal), jagged = columns.jaggedTerm(horizontal);
            for (int row = 0; row < rows; ++row) {
                int y = layout.minY() + row * 8;
                var point = new DensityFunction.SinglePointContext(bx, y, bz);
                double bottom = kernel.bottom(y), top = kernel.top(y), value = 0;
                if (bottom != 0 && top != 0) {
                    double d = TerrainKernel.gradient(y) + offset + jagged;
                    double slope = TerrainKernel.scale(d == 0 ? 0 : d * factor);
                    value = Double.isNaN(slope) ? slope : caves.select(point, slope + kernel.base.compute(point));
                }
                double[] fields = values[x][z][row];
                fields[0] = kernel.slide(value, bottom, top);
                double rangeY = TerrainKernel.rangeY(y);
                boolean noodle = rangeY >= -60 && rangeY < 321;
                fields[1] = noodle ? caves.noodle.compute(point) : -1;
                fields[2] = noodle ? CaveFields.thickness(caves.noodleThickness.compute(point)) : 0;
                fields[3] = noodle ? caves.noodleA.compute(point) : 0;
                fields[4] = noodle ? caves.noodleB.compute(point) : 0;
                boolean ore = rangeY >= -60 && rangeY < 51;
                fields[5] = ore ? caves.vein.compute(point) : 0;
                fields[6] = ore ? caves.veinA.compute(point) : 0;
                fields[7] = ore ? caves.veinB.compute(point) : 0;
            }
        }
        return values;
    }

    private static double[][] corners(double[][][][] values, int x, int y, int z) {
        double[][] corners = new double[8][8];
        for (int field = 0; field < 8; ++field) for (int dz = 0; dz < 2; ++dz) for (int dy = 0; dy < 2; ++dy) for (int dx = 0; dx < 2; ++dx) {
            corners[field][dz * 4 + dy * 2 + dx] = values[x + dx][z + dz][y + dy][field];
        }
        return corners;
    }

    private static double interpolate(double[] c, double x, double y, double z, boolean ore) {
        return ore ? Mth.lerp(z, Mth.lerp2(y, x, c[0], c[2], c[1], c[3]), Mth.lerp2(y, x, c[4], c[6], c[5], c[7]))
                : Mth.lerp(z, Mth.lerp2(x, y, c[0], c[1], c[2], c[3]), Mth.lerp2(x, y, c[4], c[5], c[6], c[7]));
    }

    private static void sameBits(double expected, double actual, String message) {
        assertEquals(Double.doubleToLongBits(expected), Double.doubleToLongBits(actual), message);
    }
}
