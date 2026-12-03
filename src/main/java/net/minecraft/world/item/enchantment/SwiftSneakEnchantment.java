package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class SwiftSneakEnchantment extends Enchantment {
    public SwiftSneakEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.ARMOR_LEGS, pApplicableSlots);
    }

    public int getMinCost(long pLevel) {
        return (int) (pLevel * 25L);
    }

    public int getMaxCost(long pLevel) {
        return this.getMinCost(pLevel) + 50;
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
