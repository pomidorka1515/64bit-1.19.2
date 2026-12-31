package net.minecraft.world.level.levelgen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.Int1088;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.DensityFunction.FunctionContext;
import net.minecraft.world.level.levelgen.DensityFunctions.Noise;
import net.minecraft.world.level.levelgen.DensityFunctions.WeirdScaledSampler;
import net.minecraft.world.level.levelgen.synth.CoordinatePrecision;
import net.minecraft.world.level.levelgen.synth.GeneratorConfig;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.synth.PreciseNoiseCoordinate;

/** Seed-bound Overworld fields. Only the noise leaves perform coordinate routing. */
final class CaveFields {
    private static final int FIRST_Y = -64, STEP_Y = 8, LAYERS = 49;
    private static final double[][] RARITIES = {{0.75, 1, 1.5, 2}, {0.75, 1, 1.5, 2}, {0.5, 0.75, 1, 2, 3}};
    private final List<Field> fields = new ArrayList<>();
    final Field jagged, noodle, noodleThickness, noodleA, noodleB, vein, veinA, veinB;
    private final Field entrance, roughness, roughnessMod, rarity3, thickness3, mod2, thickness2, elevation;
    private final Field layer, cheese, pillar, rareness, pillarThickness;
    private final WeirdScaledSampler spaghettiA, spaghettiB, spaghetti2;
    private final double minSpaghetti, minEntrance, maxVertical, maxPillar;
    final double minNoodle;
    private volatile VerticalSamples verticalSamples;

    CaveFields(RandomState state) {
        jagged = noise(state, Noises.JAGGED, 1500, 0);
        noodle = noise(state, Noises.NOODLE, 1, 1);
        noodleThickness = noise(state, Noises.NOODLE_THICKNESS, 1, 1);
        noodleA = noise(state, Noises.NOODLE_RIDGE_A, 8.0 / 3, 8.0 / 3);
        noodleB = noise(state, Noises.NOODLE_RIDGE_B, 8.0 / 3, 8.0 / 3);
        vein = noise(state, Noises.ORE_VEININESS, 1.5, 1.5);
        veinA = noise(state, Noises.ORE_VEIN_A, 4, 4);
        veinB = noise(state, Noises.ORE_VEIN_B, 4, 4);
        entrance = noise(state, Noises.CAVE_ENTRANCE, 0.75, 0.5);
        roughness = noise(state, Noises.SPAGHETTI_ROUGHNESS, 1, 1);
        roughnessMod = noise(state, Noises.SPAGHETTI_ROUGHNESS_MODULATOR, 1, 1);
        rarity3 = noise(state, Noises.SPAGHETTI_3D_RARITY, 2, 1);
        thickness3 = noise(state, Noises.SPAGHETTI_3D_THICKNESS, 1, 1);
        mod2 = noise(state, Noises.SPAGHETTI_2D_MODULATOR, 2, 1);
        thickness2 = noise(state, Noises.SPAGHETTI_2D_THICKNESS, 2, 1);
        elevation = noise(state, Noises.SPAGHETTI_2D_ELEVATION, 1, 0);
        layer = noise(state, Noises.CAVE_LAYER, 1, 8);
        cheese = noise(state, Noises.CAVE_CHEESE, 1, 2.0 / 3);
        pillar = noise(state, Noises.PILLAR, 25, 0.3);
        rareness = noise(state, Noises.PILLAR_RARENESS, 1, 1);
        pillarThickness = noise(state, Noises.PILLAR_THICKNESS, 1, 1);
        spaghettiA = new WeirdScaledSampler(rarity3, state.noiseHolder(Noises.SPAGHETTI_3D_1), WeirdScaledSampler.RarityValueMapper.TYPE1);
        spaghettiB = new WeirdScaledSampler(rarity3, state.noiseHolder(Noises.SPAGHETTI_3D_2), WeirdScaledSampler.RarityValueMapper.TYPE1);
        spaghetti2 = new WeirdScaledSampler(mod2, state.noiseHolder(Noises.SPAGHETTI_2D), WeirdScaledSampler.RarityValueMapper.TYPE2);

        // Bounds are *branch conditions*, not promises about extrapolated values.
        minSpaghetti = Math.min(mapped(roughnessMod.maxValue(), 0, -0.1) * (roughness.maxValue() - 0.4), mapped(roughnessMod.minValue(), 0, -0.1) * -0.4) - 1;
        minEntrance = Math.min(entrance.minValue() + 0.37, minSpaghetti);
        maxVertical = cube(elevation.maxValue() * 8 + 40 + mapped(thickness2.minValue(), -0.6, -1.3));
        maxPillar = Math.max((pillar.minValue() * 2 + mapped(rareness.maxValue(), 0, -2)) * cube(mapped(pillarThickness.minValue(), 0, 1.1)),
                (pillar.maxValue() * 2 + mapped(rareness.minValue(), 0, -2)) * cube(mapped(pillarThickness.maxValue(), 0, 1.1)));
        minNoodle = thickness(noodleThickness.maxValue());
    }

    private Field noise(RandomState state, ResourceKey<NormalNoise.NoiseParameters> key, double xz, double y) {
        Field field = new Field(fields.size(), new Noise(state.noiseHolder(key), xz, y));
        fields.add(field);
        return field;
    }

    record Field(int index, Noise source) implements DensityFunction.SimpleFunction {
        public double compute(FunctionContext context) {
            return context instanceof CaveFields.Column column && NormalNoise.usePreparedColumn() ? column.sample(this) : source.compute(context);
        }
        public double minValue() { return source.minValue(); }
        public double maxValue() { return source.maxValue(); }
        public KeyDispatchDataCodec<? extends DensityFunction> codec() { return source.codec(); }
    }

    VerticalSamples verticalSamples(GeneratorConfig config) {
        VerticalSamples samples = verticalSamples;
        if (samples == null || !samples.config.equals(config)) {
            samples = new VerticalSamples(config);
            verticalSamples = samples;
        }
        return samples;
    }

    /** Immutable, seed-bound tables for the fixed Overworld lattice, including both routing paths. */
    final class VerticalSamples {
        final GeneratorConfig config;
        final NormalNoise.VerticalSamples[][] samples = new NormalNoise.VerticalSamples[2][fields.size()];
        final NormalNoise.VerticalSamples[][][] weird = new NormalNoise.VerticalSamples[2][3][];

        VerticalSamples(GeneratorConfig config) {
            this.config = config;
            for (int path = 0; path < 2; ++path) {
                boolean precise = path == 1;
                for (Field field : fields) {
                    Noise n = field.source;
                    samples[path][field.index] = n.noise().noise().new VerticalSamples(FIRST_Y, STEP_Y, LAYERS, n.yScale(), precise, config);
                }
                for (int i = 0; i < 3; ++i) {
                    weird[path][i] = new NormalNoise.VerticalSamples[RARITIES[i].length];
                    NormalNoise noise = weirdSampler(i).noise().noise();
                    for (int j = 0; j < RARITIES[i].length; ++j) {
                        double rarity = RARITIES[i][j];
                        weird[path][i][j] = noise.new VerticalSamples(FIRST_Y, STEP_Y, LAYERS, 1.0 / rarity, rarity, precise, config);
                    }
                }
            }
        }
    }

    private WeirdScaledSampler weirdSampler(int index) {
        return index == 0 ? spaghettiA : index == 1 ? spaghettiB : spaghetti2;
    }

    /** Job-confined horizontal routing, prepared only for noise leaves actually reached. */
    final class Column implements FunctionContext {
        private final NormalNoise.Column[] columns = new NormalNoise.Column[fields.size()];
        private final boolean[] ready = new boolean[columns.length], sampled2D = new boolean[columns.length];
        private final double[] values2D = new double[columns.length];
        private final NormalNoise.Column[][] weirdColumns = new NormalNoise.Column[3][];
        private final boolean[][] weirdReady = new boolean[3][];
        private Int1088 x, z;
        private int y, layer, path;
        private VerticalSamples heights;
        private boolean inTable;

        Column() {
            for (int i = 0; i < 3; ++i) {
                weirdColumns[i] = new NormalNoise.Column[RARITIES[i].length];
                weirdReady[i] = new boolean[RARITIES[i].length];
            }
        }

        void prepare(Int1088 x, Int1088 z, VerticalSamples heights) {
            this.x = x;
            this.z = z;
            this.heights = heights;
            boolean precise = heights.config.precision() == CoordinatePrecision.PRECISE
                    && (!x.fitsLong() || !z.fitsLong() || PreciseNoiseCoordinate.needsPrecisePath(x.lowLimb()) || PreciseNoiseCoordinate.needsPrecisePath(z.lowLimb()));
            path = precise ? 1 : 0;
            Arrays.fill(ready, false);
            Arrays.fill(sampled2D, false);
            for (boolean[] flags : weirdReady) Arrays.fill(flags, false);
        }

        void atY(int y) {
            this.y = y;
            int offset = y - FIRST_Y;
            inTable = y >= FIRST_Y && (offset & (STEP_Y - 1)) == 0 && (offset >>> 3) < LAYERS;
            layer = inTable ? offset / STEP_Y : 0;
        }

        private double sample(Field field) {
            if (!inTable) return field.source.compute(this);
            int index = field.index;
            Noise source = field.source;
            if (source.yScale() == 0 && sampled2D[index]) {
                columns[index].observe(heights.samples[path][index], layer);
                return values2D[index];
            }
            prepare(field);
            double value = columns[index].sample(heights.samples[path][index], layer);
            if (source.yScale() == 0) {
                sampled2D[index] = true;
                values2D[index] = value;
            }
            return value;
        }

        private void prepare(Field field) {
            int index = field.index;
            Noise source = field.source;
            if (!ready[index]) {
                if (columns[index] == null) columns[index] = source.noise().noise().new Column();
                columns[index].prepare(x, z, source.xzScale(), path == 1, heights.config);
                ready[index] = true;
            }
        }

        private double weird(int index, double value) {
            if (!inTable) return weirdSampler(index).transform(this, value);
            double rarity = weirdSampler(index).rarityValueMapper().mapper.get(value);
            int variant = 0;
            while (RARITIES[index][variant] != rarity) ++variant;
            if (!weirdReady[index][variant]) {
                if (weirdColumns[index][variant] == null) weirdColumns[index][variant] = weirdSampler(index).noise().noise().new Column();
                weirdColumns[index][variant].prepareDivided(x, z, rarity, path == 1, heights.config);
                weirdReady[index][variant] = true;
            }
            return rarity * Math.abs(weirdColumns[index][variant].sample(heights.weird[path][index][variant], layer));
        }

        public int blockXLimbCount() { return x.limbCount(); }
        public long blockXLimb(int index) { return x.limb(index); }
        public int blockZLimbCount() { return z.limbCount(); }
        public long blockZLimb(int index) { return z.limb(index); }
        public int blockY() { return y; }
    }

    private double weird(int index, FunctionContext context, double value) {
        return context instanceof Column column && NormalNoise.usePreparedColumn() ? column.weird(index, value) : weirdSampler(index).transform(context, value);
    }

    private static double cube(double x) {
        return x * x * x;
    }

    private static double mapped(double x, double from, double to) {
        return x * ((to - from) * 0.5) + (from + to) * 0.5;
    }

    static double thickness(double x) {
        return mapped(x, -0.05, -0.1);
    }

    double roughness(FunctionContext c) {
        double mod = mapped(roughnessMod.compute(c), 0, -0.1);
        return mod == 0 ? 0 : mod * (Math.abs(roughness.compute(c)) - 0.4);
    }

    double spaghetti2D(FunctionContext c) {
        double weird = weird(2, c, mod2.compute(c));
        double thickness = mapped(thickness2.compute(c), -0.6, -1.3);
        double horizontal = weird + thickness * 0.083;
        if (horizontal > maxVertical) return Mth.clamp(horizontal, -1, 1);
        double height = mapped(elevation.compute(c), -8, 8) + Mth.clampedMap((double) c.blockY(), -64, 320, 8, -40);
        return Mth.clamp(Math.max(horizontal, cube(Math.abs(height) + thickness)), -1, 1);
    }

    private double spaghetti3D(FunctionContext c) {
        double rarity = rarity3.compute(c);
        double a = weird(0, c, rarity);
        double maximum = a > spaghettiB.maxValue() ? a : Math.max(a, weird(1, c, rarity));
        return Mth.clamp(maximum + mapped(thickness3.compute(c), -0.065, -0.088), -1, 1);
    }

    double pillars(FunctionContext c) {
        double base = pillar.compute(c) * 2 + mapped(rareness.compute(c), 0, -2);
        return base == 0 ? 0 : base * cube(mapped(pillarThickness.compute(c), 0, 1.1));
    }

    static double gate(double pillar) {
        return pillar >= -1000000 && pillar < 0.03 ? -1000000 : pillar;
    }

    double cheeseLayer(FunctionContext c, double slope) {
        double n = layer.compute(c);
        return n * n * 4 + (Mth.clamp(cheese.compute(c) + 0.27, -1, 1) + Mth.clamp(slope * -0.64 + 1.5, 0, 0.5));
    }

    double candidate(FunctionContext c, double slope, boolean surface) {
        double value = surface ? slope : cheeseLayer(c, slope);
        double rough = 0;
        boolean sampled = false;
        if (!(value < (surface ? minEntrance * 5 : minEntrance))) {
            double mouth = entrance.compute(c) + 0.37 + Mth.clampedMap(c.blockY(), -10, 30, 0.3, 0);
            if (!(mouth < minSpaghetti)) {
                rough = roughness(c);
                sampled = true;
                mouth = Math.min(mouth, rough + spaghetti3D(c));
            }
            value = Math.min(value, surface ? mouth * 5 : mouth);
        }
        if (surface || value < minSpaghetti) return value;
        return Math.min(value, spaghetti2D(c) + (sampled ? rough : roughness(c)));
    }

    double underground(FunctionContext c, double slope) {
        double value = candidate(c, slope, false);
        return value > maxPillar ? value : Math.max(value, gate(pillars(c)));
    }

    double select(FunctionContext c, double slope) {
        // The slope enters a clamp, then the underground path uses only
        // NaN-propagating arithmetic, Math.min and Math.max on that result.
        if (Double.isNaN(slope)) return slope;
        return slope >= -1000000 && slope < 1.5625 ? candidate(c, slope, true) : underground(c, slope);
    }
}
