package net.minecraft.world.item;

import net.minecraft.network.protocol.Packet;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;

public class ComplexItem extends Item {
    public ComplexItem(Item.Properties pProperties) {
        super(pProperties);
    }

    public boolean isComplex() {
        return true;
    }

    @Nullable
    public Packet<?> getUpdatePacket(ItemStack pStack, Level pLevel, Player pPlayer) {
        return null;
    }
}
