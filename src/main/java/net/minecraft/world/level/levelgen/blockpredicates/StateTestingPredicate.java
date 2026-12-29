package net.minecraft.world.level.levelgen.blockpredicates;

import com.mojang.datafixers.Products;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPosScratch;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.WorldgenPlacementCodecs;

public abstract class StateTestingPredicate implements BlockPredicate {
    protected final Vec3i offset;

    protected static <P extends StateTestingPredicate> Products.P1<RecordCodecBuilder.Mu<P>, Vec3i> stateTestingCodec(RecordCodecBuilder.Instance<P> p_190547_) {
        return p_190547_.group(
                WorldgenPlacementCodecs.optionalField(Vec3i.offsetCodec(16), "offset", Vec3i.ZERO)
                        .forGetter(p_190549_ -> {
                            return p_190549_.offset;
                        }));
    }

    protected StateTestingPredicate(Vec3i pOffset) {
        this.offset = pOffset;
    }

    public final boolean test(WorldGenLevel p_190543_, BlockPos p_190544_) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            return this.test(p_190543_.getBlockState(scratch.pos().setWithOffset(p_190544_, this.offset)));
        }
    }

    protected abstract boolean test(BlockState pState);
}
