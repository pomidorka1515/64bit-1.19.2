package net.minecraft.client.renderer.culling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import com.mojang.math.Matrix4f;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.phys.SectorVec3;
import org.junit.jupiter.api.Test;

class RenderSectionBoundsTest {
    private static final class MovingCamera extends Camera {
        private SectorVec3 position;

        @Override
        public SectorVec3 getExactPosition() {
            return this.position;
        }
    }

    private static Frustum prepare(MovingCamera camera) {
        Matrix4f identity = new Matrix4f();
        identity.setIdentity();
        Frustum frustum = new Frustum(Matrix4f.createScaleMatrix(0.002F, 0.003F, 0.004F), identity);
        frustum.prepare(camera);
        return frustum;
    }

    @Test
    void cachedBoundsMatchExactPathAcrossFramesRebasesTeleportsAndWorldEdges() {
        for (Int1088 base : new Int1088[]{Int1088.ZERO, Int1088.ONE.shiftLeftSaturated(160),
                Int1088.ONE.shiftLeftSaturated(1024), Int1088.ONE.shiftLeftSaturated(1024).negate(),
                Int1088.MIN, Int1088.MAX.subtractSaturated(Int1088.fromLong(8192))}) {
            MovingCamera camera = new MovingCamera();
            camera.position = SectorVec3.fromBlockAndFraction(base, 0.25, 128.5, base, 0.75);
            Frustum first = prepare(camera);
            BlockPos[] positions = new BlockPos[257];
            Frustum.SectionBounds[] bounds = new Frustum.SectionBounds[positions.length];
            java.util.Random random = new java.util.Random(1234);
            for (int i = 0; i < bounds.length; ++i) {
                positions[i] = new BlockPos(base.addSaturated(Int1088.fromLong(random.nextInt(16384) - 8192)),
                        random.nextInt(2048) - 1024, base.addSaturated(Int1088.fromLong(random.nextInt(16384) - 8192)));
                bounds[i] = first.createSectionBounds(positions[i]);
            }
            RenderOrigin origin = camera.getFrustumOrigin(camera.position);
            for (long movement : new long[]{0, 1, 4096, 4097, -4097, 0, WorldBounds.MAX_SAFE_LOCAL_SPAN + 32,
                    Long.MAX_VALUE, 0}) {
                camera.position = SectorVec3.fromBlockAndFraction(base.addSaturated(Int1088.fromLong(movement)),
                        0.875, 128.125, base, 0.125);
                Frustum next = prepare(camera);
                Frustum copy = new Frustum(next);
                for (int i = 0; i < bounds.length; ++i) {
                    assertEquals(next.isRenderSectionVisible(positions[i]), next.isRenderSectionVisible(bounds[i]),
                            "movement=" + movement + " section=" + i);
                    assertEquals(next.isRenderSectionVisible(positions[i]), copy.isRenderSectionVisible(bounds[i]));
                }
                if (movement == 1) assertSame(origin, camera.getFrustumOrigin(camera.position));
                if (movement == 4097) assertNotSame(origin, camera.getFrustumOrigin(camera.position));
            }
        }
    }

    @Test
    void sharedTilesMatchExactCullingWithRotatedPlanesAndMovingCamera() {
        MovingCamera camera = new MovingCamera();
        Int1088 base = Int1088.ONE.shiftLeftSaturated(1024);
        camera.position = SectorVec3.fromBlockAndFraction(base, 0.25, 128.5, base, 0.75);
        Frustum initial = prepare(camera);
        BlockPos[] positions = new BlockPos[8192];
        Frustum.SectionBounds[] bounds = new Frustum.SectionBounds[positions.length];
        java.util.Random random = new java.util.Random(89743);
        for (int i = 0; i < bounds.length; ++i) {
            positions[i] = new BlockPos(base.add(Int1088.fromLong(random.nextInt(2048) - 1024)),
                    random.nextInt(1024) - 512, base.add(Int1088.fromLong(random.nextInt(2048) - 1024)));
            bounds[i] = initial.createSectionBounds(positions[i]);
        }
        for (int frame = 0; frame < 32; ++frame) {
            Matrix4f view = new Matrix4f();
            view.setIdentity();
            view.multiply(com.mojang.math.Vector3f.YP.rotationDegrees(frame * 13));
            view.multiply(com.mojang.math.Vector3f.XP.rotationDegrees(frame * 7));
            Frustum frustum = new Frustum(view, Matrix4f.createScaleMatrix(0.002F, 0.003F, 0.004F));
            camera.position = SectorVec3.fromBlockAndFraction(base.add(Int1088.fromLong(frame * 17)),
                    frame / 32.0, 128.5, base, 0.75);
            frustum.prepare(camera);
            for (int pass = 0; pass < 2; ++pass) {
                for (int i = 0; i < bounds.length; ++i) {
                    assertEquals(frustum.isRenderSectionVisible(positions[i]), frustum.isRenderSectionVisible(bounds[i]),
                            "frame=" + frame + " section=" + i);
                }
                // Classification must not survive prepare, even on the same object.
                frustum.prepare(camera);
            }
        }
    }

    @Test
    void distantBoundsCanBecomeVisibleAfterCameraTeleport() {
        MovingCamera camera = new MovingCamera();
        camera.position = SectorVec3.fromApproximate(0, 0, 0);
        Frustum first = prepare(camera);
        BlockPos position = new BlockPos(Int1088.ONE.shiftLeftSaturated(1024), 0, Int1088.ZERO);
        Frustum.SectionBounds bounds = first.createSectionBounds(position);
        camera.position = SectorVec3.fromBlockAndFraction(position.getX(), 0.5, 0.5, position.getZ(), 0.5);
        Frustum next = prepare(camera);
        assertEquals(true, next.isRenderSectionVisible(bounds));
        assertEquals(next.isRenderSectionVisible(position), next.isRenderSectionVisible(bounds));
    }
}
