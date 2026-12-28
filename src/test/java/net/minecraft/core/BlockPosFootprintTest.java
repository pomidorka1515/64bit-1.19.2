package net.minecraft.core;

import java.lang.reflect.Modifier;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BlockPosFootprintTest {
    @Test
    void positionsDoNotCarryDerivedCachesOrDuplicateAxisSnapshots() {
        assertEquals(0, java.util.Arrays.stream(BlockPos.class.getDeclaredFields())
                .filter(field -> !Modifier.isStatic(field.getModifiers())).count());
        assertEquals(0, java.util.Arrays.stream(BlockPos.MutableBlockPos.class.getDeclaredFields())
                .filter(field -> !Modifier.isStatic(field.getModifiers()) && field.getType() == Int1088.class).count());
    }

    @Test
    void derivedSnapshotsSurviveMutationAndFullWidthCacheCollisions() {
        Int1088 wide = Int1088.ONE.shiftLeftSaturated(1024);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (Int1088 base : new Int1088[]{Int1088.MIN, wide.negate(), Int1088.fromLong(-17),
                Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE), wide, Int1088.MAX}) {
            cursor.set(base, -17, base);
            BlockPos original = new BlockPos(cursor);
            ChunkPos chunk = cursor.chunkPosition();
            SectionPos section = SectionPos.of(cursor);
            assertSame(chunk, cursor.chunkPosition());
            assertSame(section, SectionPos.of(cursor));
            assertTrue(chunk.contains(original));
            assertTrue(section.contains(original));

            // Same low limbs/cache slots, different full-width identities.
            cursor.set(base.xor(wide), 33, base.xor(wide));
            assertTrue(cursor.chunkPosition().contains(cursor));
            assertTrue(SectionPos.of(cursor).contains(cursor));
            assertFalse(chunk.contains(cursor));
            assertFalse(section.contains(cursor));
            assertTrue(chunk.contains(original));
            assertTrue(section.contains(original));

            cursor.setX(7).setZ(-8).setY(Integer.MAX_VALUE);
            assertEquals(new ChunkPos(0, -1), cursor.chunkPosition());
            assertTrue(SectionPos.of(cursor).contains(cursor));
            cursor.set(original);
            assertEquals(chunk, cursor.chunkPosition());
            assertEquals(section, SectionPos.of(cursor));
        }
    }

    @Test
    void sharedAxisSnapshotsRemainImmutableAcrossDirectIteratorWrites() {
        for (Int1088 base : new Int1088[]{Int1088.fromLong(-1), Int1088.ONE.shiftLeftSaturated(1024)}) {
            var iterator = BlockPos.betweenClosed(base, 0, base, base.addSaturated(1), 0, base).iterator();
            BlockPos cursor = iterator.next();
            Int1088 x = cursor.getX(), z = cursor.getZ();
            cursor.chunkPosition();
            SectionPos.of(cursor);
            assertSame(cursor, iterator.next());
            assertEquals(base, x);
            assertEquals(base, z);
            assertEquals(base.addSaturated(1), cursor.getX());
            assertEquals(base, cursor.getZ());
            assertTrue(cursor.chunkPosition().contains(cursor));
            assertTrue(SectionPos.of(cursor).contains(cursor));
        }
    }
}
