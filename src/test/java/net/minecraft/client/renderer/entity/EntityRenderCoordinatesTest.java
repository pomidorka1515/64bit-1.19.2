package net.minecraft.client.renderer.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.SectorAABB;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class EntityRenderCoordinatesTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void shadowSamplingUsesExactLocalOffsetsWithoutRepeatingEdgeBlocks() {
        for (Int1088 origin :
                new Int1088[] {
                        Int1088.ZERO,
                        Int1088.of(-1, 123),
                        Int1088.ONE.shiftLeftSaturated(127),
                        Int1088.ONE.shiftLeftSaturated(127).negate(),
                        Int1088.ONE.shiftLeftSaturated(1024),
                        Int1088.ONE.shiftLeftSaturated(1024).negate(),
                        Int1088.of(Long.MAX_VALUE, -123),
                        Int1088.MIN.addSaturated(2),
                        Int1088.MAX.addSaturated(-2), Int1088.MIN, Int1088.MAX}) {
            BlockPos base = new BlockPos(origin, 0, origin);
            BlockPos.MutableBlockPos sample = new BlockPos.MutableBlockPos();
            long min = WorldBounds.clampMinBlockOffset(origin, -4L);
            long max = WorldBounds.clampMaxBlockOffset(origin, 4L);
            for (long offset = -4L; offset <= 4L; ++offset) {
                Int1088 expected = origin.addSaturated(offset);
                long actual = WorldBounds.signedDifferenceAsLong(expected, origin);
                assertEquals(actual == offset, offset >= min && offset <= max);
                if (offset >= min && offset <= max) {
                    sample.setWithOffset(base, offset, 0, offset);
                    assertEquals(expected, sample.getX());
                    assertEquals(expected, sample.getZ());
                }
            }
        }
    }

    @Test
    void interpolatedBeamAndHitboxGeometryIsTranslationInvariant() {
        for (Int1088 origin :
                new Int1088[] {
                        Int1088.ZERO,
                        Int1088.of(-1, 123),
                        Int1088.ONE.shiftLeftSaturated(127),
                        Int1088.ONE.shiftLeftSaturated(127).negate(),
                        Int1088.ONE.shiftLeftSaturated(1024),
                        Int1088.ONE.shiftLeftSaturated(1024).negate(),
                        Int1088.of(Long.MAX_VALUE, -123)}) {
            SectorVec3 old = SectorVec3.fromBlockAndFraction(origin, 0.75D, 64.0D, origin, 0.25D);
            SectorVec3 current = old.add(1.0D, 2.0D, -1.0D);
            SectorVec3 interpolated = old.lerpTo(current, 0.5D);
            Vec3 beam = current.add(4.0D, 0.5D, 3.0D).relativeTo(interpolated);
            assertEquals(4.5D, beam.x);
            assertEquals(1.5D, beam.y);
            assertEquals(2.5D, beam.z);
            Vec3 delta = interpolated.relativeTo(current);
            AABB box = SectorAABB.around(current, 1.0D, 2.0D).move(delta.x, delta.y, delta.z).toLocalAABB(interpolated);
            assertEquals(-0.5D, box.minX);
            assertEquals(0.5D, box.maxX);
            assertEquals(0.0D, box.minY);
            assertEquals(2.0D, box.maxY);
            assertEquals(-0.5D, box.minZ);
            assertEquals(0.5D, box.maxZ);
        }
    }
}
