package net.minecraft.client.particle;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPosScratch;
import net.minecraft.core.Int1088;
import net.minecraft.world.level.gameevent.BlockPositionSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class ParticleInt1088Test {
    private static volatile double allocationSink;

    @Test
    void shriekAndVibrationRenderBothFacesWithoutTemporaryVertices() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        bean.setThreadAllocatedMemoryEnabled(true);
        Int1088 base = Int1088.ONE.shiftLeftSaturated(1024);
        SectorVec3 spawn = SectorVec3.fromBlockAndFraction(base, 0.75, 64.5, base, 0.25);
        Camera camera = new Camera() {{ setPosition(spawn); }};
        ShriekParticle shriek = Particle.createAt(spawn, () -> new ShriekParticle(null, 0, 64.5, 0, 0) {
            protected float getU0() { return 0; }
            protected float getU1() { return 1; }
            protected float getV0() { return 0; }
            protected float getV1() { return 1; }
        });
        BlockPositionSource destination = new BlockPositionSource(new BlockPos(base.addSaturated(3), 66, base.addSaturated(-2)));
        VibrationSignalParticle vibration = Particle.createAt(spawn, () -> new VibrationSignalParticle(null, 0, 64.5, 0, destination, 32) {
            protected float getU0() { return 0; }
            protected float getU1() { return 1; }
            protected float getV0() { return 0; }
            protected float getV1() { return 1; }
        });
        CapturedVertices sample = new CapturedVertices();
        vibration.render(sample, camera, 0.5F);
        shriek.render(sample, camera, 0.5F);
        assertEquals(16, sample.completed);
        CapturedVertices counter = new CapturedVertices() {
            @Override public VertexConsumer vertex(double x, double y, double z) { return this; }
        };
        for (int pass = 0; pass < 3; ++pass) {
            counter.completed = 0;
            long before = bean.getThreadAllocatedBytes(Thread.currentThread().getId());
            for (int i = 0; i < 50_000; ++i) {
                vibration.age = i & 31;
                vibration.tick();
                vibration.render(counter, camera, 0.5F);
                shriek.render(counter, camera, 0.5F);
            }
            long bytes = bean.getThreadAllocatedBytes(Thread.currentThread().getId()) - before;
            assertEquals(800_000, counter.completed);
            if (pass == 2) {
                System.out.printf("vibration tick + render + shriek render: %.2f B/step%n", bytes / 50_000.0D);
                assertTrue(bytes < 50_000 * 2L, "special particle allocations: " + bytes);
            }
        }
    }

    @Test
    void movementRenderingAndBlockCrossingsDoNotAllocateAfterWarmup() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        bean.setThreadAllocatedMemoryEnabled(true);
        Int1088 base = Int1088.ONE.shiftLeftSaturated(1024).subtractSaturated(Int1088.ONE);
        SectorVec3 spawn = SectorVec3.fromBlockAndFraction(base, 0.875, 64.5, base, 0.125);
        Probe particle = Particle.createAt(spawn, Probe::new);
        Camera camera = new Camera() {{ setPosition(spawn); }};
        for (int pass = 0; pass < 3; ++pass) {
            long before = bean.getThreadAllocatedBytes(Thread.currentThread().getId());
            for (int i = 0; i < 100_000; ++i) {
                // New endpoints every step, alternating between both sides of a wide carry.
                double dx = (i & 1) == 0 ? 0.5D : -0.5D;
                particle.xo = particle.x;
                particle.yo = particle.y;
                particle.zo = particle.z;
                particle.move(dx, 0.0D, -dx);
                particle.setPos(particle.x, 64 + (i & 8191) / 8192.0D, particle.z);
                var relative = particle.cameraRelativeRenderPosition(camera, 0.25F);
                try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
                    allocationSink = relative.x() + relative.y() + relative.z() + particle.blockPositionForQuery(scratch.pos()).xLow();
                }
            }
            long bytes = bean.getThreadAllocatedBytes(Thread.currentThread().getId()) - before;
            if (pass == 2) {
                System.out.printf("moving particle + render + block crossing: %.2f B/step%n", bytes / 100_000.0D);
                assertTrue(bytes < 100_000 * 2L, "moving particle allocations: " + bytes);
            }
        }
    }

    @Test
    void publicBoundingBoxesAreStableSnapshotsWhileMovementKeepsTheirExtents() {
        Probe particle = new Probe();
        AABB original = new AABB(-1, 63, -4, 3, 65, 2);
        particle.setBoundingBox(original);
        assertSame(original, particle.getBoundingBox());
        particle.move(0.25, -0.5, 1.0);
        AABB moved = particle.getBoundingBox();
        assertEquals(original.move(0.25, -0.5, 1.0), moved);
        assertSame(moved, particle.getBoundingBox());
        assertEquals(1.25, particle.x);
        assertEquals(62.5, particle.y);
        assertEquals(0.0, particle.z);
        assertEquals(-1.0, original.minX);
    }

    @Test
    void renderPositionQueriesAllocateNothingAfterTickSnapshotsAreWarm() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        bean.setThreadAllocatedMemoryEnabled(true);
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.ONE.shiftLeftSaturated(160), Int1088.ONE.shiftLeftSaturated(1024).negate()}) {
            SectorVec3 spawn = SectorVec3.fromBlockAndFraction(base, 0.75, 64.5, base, 0.25);
            Probe particle = Particle.createAt(spawn, Probe::new);
            particle.x = 0.5;
            particle.z = -0.5;
            Camera camera =
                    new Camera() {
                        {
                            setPosition(spawn);
                        }
                    };
            for (int i = 0; i < 100000; ++i) allocationSink = query(particle, camera, i);
            long before = bean.getThreadAllocatedBytes(Thread.currentThread().getId());
            for (int i = 0; i < 100000; ++i) allocationSink = query(particle, camera, i);
            long bytes = bean.getThreadAllocatedBytes(Thread.currentThread().getId()) - before;
            System.out.printf("particle render + block query limbs=%d: %.2f B/op%n", base.limbCount(), bytes / 100000.0);
            assertTrue(bytes < 100000 * 2L, "render allocations: " + bytes);
        }
    }

    private static double query(Probe particle, Camera camera, int i) {
        var relative = particle.cameraRelativeRenderPosition(camera, (i & 255) / 256.0F);
        return relative.x() + relative.y() + relative.z() + particle.blockPosition().xLow();
    }

    @Test
    void repeatedRenderQueriesReuseSnapshotsAndPreserveWorldEdgeInterpolation() {
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.MIN, Int1088.MAX, Int1088.ONE.shiftLeftSaturated(1024)}) {
            SectorVec3 spawn = SectorVec3.fromBlockAndFraction(base, 0.75, 64.5, base, 0.25);
            Probe particle = Particle.createAt(spawn, Probe::new);
            particle.x = 2.5;
            particle.z = -2.5;
            SectorVec3 position = particle.exactPosition();
            assertSame(position, particle.exactPosition());
            Camera camera =
                    new Camera() {
                        {
                            setPosition(spawn);
                        }
                    };
            for (float tick : new float[] {-1, 0, 0.25F, 0.5F, 1, 1.5F}) {
                Vec3 expected = particle.interpolatedExactPosition(tick).relativeTo(spawn);
                Vec3 actual = particle.cameraRelativePosition(camera, tick);
                assertEquals(expected.x, actual.x, 1e-12);
                assertEquals(expected.y, actual.y, 1e-12);
                assertEquals(expected.z, actual.z, 1e-12);
                var render = particle.cameraRelativeRenderPosition(camera, tick);
                assertEquals((float) expected.x, render.x(), 1e-6F);
                assertEquals((float) expected.y, render.y(), 1e-6F);
                assertEquals((float) expected.z, render.z(), 1e-6F);
            }
            assertEquals(position.blockPosition(), particle.blockPosition());
            particle.x += 1;
            assertNotSame(position, particle.exactPosition());
            assertEquals(spawn.add(particle.x, 0, particle.z).blockPosition(), particle.blockPosition());
        }
    }

    @Test
    void renderedQuadVerticesStayLocalWhileCameraMovesAtWideCoordinates() {
        for (int bit : new int[] {0, 127, 1024}) {
            for (int sign : new int[] {-1, 1}) {
                Int1088 base = Int1088.ONE.shiftLeftSaturated(bit).multiplySaturated(sign);
                SectorVec3 origin = SectorVec3.fromBlockAndFraction(base, 0.75D, 64.5D, base.negate(), 0.25D);
                Quad particle = Particle.createAt(origin, Quad::new);
                particle.move(0.5D, 0.25D, -0.5D);
                for (float tick : new float[] {0, 0.25F, 0.5F, 0.75F, 1}) {
                    // Move the camera with the interpolated particle: the emitted quad
                    // must remain identical even when either crosses a block boundary.
                    SectorVec3 cameraPosition = origin.add(0.5D * tick - 2, 0.25D * tick - 1, -0.5D * tick + 3);
                    Camera camera =
                            new Camera() {
                                {
                                    this.setPosition(cameraPosition);
                                }
                            };
                    CapturedVertices vertices = new CapturedVertices();
                    particle.render(vertices, camera, tick);
                    assertEquals(List.of(new Vec3(1.5, 0.5, -3), new Vec3(1.5, 1.5, -3), new Vec3(2.5, 1.5, -3), new Vec3(2.5, 0.5, -3)), vertices.positions);
                    assertEquals(4, vertices.completed);
                }
            }
        }
    }

    @Test
    void localMotionInterpolationAndBlockQueriesRetainFullWidthAnchors() {
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.of(-1, 123), Int1088.of(Long.MAX_VALUE, -123), Int1088.MIN.add(Int1088.fromLong(8)), Int1088.MAX.subtract(Int1088.fromLong(8))}) {
            SectorVec3 spawn = SectorVec3.fromBlockAndFraction(base, 0.75D, 64.5D, base, 0.25D);
            Probe particle = Particle.createAt(spawn, Probe::new);
            particle.move(0.5D, 0.25D, -0.5D);
            Vec3 delta = particle.exactPosition().relativeTo(spawn);
            assertEquals(0.5D, delta.x);
            assertEquals(0.25D, delta.y);
            assertEquals(-0.5D, delta.z);
            assertEquals(base.add(Int1088.ONE), particle.blockPosition().getX());
            assertEquals(base.subtract(Int1088.ONE), particle.blockPosition().getZ());
            Vec3 interpolated = particle.interpolatedExactPosition(0.5F).relativeTo(spawn);
            assertEquals(0.25D, interpolated.x);
            assertEquals(0.125D, interpolated.y);
            assertEquals(-0.25D, interpolated.z);
        }
    }

    @Test
    void nestedProviderContextsRestoreOnSuccessAndFailure() {
        SectorVec3 outer = SectorVec3.fromBlockAndFraction(Int1088.of(-1, 8), 0.25D, 64, Int1088.ZERO, 0);
        SectorVec3 inner = outer.add(2, 1, -2);
        Particle.createAt(
                outer,
                () -> {
                    assertEquals(inner.blockPosition(), Particle.createAt(inner, Probe::new).blockPosition());
                    assertThrows(
                            IllegalStateException.class,
                            () -> Particle.createAt(inner, () -> {
                                throw new IllegalStateException();
                            }));
                    assertEquals(outer.blockPosition(), new Probe().blockPosition());
                    return new Probe();
                });
        assertEquals(Int1088.ZERO, new Probe().blockPosition().getX());
    }

    private static class Probe extends Particle {
        Probe() {
            super(null, 0, 0, 0);
            this.hasPhysics = false;
        }

        public void render(VertexConsumer buffer, Camera camera, float partialTick) {}

        public ParticleRenderType getRenderType() {
            return ParticleRenderType.NO_RENDER;
        }
    }

    private static class Quad extends SingleQuadParticle {
        Quad() {
            super(null, 0, 0, 0);
            this.hasPhysics = false;
            this.quadSize = 0.5F;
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

        public int getLightColor(float partialTick) {
            return 0;
        }

        public ParticleRenderType getRenderType() {
            return ParticleRenderType.NO_RENDER;
        }
    }

    private static class CapturedVertices implements VertexConsumer {
        final List<Vec3> positions = new ArrayList<>();
        int completed;

        public VertexConsumer vertex(double x, double y, double z) {
            assertTrue(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z));
            this.positions.add(new Vec3(x, y, z));
            return this;
        }

        public VertexConsumer color(int r, int g, int b, int a) {
            return this;
        }

        public VertexConsumer uv(float u, float v) {
            return this;
        }

        public VertexConsumer overlayCoords(int u, int v) {
            return this;
        }

        public VertexConsumer uv2(int u, int v) {
            return this;
        }

        public VertexConsumer normal(float x, float y, float z) {
            return this;
        }

        public void endVertex() {
            ++this.completed;
        }

        public void defaultColor(int r, int g, int b, int a) {}

        public void unsetDefaultColor() {}
    }
}
