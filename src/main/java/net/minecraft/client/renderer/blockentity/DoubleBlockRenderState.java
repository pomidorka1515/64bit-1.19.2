package net.minecraft.client.renderer.blockentity;

import javax.annotation.Nullable;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPosScratch;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

final class DoubleBlockRenderState {
    /** Only rendering uses this: blocked chests still animate, as with combine(..., true). */
    @Nullable
    static BlockEntity partner(BlockEntity source, Level level, BlockState state, Direction direction,
            Property<Direction> facing, Property<?> half, @Nullable Comparable<?> unpaired) {
        try (BlockPosScratch scratch = BlockPosScratch.acquire()) {
            BlockPos pos = scratch.pos().setWithOffset(source.getBlockPos(), direction);
            BlockState other = level.getBlockState(pos);
            if (!other.is(state.getBlock()) || other.getValue(facing) != state.getValue(facing)) return null;
            Comparable<?> otherHalf = other.getValue(half);
            if (otherHalf.equals(unpaired) || otherHalf.equals(state.getValue(half))) return null;
            return source.getType().getBlockEntity(level, pos);
        }
    }

    static int sharedLight(Level level, BlockEntity source, BlockEntity partner) {
        int a = LevelRenderer.getLightColor(level, source.getBlockPos());
        int b = LevelRenderer.getLightColor(level, partner.getBlockPos());
        return LightTexture.pack(Math.max(LightTexture.block(a), LightTexture.block(b)), Math.max(LightTexture.sky(a), LightTexture.sky(b)));
    }
}
