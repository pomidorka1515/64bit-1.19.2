package net.minecraft.world.level.levelgen.synth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.core.Int1088;
import net.minecraft.util.RandomSource;

import org.junit.jupiter.api.Test;

import java.util.Random;

class NoiseAxisCacheTest {
    @Test
    void cachedAxesMatchUncachedRoutingAcrossPoliciesAndFullWidthAliases() {
        ImprovedNoise noise = new ImprovedNoise(RandomSource.create(1234));
        Random random = new Random(42);
        PreciseNoiseCoordinate.Split sx = new PreciseNoiseCoordinate.Split();
        PreciseNoiseCoordinate.Split sy = new PreciseNoiseCoordinate.Split();
        PreciseNoiseCoordinate.Split sz = new PreciseNoiseCoordinate.Split();
        long[] words = new long[Int1088.LIMBS];
        for (GeneratorMode mode : GeneratorMode.values()) {
            for (CoordinatePrecision precision : CoordinatePrecision.values()) {
                try (var scope = GenerationContext.open(new GeneratorConfig(mode, precision))) {
                    for (int i = 0; i < 240; ++i) {
                        for (int w = 0; w < words.length; ++w) words[w] = random.nextLong();
                        // Same low word, different upper words: deliberately collide in the cache.
                        words[0] = i & 3;
                        Int1088 x = i % 3 == 0 ? Int1088.fromLong(random.nextLong()) : Int1088.fromLimbs(words, 0, words.length);
                        Int1088 z = x.negate();
                        double scale = new double[] {0.25, 1.0181268882175227, -0.1, Double.MIN_VALUE}[i & 3];
                        double shift = (i % 9 - 4) * 0.375;
                        int octave = i % 17 - 8;
                        WorldgenCoordinate.scale(x, scale, octave, sx);
                        WorldgenCoordinate.scale(17, 0.125, octave, sy);
                        WorldgenCoordinate.scale(z, scale, octave, sz);
                        referenceRoute(sx, Math.scalb(shift, octave) + noise.xo);
                        referenceRoute(sy, noise.yo);
                        referenceRoute(sz, Math.scalb(-shift, octave) + noise.zo);
                        double expected = noise.sampleRouted(sx, sy, sz, 0.2, 0.1);
                        long[] xWords = new long[Int1088.LIMBS + 1], zWords = new long[Int1088.LIMBS + 1];
                        x.copyFixed(xWords, 1);
                        z.copyFixed(zWords, 1);
                        for (int repeat = 0; repeat < 3; ++repeat) {
                            double actual = NoiseSampling.sample(noise, x, scale, shift, Int1088.fromLong(17), 0.125, 0, z, scale, -shift, octave, 0.2, 0.1);
                            assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual));
                            actual = NoiseSampling.sample(noise, xWords, 1, Int1088.LIMBS, scale, shift, new long[] {17}, 0, 1, 0.125, 0, zWords, 1, Int1088.LIMBS, scale, -shift, octave, 0.2, 0.1);
                            assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual));
                            if (x.fitsLong() && z.fitsLong()) {
                                actual = NoiseSampling.sample(noise, x.lowLimb(), scale, shift, 17, 0.125, 0, z.lowLimb(), scale, -shift, octave, 0.2, 0.1);
                                assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual));
                            }
                        }
                    }
                }
            }
        }
    }

    /** Original routing, deliberately independent of the cache. */
    private static void referenceRoute(PreciseNoiseCoordinate.Split axis, double shift) {
        double local = axis.fraction + shift;
        long carry = (long) Math.floor(local);
        GeneratorMode mode = GenerationContext.current().mode();
        long cell = axis.lattice + carry;
        boolean overflow = ((axis.lattice ^ cell) & (carry ^ cell)) < 0L;
        if (mode != GeneratorMode.PATCHED && (!Double.isNaN(axis.failureMagnitude) || overflow || mode.uses32BitArithmetic() && (cell < Integer.MIN_VALUE || cell > Integer.MAX_VALUE))) {
            double failure = !Double.isNaN(axis.failureMagnitude) ? axis.failureMagnitude + shift : (double) axis.lattice + local;
            long floor = FarlandsMode.floor(failure, mode.uses32BitArithmetic());
            axis.lattice = floor;
            axis.fraction = failure - (double) floor;
        } else {
            axis.addExtended(carry);
            axis.lattice = cell;
            axis.fraction = local - Math.floor(local);
        }
    }
}
