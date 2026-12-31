package com.mojang.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.mojang.blaze3d.vertex.PoseStack;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.nio.FloatBuffer;
import java.util.Random;
import org.junit.jupiter.api.Test;

class RawRotationTest {
    private static volatile float result;
    private static final float[] SPECIAL = {
            0.0F, -0.0F, 1.0F, -1.0F, Float.MIN_VALUE, Float.MIN_NORMAL,
            Float.MAX_VALUE, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN};

    @Test
    void axisAngleAndEulerPosesMatchOriginalConstructorsBitForBit() {
        Random random = new Random(0x726177L);
        PoseStack actual = new PoseStack();
        for (int n = 0; n < 6000; ++n) {
            Matrix4f pose = new Matrix4f();
            Matrix3f normal = new Matrix3f();
            float[] p = new float[16], m = new float[9];
            for (int i = 0; i < p.length; ++i) p[i] = sample(random, n);
            for (int i = 0; i < m.length; ++i) m[i] = sample(random, n);
            pose.loadTransposed(FloatBuffer.wrap(p));
            normal.loadTransposed(FloatBuffer.wrap(m));
            Vector3f axis = n % 4 == 0 ? Vector3f.YN : new Vector3f(sample(random, n), sample(random, n), sample(random, n));
            float angle = sample(random, n);
            for (boolean degrees : new boolean[] {false, true}) {
                actual.last().pose().load(pose);
                actual.last().normal().load(normal);
                Quaternion expected = new Quaternion(axis, angle, degrees);
                if (degrees) actual.mulPoseDegrees(axis, angle);
                else actual.mulPose(axis, angle);
                check(pose, normal, expected, actual);
            }

            float x = sample(random, n), y = sample(random, n), z = sample(random, n);
            actual.last().pose().load(pose);
            actual.last().normal().load(normal);
            actual.mulPoseDegrees(x, y, z);
            check(pose, normal, new Quaternion(x, y, z, true), actual);
        }
    }

    @Test
    void rawHamiltonProductAndAxisCompositionMatchFrozenFormula() {
        Random random = new Random(0x4a6177L);
        for (int n = 0; n < 12000; ++n) {
            Quaternion input = new Quaternion(sample(random, n), sample(random, n), sample(random, n), sample(random, n));
            Vector3f axis = new Vector3f(sample(random, n), sample(random, n), sample(random, n));
            float angle = sample(random, n);
            Quaternion right = new Quaternion(axis, angle, true);
            Quaternion actual = input.copy();
            actual.mulDegrees(axis, angle);
            bits(input.r() * right.i() + input.i() * right.r() + input.j() * right.k() - input.k() * right.j(), actual.i());
            bits(input.r() * right.j() - input.i() * right.k() + input.j() * right.r() + input.k() * right.i(), actual.j());
            bits(input.r() * right.k() + input.i() * right.j() - input.j() * right.i() + input.k() * right.r(), actual.k());
            bits(input.r() * right.r() - input.i() * right.i() - input.j() * right.j() - input.k() * right.k(), actual.r());
        }
    }

    private static void check(Matrix4f pose, Matrix3f normal, Quaternion rotation, PoseStack actual) {
        Matrix4f expectedPose = pose.copy();
        Matrix3f expectedNormal = normal.copy();
        expectedPose.multiply(new Matrix4f(rotation));
        expectedNormal.mul(new Matrix3f(rotation));
        FloatBuffer a = FloatBuffer.allocate(16), b = FloatBuffer.allocate(16);
        expectedPose.store(a);
        actual.last().pose().store(b);
        for (int i = 0; i < 16; ++i) bits(a.get(i), b.get(i));
        expectedNormal.store(a);
        actual.last().normal().store(b);
        for (int i = 0; i < 9; ++i) bits(a.get(i), b.get(i));
    }

    private static float sample(Random random, int iteration) {
        return switch (iteration % 3) {
            case 0 -> Float.intBitsToFloat(random.nextInt());
            case 1 -> SPECIAL[random.nextInt(SPECIAL.length)];
            default -> (random.nextFloat() - 0.5F) * 720.0F;
        };
    }

    private static void bits(float expected, float actual) {
        assertEquals(Float.floatToIntBits(expected), Float.floatToIntBits(actual));
    }

    private static void exercise(PoseStack stack, Quaternion rotation, Vector4f vector, int n) {
        stack.setIdentity();
        stack.mulPose(Vector3f.ZP, n * 0.001F);
        stack.mulPoseDegrees(Vector3f.YN, n * 0.1F);
        stack.mulPoseDegrees(20.0F, n * 0.01F, -30.0F);
        rotation.set(0, 0, 0, 1);
        rotation.mulDegrees(Vector3f.YP, n * 0.1F);
        vector.set(1, 2, 3, 4);
        vector.transform(rotation);
        result = stack.last().pose().transformPositionX(vector.x(), vector.y(), vector.z());
    }

    @Test
    void warmedRawRotationsAndVectorTransformsDoNotAllocate() {
        assumeTrue(ManagementFactory.getThreadMXBean() instanceof ThreadMXBean);
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        assumeTrue(bean.isThreadAllocatedMemorySupported());
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        PoseStack stack = new PoseStack();
        Quaternion rotation = Quaternion.ONE.copy();
        Vector4f vector = new Vector4f();
        for (int i = 0; i < 100000; ++i) exercise(stack, rotation, vector, i);
        long thread = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 100000; ++i) exercise(stack, rotation, vector, i);
        long bytes = bean.getThreadAllocatedBytes(thread) - before;
        System.out.println("Raw rotations and Vector4f transforms: " + bytes + " bytes / 100000 iterations");
        assertTrue(bytes <= 1024, "Unexpected allocation: " + bytes);
    }
}
