package net.minecraft.world.inventory;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;

import javax.annotation.Nullable;

@FunctionalInterface
public interface MenuConstructor {
    @Nullable
    AbstractContainerMenu createMenu(int pContainerId, Inventory pPlayerInventory, Player pPlayer);
}
