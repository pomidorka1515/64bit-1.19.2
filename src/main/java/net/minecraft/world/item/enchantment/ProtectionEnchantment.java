package net.minecraft.world.item.enchantment;

import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

public class ProtectionEnchantment extends Enchantment {
    public final ProtectionEnchantment.Type type;

    public ProtectionEnchantment(Enchantment.Rarity pRarity, ProtectionEnchantment.Type pType, EquipmentSlot... pApplicableSlots) {
        super(pRarity, pType == ProtectionEnchantment.Type.FALL ? EnchantmentCategory.ARMOR_FEET : EnchantmentCategory.ARMOR, pApplicableSlots);
        this.type = pType;
    }

    public int getMinCost(long pEnchantmentLevel) {
        return (int) (this.type.getMinCost() + (pEnchantmentLevel - 1L) * this.type.getLevelCost());
    }

    public int getMaxCost(long pEnchantmentLevel) {
        return this.getMinCost(pEnchantmentLevel) + this.type.getLevelCost();
    }

    public long getMaxLevel() {
        return 4;
    }

    public int getDamageProtection(long pLevel, DamageSource pSource) {
        // Protection is ultimately capped at 20 by CombatRules. Saturate before
        // multiplying/narrowing so large levels cannot wrap back to zero.
        pLevel = Math.max(0L, Math.min(pLevel, Integer.MAX_VALUE / 3));
        if (pSource.isBypassInvul()) {
            return 0;
        } else if (this.type == ProtectionEnchantment.Type.ALL) {
            return (int) pLevel;
        } else if (this.type == ProtectionEnchantment.Type.FIRE && pSource.isFire()) {
            return (int) (pLevel * 2L);
        } else if (this.type == ProtectionEnchantment.Type.FALL && pSource.isFall()) {
            return (int) (pLevel * 3L);
        } else if (this.type == ProtectionEnchantment.Type.EXPLOSION && pSource.isExplosion()) {
            return (int) (pLevel * 2L);
        } else {
            return this.type == ProtectionEnchantment.Type.PROJECTILE && pSource.isProjectile() ? (int) (pLevel * 2L) : 0;
        }
    }

    public boolean checkCompatibility(Enchantment pEnch) {
        if (pEnch instanceof ProtectionEnchantment protectionenchantment) {
            if (this.type == protectionenchantment.type) {
                return false;
            } else {
                return this.type == ProtectionEnchantment.Type.FALL || protectionenchantment.type == ProtectionEnchantment.Type.FALL;
            }
        } else {
            return super.checkCompatibility(pEnch);
        }
    }

    public static int getFireAfterDampener(LivingEntity pLivingEntity, int pLevel) {
        long i = EnchantmentHelper.getEnchantmentLevel(Enchantments.FIRE_PROTECTION, pLivingEntity);
        if (i > 0) {
            pLevel = i >= 7L ? 0 : Math.max(0, pLevel - Mth.floor((float) pLevel * (float) i * 0.15F));
        }

        return pLevel;
    }

    public static double getExplosionKnockbackAfterDampener(LivingEntity pLivingEntity, double pDamage) {
        long i = EnchantmentHelper.getEnchantmentLevel(Enchantments.BLAST_PROTECTION, pLivingEntity);
        if (i > 0) {
            pDamage = i >= 7L ? 0.0D : Math.max(0.0D, pDamage - (double) Mth.floor(pDamage * (double) ((float) i * 0.15F)));
        }

        return pDamage;
    }

    public static enum Type {
        ALL(1, 11),
        FIRE(10, 8),
        FALL(5, 6),
        EXPLOSION(5, 8),
        PROJECTILE(3, 6);

        private final int minCost;
        private final int levelCost;

        private Type(int p_151299_, int p_151300_) {
            this.minCost = p_151299_;
            this.levelCost = p_151300_;
        }

        public int getMinCost() {
            return this.minCost;
        }

        public int getLevelCost() {
            return this.levelCost;
        }
    }
}
