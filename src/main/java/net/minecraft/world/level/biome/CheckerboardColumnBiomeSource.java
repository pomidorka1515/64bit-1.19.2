package net.minecraft.world.level.biome;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;

public class CheckerboardColumnBiomeSource extends BiomeSource {
    public static final Codec<CheckerboardColumnBiomeSource> CODEC =
            RecordCodecBuilder.create(p_48244_ -> {
                return p_48244_.group(
                                Biome.LIST_CODEC
                                        .fieldOf("biomes")
                                        .forGetter(p_204246_ -> {
                                            return p_204246_.allowedBiomes;
                                        }),
                                Codec.intRange(0, 62)
                                        .fieldOf("scale")
                                        .orElse(2)
                                        .forGetter(p_151788_ -> {
                                            return p_151788_.size;
                                        }))
                        .apply(p_48244_, CheckerboardColumnBiomeSource::new);
            });
    private final HolderSet<Biome> allowedBiomes;
    private final int bitShift;
    private final int size;

    public CheckerboardColumnBiomeSource(HolderSet<Biome> p_204243_, int p_204244_) {
        super(p_204243_.stream());
        this.allowedBiomes = p_204243_;
        this.bitShift = p_204244_ + 2;
        this.size = p_204244_;
    }

    protected Codec<? extends BiomeSource> codec() {
        return CODEC;
    }

    public Holder<Biome> getNoiseBiome(long pX, int pY, long pZ, Climate.Sampler pSampler) {
        return this.allowedBiomes.get(Math.floorMod((pX >> this.bitShift) + (pZ >> this.bitShift), this.allowedBiomes.size()));
    }

    public Holder<Biome> getNoiseBiome(net.minecraft.core.Int1088 x, int y, net.minecraft.core.Int1088 z, Climate.Sampler sampler) {
        if (x.fitsLong() && z.fitsLong()) return getNoiseBiome(x.lowLimb(), y, z.lowLimb(), sampler);
        net.minecraft.core.Int1088 a = x.shiftRight(this.bitShift), b = z.shiftRight(this.bitShift);
        int size = this.allowedBiomes.size();
        long sum = (long) a.remainder(size) + b.remainder(size);
        return this.allowedBiomes.get((int) Math.floorMod(sum, (long) size));
    }
}
