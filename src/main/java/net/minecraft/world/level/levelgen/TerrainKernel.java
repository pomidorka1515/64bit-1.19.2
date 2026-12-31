package net.minecraft.world.level.levelgen;

import java.util.List;
import java.util.function.ToDoubleFunction;
import net.minecraft.data.worldgen.TerrainProvider;
import net.minecraft.util.CubicSpline;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.util.ToFloatFunction;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction.FunctionContext;
import net.minecraft.world.level.levelgen.DensityFunctions.ShiftedNoise;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.GeneratorConfig;

/** Seed bindings and shared immutable Y samples. Mutable interpolation belongs to a single NoiseChunk. */
final class TerrainKernel {
    final BlendedNoise base;
    final DensityFunctions.EndIslandDensityFunction islands;
    final CaveFields caves;
    final int seaLevel;
    final double topFrom, topTo, topTarget, bottomFrom, bottomTo, bottomTarget;
    final NoiseRouter definition;
    final Columns points;
    private final Splines splines;
    private volatile VerticalTable verticalTable;

    private record VerticalTable(GeneratorConfig config, int firstY, int step, int count, BlendedNoise.VerticalSamples samples) {}

    TerrainKernel(RandomState state, NoiseGeneratorSettings settings, NoiseRouter wired, BlendedNoise base, DensityFunctions.EndIslandDensityFunction islands) {
        this.base = base;
        this.islands = islands;
        this.definition = wired;
        this.seaLevel = settings.seaLevel();
        NoiseSettings layout = settings.noiseSettings();
        boolean overworld = base != null && layout.equals(NoiseSettings.OVERWORLD_NOISE_SETTINGS);
        boolean amplified = overworld && unbox(wired.initialDensityWithoutJaggedness()) instanceof DensityFunctions.MulOrAdd bottom && bottom.argument() == 0.4;
        this.caves = overworld ? new CaveFields(state) : null;
        this.splines = overworld ? (amplified ? Amplified.SHAPE : Normal.SHAPE) : null;
        boolean endLike = islands != null || layout.equals(NoiseSettings.FLOATING_ISLANDS_NOISE_SETTINGS);
        int min = layout.minY(), max = min + layout.height();
        topFrom = overworld ? (amplified ? 304 : 240) : max - (endLike ? 72 : 24);
        topTo = overworld ? (amplified ? 320 : 256) : max + (endLike ? 184 : 0);
        topTarget = overworld ? -0.078125 : endLike ? -23.4375 : 0.9375;
        bottomFrom = min + (overworld ? 0 : endLike ? 4 : -8);
        bottomTo = min + (endLike ? 32 : 24);
        bottomTarget = overworld ? (amplified ? 0.4 : 0.1171875) : endLike ? -0.234375 : 2.5;
        points = new Columns(null);
    }

    BlendedNoise.VerticalSamples verticalSamples(GeneratorConfig config, int firstY, int step, int count) {
        VerticalTable table = this.verticalTable;
        if (table == null || table.firstY() != firstY || table.step() != step || table.count() != count || !table.config().equals(config)) {
            table = new VerticalTable(config, firstY, step, count, this.base.new VerticalSamples(firstY, step, count, config));
            // A racing worker can use its own table; neither one mutates the samples.
            this.verticalTable = table;
        }
        return table.samples();
    }

    private static DensityFunction unbox(DensityFunction d) {
        while (d instanceof DensityFunctions.HolderHolder h) d = h.function().value();
        return d;
    }

    private static DensityFunction leaf(DensityFunction d) {
        d = unbox(d);
        while (d instanceof DensityFunctions.Marker m) d = unbox(m.wrapped());
        return d;
    }

    private enum Axis implements ToFloatFunction<double[]> {
        CONTINENTS, EROSION, RIDGES, FOLDED;
        public float apply(double[] values) { return (float) values[ordinal()]; }
        public float minValue() { return Float.NEGATIVE_INFINITY; }
        public float maxValue() { return Float.POSITIVE_INFINITY; }
    }

    private static final class Splines {
        final CubicSpline<double[], Axis> offset, factor, jaggedness;

        Splines(boolean amplified) {
            offset = TerrainProvider.overworldOffset(Axis.CONTINENTS, Axis.EROSION, Axis.FOLDED, amplified);
            factor = TerrainProvider.overworldFactor(Axis.CONTINENTS, Axis.EROSION, Axis.RIDGES, Axis.FOLDED, amplified);
            jaggedness = TerrainProvider.overworldJaggedness(Axis.CONTINENTS, Axis.EROSION, Axis.RIDGES, Axis.FOLDED, amplified);
        }
    }

    private static final class Normal { static final Splines SHAPE = new Splines(false); }
    private static final class Amplified { static final Splines SHAPE = new Splines(true); }

    // These are sampler adapters, not content definitions. Keep codec/visitor access
    // to the seed-wired definition for the public diagnostic path.
    private record Binding(DensityFunction source, ToDoubleFunction<FunctionContext> sample) implements DensityFunction.SimpleFunction {
        public double compute(FunctionContext c) { return sample.applyAsDouble(c); }
        public double minValue() { return source.minValue(); }
        public double maxValue() { return source.maxValue(); }
        public KeyDispatchDataCodec<? extends DensityFunction> codec() { return source.codec(); }
        public DensityFunction mapAll(Visitor visitor) { return source.mapAll(visitor); }
    }

    /** Horizontal fields are gridded only for chunk jobs. Point queries sample the exact supplied axes. */
    final class Columns {
        final DensityFunction temperature, humidity, continents, erosion, ridges, depth;
        final DensityFunction offset, factor, jaggedness, initial;
        private final ShiftedNoise temperatureNoise, humidityNoise, continentNoise, erosionNoise, ridgeNoise;
        private final DensityFunction alpha, blendOffset;
        private final CubicSpline.CoordinateEvaluator<Axis, FunctionContext> axes = this::coordinate;

        Columns(NoiseChunk chunk) {
            NoiseRouter r = definition;
            if (base == null || islands != null) {
                temperature = r.temperature();
                humidity = r.vegetation();
                continents = r.continents();
                ridges = r.ridges();
                erosion = islands == null ? r.erosion() : chunk == null ? islands : new NoiseChunk.Cache2D(islands);
                temperatureNoise = humidityNoise = continentNoise = erosionNoise = ridgeNoise = null;
            } else {
                ShiftedNoise source = (ShiftedNoise) leaf(r.temperature());
                DensityFunction sx = grid(chunk, leaf(source.shiftX()), true);
                DensityFunction sz = grid(chunk, leaf(source.shiftZ()), true);
                temperatureNoise = shifted(source, sx, sz);
                humidityNoise = shifted(r.vegetation(), sx, sz);
                continentNoise = caves == null ? null : shifted(r.continents(), sx, sz);
                erosionNoise = caves == null ? null : shifted(r.erosion(), sx, sz);
                ridgeNoise = caves == null ? null : shifted(r.ridges(), sx, sz);
                temperature = grid(chunk, temperatureNoise, false);
                humidity = grid(chunk, humidityNoise, false);
                continents = continentNoise == null ? r.continents() : grid(chunk, continentNoise, false);
                erosion = erosionNoise == null ? r.erosion() : grid(chunk, erosionNoise, false);
                ridges = ridgeNoise == null ? r.ridges() : grid(chunk, ridgeNoise, false);
            }
            alpha = chunk == null ? DensityFunctions.blendAlpha() : chunk.alpha();
            blendOffset = chunk == null ? DensityFunctions.blendOffset() : chunk.offset();
            if (caves != null) {
                offset = grid(chunk, new Binding(r.depth(), this::offsetAt), true);
                depth = new Binding(r.depth(), c -> gradient(c.blockY()) + offset.compute(c));
                factor = grid(chunk, new Binding(r.depth(), this::factorAt), true);
                jaggedness = grid(chunk, new Binding(r.depth(), this::jaggednessAt), true);
                DensityFunction surfaceFactor = chunk == null ? factor : new NoiseChunk.Cache2D(factor);
                initial = new Binding(r.initialDensityWithoutJaggedness(), c -> initial(c, surfaceFactor));
            } else {
                offset = factor = jaggedness = DensityFunctions.zero();
                depth = r.depth();
                initial = islands == null ? r.initialDensityWithoutJaggedness() : new Binding(r.initialDensityWithoutJaggedness(), c -> initial(c, null));
            }
        }

        Climate.Sampler sampler(List<Climate.ParameterPoint> targets) {
            return new Climate.Sampler(temperature, humidity, continents, erosion, depth, ridges, targets,
                    temperatureNoise != null && temperature == temperatureNoise ? this::samplePoint : null);
        }

        private void samplePoint(FunctionContext position, long[] result, double[] horizontal) {
            double xShift = temperatureNoise.shiftX().compute(position), zShift = temperatureNoise.shiftZ().compute(position);
            result[0] = Climate.quantizeCoord((float) temperatureNoise.sampleWithShifts(position, xShift, zShift));
            result[1] = Climate.quantizeCoord((float) humidityNoise.sampleWithShifts(position, xShift, zShift));
            if (continentNoise != null) {
                double cont = continentNoise.sampleWithShifts(position, xShift, zShift);
                double eros = erosionNoise.sampleWithShifts(position, xShift, zShift);
                double ridge = ridgeNoise.sampleWithShifts(position, xShift, zShift);
                horizontal[0] = cont;
                horizontal[1] = eros;
                horizontal[2] = ridge;
                horizontal[3] = folded(ridge);
                result[2] = Climate.quantizeCoord((float) cont);
                result[3] = Climate.quantizeCoord((float) eros);
                double offset = 0.0 + (splines.offset.apply(horizontal) + (double) NoiseRouterData.GLOBAL_OFFSET);
                result[4] = Climate.quantizeCoord((float) (gradient(position.blockY()) + offset));
                result[5] = Climate.quantizeCoord((float) ridge);
            } else {
                result[2] = result[3] = result[4] = result[5] = 0;
            }
        }

        private static DensityFunction grid(NoiseChunk chunk, DensityFunction field, boolean cacheOutside) {
            if (chunk == null) return field;
            return chunk.new FlatCache(cacheOutside ? new NoiseChunk.Cache2D(field) : field, true);
        }

        private static ShiftedNoise shifted(DensityFunction field, DensityFunction sx, DensityFunction sz) {
            ShiftedNoise n = (ShiftedNoise) leaf(field);
            return new ShiftedNoise(sx, DensityFunctions.zero(), sz, n.xzScale(), n.yScale(), n.noise());
        }

        private float coordinate(Axis axis, FunctionContext c) {
            return (float) switch (axis) {
                case CONTINENTS -> continents.compute(c);
                case EROSION -> erosion.compute(c);
                case RIDGES -> ridges.compute(c);
                case FOLDED -> folded(ridges.compute(c));
            };
        }

        private double offsetAt(FunctionContext c) {
            double old = blendOffset.compute(c);
            double first = old == 0 ? 0 : old * (alpha.compute(c) * -1 + 1);
            double value = splines.offset.apply(c, axes) + (double) NoiseRouterData.GLOBAL_OFFSET;
            return first + (value == 0 ? 0 : value * alpha.compute(c));
        }

        private double factorAt(FunctionContext c) {
            double a = alpha.compute(c);
            return (a == 0 ? 0 : a * (splines.factor.apply(c, axes) - 10.0)) + 10.0;
        }

        private double jaggednessAt(FunctionContext c) {
            double a = alpha.compute(c);
            return (a == 0 ? 0 : a * (splines.jaggedness.apply(c, axes) + -0.0)) + 0.0;
        }

        private double initial(FunctionContext c, DensityFunction surfaceFactor) {
            double bottom = bottom(c.blockY());
            if (bottom == 0) return bottomTarget;
            double top = top(c.blockY());
            double value = 0;
            if (top != 0) {
                if (islands != null) value = erosion.compute(c) - 0.703125;
                else {
                    double d = depth.compute(c);
                    value = Mth.clamp(scale(d == 0 ? 0 : d * surfaceFactor.compute(c)) - 0.703125, -64, 64);
                }
            }
            return slide(value, bottom, top);
        }

        double jaggedTerm(FunctionContext c) {
            double weight = jaggedness.compute(c);
            if (weight == 0) return 0;
            double value = caves.jagged.compute(c);
            return weight * (value > 0 ? value : value * 0.5);
        }

    }

    static double folded(double ridge) {
        return (Math.abs(Math.abs(ridge) - 2.0 / 3) - 1.0 / 3) * -3;
    }

    static double gradient(int y) { return Mth.clampedMap(y, -64, 320, 1.5, -1.5); }
    static double scale(double d) { return (d > 0 ? d : d * 0.25) * 4; }
    double bottom(int y) { return Mth.clampedMap(y, bottomFrom, bottomTo, 0, 1); }
    double top(int y) { return Mth.clampedMap(y, topFrom, topTo, 1, 0); }

    double slide(double input, double bottom, double top) {
        double upper = (top == 0 ? 0 : top * (input - topTarget)) + topTarget;
        return (bottom == 0 ? 0 : bottom * (upper - bottomTarget)) + bottomTarget;
    }

    static double squeeze(double n) {
        double d = Mth.clamp(n * 0.64, -1, 1);
        return d / 2 - d * d * d / 24;
    }

    // The built-in Y input is a clamped gradient, including its double rounding.
    static double rangeY(int y) { return Mth.clampedMap((double) y, -4064, 4062, -4064, 4062); }
}
