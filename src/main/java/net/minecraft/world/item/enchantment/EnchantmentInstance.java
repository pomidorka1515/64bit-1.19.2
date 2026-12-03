package net.minecraft.world.item.enchantment;

import net.minecraft.util.random.WeightedEntry;

public class EnchantmentInstance extends WeightedEntry.IntrusiveBase {
    public final Enchantment enchantment;
    public final long level;

    public EnchantmentInstance(Enchantment pEnchantment, long pLevel) {
        super(pEnchantment.getRarity().getWeight());
        this.enchantment = pEnchantment;
        this.level = pLevel;
    }
}
