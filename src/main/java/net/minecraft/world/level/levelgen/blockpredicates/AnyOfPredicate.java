package net.minecraft.world.level.levelgen.blockpredicates;

import com.mojang.serialization.Codec;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;

import java.util.List;

class AnyOfPredicate extends CombiningPredicate {
    public static final Codec<AnyOfPredicate> CODEC = codec(AnyOfPredicate::new);

    public AnyOfPredicate(List<BlockPredicate> p_190384_) {
        super(p_190384_);
    }

    public boolean test(WorldGenLevel p_190387_, BlockPos p_190388_) {
        for (int i = 0, size = this.predicates.size(); i < size; ++i) {
            BlockPredicate blockpredicate = this.predicates.get(i);
            if (blockpredicate.test(p_190387_, p_190388_)) {
                return true;
            }
        }

        return false;
    }

    public BlockPredicateType<?> type() {
        return BlockPredicateType.ANY_OF;
    }
}
