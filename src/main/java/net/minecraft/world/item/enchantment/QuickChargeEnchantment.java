package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class QuickChargeEnchantment extends Enchantment {
    public QuickChargeEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.CROSSBOW, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (12L + (pEnchantmentLevel - 1L) * 20L);
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return 50;
    }

    public long getMaxLevel() {
        return 3;
    }
}
