package net.minecraft.world.level.levelgen.placement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.synth.FarlandsMode;

public class NoiseBasedCountPlacement extends RepeatingPlacement {
    public static final Codec<NoiseBasedCountPlacement> CODEC =
            RecordCodecBuilder.create(p_191736_ -> {
                return p_191736_
                        .group(
                                Codec.INT
                                        .fieldOf("noise_to_count_ratio")
                                        .forGetter(p_191746_ -> {
                                            return p_191746_.noiseToCountRatio;
                                        }),
                                Codec.DOUBLE
                                        .fieldOf("noise_factor")
                                        .forGetter(p_191744_ -> {
                                            return p_191744_.noiseFactor;
                                        }),
                                Codec.DOUBLE
                                        .fieldOf("noise_offset")
                                        .orElse(0.0D)
                                        .forGetter(p_191738_ -> {
                                            return p_191738_.noiseOffset;
                                        }))
                        .apply(p_191736_, NoiseBasedCountPlacement::new);
            });
    private final int noiseToCountRatio;
    private final double noiseFactor;
    private final double noiseOffset;

    private NoiseBasedCountPlacement(int p_191728_, double p_191729_, double p_191730_) {
        this.noiseToCountRatio = p_191728_;
        this.noiseFactor = p_191729_;
        this.noiseOffset = p_191730_;
    }

    public static NoiseBasedCountPlacement of(int pNoiseToCountRatio, double pNoiseFactor, double pNoiseOffset) {
        return new NoiseBasedCountPlacement(pNoiseToCountRatio, pNoiseFactor, pNoiseOffset);
    }

    protected int count(RandomSource pRandom, BlockPos pPos) {
        double d0 =
                FarlandsMode.usesPreciseCoordinates()
                        ? Biome.BIOME_INFO_NOISE.getValueScaled(pPos.getX(), pPos.getZ(), 1.0D / this.noiseFactor, false)
                        : Biome.BIOME_INFO_NOISE.getValue(
                                net.minecraft.world.level.levelgen.ContextCoordinates.scaled(pPos.getX(), 1.0D / this.noiseFactor, 0.0D),
                                net.minecraft.world.level.levelgen.ContextCoordinates.scaled(pPos.getZ(), 1.0D / this.noiseFactor, 0.0D),
                                false);
        return (int) Math.ceil((d0 + this.noiseOffset) * (double) this.noiseToCountRatio);
    }

    public PlacementModifierType<?> type() {
        return PlacementModifierType.NOISE_BASED_COUNT;
    }
}
