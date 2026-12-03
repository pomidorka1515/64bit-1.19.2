package net.minecraft.world.item.enchantment;

import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;

public class DigDurabilityEnchantment extends Enchantment {
    protected DigDurabilityEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.BREAKABLE, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (5L + (pEnchantmentLevel - 1L) * 8L);
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return super.getMinCost(pEnchantmentLevel) + 50;
    }

    public long getMaxLevel() {
        return 3;
    }

    public boolean canEnchant(ItemStack pStack) {
        return pStack.isDamageableItem() ? true : super.canEnchant(pStack);
    }

    public static boolean shouldIgnoreDurabilityDrop(ItemStack pStack, long pLevel, RandomSource pRandom) {
        if (pStack.getItem() instanceof ArmorItem && pRandom.nextFloat() < 0.6F) {
            return false;
        } else {
            int bound = pLevel >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) Math.max(pLevel + 1L, 1L);
            return pRandom.nextInt(bound) > 0;
        }
    }
}
