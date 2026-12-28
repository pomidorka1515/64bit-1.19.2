package net.minecraft.world.level.storage.loot.entries;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;

import java.util.function.Consumer;

public interface LootPoolEntry {
    int getWeight(float pLuck);

    void createItemStack(Consumer<ItemStack> pStackConsumer, LootContext pLootContext);
}
