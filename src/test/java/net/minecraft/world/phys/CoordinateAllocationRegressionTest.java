package net.minecraft.world.phys;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CoordinateAllocationRegressionTest {
    @Test
    void scalarDistancesAndCachedOriginsPreserveWideAndEndpointArithmetic() {
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE),
                Int1088.fromLong(Long.MIN_VALUE), Int1088.ONE.shiftLeftSaturated(160),
                Int1088.ONE.shiftLeftSaturated(1024).negate(), Int1088.MIN, Int1088.MAX}) {
            SectorVec3 position = SectorVec3.fromBlockAndFraction(base, 0.25, -64.5, base, 0.75);
            SectorPhysicsOrigin origin = SectorPhysicsOrigin.from(position);
            assertSame(origin, SectorPhysicsOrigin.from(position));
            assertEquals(position.blockX(), origin.originBlockX());
            assertEquals(-65, origin.originBlockY());
            for (double step : new double[] {-1024.75, -1, -0.25, 0, 0.25, 1, 1024.75}) {
                SectorVec3 other = position.add(step, 3.5, -step);
                assertEquals(position.relativeTo(other).lengthSqr(), position.distanceToSqr(other));
            }
        }
        SectorVec3 invalidY = SectorVec3.fromApproximate(0, 0x1.0p31, 0);
        assertThrows(IllegalStateException.class, () -> SectorPhysicsOrigin.from(invalidY));
    }

    @Test
    void localTraversalMatchesImmutableArithmeticAcrossCarriesAndWorldEdges() {
        BlockPos.MutableBlockPos scratch = new BlockPos.MutableBlockPos();
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE),
                Int1088.fromLong(Long.MIN_VALUE), Int1088.ONE.shiftLeftSaturated(160),
                Int1088.ONE.shiftLeftSaturated(1024).negate(), Int1088.MIN, Int1088.MAX}) {
            SectorVec3 position = SectorVec3.fromBlockAndFraction(base, 0.25, 64.5, base, 0.75);
            for (double offset : new double[] {-1024.75, -1.5, -0.25, 0, 0.25, 1.5, 1024.75}) {
                assertEquals(position.add(offset, -0.75, -offset).blockPosition(),
                        position.blockPositionAfterOffset(offset, -0.75, -offset, scratch));
            }
        }
    }

    @Test
    void mutableSnapshotsAndSectionKeysNeverFollowTheirSource() {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.ONE.shiftLeftSaturated(160),
                Int1088.ONE.shiftLeftSaturated(1024).negate()}) {
            cursor.set(base, 65, base);
            BlockPos snapshot = cursor.immutable();
            SectionPos section = SectionPos.of(cursor);
            SectionPos zero = SectionPos.getZeroNode(section);
            assertSame(snapshot, cursor.immutable());
            assertSame(zero, SectionPos.getZeroNode(section));
            cursor.move(1, 0, 1);
            assertEquals(base, snapshot.getX());
            assertTrue(section.contains(cursor));
            cursor.move(32, 16, 32);
            assertFalse(section.contains(cursor));
            assertNotEquals(section, SectionPos.of(cursor));
            cursor.set(base, 65, base);
            assertSame(section, SectionPos.of(cursor));
            assertSame(snapshot, cursor.immutable());
            assertEquals(0, zero.y());
            assertEquals(section.x(), zero.x());
        }
    }

    @Test
    void ordinaryAndExactDistancesAgreeWithoutLosingWideOffsets() {
        Vec3 ordinary = new Vec3(-12.25, 65, 9.75);
        assertTrue(ordinary.closerThan(new Vec3(-12, 65, 10), 1));
        assertFalse(ordinary.closerThan(new Vec3(-12, 65, 10), 0.25));
        Int1088 base = Int1088.ONE.shiftLeftSaturated(1024);
        SectorVec3 exact = SectorVec3.fromBlockAndFraction(base, 0.25, 65, base, 0.75);
        assertEquals(0.125, exact.toExactVec3().distanceToSqr(exact.add(0.25, 0, -0.25).toExactVec3()));
        assertTrue(exact.toExactVec3().closerThan(exact.add(0.25, 0, -0.25).toExactVec3(), 1));
        assertSame(exact.blockPosition(), exact.blockPosition());
    }

    @Test
    void endpointNormalizationPreservesSaturation() {
        for (Int1088 base : new Int1088[] {Int1088.ZERO, Int1088.MIN, Int1088.MAX}) {
            for (double fraction : new double[] {-4.75, -1, -0.0, 0.25, 1, 4.75,
                    Double.NaN, Double.POSITIVE_INFINITY, 0x1.0p70}) {
                SectorVec3 expected = SectorVec3.fromBlockAndFraction(base, fraction, 0, base, fraction);
                SectorAABB bounds = new SectorAABB(base, fraction, 0, base, fraction,
                        base, fraction, 1, base, fraction);
                assertEquals(expected.blockX(), bounds.minBlockX());
                assertEquals(expected.subX(), bounds.minSubX());
                assertEquals(expected.blockZ(), bounds.maxBlockZ());
                assertEquals(expected.subZ(), bounds.maxSubZ());
            }
        }
    }
}
