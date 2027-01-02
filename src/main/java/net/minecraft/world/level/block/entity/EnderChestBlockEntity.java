package net.minecraft.world.level.block.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public class EnderChestBlockEntity extends BlockEntity implements LidBlockEntity {
    private final ChestLidController chestLidController = new ChestLidController();
    private final ContainerOpenersCounter openersCounter =
            new ContainerOpenersCounter() {
                protected void onOpen(Level p_155531_, BlockPos p_155532_, BlockState p_155533_) {
                    p_155531_.playSound((Player) null, p_155532_, SoundEvents.ENDER_CHEST_OPEN, SoundSource.BLOCKS, 0.5F, p_155531_.random.nextFloat() * 0.1F + 0.9F);
                }

                protected void onClose(Level p_155541_, BlockPos p_155542_, BlockState p_155543_) {
                    p_155541_.playSound((Player) null, p_155542_, SoundEvents.ENDER_CHEST_CLOSE, SoundSource.BLOCKS, 0.5F, p_155541_.random.nextFloat() * 0.1F + 0.9F);
                }

                protected void openerCountChanged(Level p_155535_, BlockPos p_155536_, BlockState p_155537_, int p_155538_, int p_155539_) {
                    p_155535_.blockEvent(EnderChestBlockEntity.this.worldPosition, Blocks.ENDER_CHEST, 1, p_155539_);
                }

                protected boolean isOwnContainer(Player p_155529_) {
                    return p_155529_.getEnderChestInventory().isActiveChest(EnderChestBlockEntity.this);
                }
            };

    public EnderChestBlockEntity(BlockPos pPos, BlockState pBlockState) {
        super(BlockEntityType.ENDER_CHEST, pPos, pBlockState);
    }

    public static void lidAnimateTick(Level pLevel, BlockPos pPos, BlockState pState, EnderChestBlockEntity pBlockEntity) {
        if (pBlockEntity.chestLidController.tickLid()) {
            pLevel.blockEntityRenderAnimationChanged(pBlockEntity, pBlockEntity.getOpenNess(0), pBlockEntity.getOpenNess(1), 0);
        }
    }

    public boolean triggerEvent(int pId, int pType) {
        if (pId == 1) {
            this.chestLidController.shouldBeOpen(pType > 0);
            return true;
        } else {
            return super.triggerEvent(pId, pType);
        }
    }

    public void startOpen(Player pPlayer) {
        if (!this.remove && !pPlayer.isSpectator()) {
            this.openersCounter.incrementOpeners(pPlayer, this.getLevel(), this.getBlockPos(), this.getBlockState());
        }
    }

    public void stopOpen(Player pPlayer) {
        if (!this.remove && !pPlayer.isSpectator()) {
            this.openersCounter.decrementOpeners(pPlayer, this.getLevel(), this.getBlockPos(), this.getBlockState());
        }
    }

    public boolean stillValid(Player pPlayer) {
        return this.level.getBlockEntity(this.worldPosition) == this && this.isWithinUsableDistance(pPlayer, 8.0D);
    }

    public void recheckOpen() {
        if (!this.remove) {
            this.openersCounter.recheckOpeners(this.getLevel(), this.getBlockPos(), this.getBlockState());
        }
    }

    public float getOpenNess(float pPartialTicks) {
        return this.chestLidController.getOpenness(pPartialTicks);
    }
}
