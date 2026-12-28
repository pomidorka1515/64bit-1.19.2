package net.minecraft.world.level;

import net.minecraft.core.BlockPos;

import java.util.function.Supplier;

import javax.annotation.Nullable;

public interface WorldGenLevel extends ServerLevelAccessor {
    long getSeed();

    default boolean ensureCanWrite(BlockPos pPos) {
        return true;
    }

    default void setCurrentlyGenerating(@Nullable Supplier<String> pCurrentlyGenerating) {}
}
