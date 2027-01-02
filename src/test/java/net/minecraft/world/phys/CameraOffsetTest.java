package net.minecraft.world.phys;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.CameraRelativePosition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.SectorClipper;
import org.junit.jupiter.api.Test;

class CameraOffsetTest {
    @Test
    void cameraRaysCanLeaveAnEmptyWorldAtEitherEdge() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        for (Int1088 edge : new Int1088[] {Int1088.MIN, Int1088.MAX}) {
            double direction = edge.equals(Int1088.MIN) ? -4.0D : 4.0D;
            SectorVec3 eye = SectorVec3.fromBlockAndFraction(edge, 0.5D, 80.0D, edge, 0.5D);
            assertEquals(Double.POSITIVE_INFINITY, SectorClipper.clipCameraDistance(EmptyBlockGetter.INSTANCE, eye, Vec3.ZERO, new Vec3(direction, 0.0D, direction), new TestEntity()));
        }
    }

    private static final class TestEntity extends Entity {
        TestEntity() {
            super(EntityType.PIG, null);
        }

        protected void defineSynchedData() {}

        protected void readAdditionalSaveData(CompoundTag tag) {}

        protected void addAdditionalSaveData(CompoundTag tag) {}

        public Packet<?> getAddEntityPacket() {
            return null;
        }
    }

    @Test
    void cameraCanCrossBothEdgesWithoutMovingItsWorldAnchor() {
        SectorVec3 eye = SectorVec3.fromBlockAndFraction(Int1088.MAX, 0.5D, 80.0D, Int1088.MIN, 0.5D);
        SectorVec3 camera = eye.offsetCamera(4.0D, 1.0D, -4.0D);
        assertFalse(camera.isInsideWorld());
        assertEquals(new Vec3(4.0D, 1.0D, -4.0D), camera.relativeTo(eye));
        CameraRelativePosition render = CameraRelativePosition.of(camera);
        assertEquals(-4.5D, render.relativeX(Int1088.MAX));
        assertEquals(3.5D, render.relativeZ(Int1088.MIN));
        assertEquals(eye, camera.offsetCamera(-4.0D, -1.0D, 4.0D));
        assertTrue(eye.isInsideWorld());
        assertTrue(eye.add(4.0D, 0.0D, -4.0D).isInsideWorld());
    }

    @Test
    void ordinaryCameraMotionRemainsNormalized() {
        SectorVec3 eye = SectorVec3.fromBlockAndFraction(10L, 0.25D, 80.0D, -10L, 0.75D);
        assertEquals(eye.add(-4.0D, 2.0D, 4.0D), eye.offsetCamera(-4.0D, 2.0D, 4.0D));
    }

    @Test
    void fogScratchMatchesImmutableCameraSamplesAcrossSeamsAndWorldEdges() {
        SectorVec3.Offset scratch = new SectorVec3.Offset();
        BlockPos.MutableBlockPos block = new BlockPos.MutableBlockPos();
        for (Int1088 x : new Int1088[] {Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE), Int1088.of(-1, 7), Int1088.MIN, Int1088.MAX}) {
            SectorVec3 inside = SectorVec3.fromBlockAndFraction(x, 0.95D, -0.05D, x, 0.05D);
            for (SectorVec3 camera : new SectorVec3[] {inside, inside.offsetCamera(0.1D, 0, -0.1D)}) {
                for (double dx : new double[] {-1.1D, -0.125D, 0, 0.125D, 1.1D}) {
                    SectorVec3 expected = camera.offsetCamera(dx, dx, -dx);
                    scratch.setCamera(camera, dx, dx, -dx);
                    assertEquals(expected.blockX(), scratch.blockX());
                    assertEquals(expected.blockZ(), scratch.blockZ());
                    assertEquals(expected.subX(), scratch.subX());
                    assertEquals(expected.subZ(), scratch.subZ());
                    assertEquals(expected.y(), scratch.y());
                    assertEquals(expected.isInsideWorld(), scratch.isInsideWorld());
                    if (expected.isInsideWorld()) assertEquals(expected.blockPosition(), scratch.writeBlockPosition(block));
                }
            }
        }
    }
}
