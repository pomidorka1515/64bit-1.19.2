package net.minecraft.client;

import java.util.Random;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CameraNearPlaneAllocationTest {
    @Test
    void fusedPlaneCoordinatesMatchOriginalOperationsBitForBit() {
        Random random = new Random(9182);
        double[] special = {0, -0.0, Double.MIN_VALUE, -Double.MIN_VALUE,
                Double.MAX_VALUE, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN};
        for (int i = 0; i < 2000; ++i) {
            Vec3 forward = vector(random, special, i);
            Vec3 left = vector(random, special, i);
            Vec3 up = vector(random, special, i);
            Camera.NearPlane plane = new Camera.NearPlane(forward, left, up);
            bits(forward.add(up).add(left), plane.getTopLeft());
            bits(forward.add(up).subtract(left), plane.getTopRight());
            bits(forward.subtract(up).add(left), plane.getBottomLeft());
            bits(forward.subtract(up).subtract(left), plane.getBottomRight());
            float a = random.nextFloat() * 4 - 2;
            float b = random.nextFloat() * 4 - 2;
            bits(forward.add(up.scale(b)).subtract(left.scale(a)), plane.getPointOnPlane(a, b));
        }
    }

    private static Vec3 vector(Random random, double[] special, int run) {
        return run % 2 == 0 ? new Vec3(special[random.nextInt(special.length)],
                special[random.nextInt(special.length)], special[random.nextInt(special.length)])
                : new Vec3(random.nextDouble(), random.nextDouble(), random.nextDouble());
    }

    private static void bits(Vec3 expected, Vec3 actual) {
        assertEquals(Double.doubleToLongBits(expected.x), Double.doubleToLongBits(actual.x));
        assertEquals(Double.doubleToLongBits(expected.y), Double.doubleToLongBits(actual.y));
        assertEquals(Double.doubleToLongBits(expected.z), Double.doubleToLongBits(actual.z));
    }
}
