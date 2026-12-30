package net.minecraft.world.level.levelgen;

import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.DensityFunction.FunctionContext;
import net.minecraft.world.level.levelgen.DensityFunctions.Noise;
import net.minecraft.world.level.levelgen.DensityFunctions.WeirdScaledSampler;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

/** Seed-bound Overworld fields. Only the noise leaves perform coordinate routing. */
final class CaveFields {
    final Noise jagged, noodle, noodleThickness, noodleA, noodleB, vein, veinA, veinB;
    private final Noise entrance, roughness, roughnessMod, rarity3, thickness3, mod2, thickness2, elevation;
    private final Noise layer, cheese, pillar, rareness, pillarThickness;
    private final WeirdScaledSampler spaghettiA, spaghettiB, spaghetti2;
    private final double minSpaghetti, minEntrance, maxVertical, maxPillar;
    final double minNoodle;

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

    private static Noise noise(RandomState state, ResourceKey<NormalNoise.NoiseParameters> key, double xz, double y) {
        return new Noise(state.noiseHolder(key), xz, y);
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
        double weird = spaghetti2.transform(c, mod2.compute(c));
        double thickness = mapped(thickness2.compute(c), -0.6, -1.3);
        double horizontal = weird + thickness * 0.083;
        if (horizontal > maxVertical) return Mth.clamp(horizontal, -1, 1);
        double height = mapped(elevation.compute(c), -8, 8) + Mth.clampedMap((double) c.blockY(), -64, 320, 8, -40);
        return Mth.clamp(Math.max(horizontal, cube(Math.abs(height) + thickness)), -1, 1);
    }

    private double spaghetti3D(FunctionContext c) {
        double rarity = rarity3.compute(c);
        double a = spaghettiA.transform(c, rarity);
        double maximum = a > spaghettiB.maxValue() ? a : Math.max(a, spaghettiB.transform(c, rarity));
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
