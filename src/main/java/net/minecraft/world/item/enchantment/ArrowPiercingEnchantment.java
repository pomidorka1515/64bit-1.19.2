package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class ArrowPiercingEnchantment extends Enchantment {
    public ArrowPiercingEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.CROSSBOW, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (1L + (pEnchantmentLevel - 1L) * 10L);
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return 50;
    }

    public long getMaxLevel() {
        return 4;
    }

    public boolean checkCompatibility(Enchantment pEnch) {
        return super.checkCompatibility(pEnch) && pEnch != Enchantments.MULTISHOT;
    }
}
