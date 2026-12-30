package net.minecraft.world.level.levelgen;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public final class OreVeinifier {
    private static final float VEININESS_THRESHOLD = 0.4F;
    private static final int EDGE_ROUNDOFF_BEGIN = 20;
    private static final double MAX_EDGE_ROUNDOFF = 0.2D;
    private static final float VEIN_SOLIDNESS = 0.7F;
    private static final float MIN_RICHNESS = 0.1F;
    private static final float MAX_RICHNESS = 0.3F;
    private static final float MAX_RICHNESS_THRESHOLD = 0.6F;
    private static final float CHANCE_OF_RAW_ORE_BLOCK = 0.02F;
    private static final float SKIP_ORE_IF_GAP_NOISE_IS_BELOW = -0.3F;

    private OreVeinifier() {}

    protected static NoiseChunk.BlockStateFiller create(DensityFunction p_209668_, DensityFunction p_209669_, DensityFunction p_209670_, PositionalRandomFactory p_209671_) {
        return create(null, p_209668_, p_209669_, p_209670_, p_209671_);
    }

    static NoiseChunk.BlockStateFiller create(NoiseChunk chunk, DensityFunction p_209668_, DensityFunction p_209669_, DensityFunction p_209670_, PositionalRandomFactory p_209671_) {
        BlockState blockstate = null;
        // The filler and its density caches belong to a single NoiseChunk worker.
        PositionalRandomFactory.At positionalRandom = p_209671_.reusableAt();
        return p_209666_ -> {
            TerrainSlices slices = chunk == null ? null : chunk.terrainSlices();
            int i = p_209666_.blockY();
            if (i < -60 || i > 50 || i > -8 && i < 0) return null;
            double d0 = slices == null ? p_209668_.compute(p_209666_) : slices.vein();
            OreVeinifier.VeinType oreveinifier$veintype = d0 > 0.0D ? OreVeinifier.VeinType.COPPER : OreVeinifier.VeinType.IRON;
            double d1 = Math.abs(d0);
            int j = oreveinifier$veintype.maxY - i;
            int k = i - oreveinifier$veintype.minY;
            if (k >= 0 && j >= 0) {
                int l = Math.min(j, k);
                double d2 = Mth.clampedMap((double) l, 0.0D, 20.0D, -0.2D, 0.0D);
                if (d1 + d2 < (double) 0.4F) {
                    return blockstate;
                } else {
                    RandomSource randomsource = positionalRandom.at(seedCoordinate(p_209666_, true), i, seedCoordinate(p_209666_, false));
                    if (randomsource.nextFloat() > 0.7F) {
                        return blockstate;
                    } else if ((slices == null ? p_209669_.compute(p_209666_) : slices.ridges()) >= 0.0D) {
                        return blockstate;
                    } else {
                        double d3 = Mth.clampedMap(d1, (double) 0.4F, (double) 0.6F, (double) 0.1F, (double) 0.3F);
                        if ((double) randomsource.nextFloat() < d3 && p_209670_.compute(p_209666_) > (double) -0.3F) {
                            return randomsource.nextFloat() < 0.02F ? oreveinifier$veintype.rawOreBlock : oreveinifier$veintype.ore;
                        } else {
                            return oreveinifier$veintype.filler;
                        }
                    }
                }
            } else {
                return blockstate;
            }
        };
    }

    private static long seedCoordinate(DensityFunction.FunctionContext context, boolean x) {
        long previous = x ? context.blockXLimb(0) : context.blockZLimb(0);
        long seed = previous;
        int length = x ? context.blockXLimbCount() : context.blockZLimbCount();
        for (int index = 1; index < length; ++index) {
            long limb = x ? context.blockXLimb(index) : context.blockZLimb(index);
            long extra = limb ^ (previous >> 63);
            if (extra != 0L) seed ^= RandomSupport.mixStafford13(extra + index * 0x9e3779b97f4a7c15L);
            previous = limb;
        }
        return seed;
    }

    protected static enum VeinType {
        COPPER(Blocks.COPPER_ORE.defaultBlockState(), Blocks.RAW_COPPER_BLOCK.defaultBlockState(), Blocks.GRANITE.defaultBlockState(), 0, 50),
        IRON(Blocks.DEEPSLATE_IRON_ORE.defaultBlockState(), Blocks.RAW_IRON_BLOCK.defaultBlockState(), Blocks.TUFF.defaultBlockState(), -60, -8);

        final BlockState ore;
        final BlockState rawOreBlock;
        final BlockState filler;
        protected final int minY;
        protected final int maxY;

        private VeinType(BlockState p_209684_, BlockState p_209685_, BlockState p_209686_, int p_209687_, int p_209688_) {
            this.ore = p_209684_;
            this.rawOreBlock = p_209685_;
            this.filler = p_209686_;
            this.minY = p_209687_;
            this.maxY = p_209688_;
        }
    }
}
