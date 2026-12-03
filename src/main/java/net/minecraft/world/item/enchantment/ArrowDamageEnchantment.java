package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class ArrowDamageEnchantment extends Enchantment {
    public ArrowDamageEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.BOW, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (1L + (pEnchantmentLevel - 1L) * 10L);
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return this.getMinCost(pEnchantmentLevel) + 15;
    }

    public long getMaxLevel() {
        return 5;
    }
}
