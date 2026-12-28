package net.minecraft.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.Random;

class SectionContainmentTest {
    @Test
    void sectionSnapshotsSurviveEveryMutableWriter() {
        Int1088 wide = Int1088.ONE.shiftLeftSaturated(1024);
        java.util.List<java.util.function.Consumer<BlockPos.MutableBlockPos>> writers =
                java.util.List.of(
                        p -> p.setX(48L),
                        p -> p.setZ(-48L),
                        p -> p.setY(96),
                        p -> p.setX(wide),
                        p -> p.setZ(wide.negate()),
                        p -> p.set(48L, 96, -48L),
                        p -> p.set(wide, 96, wide),
                        p -> p.set(new BlockPos(wide, 96, wide)),
                        p -> p.setWithOffset(p, Direction.EAST),
                        p -> p.setWithOffset(p, 32L, 0, -32L),
                        p -> p.setWithOffset(p, new Vec3i(wide, 0, wide)),
                        p -> p.move(Direction.WEST, 32),
                        p -> p.move(32, 16, 32),
                        p -> p.clamp(Direction.Axis.X, -16, 16));
        for (Int1088 base : new Int1088[] {Int1088.fromLong(31), wide}) {
            for (var writer : writers) {
                BlockPos.MutableBlockPos block = new BlockPos.MutableBlockPos(base, 64, base);
                BlockPos original = block.immutable();
                SectionPos before = SectionPos.of(block);
                assertSame(before, SectionPos.of(block));
                writer.accept(block);
                SectionPos after = SectionPos.of(block);
                SectionPos expected = SectionPos.of(block.getX().shiftRight(4), block.getY() >> 4, block.getZ().shiftRight(4));
                assertEquals(expected, after);
                assertEquals(expected.hashCode(), after.hashCode());
                assertTrue(after.contains(block));
                assertTrue(before.contains(original));
                assertEquals(expected.equals(before), before.contains(block));
            }
        }
    }

    @Test
    void iteratorPositionsInvalidateSectionSnapshots() {
        for (Int1088 base : new Int1088[] {Int1088.fromLong(15), Int1088.ONE.shiftLeftSaturated(1024)}) {
            for (BlockPos block : BlockPos.betweenClosed(base, 64, base, base.addSaturated(18), 65, base.addSaturated(18))) {
                SectionPos expected = SectionPos.of(block.getX().shiftRight(4), block.getY() >> 4, block.getZ().shiftRight(4));
                assertEquals(expected, SectionPos.of(block));
            }
        }
    }

    @Test
    void containmentNeverMaterializesMutableCoordinates() {
        Int1088 coordinate = Int1088.of(-1, 7);
        BlockPos.MutableBlockPos block =
                new BlockPos.MutableBlockPos(coordinate, 64, coordinate) {
                    @Override
                    public Int1088 getX() {
                        throw new AssertionError("materialized X");
                    }

                    @Override
                    public Int1088 getZ() {
                        throw new AssertionError("materialized Z");
                    }
                };
        assertTrue(SectionPos.of(coordinate.shiftRight(4), 4, coordinate.shiftRight(4)).contains(block));
    }

    @Test
    void primitiveContainmentMatchesShiftedIdentityAtEveryWidth() {
        Random random = new Random(71088);
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        for (int length = 1; length <= Int1088.LIMBS; ++length) {
            for (int iteration = 0; iteration < 40; ++iteration) {
                long[] words = new long[length];
                for (int i = 0; i < length; ++i) words[i] = random.nextLong();
                Int1088 x = Int1088.of(words);
                Int1088 z = x.negate();
                BlockPos block = new BlockPos(x, random.nextInt(), z);
                SectionPos section = SectionPos.of(block);
                mutable.set(block);
                assertTrue(section.contains(block));
                assertTrue(section.contains(mutable));
                assertFalse(section.offset(1, 0, 0).contains(mutable));
                mutable.setY(block.getY() ^ 16);
                assertFalse(section.contains(mutable));
                mutable.set(block).setX(x.xor(Int1088.ONE.shiftLeftSaturated(1024)));
                assertEquals(section.getX().equals(mutable.getX().shiftRight(4)), SectionPos.matchesBlockCoordinate(section.getX(), mutable, true));
            }
        }
        for (Int1088 edge : new Int1088[] {Int1088.MIN, Int1088.MAX}) {
            mutable.set(edge, -1, edge);
            assertTrue(SectionPos.of(mutable).contains(mutable));
        }
    }

    @Test
    void fixedCopiesOverwriteSignExtensionWithoutTouchingAdjacentWords() {
        long[] destination = new long[Int1088.LIMBS + 2];
        java.util.Arrays.fill(destination, 73);
        for (Int1088 value : new Int1088[] {Int1088.MIN, Int1088.MAX, Int1088.of(0, -7), Int1088.ONE, Int1088.fromLong(-1)}) {
            value.copyFixed(destination, 1);
            assertEquals(73, destination[0]);
            assertEquals(73, destination[destination.length - 1]);
            for (int i = 0; i < Int1088.LIMBS; ++i) assertEquals(value.limb(i), destination[i + 1]);
        }
    }
}
