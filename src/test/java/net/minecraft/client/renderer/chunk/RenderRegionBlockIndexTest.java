package net.minecraft.client.renderer.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.Random;

class RenderRegionBlockIndexTest {
    @Test
    void fusedAxesRemainIndependentAcrossMutableMovesAndWidthChanges() {
        Int1088 base = Int1088.ONE.shiftLeftSaturated(1024);
        RenderChunkRegion.BlockIndex index = new RenderChunkRegion.BlockIndex(base.shiftRight(4), 4);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 64; ++i) {
            pos.set(base.addSaturated(i), 0, base.addSaturated(63 - i));
            assertEquals(i >> 4, index.index(pos, true));
            assertEquals((63 - i) >> 4, index.index(pos, false));
            pos.set(0, 0, 0);
            assertEquals(-1, index.index(pos, true));
            assertEquals(-1, index.index(pos, false));
        }
    }

    @Test
    void boundsMatchIndependentArithmeticAtEveryLimbAndDomainEdge() {
        for (int bit = 0; bit <= 1087; bit += bit == 0 ? 63 : 1) {
            for (int sign : new int[] {-1, 1}) {
                BigInteger base = BigInteger.ONE.shiftLeft(bit).multiply(BigInteger.valueOf(sign));
                for (int shift : new int[] {-65, -17, -1, 0, 1, 17, 65}) {
                    Int1088 origin = coordinate(base.add(BigInteger.valueOf(shift)).shiftRight(4));
                    check(origin, 4, origin.shiftLeftSaturated(4));
                }
            }
        }
        for (Int1088 origin : new Int1088[] {Int1088.MIN, Int1088.MAX, Int1088.MIN.shiftRight(4).subtractSaturated(Int1088.ONE), Int1088.MIN.shiftRight(4), Int1088.MAX.shiftRight(4)}) {
            check(origin, 4, origin.shiftLeftSaturated(4));
        }
    }

    @Test
    void randomBoundsRejectHighWordAliasesAndObserveMutableUpdates() {
        Random random = new Random(71029);
        for (int n = 0; n < 1000; ++n) {
            long[] words = new long[Int1088.LIMBS];
            for (int i = 0; i < words.length; ++i) words[i] = random.nextLong();
            Int1088 block = Int1088.fromFixedLimbs(words);
            Int1088 origin = block.shiftRight(4).addSaturated(random.nextInt(9) - 4);
            check(origin, n % 7, block);
        }
    }

    private static void check(Int1088 origin, int size, Int1088 base) {
        RenderChunkRegion.BlockIndex index = new RenderChunkRegion.BlockIndex(origin, size);
        BlockPos.MutableBlockPos mutable =
                new BlockPos.MutableBlockPos() {
                    @Override
                    public Int1088 getX() {
                        throw new AssertionError("materialized X");
                    }

                    @Override
                    public Int1088 getZ() {
                        throw new AssertionError("materialized Z");
                    }
                };
        for (int offset : new int[] {-129, -17, -1, 0, 1, 15, 16, 31, 63, 64, 127}) {
            Int1088 block = base.addSaturated(offset);
            for (Int1088 query : new Int1088[] {block, block.xor(Int1088.ONE.shiftLeftSaturated(1024))}) {
                BigInteger delta = new BigInteger(query.toString()).shiftRight(4).subtract(new BigInteger(origin.toString()));
                int expected = delta.signum() >= 0 && delta.compareTo(BigInteger.valueOf(size)) < 0 ? delta.intValueExact() : -1;
                BlockPos immutable = new BlockPos(query, 0, query);
                mutable.set(query, 0, query);
                for (boolean x : new boolean[] {false, true}) {
                    assertEquals(expected, index.index(immutable, x));
                    assertEquals(expected, index.index(mutable, x));
                }
            }
        }
    }

    private static Int1088 coordinate(BigInteger value) {
        BigInteger min = BigInteger.ONE.shiftLeft(1087).negate();
        BigInteger max = BigInteger.ONE.shiftLeft(1087).subtract(BigInteger.ONE);
        return Int1088.parseDecimal(value.max(min).min(max).toString());
    }
}
