package net.minecraft.world.level.levelgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.util.Random;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.data.worldgen.TerrainProvider;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.CubicSpline;
import net.minecraft.util.Mth;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class SplineEvaluationTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void directContextMatchesOriginalEvaluationAcrossTerrainSplines() {
        var continents = coordinate(-64, 64);
        var erosion = coordinate(-128, 128);
        var ridges = coordinate(-256, 256);
        var folded = coordinate(-512, 512);
        for (boolean amplified : new boolean[] {false, true}) {
            check(TerrainProvider.overworldOffset(continents, erosion, ridges, amplified));
            check(TerrainProvider.overworldFactor(continents, erosion, ridges, folded, amplified));
            check(TerrainProvider.overworldJaggedness(continents, erosion, ridges, folded, amplified));
        }
        check(CubicSpline.constant(-0.0F));
        check(CubicSpline.<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate>builder(continents).addPoint(0, 2, 0.5F).build());
    }

    private static DensityFunctions.Spline.Coordinate coordinate(int min, int max) {
        return new DensityFunctions.Spline.Coordinate(Holder.direct(DensityFunctions.yClampedGradient(min, max, -2, 2)));
    }

    @Test
    void codecAndVisitorPreserveEvaluation() {
        var spline = TerrainProvider.<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate>overworldOffset(coordinate(-64, 64), coordinate(-128, 128), coordinate(-256, 256), false);
        var codec = CubicSpline.<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate>codec(DensityFunctions.Spline.Coordinate.CODEC);
        var json = codec.encodeStart(JsonOps.INSTANCE, spline).result().orElseThrow();
        var decoded = codec.parse(JsonOps.INSTANCE, json).result().orElseThrow();
        var mapped = new DensityFunctions.Spline(decoded).mapAll(function -> function);
        for (int y = -512; y <= 512; y++) {
            var context = new DensityFunction.SinglePointContext(0L, y, 0L);
            double expected = original(spline, new DensityFunctions.Spline.Point(context));
            assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(mapped.compute(context)));
        }
        assertEquals(spline.minValue(), mapped.minValue());
        assertEquals(spline.maxValue(), mapped.maxValue());
    }

    private static void check(CubicSpline<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate> spline) {
        DensityFunctions.Spline density = new DensityFunctions.Spline(spline);
        Random random = new Random(731);
        for (int i = -1024; i <= 1024; i++) {
            DensityFunction.FunctionContext context = new DensityFunction.SinglePointContext(random.nextLong(), i, random.nextLong());
            var point = new DensityFunctions.Spline.Point(context);
            float expected = original(spline, point);
            assertEquals(Float.floatToRawIntBits(expected), Float.floatToRawIntBits(spline.apply(point)));
            assertEquals(Double.doubleToRawLongBits((double) expected), Double.doubleToRawLongBits(density.compute(context)));
        }
    }

    // Independent copy of the original interpolation, including evaluation order.
    private static float original(CubicSpline<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate> spline, DensityFunctions.Spline.Point point) {
        if (spline instanceof CubicSpline.Constant<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate> constant) {
            return constant.value();
        }
        var multi = (CubicSpline.Multipoint<DensityFunctions.Spline.Point, DensityFunctions.Spline.Coordinate>) spline;
        float f = multi.coordinate().apply(point);
        int i = Mth.binarySearch(0, multi.locations().length, index -> f < multi.locations()[index]) - 1;
        int last = multi.locations().length - 1;
        if (i < 0 || i == last) {
            int index = i < 0 ? 0 : last;
            float value = original(multi.values().get(index), point);
            float derivative = multi.derivatives()[index];
            return derivative == 0.0F ? value : value + derivative * (f - multi.locations()[index]);
        }
        float f1 = multi.locations()[i];
        float f2 = multi.locations()[i + 1];
        float f3 = (f - f1) / (f2 - f1);
        float f4 = multi.derivatives()[i];
        float f5 = multi.derivatives()[i + 1];
        float f6 = original(multi.values().get(i), point);
        float f7 = original(multi.values().get(i + 1), point);
        float f8 = f4 * (f2 - f1) - (f7 - f6);
        float f9 = -f5 * (f2 - f1) + (f7 - f6);
        return Mth.lerp(f3, f6, f7) + f3 * (1.0F - f3) * Mth.lerp(f3, f8, f9);
    }

    @Test
    void computeDoesNotConstructPointOrCaptureEvaluator() throws IOException {
        try (var input = DensityFunctions.Spline.class.getResourceAsStream("DensityFunctions$Spline.class")) {
            assertNotNull(input);
            new ClassReader(input)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                                    if (!name.equals("compute"))
                                        return null;
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitTypeInsn(int opcode, String type) {
                                            assertNotEquals(Opcodes.NEW, opcode, "compute must not allocate " + type);
                                        }

                                        @Override
                                        public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrap, Object... arguments) {
                                            fail("compute must reuse its static evaluator");
                                        }
                                    };
                                }
                            },
                            0);
        }
    }
}
