package net.minecraft.world.level.levelgen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Random;
import net.minecraft.SharedConstants;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class BeardifierTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void localSubtractionMatchesOriginalFullWidthScan() {
        Random random = new Random(137);
        long[] words = new long[Int1088.LIMBS];
        for (int i = 0; i < 10000; ++i) {
            for (int w = 0; w < words.length; ++w) words[w] = random.nextLong();
            Int1088 a = i % 3 == 0 ? Int1088.fromLimbs(words, 0, words.length) : Int1088.fromLong(random.nextLong());
            Int1088 b = i % 2 == 0 ? a.addSaturated(random.nextInt(100) - 50) : Int1088.fromLong(random.nextLong());
            a.copyFixed(words, 0);
            assertEquals(Double.doubleToRawLongBits(referenceDifference(a, b)), Double.doubleToRawLongBits(Beardifier.difference(words, a.limbCount(), b)));
        }
        Int1088[] boundaries = {Int1088.MIN, Int1088.MAX, Int1088.ZERO, Int1088.fromLong(Long.MIN_VALUE), Int1088.fromLong(Long.MAX_VALUE), Int1088.ONE.shiftLeftSaturated(64), Int1088.ONE.shiftLeftSaturated(64).negate()};
        for (Int1088 a : boundaries)
            for (Int1088 b : boundaries) {
                a.copyFixed(words, 0);
                assertEquals(Double.doubleToRawLongBits(referenceDifference(a, b)), Double.doubleToRawLongBits(Beardifier.difference(words, a.limbCount(), b)));
            }
    }

    @Test
    void horizontalCacheTracksEveryLimbAndPreservesVerticalResults() {
        Int1088[] bases = {Int1088.ZERO, Int1088.fromLong(Long.MAX_VALUE), Int1088.ONE.shiftLeftSaturated(160), Int1088.ONE.shiftLeftSaturated(1024).negate()};
        for (Int1088 base : bases) {
            ObjectArrayList<Beardifier.Rigid> pieces = new ObjectArrayList<>();
            for (TerrainAdjustment adjustment : TerrainAdjustment.values()) {
                pieces.add(new Beardifier.Rigid(new BoundingBox(base, 40, base, base.addSaturated(8), 80, base.addSaturated(8)), adjustment, 2));
            }
            Beardifier cached = new Beardifier(pieces.iterator(), new ObjectArrayList<JigsawJunction>().iterator());
            for (int x = -14; x < 15; ++x)
                for (int z = -14; z < 15; ++z) {
                    for (int y = 30; y < 90; y += 7) {
                        var context = new DensityFunction.SinglePointContext(base.addSaturated(x), y, base.addSaturated(z));
                        Beardifier fresh = new Beardifier(pieces.iterator(), new ObjectArrayList<JigsawJunction>().iterator());
                        assertEquals(Double.doubleToRawLongBits(fresh.compute(context)), Double.doubleToRawLongBits(cached.compute(context)));
                    }
                }
        }
    }

    private static double referenceDifference(Int1088 a, Int1088 b) {
        long low = 0, borrow = 0, sign = 0, top = 0;
        boolean fits = true;
        for (int i = 0; i < Int1088.LIMBS; ++i) {
            long first = a.limb(i) - b.limb(i), result = first - borrow;
            borrow = Long.compareUnsigned(a.limb(i), b.limb(i)) < 0 || borrow != 0 && first == 0 ? 1 : 0;
            if (i == 0) {
                low = result;
                sign = result >> 63;
            } else if (result != sign)
                fits = false;
            top = result;
        }
        long sourceTop = a.limb(Int1088.LIMBS - 1);
        if (((sourceTop ^ b.limb(Int1088.LIMBS - 1)) & (sourceTop ^ top)) < 0)
            return sourceTop < 0 ? -Double.MAX_VALUE : Double.MAX_VALUE;
        return fits ? (double) low : top < 0 ? -Double.MAX_VALUE
                                             : Double.MAX_VALUE;
    }
}
