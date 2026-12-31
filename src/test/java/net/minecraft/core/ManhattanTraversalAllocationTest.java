package net.minecraft.core;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class ManhattanTraversalAllocationTest {
    private static final BigInteger MIN = BigInteger.ONE.shiftLeft(1087).negate();
    private static final BigInteger MAX = MIN.negate().subtract(BigInteger.ONE);
    private static volatile long sink;

    @Test
    void offsetBoundsAgreeWithExactArithmeticIncludingSignedLongExtremes() throws Exception {
        Method canOffset = BlockPos.class.getDeclaredMethod("canOffset", Int1088.class, long.class);
        canOffset.setAccessible(true);
        long[] offsets = {Long.MIN_VALUE, Long.MIN_VALUE + 1, -4096, -2, -1, 0, 1, 2, 4096, Long.MAX_VALUE};
        for (long distance : new long[] {0, 1, 2, 4095, 4096, Long.MAX_VALUE}) {
            for (Int1088 coordinate : new Int1088[] {Int1088.MIN.addSaturated(distance), Int1088.MAX.addSaturated(-distance), Int1088.fromLong(distance), Int1088.fromLong(-distance)}) {
                BigInteger origin = new BigInteger(coordinate.toString());
                for (long offset : offsets) {
                    BigInteger sum = origin.add(BigInteger.valueOf(offset));
                    assertEquals(sum.compareTo(MIN) >= 0 && sum.compareTo(MAX) <= 0, canOffset.invoke(null, coordinate, offset));
                }
            }
        }
        // Low-word aliases near an endpoint must still inspect every upper limb.
        for (int limb = 1; limb < Int1088.LIMBS; ++limb) {
            Int1088 distance = Int1088.ONE.shiftLeftSaturated(limb * 64);
            assertEquals(true, canOffset.invoke(null, Int1088.MIN.addSaturated(distance), Long.MIN_VALUE));
            assertEquals(true, canOffset.invoke(null, Int1088.MAX.subtractSaturated(distance), Long.MAX_VALUE));
        }
    }

    @Test
    void searchOrderMatchesIndependentShellEnumerationAtCarriesAndWorldEdges() {
        List<Int1088> coordinates = new ArrayList<>(List.of(Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE), Int1088.fromLong(Long.MIN_VALUE), Int1088.MIN, Int1088.MAX, Int1088.MIN.addSaturated(1), Int1088.MAX.addSaturated(-1)));
        for (int bit = 64; bit <= 1024; bit += 64) {
            Int1088 seam = Int1088.ONE.shiftLeftSaturated(bit);
            coordinates.add(seam.addSaturated(-1));
            coordinates.add(seam.negate());
        }
        for (Int1088 coordinate : coordinates) {
            for (int y : new int[] {Integer.MIN_VALUE, 64, Integer.MAX_VALUE}) {
                BlockPos center = new BlockPos(coordinate, y, coordinate.negate());
                List<BlockPos> expected = shells(center, 3, 2, 4);
                List<BlockPos> actual = new ArrayList<>();
                for (BlockPos pos : BlockPos.withinManhattan(center, 3, 2, 4)) actual.add(new BlockPos(pos));
                assertEquals(expected, actual, "center " + center);
            }
        }
    }

    @Test
    void searchSnapshotsTheCenterAndKeepsIteratorsIndependent() {
        Int1088 wide = Int1088.ONE.shiftLeftSaturated(1024);
        BlockPos original = new BlockPos(wide, 64, wide.negate());
        BlockPos.MutableBlockPos center = original.mutable();
        Iterable<BlockPos> search = BlockPos.withinManhattan(center, 2, 1, 2);
        center.set(Int1088.MIN, 0, Int1088.MAX);
        var first = search.iterator();
        var second = search.iterator();
        for (BlockPos expected : shells(original, 2, 1, 2)) {
            assertEquals(expected, first.next());
            assertEquals(expected, second.next());
        }
        assertFalse(first.hasNext());
        assertFalse(second.hasNext());
    }

    @Test
    void mirroredResultPreservesCallerChangesToTheOtherAxes() {
        BlockPos center = new BlockPos(Int1088.ONE.shiftLeftSaturated(1024), 64, Int1088.MIN.addSaturated(8));
        var search = BlockPos.withinManhattan(center, 0, 0, 1).iterator();
        search.next();
        BlockPos.MutableBlockPos positive = (BlockPos.MutableBlockPos) search.next();
        positive.setX(Int1088.MAX).setY(17);
        assertSame(positive, search.next());
        assertEquals(new BlockPos(Int1088.MAX, 17, center.getZ().addSaturated(-1)), positive);
        assertFalse(search.hasNext());
    }

    @Test
    void sharedBoundsCheckKeepsSpiralOrderAndStopsAtTheFirstOutOfDomainStep() {
        for (Int1088 coordinate : List.of(Int1088.ZERO, Int1088.MIN, Int1088.MAX, Int1088.MIN.addSaturated(2), Int1088.MAX.addSaturated(-2), Int1088.ONE.shiftLeftSaturated(1024))) {
            BlockPos center = new BlockPos(coordinate, 64, coordinate);
            for (Direction first : Direction.values())
                for (Direction second : Direction.values()) {
                    if (first.getAxis() == second.getAxis()) continue;
                    var actual = BlockPos.spiralAround(center, 3, first, second).iterator();
                    assertEquals(center, actual.next());
                    BigInteger x = new BigInteger(coordinate.toString()), z = x;
                    int y = center.getY(), count = 1;
                    Direction[] directions = {first, second, first.getOpposite(), second.getOpposite()};
                    boolean stopped = false;
                    for (int leg = 0; count < 49 && !stopped; ++leg)
                        for (int step = 0; step < leg / 2 + 1 && count < 49; ++step) {
                            Direction direction = directions[leg & 3];
                            x = x.add(BigInteger.valueOf(direction.getStepX()));
                            y += direction.getStepY();
                            z = z.add(BigInteger.valueOf(direction.getStepZ()));
                            if (x.compareTo(MIN) < 0 || x.compareTo(MAX) > 0 || z.compareTo(MIN) < 0 || z.compareTo(MAX) > 0) {
                                stopped = true;
                                break;
                            }
                            assertTrue(actual.hasNext());
                            assertEquals(new BlockPos(Int1088.parseDecimal(x.toString()), y, Int1088.parseDecimal(z.toString())), actual.next());
                            ++count;
                        }
                    assertFalse(actual.hasNext());
                }
        }
    }

    @Test
    void searchingChangingWideCentersAllocatesOnlyPerIteratorStorage() {
        var bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        BlockPos[] centers = new BlockPos[32];
        Int1088 base = Int1088.ONE.shiftLeftSaturated(1024);
        for (int i = 0; i < centers.length; ++i) centers[i] = new BlockPos(base.addSaturated(i * 257L), 64, base.negate().addSaturated(-i * 257L));
        for (int i = 0; i < 20; ++i) sink = search(centers);
        long thread = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(thread);
        sink = search(centers);
        long bytes = bean.getThreadAllocatedBytes(thread) - before;
        assertTrue(bytes < 32768, "wide searches allocated " + bytes + " bytes");
    }

    private static long search(BlockPos[] centers) {
        long checksum = 1;
        for (BlockPos center : centers)
            for (BlockPos pos : BlockPos.withinManhattan(center, 8, 4, 8)) checksum += pos.xLow() + pos.zLow() + pos.getY();
        return checksum;
    }

    private static List<BlockPos> shells(BlockPos center, int xSize, int ySize, int zSize) {
        List<BlockPos> result = new ArrayList<>();
        BigInteger baseX = new BigInteger(center.getX().toString()), baseZ = new BigInteger(center.getZ().toString());
        for (int depth = 0; depth <= xSize + ySize + zSize; ++depth)
            for (int x = -Math.min(xSize, depth); x <= Math.min(xSize, depth); ++x)
                for (int y = -Math.min(ySize, depth - Math.abs(x)); y <= Math.min(ySize, depth - Math.abs(x)); ++y) {
                    int z = depth - Math.abs(x) - Math.abs(y);
                    if (z > zSize) continue;
                    append(result, baseX.add(BigInteger.valueOf(x)), (long) center.getY() + y, baseZ.add(BigInteger.valueOf(z)));
                    if (z != 0) append(result, baseX.add(BigInteger.valueOf(x)), (long) center.getY() + y, baseZ.subtract(BigInteger.valueOf(z)));
                }
        return result;
    }

    private static void append(List<BlockPos> positions, BigInteger x, long y, BigInteger z) {
        if (x.compareTo(MIN) < 0 || x.compareTo(MAX) > 0 || z.compareTo(MIN) < 0 || z.compareTo(MAX) > 0 || y < Integer.MIN_VALUE || y > Integer.MAX_VALUE) return;
        positions.add(new BlockPos(Int1088.parseDecimal(x.toString()), (int) y, Int1088.parseDecimal(z.toString())));
    }
}
