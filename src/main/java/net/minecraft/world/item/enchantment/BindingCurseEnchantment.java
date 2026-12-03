package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class BindingCurseEnchantment extends Enchantment {
    public BindingCurseEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.WEARABLE, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return 25;
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return 50;
    }

    public long getMaxLevel() {
        return 1;
    }

    public boolean isTreasureOnly() {
        return true;
    }

    public boolean isCurse() {
        return true;
    }
}
