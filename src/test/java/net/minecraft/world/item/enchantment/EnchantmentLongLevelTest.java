package net.minecraft.world.item.enchantment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.entity.EntityLoadingTestLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class EnchantmentLongLevelTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void commandItemsDisplayAndApplyLargeSharpnessAfterSaveAndReload() throws Exception {
        for (long level : new long[] {255L, 32768L, 65535L, 2147483648L, 4294967296L, Long.MAX_VALUE}) {
            for (String literal : new String[] {Long.toString(level), level + "L", level + "s"}) {
                ItemStack stack = ItemStack.of(TagParser.parseTag(
                    "{id:\"minecraft:netherite_sword\",Count:1b,tag:{Enchantments:[{id:\"minecraft:sharpness\",lvl:" + literal + "}]}}"));
                stack = ItemStack.of(stack.save(new CompoundTag()));
                assertEquals(level, EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SHARPNESS, stack));
                assertTrue(Enchantments.SHARPNESS.getFullname(level).getString().endsWith(" " + level));
                assertEquals(1.0F + (float) (level - 1L) * 0.5F,
                    EnchantmentHelper.getDamageBonus(stack, MobType.UNDEFINED));
            }
        }
    }

    @Test
    void existingStringLevelsAreRecoveredButInvalidLevelsStayZero() {
        CompoundTag tag = new CompoundTag();
        tag.putString("lvl", Long.toString(Long.MAX_VALUE));
        assertEquals(Long.MAX_VALUE, EnchantmentHelper.getEnchantmentLevel(tag));
        for (String invalid : new String[] {"", "not a level", "9223372036854775808", "1.5", "1e9"}) {
            tag.putString("lvl", invalid);
            assertEquals(0L, EnchantmentHelper.getEnchantmentLevel(tag));
        }
    }

    @Test
    void booksAndEquipmentMapsKeepFullSignedLongRange() {
        for (long level : new long[] {Long.MIN_VALUE, -1L, 0L, 4294967296L, Long.MAX_VALUE}) {
            ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
            sword.enchant(Enchantments.SHARPNESS, level);
            assertEquals(level, EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SHARPNESS, sword));
            ItemStack book = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(Enchantments.SHARPNESS, level));
            assertEquals(level, EnchantmentHelper.getEnchantments(ItemStack.of(book.save(new CompoundTag()))).get(Enchantments.SHARPNESS));
            EnchantmentHelper.setEnchantments(Map.of(Enchantments.SHARPNESS, level), sword);
            assertEquals(level, EnchantmentHelper.getEnchantments(sword).get(Enchantments.SHARPNESS));
        }
    }

    @Test
    void highProtectionDoesNotWrapAndMultiplePiecesDoNotOverflow() {
        for (long level : new long[] {2147483648L, 4294967296L, Long.MAX_VALUE}) {
            ItemStack armor = new ItemStack(Items.NETHERITE_CHESTPLATE);
            armor.enchant(Enchantments.ALL_DAMAGE_PROTECTION, level);
            assertTrue(EnchantmentHelper.getDamageProtection(List.of(armor, armor, armor, armor), DamageSource.GENERIC) >= 20);
            assertTrue(Enchantments.FALL_PROTECTION.getDamageProtection(level, DamageSource.FALL) >= 20);
        }
    }

    @Test
    void extremeLevelsDoNotInvertSweepingOrWrapCrossbowDuration() {
        assertEquals(1.0F, SweepingEdgeEnchantment.getSweepingDamageRatio(Long.MAX_VALUE));
        assertEquals(1.0F, Enchantments.SHARPNESS.getDamageBonus(Long.MIN_VALUE, MobType.UNDEFINED));
        ItemStack crossbow = new ItemStack(Items.CROSSBOW);
        crossbow.enchant(Enchantments.QUICK_CHARGE, Long.MIN_VALUE);
        assertEquals(Integer.MAX_VALUE, Items.CROSSBOW.getUseDuration(crossbow));
        EnchantmentHelper.setEnchantments(Map.of(Enchantments.QUICK_CHARGE, Long.MAX_VALUE), crossbow);
        assertEquals(1, CrossbowItem.getChargeDuration(crossbow));
    }

    @Test
    void maximumRespirationAndFireAspectDoNotOverflowTimersOrRandomBounds() {
        BreathingArmorStand entity = new BreathingArmorStand();
        ItemStack helmet = new ItemStack(Items.NETHERITE_HELMET);
        helmet.enchant(Enchantments.RESPIRATION, Long.MAX_VALUE);
        entity.setItemSlot(EquipmentSlot.HEAD, helmet);
        for (int i = 0; i < 10; ++i) {
            assertTrue(entity.breathe(300) >= 299);
        }
        entity.setSecondsOnFire(Integer.MAX_VALUE);
        assertEquals(Integer.MAX_VALUE, entity.getRemainingFireTicks());
        helmet.enchant(Enchantments.FIRE_PROTECTION, Long.MAX_VALUE);
        assertEquals(0, ProtectionEnchantment.getFireAfterDampener(entity, 100));
        helmet.enchant(Enchantments.BLAST_PROTECTION, Long.MAX_VALUE);
        assertEquals(0.0D, ProtectionEnchantment.getExplosionKnockbackAfterDampener(entity, 10.0D));
    }

    private static class BreathingArmorStand extends ArmorStand {
        BreathingArmorStand() {
            super(EntityLoadingTestLevel.create(), 0.0D, 64.0D, 0.0D);
        }

        int breathe(int air) {
            return this.decreaseAirSupply(air);
        }
    }

    @Test
    void commandNbtPreservesUnsuffixedLongLevels() throws Exception {
        for (long level : new long[] {2147483648L, 4294967296L, Long.MAX_VALUE, Long.MIN_VALUE}) {
            CompoundTag tag = TagParser.parseTag("{lvl:" + level + "}");
            assertEquals(level, EnchantmentHelper.getEnchantmentLevel(tag));
        }
    }

    @Test
    void enchantmentNbtPreservesFullLongLevels() {
        long[] levels = {Long.MIN_VALUE, -1L, 0L, 255L, 65535L, Long.MAX_VALUE};

        for (long level : levels) {
            CompoundTag tag = EnchantmentHelper.storeEnchantment(new ResourceLocation("minecraft", "sharpness"), level);

            assertEquals(level, tag.getLong("lvl"));
            assertEquals(level, EnchantmentHelper.getEnchantmentLevel(tag));
        }
    }
}
