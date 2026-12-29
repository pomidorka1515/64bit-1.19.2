package net.minecraft.core;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class MutableCoordinateSnapshotTest {
    private static final Int1088[] ESCAPED = new Int1088[256];
    private static volatile long sink;

    @Test
    void snapshotsSurviveEveryMutationPath() {
        Int1088 wide = Int1088.ONE.shiftLeftSaturated(1024).addSaturated(7);
        for (Int1088 value : new Int1088[] {Int1088.fromLong(-12345), Int1088.of(7, 8), wide, Int1088.MIN, Int1088.MAX}) {
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(value, 64, value);
            assertSame(value, cursor.getX());
            assertSame(value, cursor.getZ());
            checkMutation(cursor, () -> cursor.setX(12345));
            checkMutation(cursor, () -> cursor.setZ(-67890));
            checkMutation(cursor, () -> cursor.set(value, 64, value));
            checkMutation(cursor, () -> cursor.set(new BlockPos(value, 65, wide)));
            checkMutation(cursor, () -> cursor.setWithOffset(cursor, Direction.EAST));
            checkMutation(cursor, () -> cursor.setWithOffset(cursor, Direction.NORTH));
            checkMutation(cursor, () -> cursor.move(-1, 2, 1));
            checkMutation(cursor, () -> cursor.setWithOffset(cursor, new BlockPos(wide, 1, wide)));
            checkMutation(cursor, () -> cursor.setWithOffset(cursor, cursor));
            checkMutation(cursor, () -> cursor.set(cursor));
            checkMutation(cursor, () -> cursor.set(1.5, 2.5, -3.5));
            checkMutation(cursor, () -> cursor.clamp(Direction.Axis.X, -10, 10));
        }
    }

    private static void checkMutation(BlockPos.MutableBlockPos cursor, Runnable mutation) {
        Int1088 oldX = cursor.getX(), oldZ = cursor.getZ();
        String oldXHex = oldX.toHex(), oldZHex = oldZ.toHex();
        mutation.run();
        long[] words = new long[Int1088.LIMBS];
        cursor.copyX(words);
        assertEquals(Int1088.fromFixedLimbs(words), cursor.getX());
        cursor.copyZ(words);
        assertEquals(Int1088.fromFixedLimbs(words), cursor.getZ());
        assertSame(cursor.getX(), cursor.getX());
        assertSame(cursor.getZ(), cursor.getZ());
        assertEquals(oldXHex, oldX.toHex());
        assertEquals(oldZHex, oldZ.toHex());
    }

    @Test
    void iteratorDirectWritesInvalidateSnapshotsIncludingAfterExternalMutation() {
        for (Int1088 base : new Int1088[] {Int1088.fromLong(-2), Int1088.ONE.shiftLeftSaturated(1024)}) {
            int index = 0;
            Int1088 previous = null;
            for (BlockPos pos : BlockPos.betweenClosed(base, 0, base, base.addSaturated(3), 1, base.addSaturated(1))) {
                Int1088 expectedX = base.addSaturated(index & 3);
                Int1088 expectedZ = base.addSaturated(index >>> 3);
                assertEquals(expectedX, pos.getX());
                assertEquals(expectedZ, pos.getZ());
                if (previous != null)
                    assertEquals(base.addSaturated((index - 1) & 3), previous);
                previous = pos.getX();
                ((BlockPos.MutableBlockPos) pos).set(Int1088.MIN, 12, Int1088.MAX);
                ++index;
            }
            assertEquals(16, index);
        }
        var random = RandomSource.create(1088);
        for (BlockPos pos : BlockPos.randomBetweenClosed(random, 100, -8, 0, -8, 7, 15, 7)) {
            BlockPos.MutableBlockPos cursor = (BlockPos.MutableBlockPos) pos;
            assertEquals(cursor.xLow(), cursor.getX().lowLimb());
            assertEquals(cursor.zLow(), cursor.getZ().lowLimb());
            checkMutation(cursor, () -> cursor.move(1, 0, 1));
        }
    }

    @Test
    void limbCacheChecksEveryBitCanonicalizesAndNeverRetainsTheInputArray() {
        long[] words = new long[Int1088.LIMBS + 4];
        for (int length = 1; length <= Int1088.LIMBS; ++length) {
            Arrays.fill(words, 0L);
            words[2] = 12345;
            words[length + 1] = length == 1 ? 12345 : 7;
            Int1088 first = Int1088.fromLimbs(words, 2, length);
            assertSame(first, Int1088.fromLimbs(words, 2, length));
            String original = first.toHex();
            // Same low and top words deliberately collide when an interior word changes.
            for (int limb = 0; limb < length; ++limb) {
                words[2 + limb] ^= 64;
                Int1088 changed = Int1088.fromLimbs(words, 2, length);
                assertNotEquals(first, changed);
                assertEquals(original, first.toHex());
                words[2 + limb] ^= 64;
                assertEquals(first, Int1088.fromLimbs(words, 2, length));
            }
        }
        for (long value : new long[] {0, 1, -1, 12345, -12345, Long.MIN_VALUE, Long.MAX_VALUE}) {
            Arrays.fill(words, value >> 63);
            words[2] = value;
            Int1088 first = Int1088.fromLimbs(words, 2, 1);
            assertSame(first, Int1088.fromLimbs(words, 2, Int1088.LIMBS));
        }
        assertThrows(IndexOutOfBoundsException.class, () -> Int1088.fromLimbs(words, -1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> Int1088.fromLimbs(words, words.length, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> Int1088.fromLimbs(words, 5, Int1088.LIMBS));
    }

    @Test
    void warmedEscapingReadsAndMovingNeighborsAllocateNoPerCallGarbage() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        for (int bits : new int[] {0, 64, 160, 1024}) {
            Int1088 base = bits == 0 ? Int1088.fromLong(100000) : Int1088.ONE.shiftLeftSaturated(bits);
            BlockPos origin = new BlockPos(base, 64, base.negate());
            BlockPos.MutableBlockPos cursor = origin.mutable();
            for (int i = 0; i < 20; ++i) sink = movingReads(origin, cursor);
            long thread = Thread.currentThread().getId();
            long before = bean.getThreadAllocatedBytes(thread);
            sink = movingReads(origin, cursor);
            long bytes = bean.getThreadAllocatedBytes(thread) - before;
            assertTrue(bytes < 1024, "bits=" + bits + " allocated " + bytes + " bytes");

            long[][] words = new long[256][Int1088.LIMBS];
            for (int i = 0; i < words.length; ++i) base.addSaturated(i).copyFixed(words[i], 0);
            for (int i = 0; i < 20; ++i) sink = limbReads(words, base.limbCount());
            before = bean.getThreadAllocatedBytes(thread);
            sink = limbReads(words, base.limbCount());
            bytes = bean.getThreadAllocatedBytes(thread) - before;
            assertTrue(bytes < 1024, "fromLimbs bits=" + bits + " allocated " + bytes + " bytes");
        }
    }

    private static long limbReads(long[][] words, int length) {
        long sum = 0;
        for (int i = 0; i < 100000; ++i) {
            Int1088 value = Int1088.fromLimbs(words[i & 255], 0, length);
            ESCAPED[i & 255] = value;
            sum += value.lowLimb();
        }
        return sum;
    }

    private static long movingReads(BlockPos origin, BlockPos.MutableBlockPos cursor) {
        long sum = 0;
        for (int i = 0; i < 100000; ++i) {
            cursor.setWithOffset(origin, i & 15, 0, (i >>> 4) & 15);
            Int1088 x = cursor.getX(), z = cursor.getZ();
            ESCAPED[i & 255] = x;
            ESCAPED[(i + 1) & 255] = z;
            sum += x.lowLimb() + z.lowLimb();
            assertSame(x, cursor.getX());
            assertSame(z, cursor.getZ());
        }
        return sum;
    }
}
