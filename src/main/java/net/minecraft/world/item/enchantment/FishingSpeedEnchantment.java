package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class FishingSpeedEnchantment extends Enchantment {
    protected FishingSpeedEnchantment(Enchantment.Rarity pRarity, EnchantmentCategory pCategory, EquipmentSlot... pApplicableSlots) {
        super(pRarity, pCategory, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (15L + (pEnchantmentLevel - 1L) * 9L);
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return super.getMinCost(pEnchantmentLevel) + 50;
    }

    public long getMaxLevel() {
        return 3;
    }
}
