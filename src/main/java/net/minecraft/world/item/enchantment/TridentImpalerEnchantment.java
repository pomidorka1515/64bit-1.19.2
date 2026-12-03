package net.minecraft.world.item.enchantment;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobType;

public class TridentImpalerEnchantment extends Enchantment {
    public TridentImpalerEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.TRIDENT, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (1L + (pEnchantmentLevel - 1L) * 8L);
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return this.getMinCost(pEnchantmentLevel) + 20;
    }

    public long getMaxLevel() {
        return 5;
    }

    public float getDamageBonus(long pLevel, MobType pCreatureType) {
        return pCreatureType == MobType.WATER ? (float) pLevel * 2.5F : 0.0F;
    }
}
