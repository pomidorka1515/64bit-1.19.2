package net.minecraft.world.level.levelgen.synth;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.collect.ImmutableList;
import com.mojang.datafixers.util.Pair;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import it.unimi.dsi.fastutil.ints.IntBidirectionalIterator;
import it.unimi.dsi.fastutil.ints.IntRBTreeSet;
import it.unimi.dsi.fastutil.ints.IntSortedSet;

import net.minecraft.core.Int1088;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.IntStream;

import javax.annotation.Nullable;

public class PerlinNoise {
    private static final int ROUND_OFF = 33554432;
    private final ImprovedNoise[] noiseLevels;
    private final int firstOctave;
    private final DoubleList amplitudes;
    private final double lowestFreqValueFactor;
    private final double lowestFreqInputFactor;
    private final double maxValue;

    /**
     * @deprecated
     */
    @Deprecated
    public static PerlinNoise createLegacyForBlendedNoise(RandomSource pRandom, IntStream pOctaves) {
        return new PerlinNoise(pRandom, makeAmplitudes(new IntRBTreeSet(pOctaves.boxed().collect(ImmutableList.toImmutableList()))), false);
    }

    /**
     * @deprecated
     */
    @Deprecated
    public static PerlinNoise createLegacyForLegacyNetherBiome(RandomSource pRandom, int pFirstOctave, DoubleList pAmplitudes) {
        return new PerlinNoise(pRandom, Pair.of(pFirstOctave, pAmplitudes), false);
    }

    public static PerlinNoise create(RandomSource pRandom, IntStream pOctaves) {
        return create(pRandom, pOctaves.boxed().collect(ImmutableList.toImmutableList()));
    }

    public static PerlinNoise create(RandomSource pRandom, List<Integer> pOctaves) {
        return new PerlinNoise(pRandom, makeAmplitudes(new IntRBTreeSet(pOctaves)), true);
    }

    public static PerlinNoise create(RandomSource pRandom, int pFirstOctave, double pFirstAmplitude, double... pAmplitudes) {
        DoubleArrayList doublearraylist = new DoubleArrayList(pAmplitudes);
        doublearraylist.add(0, pFirstAmplitude);
        return new PerlinNoise(pRandom, Pair.of(pFirstOctave, doublearraylist), true);
    }

    public static PerlinNoise create(RandomSource pRandom, int pFirstOctave, DoubleList pAmplitudes) {
        return new PerlinNoise(pRandom, Pair.of(pFirstOctave, pAmplitudes), true);
    }

    private static Pair<Integer, DoubleList> makeAmplitudes(IntSortedSet pOctaves) {
        if (pOctaves.isEmpty()) {
            throw new IllegalArgumentException("Need some octaves!");
        } else {
            int i = -pOctaves.firstInt();
            int j = pOctaves.lastInt();
            int k = i + j + 1;
            if (k < 1) {
                throw new IllegalArgumentException("Total number of octaves needs to be >= 1");
            } else {
                DoubleList doublelist = new DoubleArrayList(new double[k]);
                IntBidirectionalIterator intbidirectionaliterator = pOctaves.iterator();

                while (intbidirectionaliterator.hasNext()) {
                    int l = intbidirectionaliterator.nextInt();
                    doublelist.set(l + i, 1.0D);
                }

                return Pair.of(-i, doublelist);
            }
        }
    }

    protected PerlinNoise(RandomSource p_230515_, Pair<Integer, DoubleList> p_230516_, boolean p_230517_) {
        this.firstOctave = p_230516_.getFirst();
        this.amplitudes = p_230516_.getSecond();
        int i = this.amplitudes.size();
        int j = -this.firstOctave;
        this.noiseLevels = new ImprovedNoise[i];
        if (p_230517_) {
            PositionalRandomFactory positionalrandomfactory = p_230515_.forkPositional();

            for (int k = 0; k < i; ++k) {
                if (this.amplitudes.getDouble(k) != 0.0D) {
                    int l = this.firstOctave + k;
                    this.noiseLevels[k] = new ImprovedNoise(positionalrandomfactory.fromHashOf("octave_" + l));
                }
            }
        } else {
            ImprovedNoise improvednoise = new ImprovedNoise(p_230515_);
            if (j >= 0 && j < i) {
                double d0 = this.amplitudes.getDouble(j);
                if (d0 != 0.0D) {
                    this.noiseLevels[j] = improvednoise;
                }
            }

            for (int i1 = j - 1; i1 >= 0; --i1) {
                if (i1 < i) {
                    double d1 = this.amplitudes.getDouble(i1);
                    if (d1 != 0.0D) {
                        this.noiseLevels[i1] = new ImprovedNoise(p_230515_);
                    } else {
                        skipOctave(p_230515_);
                    }
                } else {
                    skipOctave(p_230515_);
                }
            }

            if (Arrays.stream(this.noiseLevels).filter(Objects::nonNull).count()
                    != this.amplitudes.stream()
                            .filter(p_192897_ -> {
                                return p_192897_ != 0.0D;
                            })
                            .count()) {
                throw new IllegalStateException("Failed to create correct number of noise levels for given non-zero amplitudes");
            }

            if (j < i - 1) {
                throw new IllegalArgumentException("Positive octaves are temporarily disabled");
            }
        }

        this.lowestFreqInputFactor = Math.pow(2.0D, (double) (-j));
        this.lowestFreqValueFactor = Math.pow(2.0D, (double) (i - 1)) / (Math.pow(2.0D, (double) i) - 1.0D);
        this.maxValue = this.edgeValue(2.0D);
    }

    protected double maxValue() {
        return this.maxValue;
    }

    private static void skipOctave(RandomSource pRandom) {
        pRandom.consumeCount(262);
    }

    public double getValue(double pX, double pY, double pZ) {
        return this.getValue(pX, pY, pZ, 0.0D, 0.0D, false);
    }

    /**
     * @deprecated
     */
    @Deprecated
    public double getValue(double pX, double pY, double pZ, double pYScale, double pYMax, boolean pUseFixedY) {
        double d0 = 0.0D;
        double d1 = this.lowestFreqInputFactor;
        double d2 = this.lowestFreqValueFactor;

        for (int i = 0; i < this.noiseLevels.length; ++i) {
            ImprovedNoise improvednoise = this.noiseLevels[i];
            if (improvednoise != null) {
                double d3 = improvednoise.noise(wrap(pX * d1), pUseFixedY ? -improvednoise.yo : wrap(pY * d1), wrap(pZ * d1), pYScale * d1, pYMax * d1);
                d0 += this.amplitudes.getDouble(i) * d3 * d2;
            }

            d1 *= 2.0D;
            d2 /= 2.0D;
        }

        return d0;
    }

    public double getValue(long cellX, double fracX, double y, long cellZ, double fracZ) {
        long cellY = (long) Math.floor(y);
        return this.getValue(cellX, fracX, cellY, y - (double) cellY, cellZ, fracZ);
    }

    public double getValue(long cellX, double fracX, long cellY, double fracY, long cellZ, double fracZ) {
        double value = 0.0D;
        double valueFactor = this.lowestFreqValueFactor;
        int octavePower = this.firstOctave;

        for (int i = 0; i < this.noiseLevels.length; ++i) {
            ImprovedNoise improvednoise = this.noiseLevels[i];
            if (improvednoise != null) {
                long x = PreciseNoiseCoordinate.powerOfTwoLattice(cellX, fracX, octavePower);
                double xFraction = PreciseNoiseCoordinate.powerOfTwoFraction(cellX, fracX, octavePower);
                long y = PreciseNoiseCoordinate.powerOfTwoLattice(cellY, fracY, octavePower);
                double yFraction = PreciseNoiseCoordinate.powerOfTwoFraction(cellY, fracY, octavePower);
                long z = PreciseNoiseCoordinate.powerOfTwoLattice(cellZ, fracZ, octavePower);
                double zFraction = PreciseNoiseCoordinate.powerOfTwoFraction(cellZ, fracZ, octavePower);
                value += this.amplitudes.getDouble(i) * improvednoise.noise(x, xFraction, y, yFraction, z, zFraction) * valueFactor;
            }

            ++octavePower;
            valueFactor /= 2.0D;
        }

        return value;
    }

    public double maxBrokenValue(double p_210644_) {
        return this.edgeValue(p_210644_ + 2.0D);
    }

    /** Full-width inputs are scaled at each octave before reducing the lattice. */
    public double getValueScaled(long x, double scale, double shiftX, long y, double yScale, double shiftY, long z, double shiftZ) {
        double value = 0.0D;
        double factor = this.lowestFreqValueFactor;
        for (int i = 0; i < this.noiseLevels.length; ++i) {
            ImprovedNoise noise = this.noiseLevels[i];
            if (noise != null) value += this.amplitudes.getDouble(i) * NoiseSampling.sample(noise, x, scale, shiftX, y, yScale, shiftY, z, scale, shiftZ, this.firstOctave + i, 0.0D, 0.0D) * factor;
            factor /= 2.0D;
        }
        return value;
    }

    public double getValueScaled(Int1088 x, double scale, double shiftX, Int1088 y, double yScale, double shiftY, Int1088 z, double shiftZ) {
        if (x.fitsLong() && y.fitsLong() && z.fitsLong()) return getValueScaled(x.lowLimb(), scale, shiftX, y.lowLimb(), yScale, shiftY, z.lowLimb(), shiftZ);
        double value = 0, factor = this.lowestFreqValueFactor;
        for (int i = 0; i < this.noiseLevels.length; ++i) {
            ImprovedNoise noise = this.noiseLevels[i];
            if (noise != null) value += this.amplitudes.getDouble(i) * NoiseSampling.sample(noise, x, scale, shiftX, y, yScale, shiftY, z, scale, shiftZ, this.firstOctave + i, 0, 0) * factor;
            factor /= 2;
        }
        return value;
    }

    public double getValueScaled(long[] x, int xo, int xl, double scale, double shiftX, long[] y, int yo, int yl, double yScale, double shiftY, long[] z, int zo, int zl, double shiftZ) {
        double value = 0, factor = this.lowestFreqValueFactor;
        for (int i = 0; i < this.noiseLevels.length; ++i) {
            ImprovedNoise noise = this.noiseLevels[i];
            if (noise != null) value += this.amplitudes.getDouble(i) * NoiseSampling.sample(noise, x, xo, xl, scale, shiftX, y, yo, yl, yScale, shiftY, z, zo, zl, scale, shiftZ, this.firstOctave + i, 0, 0) * factor;
            factor /= 2;
        }
        return value;
    }

    private double edgeValue(double p_210650_) {
        double d0 = 0.0D;
        double d1 = this.lowestFreqValueFactor;

        for (int i = 0; i < this.noiseLevels.length; ++i) {
            ImprovedNoise improvednoise = this.noiseLevels[i];
            if (improvednoise != null) {
                d0 += this.amplitudes.getDouble(i) * p_210650_ * d1;
            }

            d1 /= 2.0D;
        }

        return d0;
    }

    @Nullable
    public ImprovedNoise getOctaveNoise(int pOctave) {
        return this.noiseLevels[this.noiseLevels.length - 1 - pOctave];
    }

    /** A seed-bound horizontal column sampler for a fixed set of vertical samples. */
    final class Column {
        private final Octave[] octaves = new Octave[noiseLevels.length];
        private final PreciseNoiseCoordinate.Split horizontal = new PreciseNoiseCoordinate.Split();

        Column() {
            for (int i = 0; i < octaves.length; ++i) {
                ImprovedNoise noise = noiseLevels[i];
                octaves[i] = new Octave(noise, firstOctave + i, amplitudes.getDouble(i), lowestFreqValueFactor / Math.scalb(1.0D, i));
            }
        }

        void prepare(Int1088 x, Int1088 z, double scale, double lossyX, double lossyZ, boolean precise, GeneratorConfig config) {
            for (Octave octave : octaves) {
                if (octave.noise == null || octave.amplitude == 0.0D) continue;
                prepareAxis(x, scale, lossyX, octave, octave.noise.xo, config, precise);
                octave.xLattice = horizontal.lattice;
                octave.x0 = horizontal.vertex0;
                octave.x1 = horizontal.vertex1;
                octave.fx = horizontal.fraction;
                prepareAxis(z, scale, lossyZ, octave, octave.noise.zo, config, precise);
                octave.z0 = horizontal.vertex0;
                octave.z1 = horizontal.vertex1;
                octave.fz = horizontal.fraction;
            }
        }

        private void prepareAxis(Int1088 coordinate, double scale, double lossy, Octave octave, double offset, GeneratorConfig config, boolean precise) {
            if (precise) {
                WorldgenCoordinate.scale(coordinate, scale, octave.octave, horizontal);
                NoiseSampling.route(horizontal, offset, config);
                horizontal.computeVertices();
            } else {
                double value = lossy * Math.scalb(1.0D, octave.octave) + offset;
                if (config.mode() == GeneratorMode.PATCHED) value = ImprovedNoise.patchedCoordinate(value);
                horizontal.lattice = FarlandsMode.floor(value, config.mode().uses32BitArithmetic());
                horizontal.fraction = value - (double) horizontal.lattice;
                horizontal.vertex0 = horizontal.lattice;
                horizontal.vertex1 = horizontal.lattice + 1;
            }
        }

        double sample(VerticalSamples heights, int layer, NoiseSampling.ExtrapolationCapture capture) {
            int row = layer * octaves.length;
            double result = 0.0D;
            for (int i = 0; i < octaves.length; ++i) {
                Octave octave = octaves[i];
                if (octave.noise == null || octave.amplitude == 0.0D) continue;
                int index = row + i;
                double fy = heights.fraction[index];
                if (capture != null && !capture.extrapolated()) capture.observe(octave.fx, fy, octave.fz);
                result += octave.amplitude * octave.noise.sampleColumn(
                                octave.xLattice,
                                octave.x0,
                                octave.x1,
                                octave.fx,
                                heights.lattice[index],
                                fy,
                                fy - 0.0D,
                                octave.z0,
                                octave.z1,
                                octave.fz)
                        * octave.valueFactor;
            }
            return result;
        }

        void observe(VerticalSamples heights, int layer, NoiseSampling.ExtrapolationCapture capture) {
            if (capture == null || capture.extrapolated()) return;
            int row = layer * octaves.length;
            for (int i = 0; i < octaves.length; ++i) {
                Octave octave = octaves[i];
                if (octave.noise != null) capture.observe(octave.fx, heights.fraction[row + i], octave.fz);
            }
        }

        private static final class Octave {
            final ImprovedNoise noise;
            final int octave;
            final double amplitude, valueFactor;
            long xLattice, x0, x1, z0, z1;
            double fx, fz;

            Octave(ImprovedNoise noise, int octave, double amplitude, double valueFactor) {
                this.noise = noise;
                this.octave = octave;
                this.amplitude = amplitude;
                this.valueFactor = valueFactor;
            }
        }
    }

    /** Immutable routed vertical positions for NormalNoise's unsmeared octaves. */
    final class VerticalSamples {
        private final long[] lattice;
        private final double[] fraction;

        VerticalSamples(int firstY, int step, int count, double yScale, double[] lossyY, boolean precise, GeneratorConfig config) {
            this.lattice = new long[count * noiseLevels.length];
            this.fraction = new double[lattice.length];
            PreciseNoiseCoordinate.Split axis = new PreciseNoiseCoordinate.Split();
            for (int row = 0; row < count; ++row) {
                int y = firstY + row * step;
                for (int i = 0; i < noiseLevels.length; ++i) {
                    ImprovedNoise noise = noiseLevels[i];
                    if (noise == null || amplitudes.getDouble(i) == 0.0D) continue;
                    int octave = firstOctave + i;
                    if (precise) {
                        WorldgenCoordinate.scale((long) y, yScale, octave, axis);
                        NoiseSampling.route(axis, noise.yo, config);
                    } else {
                        double value = lossyY[row] * Math.scalb(1.0D, octave) + noise.yo;
                        if (config.mode() == GeneratorMode.PATCHED) value = ImprovedNoise.patchedCoordinate(value);
                        axis.lattice = FarlandsMode.floor(value, config.mode().uses32BitArithmetic());
                        axis.fraction = value - (double) axis.lattice;
                    }
                    int index = row * noiseLevels.length + i;
                    lattice[index] = axis.lattice;
                    fraction[index] = axis.fraction;
                }
            }
        }
    }

    public static double wrap(double pValue) {
        return pValue;
    }

    protected int firstOctave() {
        return this.firstOctave;
    }

    protected DoubleList amplitudes() {
        return this.amplitudes;
    }

    @VisibleForTesting
    public void parityConfigString(StringBuilder p_192891_) {
        p_192891_.append("PerlinNoise{");
        List<String> list =
                this.amplitudes.stream()
                        .map(p_192889_ -> {
                            return String.format(Locale.ROOT, "%.2f", p_192889_);
                        })
                        .toList();
        p_192891_.append("first octave: ").append(this.firstOctave).append(", amplitudes: ").append((Object) list).append(", noise levels: [");

        for (int i = 0; i < this.noiseLevels.length; ++i) {
            p_192891_.append(i).append(": ");
            ImprovedNoise improvednoise = this.noiseLevels[i];
            if (improvednoise == null) {
                p_192891_.append("null");
            } else {
                improvednoise.parityConfigString(p_192891_);
            }

            p_192891_.append(", ");
        }

        p_192891_.append("]");
        p_192891_.append("}");
    }
}
