package net.minecraft.world.level.levelgen.feature.stateproviders;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;

import java.util.List;

public record RuleBasedBlockStateProvider(BlockStateProvider fallback, List<RuleBasedBlockStateProvider.Rule> rules) {
    public static final Codec<RuleBasedBlockStateProvider> CODEC =
            RecordCodecBuilder.create(p_225939_ -> {
                return p_225939_
                        .group(BlockStateProvider.CODEC.fieldOf("fallback").forGetter(RuleBasedBlockStateProvider::fallback), RuleBasedBlockStateProvider.Rule.CODEC.listOf().fieldOf("rules").forGetter(RuleBasedBlockStateProvider::rules))
                        .apply(p_225939_, RuleBasedBlockStateProvider::new);
            });

    public static RuleBasedBlockStateProvider simple(BlockStateProvider pFallback) {
        return new RuleBasedBlockStateProvider(pFallback, List.of());
    }

    public static RuleBasedBlockStateProvider simple(Block pBlock) {
        return simple(BlockStateProvider.simple(pBlock));
    }

    public BlockState getState(WorldGenLevel pLevel, RandomSource pRandom, BlockPos pPos) {
        for (int i = 0, size = this.rules.size(); i < size; ++i) {
            RuleBasedBlockStateProvider.Rule rulebasedblockstateprovider$rule = this.rules.get(i);
            if (rulebasedblockstateprovider$rule.ifTrue().test(pLevel, pPos)) {
                return rulebasedblockstateprovider$rule.then().getState(pRandom, pPos);
            }
        }

        return this.fallback.getState(pRandom, pPos);
    }

    public static record Rule(BlockPredicate ifTrue, BlockStateProvider then) {
        public static final Codec<RuleBasedBlockStateProvider.Rule> CODEC =
                RecordCodecBuilder.create(p_225956_ -> {
                    return p_225956_
                            .group(BlockPredicate.CODEC.fieldOf("if_true").forGetter(RuleBasedBlockStateProvider.Rule::ifTrue), BlockStateProvider.CODEC.fieldOf("then").forGetter(RuleBasedBlockStateProvider.Rule::then))
                            .apply(p_225956_, RuleBasedBlockStateProvider.Rule::new);
                });
    }
}
