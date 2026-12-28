package net.minecraft.world.entity;

import net.minecraft.sounds.SoundSource;

import javax.annotation.Nullable;

public interface Saddleable {
    boolean isSaddleable();

    void equipSaddle(@Nullable SoundSource pSource);

    boolean isSaddled();
}
