package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class KnockbackEnchantment extends Enchantment {
    protected KnockbackEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.WEAPON, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (5L + 20L * (pEnchantmentLevel - 1L));
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return super.getMinCost(pEnchantmentLevel) + 50;
    }

    public long getMaxLevel() {
        return 2;
    }
}
