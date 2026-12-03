package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class SweepingEdgeEnchantment extends Enchantment {
    public SweepingEdgeEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.WEAPON, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (5L + (pEnchantmentLevel - 1L) * 9L);
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return this.getMinCost(pEnchantmentLevel) + 15;
    }

    public long getMaxLevel() {
        return 3;
    }

    public static float getSweepingDamageRatio(long pLevel) {
        return 1.0F - 1.0F / ((float) pLevel + 1.0F);
    }
}
