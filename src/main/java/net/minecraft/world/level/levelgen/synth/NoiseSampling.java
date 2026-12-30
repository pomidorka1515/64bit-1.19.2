package net.minecraft.world.level.levelgen.synth;

import java.util.function.DoubleSupplier;
import net.minecraft.core.Int1088;
import net.minecraft.core.Int1088Math;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomSupport;

/** Shared exact-position routing boundary, followed by intentional arithmetic. */
public final class NoiseSampling {
    private static final ThreadLocal<Axes> SCRATCH = ThreadLocal.withInitial(Axes::new);

    private NoiseSampling() {}

    /** Observes the actual interpolation fractions without changing the sampled value. */
    public static boolean hasExtrapolation(DoubleSupplier sample) {
        return sampleWithExtrapolation(sample).extrapolated();
    }

    /** Returns the sampled value and its provenance from the same evaluation. */
    public static Sample sampleWithExtrapolation(DoubleSupplier sample) {
        Axes axes = SCRATCH.get();
        ExtrapolationCapture previous = axes.capture;
        ExtrapolationCapture capture = new ExtrapolationCapture();
        axes.capture = capture;
        try {
            double value = sample.getAsDouble();
            return new Sample(value, capture.extrapolated);
        } finally {
            axes.restoreCapture(previous, capture);
        }
    }

    public record Sample(double value, boolean extrapolated) {}

    static void observeFractions(double x, double y, double z) {
        if (!(x >= 0.0D && x < 1.0D && y >= 0.0D && y < 1.0D && z >= 0.0D && z < 1.0D)) {
            ExtrapolationCapture capture = activeCapture();
            if (capture != null) capture.extrapolated = true;
        }
    }

    static ExtrapolationCapture activeCapture() {
        return SCRATCH.get().capture;
    }

    /** Reusable, caller-owned capture for chunk-thread-confined sampling paths. */
    public static final class ExtrapolationCapture {
        private boolean extrapolated;

        public boolean extrapolated() {
            return this.extrapolated;
        }

        void observe(double x, double y, double z) {
            this.extrapolated |= !(x >= 0.0D && x < 1.0D && y >= 0.0D && y < 1.0D && z >= 0.0D && z < 1.0D);
        }

        public double sample(DensityFunction function, DensityFunction.FunctionContext context) {
            Axes axes = SCRATCH.get();
            ExtrapolationCapture previous = axes.capture;
            if (previous == this)
                throw new IllegalStateException("Recursive capture reuse");
            this.extrapolated = false;
            axes.capture = this;
            try {
                return function.compute(context);
            } finally {
                axes.restoreCapture(previous, this);
            }
        }
    }

    public static double sample(ImprovedNoise noise, long x, double xScale, double shiftX, long y, double yScale, double shiftY, long z, double zScale, double shiftZ, int octave, double smear, double smearOffset) {
        Axes axes = SCRATCH.get();
        WorldgenCoordinate.scale(x, xScale, octave, axes.x);
        WorldgenCoordinate.scale(y, yScale, octave, axes.y);
        WorldgenCoordinate.scale(z, zScale, octave, axes.z);
        GeneratorConfig config = GenerationContext.current();
        route(axes.x, Math.scalb(shiftX, octave) + noise.xo, config);
        route(axes.y, Math.scalb(shiftY, octave) + noise.yo, config);
        route(axes.z, Math.scalb(shiftZ, octave) + noise.zo, config);
        return axes.sample(noise, smear, smearOffset);
    }

    public static double sample(ImprovedNoise noise, Int1088 x, double xScale, double shiftX, Int1088 y, double yScale, double shiftY, Int1088 z, double zScale, double shiftZ, int octave, double smear, double smearOffset) {
        if (x.fitsLong() && y.fitsLong() && z.fitsLong())
            return sample(noise, x.lowLimb(), xScale, shiftX, y.lowLimb(), yScale, shiftY, z.lowLimb(), zScale, shiftZ, octave, smear, smearOffset);
        Axes axes = SCRATCH.get();
        axes.prepareCaches();
        GeneratorConfig config = GenerationContext.current();
        axes.cx.sample(x, xScale, octave, Math.scalb(shiftX, octave) + noise.xo, axes.x, config);
        axes.cy.sample(y, yScale, octave, Math.scalb(shiftY, octave) + noise.yo, axes.y, config);
        axes.cz.sample(z, zScale, octave, Math.scalb(shiftZ, octave) + noise.zo, axes.z, config);
        return axes.sample(noise, smear, smearOffset);
    }

    public static double sample(
            ImprovedNoise noise,
            long[] x,
            int xo,
            int xl,
            double xScale,
            double shiftX,
            long[] y,
            int yo,
            int yl,
            double yScale,
            double shiftY,
            long[] z,
            int zo,
            int zl,
            double zScale,
            double shiftZ,
            int octave,
            double smear,
            double smearOffset) {
        if (WorldgenCoordinate.fitsLong(x, xo, xl) && WorldgenCoordinate.fitsLong(y, yo, yl) && WorldgenCoordinate.fitsLong(z, zo, zl))
            return sample(noise, x[xo], xScale, shiftX, y[yo], yScale, shiftY, z[zo], zScale, shiftZ, octave, smear, smearOffset);
        Axes axes = SCRATCH.get();
        axes.prepareCaches();
        GeneratorConfig config = GenerationContext.current();
        axes.cx.sample(x, xo, xl, xScale, octave, Math.scalb(shiftX, octave) + noise.xo, axes.x, config);
        axes.cy.sample(y, yo, yl, yScale, octave, Math.scalb(shiftY, octave) + noise.yo, axes.y, config);
        axes.cz.sample(z, zo, zl, zScale, octave, Math.scalb(shiftZ, octave) + noise.zo, axes.z, config);
        return axes.sample(noise, smear, smearOffset);
    }

    static void route(PreciseNoiseCoordinate.Split axis, double shift, GeneratorConfig config) {
        double local = axis.fraction + shift;
        double floorLocal = Math.floor(local);
        long carry = (long) floorLocal;
        GeneratorMode mode = config.mode();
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
            axis.fraction = local - floorLocal;
        }
    }

    private static final class Axes {
        AxisCache cx, cy, cz;
        ExtrapolationCapture capture;

        void restoreCapture(ExtrapolationCapture previous, ExtrapolationCapture current) {
            if (previous != null) previous.extrapolated |= current.extrapolated;
            this.capture = previous;
        }

        double sample(ImprovedNoise noise, double smear, double smearOffset) {
            ExtrapolationCapture active = this.capture;
            if (active != null && !active.extrapolated) active.observe(x.fraction, y.fraction, z.fraction);
            return noise.sampleRouted(x, y, z, smear, smearOffset);
        }

        void prepareCaches() {
            if (cx == null) {
                cx = new AxisCache();
                cy = new AxisCache();
                cz = new AxisCache();
            }
        }

        final PreciseNoiseCoordinate.Split x = new PreciseNoiseCoordinate.Split();
        final PreciseNoiseCoordinate.Split y = new PreciseNoiseCoordinate.Split();
        final PreciseNoiseCoordinate.Split z = new PreciseNoiseCoordinate.Split();
    }

    /** Bounded per-thread memo of exact routed axes, shared by neighbouring samples. Never reduce coordinates modulo a period: upper words affect the gradients. Cache only the final vertex pair, not mutable extended-lattice scratch. */
    private static final class AxisCache {
        private static final int SIZE = 2048;
        final long[] keys = new long[SIZE * Int1088.LIMBS];
        final int[] lengths = new int[SIZE], octaves = new int[SIZE];
        final long[] scales = new long[SIZE], shifts = new long[SIZE];
        final long[] lattice = new long[SIZE], vertex0 = new long[SIZE], vertex1 = new long[SIZE];
        final double[] fractions = new double[SIZE];
        final GeneratorConfig[] configs = new GeneratorConfig[SIZE];

        private int slot(long low, double scale, int octave, double shift) {
            long hash = low * 0x9e3779b97f4a7c15L ^ Double.doubleToRawLongBits(scale) ^ Long.rotateLeft(Double.doubleToRawLongBits(shift), 23) ^ octave * 0x632be59bd9b4e019L;
            return (int) RandomSupport.mixStafford13(hash) & (SIZE - 1);
        }

        private boolean matches(int slot, int length, double scale, int octave, double shift, GeneratorConfig config) {
            return lengths[slot] == length && configs[slot] == config && scales[slot] == Double.doubleToRawLongBits(scale) && octaves[slot] == octave && shifts[slot] == Double.doubleToRawLongBits(shift);
        }

        void sample(long value, double scale, int octave, double shift, PreciseNoiseCoordinate.Split out, GeneratorConfig config) {
            int slot = slot(value, scale, octave, shift);
            if (matches(slot, 1, scale, octave, shift, config) && keys[slot * Int1088.LIMBS] == value) {
                load(slot, out);
                return;
            }
            WorldgenCoordinate.scale(value, scale, octave, out);
            save(slot, 1, scale, octave, shift, out, config);
            keys[slot * Int1088.LIMBS] = value;
        }

        void sample(Int1088 value, double scale, int octave, double shift, PreciseNoiseCoordinate.Split out, GeneratorConfig config) {
            int length = value.limbCount(), slot = slot(value.lowLimb(), scale, octave, shift);
            boolean hit = matches(slot, length, scale, octave, shift, config);
            for (int i = 0; hit && i < length; ++i) hit = keys[slot * Int1088.LIMBS + i] == value.limb(i);
            if (hit) {
                load(slot, out);
                return;
            }
            WorldgenCoordinate.scale(value, scale, octave, out);
            save(slot, length, scale, octave, shift, out, config);
            for (int i = 0; i < length; ++i) keys[slot * Int1088.LIMBS + i] = value.limb(i);
        }

        void sample(long[] value, int offset, int length, double scale, int octave, double shift, PreciseNoiseCoordinate.Split out, GeneratorConfig config) {
            length = Int1088Math.canonicalLength(value, offset, length);
            int slot = slot(value[offset], scale, octave, shift);
            boolean hit = matches(slot, length, scale, octave, shift, config);
            for (int i = 0; hit && i < length; ++i) hit = keys[slot * Int1088.LIMBS + i] == value[offset + i];
            if (hit) {
                load(slot, out);
                return;
            }
            WorldgenCoordinate.scale(value, offset, length, scale, octave, out);
            save(slot, length, scale, octave, shift, out, config);
            System.arraycopy(value, offset, keys, slot * Int1088.LIMBS, length);
        }

        private void save(int slot, int length, double scale, int octave, double shift, PreciseNoiseCoordinate.Split out, GeneratorConfig config) {
            route(out, shift, config);
            out.computeVertices();
            out.verticesReady = true;
            lattice[slot] = out.lattice;
            fractions[slot] = out.fraction;
            vertex0[slot] = out.vertex0;
            vertex1[slot] = out.vertex1;
            lengths[slot] = length;
            scales[slot] = Double.doubleToRawLongBits(scale);
            shifts[slot] = Double.doubleToRawLongBits(shift);
            octaves[slot] = octave;
            configs[slot] = config;
        }

        private void load(int slot, PreciseNoiseCoordinate.Split out) {
            out.lattice = lattice[slot];
            out.fraction = fractions[slot];
            out.vertex0 = vertex0[slot];
            out.vertex1 = vertex1[slot];
            out.extendedLength = 0;
            out.failureMagnitude = Double.NaN;
            out.verticesReady = true;
        }
    }
}
