package net.minecraft.world.item.enchantment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class EnchantmentLongLevelTest {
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
