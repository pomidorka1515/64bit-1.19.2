package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class SoulSpeedEnchantment extends Enchantment {
    public SoulSpeedEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.ARMOR_FEET, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (pEnchantmentLevel * 10L);
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return this.getMinCost(pEnchantmentLevel) + 15;
    }

    public boolean isTreasureOnly() {
        return true;
    }

    public boolean isTradeable() {
        return false;
    }

    public boolean isDiscoverable() {
        return false;
    }

    public long getMaxLevel() {
        return 3;
    }
}
