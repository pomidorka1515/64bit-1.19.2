package net.minecraft.world.ticks;

import net.minecraft.nbt.Tag;

import java.util.function.Function;

public interface SerializableTickContainer<T> {
    Tag save(long p_193426_, Function<T, String> p_193427_);
}
