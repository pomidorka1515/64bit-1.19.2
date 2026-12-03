package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class MendingEnchantment extends Enchantment {
    public MendingEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.BREAKABLE, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (pEnchantmentLevel * 25L);
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return this.getMinCost(pEnchantmentLevel) + 50;
    }

    public boolean isTreasureOnly() {
        return true;
    }

    public long getMaxLevel() {
        return 1;
    }
}
