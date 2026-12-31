package com.mojang.math;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Random;
import org.junit.jupiter.api.Test;

class ScalarTransformTest {
    @Test
    void matrixMatchesOriginalFloatExpressions() {
        Random random = new Random(0x321abc);
        for (int n = 0; n < 20000; n++) {
            Matrix3f m = new Matrix3f();
            m.m00 = value(random);
            m.m01 = value(random);
            m.m02 = value(random);
            m.m10 = value(random);
            m.m11 = value(random);
            m.m12 = value(random);
            m.m20 = value(random);
            m.m21 = value(random);
            m.m22 = value(random);
            float x = value(random), y = value(random), z = value(random);
            bits(m.m00 * x + m.m01 * y + m.m02 * z, m.transformX(x, y, z));
            bits(m.m10 * x + m.m11 * y + m.m12 * z, m.transformY(x, y, z));
            bits(m.m20 * x + m.m21 * y + m.m22 * z, m.transformZ(x, y, z));
        }
    }

    @Test
    void quaternionMatchesTwoHamiltonProductsIncludingNonUnitInputs() {
        Random random = new Random(0x51ca1a);
        for (int n = 0; n < 30000; n++) {
            Quaternion q = new Quaternion(value(random), value(random), value(random), value(random));
            check(q, value(random), value(random), value(random));
            check(q, -1, -1, 0);
            check(q, -1, 1, 0);
            check(q, 1, 1, 0);
            check(q, 1, -1, 0);
        }
    }

    private static void check(Quaternion q, float x, float y, float z) {
        Quaternion expected = new Quaternion(q);
        expected.mul(new Quaternion(x, y, z, 0.0F));
        Quaternion conjugate = new Quaternion(q);
        conjugate.conj();
        expected.mul(conjugate);
        bits(expected.i(), q.transformX(x, y, z));
        bits(expected.j(), q.transformY(x, y, z));
        bits(expected.k(), q.transformZ(x, y, z));
        Vector3f vector = new Vector3f(x, y, z);
        vector.transform(q);
        bits(expected.i(), vector.x());
        bits(expected.j(), vector.y());
        bits(expected.k(), vector.z());
        Vector4f vector4 = new Vector4f(x, y, z, -0.0F);
        vector4.transform(q);
        bits(expected.i(), vector4.x());
        bits(expected.j(), vector4.y());
        bits(expected.k(), vector4.z());
        bits(-0.0F, vector4.w());
    }

    private static float value(Random random) {
        return switch (random.nextInt(8)) {
            case 0 -> 0.0F;
            case 1 -> -0.0F;
            case 2 -> Float.intBitsToFloat(random.nextInt());
            default -> (random.nextFloat() - 0.5F) * 20.0F;
        };
    }

    private static void bits(float expected, float actual) {
        assertEquals(Float.floatToIntBits(expected), Float.floatToIntBits(actual));
    }
}
