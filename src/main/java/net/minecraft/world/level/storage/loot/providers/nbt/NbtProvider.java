package net.minecraft.world.level.storage.loot.providers.nbt;

import net.minecraft.nbt.Tag;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;

import java.util.Set;

import javax.annotation.Nullable;

public interface NbtProvider {
    @Nullable
    Tag get(LootContext pLootContext);

    Set<LootContextParam<?>> getReferencedContextParams();

    LootNbtProviderType getType();
}
