package com.mojang.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.mojang.blaze3d.vertex.PoseStack;

import org.junit.jupiter.api.Test;

import java.nio.FloatBuffer;
import java.lang.management.ManagementFactory;
import java.util.Random;

class Matrix4fTemporaryTest {
    private static volatile boolean result;
    private static final float[] SPECIAL = {
        0.0F, -0.0F, 1.0F, -1.0F, Float.MIN_VALUE, -Float.MIN_VALUE,
        Float.MIN_NORMAL, Float.MAX_VALUE, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN
    };

    private static float sample(Random random, int iteration) {
        return switch (iteration % 3) {
            case 0 -> Float.intBitsToFloat(random.nextInt());
            case 1 -> SPECIAL[random.nextInt(SPECIAL.length)];
            default -> (random.nextFloat() - 0.5F) * 100.0F;
        };
    }

    private static Matrix4f matrix(Random random, int iteration) {
        float[] values = new float[16];
        for (int i = 0; i < values.length; ++i) values[i] = sample(random, iteration);
        Matrix4f result = new Matrix4f();
        result.loadTransposed(FloatBuffer.wrap(values));
        return result;
    }

    private static void assertBits(Matrix4f expected, Matrix4f actual) {
        FloatBuffer a = FloatBuffer.allocate(16), b = FloatBuffer.allocate(16);
        expected.store(a);
        actual.store(b);
        for (int i = 0; i < 16; ++i) {
            assertEquals(Float.floatToIntBits(a.get(i)), Float.floatToIntBits(b.get(i)), "element " + i);
        }
    }

    @Test
    void directProductsMatchTemporaryMatricesIncludingExceptionalValues() {
        Random random = new Random(0x4f7eL);
        for (int i = 0; i < 12000; ++i) {
            Matrix4f input = matrix(random, i);
            float x = sample(random, i), y = sample(random, i), z = sample(random, i);
            Matrix4f expected = input.copy(), actual = input.copy();
            expected.multiply(Matrix4f.createScaleMatrix(x, y, z));
            actual.multiplyWithScale(x, y, z);
            assertBits(expected, actual);

            expected.load(input);
            actual.load(input);
            expected.multiply(Matrix4f.createTranslateMatrix(x, y, z));
            actual.multiplyWithTranslationMatrix(x, y, z);
            assertBits(expected, actual);

            double fov = sample(random, i);
            expected.load(input);
            actual.load(input);
            expected.multiply(Matrix4f.perspective(fov, x, y, z));
            actual.multiplyWithPerspective(fov, x, y, z);
            assertBits(expected, actual);
        }
    }

    @Test
    void poseStackScalingKeepsTheOriginalProduct() {
        Random random = new Random(0x5ca1eL);
        PoseStack stack = new PoseStack();
        for (int i = 0; i < 3000; ++i) {
            Matrix4f input = matrix(random, i);
            stack.last().pose().load(input);
            float x = sample(random, i), y = sample(random, i), z = sample(random, i);
            input.multiply(Matrix4f.createScaleMatrix(x, y, z));
            stack.scale(x, y, z);
            assertBits(input, stack.last().pose());
        }
    }

    @Test
    void projectionConstructionMatchesOldPoseStack() {
        Random random = new Random(0xf0fL);
        for (int i = 0; i < 3000; ++i) {
            float zoom = i % 4 == 0 ? 1.0F : sample(random, i);
            float x = sample(random, i), y = sample(random, i);
            float aspect = sample(random, i), far = sample(random, i);
            double fov = sample(random, i);
            PoseStack old = new PoseStack();
            old.last().pose().setIdentity();
            Matrix4f actual = new Matrix4f();
            actual.setIdentity();
            if (zoom != 1.0F) {
                old.translate(x, -y, 0.0D);
                old.last().pose().multiply(Matrix4f.createScaleMatrix(zoom, zoom, 1.0F));
                actual.multiplyWithTranslation(x, -y, 0.0F);
                actual.multiplyWithScale(zoom, zoom, 1.0F);
            }
            old.last().pose().multiply(Matrix4f.perspective(fov, aspect, 0.05F, far));
            actual.multiplyWithPerspective(fov, aspect, 0.05F, far);
            assertBits(old.last().pose(), actual);
        }
    }

    private static boolean oldIsInteger(Matrix4f input) {
        Matrix4f right = new Matrix4f();
        right.m30 = right.m31 = right.m32 = 1.0F;
        Matrix4f product = input.copy();
        product.multiply(right);
        return integer(product.m00 / product.m03) && integer(product.m10 / product.m13) && integer(product.m20 / product.m23)
                && integer(product.m01 / product.m03) && integer(product.m11 / product.m13) && integer(product.m21 / product.m23)
                && integer(product.m02 / product.m03) && integer(product.m12 / product.m13) && integer(product.m22 / product.m23);
    }

    private static boolean integer(float value) {
        return (double) Math.abs(value - (float) Math.round(value)) <= 1.0E-5D;
    }

    @Test
    void integerCheckMatchesOldFormulaWithoutMutatingInput() {
        Random random = new Random(0x1a7L);
        for (int i = 0; i < 12000; ++i) {
            Matrix4f input = matrix(random, i), before = input.copy();
            assertEquals(oldIsInteger(input), input.isInteger());
            assertBits(before, input);
        }
    }

    private static void exerciseDirectMath(Matrix4f matrix) {
        matrix.setIdentity();
        matrix.multiplyWithScale(1.0F, -1.0F, 2.0F);
        matrix.multiplyWithTranslationMatrix(0.5F, -0.5F, 0.0F);
        matrix.multiplyWithPerspective(70.0D, 1.5F, 0.05F, 1024.0F);
        result = matrix.isInteger();
    }

    @Test
    void warmedDirectMathDoesNotAllocate() {
        assumeTrue(ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean);
        com.sun.management.ThreadMXBean bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        assumeTrue(bean.isThreadAllocatedMemorySupported());
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        Matrix4f matrix = new Matrix4f();
        for (int i = 0; i < 100000; ++i) exerciseDirectMath(matrix);
        long thread = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 100000; ++i) exerciseDirectMath(matrix);
        long bytes = bean.getThreadAllocatedBytes(thread) - before;
        System.out.println("Direct Matrix4f math: " + bytes + " bytes / 100000 iterations");
        assertTrue(bytes <= 1024, "Unexpected steady-state allocation: " + bytes);
    }
}
