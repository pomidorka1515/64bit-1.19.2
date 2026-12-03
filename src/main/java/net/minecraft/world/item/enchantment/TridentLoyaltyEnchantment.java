package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class TridentLoyaltyEnchantment extends Enchantment {
    public TridentLoyaltyEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.TRIDENT, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (5L + pEnchantmentLevel * 7L);
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return 50;
    }

    public long getMaxLevel() {
        return 3;
    }
}
