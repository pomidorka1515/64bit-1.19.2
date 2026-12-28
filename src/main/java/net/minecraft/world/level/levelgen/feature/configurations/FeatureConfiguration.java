package net.minecraft.world.level.levelgen.feature.configurations;

import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;

import java.util.stream.Stream;

public interface FeatureConfiguration {
    NoneFeatureConfiguration NONE = NoneFeatureConfiguration.INSTANCE;

    default Stream<ConfiguredFeature<?, ?>> getFeatures() {
        return Stream.empty();
    }
}
