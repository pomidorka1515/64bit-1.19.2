package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;

public class ArrowInfiniteEnchantment extends Enchantment {
    public ArrowInfiniteEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.BOW, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return 20;
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return 50;
    }

    public long getMaxLevel() {
        return 1;
    }

    public boolean checkCompatibility(Enchantment pEnch) {
        return pEnch instanceof MendingEnchantment ? false : super.checkCompatibility(pEnch);
    }
}
