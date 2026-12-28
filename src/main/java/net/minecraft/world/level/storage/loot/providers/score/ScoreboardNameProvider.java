package net.minecraft.world.level.storage.loot.providers.score;

import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;

import java.util.Set;

import javax.annotation.Nullable;

public interface ScoreboardNameProvider {
    @Nullable
    String getScoreboardName(LootContext pLootContext);

    LootScoreProviderType getType();

    Set<LootContextParam<?>> getReferencedContextParams();
}
