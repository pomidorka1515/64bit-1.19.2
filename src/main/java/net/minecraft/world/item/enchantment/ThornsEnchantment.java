package net.minecraft.world.item.enchantment;

import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;

import java.util.Map;

public class ThornsEnchantment extends Enchantment {
    private static final float CHANCE_PER_LEVEL = 0.15F;

    public ThornsEnchantment(Enchantment.Rarity pRarity, EquipmentSlot... pApplicableSlots) {
        super(pRarity, EnchantmentCategory.ARMOR_CHEST, pApplicableSlots);
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (10L + 20L * (pEnchantmentLevel - 1L));
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return super.getMinCost(pEnchantmentLevel) + 50;
    }

    public long getMaxLevel() {
        return 3;
    }

    public boolean canEnchant(ItemStack pStack) {
        return pStack.getItem() instanceof ArmorItem ? true : super.canEnchant(pStack);
    }

    public void doPostHurt(LivingEntity pUser, Entity pAttacker, long pLevel) {
        RandomSource randomsource = pUser.getRandom();
        Map.Entry<EquipmentSlot, ItemStack> entry = EnchantmentHelper.getRandomItemWith(Enchantments.THORNS, pUser);
        if (shouldHit(pLevel, randomsource)) {
            if (pAttacker != null) {
                pAttacker.hurt(DamageSource.thorns(pUser), (float) getDamage(pLevel, randomsource));
            }

            if (entry != null) {
                entry.getValue()
                        .hurtAndBreak(
                                2,
                                pUser,
                                p_45208_ -> {
                                    p_45208_.broadcastBreakEvent(entry.getKey());
                                });
            }
        }
    }

    public static boolean shouldHit(long pLevel, RandomSource pRandom) {
        if (pLevel <= 0) {
            return false;
        } else {
            return pRandom.nextFloat() < 0.15F * (float) pLevel;
        }
    }

    public static int getDamage(long pLevel, RandomSource pRandom) {
        return pLevel > 10L ? (int) Math.min(pLevel - 10L, Integer.MAX_VALUE) : 1 + pRandom.nextInt(4);
    }
}
