package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class ArrowKnockbackEnchantment extends Enchantment {
    public ArrowKnockbackEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.BOW, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (12L + (pEnchantmentLevel - 1L) * 20L);
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return this.getMinCost(pEnchantmentLevel) + 25;
    }

    public long getMaxLevel() {
        return 2;
    }
}
