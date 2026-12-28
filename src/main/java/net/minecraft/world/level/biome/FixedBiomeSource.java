package net.minecraft.world.level.biome;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Sets;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Int1088;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;

import java.util.Set;
import java.util.function.Predicate;

import javax.annotation.Nullable;

public class FixedBiomeSource extends BiomeSource implements BiomeManager.NoiseBiomeSource {
    public static final Codec<FixedBiomeSource> CODEC =
            Biome.CODEC
                    .fieldOf("biome")
                    .xmap(
                            FixedBiomeSource::new,
                            p_204259_ -> {
                                return p_204259_.biome;
                            })
                    .stable()
                    .codec();
    private final Holder<Biome> biome;

    public FixedBiomeSource(Holder<Biome> p_204257_) {
        super(ImmutableList.of(p_204257_));
        this.biome = p_204257_;
    }

    protected Codec<? extends BiomeSource> codec() {
        return CODEC;
    }

    public Holder<Biome> getNoiseBiome(long pX, int pY, long pZ, Climate.Sampler pSampler) {
        return this.biome;
    }

    public Holder<Biome> getNoiseBiome(long pX, int pY, long pZ) {
        return this.biome;
    }

    public Holder<Biome> getNoiseBiome(Int1088 pX, int pY, Int1088 pZ, Climate.Sampler sampler) {
        return this.biome;
    }

    public Holder<Biome> getNoiseBiome(Int1088 pX, int pY, Int1088 pZ) {
        return this.biome;
    }

    @Nullable
    public Pair<BlockPos, Holder<Biome>> findBiomeHorizontal(int pX, int pY, int pZ, int pRadius, int pIncrement, Predicate<Holder<Biome>> pBiomePredicate, RandomSource pRandom, boolean pFindClosest, Climate.Sampler pSampler) {
        if (pBiomePredicate.test(this.biome)) {
            return pFindClosest ? Pair.of(new BlockPos(pX, pY, pZ), this.biome) : Pair.of(new BlockPos(pX - pRadius + pRandom.nextInt(pRadius * 2 + 1), pY, pZ - pRadius + pRandom.nextInt(pRadius * 2 + 1)), this.biome);
        } else {
            return null;
        }
    }

    @Nullable
    public Pair<BlockPos, Holder<Biome>> findClosestBiome3d(BlockPos p_220650_, int p_220651_, int p_220652_, int p_220653_, Predicate<Holder<Biome>> p_220654_, Climate.Sampler p_220655_, LevelReader p_220656_) {
        return p_220654_.test(this.biome) ? Pair.of(p_220650_, this.biome) : null;
    }

    public Set<Holder<Biome>> getBiomesWithin(int pX, int pY, int pZ, int pRadius, Climate.Sampler pSampler) {
        return Sets.newHashSet(Set.of(this.biome));
    }
}
