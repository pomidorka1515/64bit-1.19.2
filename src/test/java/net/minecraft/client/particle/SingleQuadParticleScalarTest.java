package net.minecraft.client.particle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Quaternion;
import com.mojang.math.Vector3f;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.core.Int1088;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.SectorVec3;
import org.junit.jupiter.api.Test;

class SingleQuadParticleScalarTest {
    @Test
    void emittedCornersMatchOriginalAtLargeCoordinatesWithAndWithoutRoll() {
        SectorVec3 origin = SectorVec3.fromBlockAndFraction(Int1088.of(123, 456), 0.75, 64, Int1088.of(-321, 789), 0.25);
        TestCamera camera = new TestCamera(origin);
        TestParticle particle = Particle.createAt(origin.add(3.25, -2.5, 7.75), TestParticle::new);
        for (float yaw : new float[] {0, 31.25F, -178}) {
            camera.rotate(yaw, 67.5F);
            for (float roll : new float[] {0, -1.25F, 2.75F}) {
                particle.roll = roll;
                particle.oRoll = 0.75F;
                for (float tick : new float[] {0, 0.3F, 1}) {
                    List<double[]> actual = new ArrayList<>();
                    VertexConsumer consumer = (VertexConsumer) Proxy.newProxyInstance(
                            VertexConsumer.class.getClassLoader(), new Class<?>[] {VertexConsumer.class},
                            (proxy, method, args) -> {
                                if (method.getName().equals("vertex"))
                                    actual.add(new double[] {(double) args[0], (double) args[1], (double) args[2]});
                                return method.getReturnType() == void.class ? null : proxy;
                            });
                    Vector3f relative = particle.cameraRelativeRenderPosition(camera, tick).copy();
                    Quaternion rotation = camera.rotation();
                    if (roll != 0) {
                        rotation = new Quaternion(rotation);
                        rotation.mul(Vector3f.ZP.rotation(Mth.lerp(tick, particle.oRoll, roll)));
                    }
                    particle.render(consumer, camera, tick);
                    assertEquals(4, actual.size());
                    float[][] corners = {{-1, -1, 0}, {-1, 1, 0}, {1, 1, 0}, {1, -1, 0}};
                    for (int i = 0; i < 4; i++) {
                        Quaternion expected = new Quaternion(rotation);
                        expected.mul(new Quaternion(corners[i][0], corners[i][1], corners[i][2], 0));
                        Quaternion conjugate = new Quaternion(rotation);
                        conjugate.conj();
                        expected.mul(conjugate);
                        float[] xyz = {expected.i(), expected.j(), expected.k()};
                        float[] offset = {relative.x(), relative.y(), relative.z()};
                        for (int axis = 0; axis < 3; axis++) {
                            float coordinate = xyz[axis] * particle.getQuadSize(tick) + offset[axis];
                            assertEquals(Double.doubleToLongBits((double) coordinate), Double.doubleToLongBits(actual.get(i)[axis]));
                        }
                    }
                }
            }
        }
    }

    private static class TestCamera extends Camera {
        TestCamera(SectorVec3 position) {
            this.setPosition(position);
        }
        void rotate(float yaw, float pitch) {
            this.setRotation(yaw, pitch);
        }
    }

    private static class TestParticle extends SingleQuadParticle {
        TestParticle() {
            super(null, 0, 0, 0);
        }
        protected float getU0() {
            return 0;
        }
        protected float getU1() {
            return 1;
        }
        protected float getV0() {
            return 0;
        }
        protected float getV1() {
            return 1;
        }
        public int getLightColor(float tick) {
            return 240;
        }
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }
}
