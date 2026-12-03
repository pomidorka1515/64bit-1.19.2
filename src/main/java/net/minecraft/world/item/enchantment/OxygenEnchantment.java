package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class OxygenEnchantment extends Enchantment {
    public OxygenEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.ARMOR_HEAD, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (10L * pEnchantmentLevel);
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return this.getMinCost(pEnchantmentLevel) + 30;
    }

    public long getMaxLevel() {
        return 3;
    }
}
