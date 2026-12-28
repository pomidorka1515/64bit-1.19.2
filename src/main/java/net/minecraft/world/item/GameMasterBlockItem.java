package net.minecraft.world.item;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

public class GameMasterBlockItem extends BlockItem {
    public GameMasterBlockItem(Block pBlock, Item.Properties pProperties) {
        super(pBlock, pProperties);
    }

    @Nullable
    protected BlockState getPlacementState(BlockPlaceContext pContext) {
        Player player = pContext.getPlayer();
        return player != null && !player.canUseGameMasterBlocks() ? null : super.getPlacementState(pContext);
    }
}
