package net.minecraft.world.level.levelgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.Int1088;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.levelgen.synth.CoordinatePrecision;
import net.minecraft.world.level.levelgen.synth.GenerationContext;
import net.minecraft.world.level.levelgen.synth.GeneratorConfig;
import net.minecraft.world.level.levelgen.synth.GeneratorMode;
import net.minecraft.world.level.levelgen.synth.NoiseSampling;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class CaveFieldsColumnTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void preparedLeavesAndCaveBranchesRetainEveryBit() throws Exception {
        var settings = BuiltinRegistries.NOISE_GENERATOR_SETTINGS.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        for (long seed : new long[] {42, -1}) {
            var caves = RandomState.create(settings, BuiltinRegistries.NOISE, seed).terrain.caves;
            var column = caves.new Column();
            for (var mode : GeneratorMode.values()) for (var precision : CoordinatePrecision.values()) {
                var config = new GeneratorConfig(mode, precision);
                try (var ignored = GenerationContext.open(config)) {
                    var heights = caves.verticalSamples(config);
                    assertSame(heights, caves.verticalSamples(config));
                    for (Int1088 x : List.of(Int1088.fromLong(-103), Int1088.fromLong(12_550_821), Int1088.fromLong(Long.MAX_VALUE), Int1088.of(37L, 1L), Int1088.MIN, Int1088.MAX)) {
                        Int1088 z = x.shiftRight(1).addSaturated(73);
                        column.prepare(x, z, heights);
                        for (int y = -64; y <= 320; y += 8) {
                            column.atY(y);
                            var point = new DensityFunction.SinglePointContext(x, y, z);
                            String message = seed + " " + config + " " + x + " y=" + y;
                            for (Field field : CaveFields.class.getDeclaredFields()) {
                                if (field.getType() != CaveFields.Field.class) continue;
                                field.setAccessible(true);
                                var leaf = (CaveFields.Field) field.get(caves);
                                sameBits(leaf.compute(point), leaf.compute(column), field.getName() + " " + message);
                            }
                            sameBits(caves.spaghetti2D(point), caves.spaghetti2D(column), "spaghetti2D " + message);
                            sameBits(caves.pillars(point), caves.pillars(column), "pillars " + message);
                            for (double slope : new double[] {-20, -0.1, 0, 1.5625, 10, Double.NaN}) {
                                sameBits(caves.select(point, slope), caves.select(column, slope), "select " + slope + " " + message);
                            }
                        }
                        for (int y : new int[] {-65, -63, -57, 321, 327}) {
                            column.atY(y);
                            var point = new DensityFunction.SinglePointContext(x, y, z);
                            String message = seed + " " + config + " " + x + " y=" + y;
                            for (Field field : CaveFields.class.getDeclaredFields()) {
                                if (field.getType() != CaveFields.Field.class) continue;
                                field.setAccessible(true);
                                var leaf = (CaveFields.Field) field.get(caves);
                                sameBits(leaf.compute(point), leaf.compute(column), field.getName() + " " + message);
                            }
                            sameBits(caves.spaghetti2D(point), caves.spaghetti2D(column), "spaghetti2D " + message);
                            sameBits(caves.pillars(point), caves.pillars(column), "pillars " + message);
                            for (double slope : new double[] {-20, -0.1, 0, 1.5625, 10, Double.NaN}) {
                                sameBits(caves.select(point, slope), caves.select(column, slope), "select " + slope + " " + message);
                            }
                        }
                        column.atY(-64);
                        var point = new DensityFunction.SinglePointContext(x, -64, z);
                        assertEquals(NoiseSampling.hasExtrapolation(() -> caves.underground(point, 2)), NoiseSampling.hasExtrapolation(() -> caves.underground(column, 2)));
                        // A second capture still observes cached 2D leaves.
                        for (Field field : CaveFields.class.getDeclaredFields()) {
                            if (field.getType() != CaveFields.Field.class) continue;
                            field.setAccessible(true);
                            var leaf = (CaveFields.Field) field.get(caves);
                            if (leaf.source().yScale() == 0) {
                                assertEquals(NoiseSampling.hasExtrapolation(() -> leaf.compute(point)), NoiseSampling.hasExtrapolation(() -> leaf.compute(column)), field.getName());
                            }
                        }
                    }
                }
            }
        }
    }

    private static void sameBits(double expected, double actual, String message) {
        assertEquals(Double.doubleToLongBits(expected), Double.doubleToLongBits(actual), message);
    }
}
