package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class DiggingEnchantment extends Enchantment {
    protected DiggingEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.DIGGER, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (1L + 10L * (pEnchantmentLevel - 1L));
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return super.getMinCost(pEnchantmentLevel) + 50;
    }

    public long getMaxLevel() {
        return 5;
    }

    public boolean canEnchant(ItemStack pStack) {
        return pStack.is(Items.SHEARS) ? true : super.canEnchant(pStack);
    }
}
