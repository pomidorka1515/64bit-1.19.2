package net.minecraft.world.level.levelgen.placement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.WorldBounds;

import java.util.stream.Stream;

public class RandomOffsetPlacement extends PlacementModifier {
    public static final Codec<RandomOffsetPlacement> CODEC =
            RecordCodecBuilder.create(p_191883_ -> {
                return p_191883_
                        .group(
                                IntProvider.codec(-16, 16)
                                        .fieldOf("xz_spread")
                                        .forGetter(p_191894_ -> {
                                            return p_191894_.xzSpread;
                                        }),
                                IntProvider.codec(-16, 16)
                                        .fieldOf("y_spread")
                                        .forGetter(p_191885_ -> {
                                            return p_191885_.ySpread;
                                        }))
                        .apply(p_191883_, RandomOffsetPlacement::new);
            });
    private final IntProvider xzSpread;
    private final IntProvider ySpread;

    public static RandomOffsetPlacement of(IntProvider pXzSpread, IntProvider pYSpread) {
        return new RandomOffsetPlacement(pXzSpread, pYSpread);
    }

    public static RandomOffsetPlacement vertical(IntProvider pYSpread) {
        return new RandomOffsetPlacement(ConstantInt.of(0), pYSpread);
    }

    public static RandomOffsetPlacement horizontal(IntProvider pXzSpread) {
        return new RandomOffsetPlacement(pXzSpread, ConstantInt.of(0));
    }

    private RandomOffsetPlacement(IntProvider p_191875_, IntProvider p_191876_) {
        this.xzSpread = p_191875_;
        this.ySpread = p_191876_;
    }

    public Stream<BlockPos> getPositions(PlacementContext pContext, RandomSource pRandom, BlockPos pPos) {
        Int1088 i = WorldBounds.addBlockOffset(pPos.getX(), this.xzSpread.sample(pRandom));
        int j = pPos.getY() + this.ySpread.sample(pRandom);
        Int1088 k = WorldBounds.addBlockOffset(pPos.getZ(), this.xzSpread.sample(pRandom));
        return Stream.of(new BlockPos(i, j, k));
    }

    public PlacementModifierType<?> type() {
        return PlacementModifierType.RANDOM_OFFSET;
    }
}
