package net.minecraft.world.level.gameevent;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.SectorVec3;

import java.util.Optional;

public class BlockPositionSource implements PositionSource.Sampled {
    public static final Codec<BlockPositionSource> CODEC =
            RecordCodecBuilder.create(p_157710_ -> {
                return p_157710_
                        .group(
                                BlockPos.CODEC
                                        .fieldOf("pos")
                                        .forGetter(p_223611_ -> {
                                            return p_223611_.pos;
                                        }))
                        .apply(p_157710_, BlockPositionSource::new);
            });
    final BlockPos pos;

    public BlockPositionSource(BlockPos p_157703_) {
        this.pos = p_157703_;
    }

    @Override
    public Optional<SectorVec3> exactPosition(Level level) {
        return Optional.of(SectorVec3.fromBlockAndFraction(this.pos.getX(), 0.5D, (double) this.pos.getY() + 0.5D, this.pos.getZ(), 0.5D));
    }

    @Override
    public boolean samplePosition(Level level, SectorVec3.Offset target) {
        target.set(this.pos.getX(), 0.5D, (double) this.pos.getY() + 0.5D, this.pos.getZ(), 0.5D);
        return true;
    }

    public PositionSourceType<?> getType() {
        return PositionSourceType.BLOCK;
    }

    public static class Type implements PositionSourceType<BlockPositionSource> {
        public BlockPositionSource read(FriendlyByteBuf p_157716_) {
            return new BlockPositionSource(p_157716_.readBlockPos());
        }

        public void write(FriendlyByteBuf p_157718_, BlockPositionSource p_157719_) {
            p_157718_.writeBlockPos(p_157719_.pos);
        }

        public Codec<BlockPositionSource> codec() {
            return BlockPositionSource.CODEC;
        }
    }
}
