package net.minecraft.world.level.entity;

import net.minecraft.world.level.ChunkPos;

import java.util.List;
import java.util.stream.Stream;

public class ChunkEntities<T> {
    private final ChunkPos pos;
    private final List<T> entities;

    public ChunkEntities(ChunkPos pPos, List<T> pEntities) {
        this.pos = pPos;
        this.entities = pEntities;
    }

    public ChunkPos getPos() {
        return this.pos;
    }

    public Stream<T> getEntities() {
        return this.entities.stream();
    }

    public boolean isEmpty() {
        return this.entities.isEmpty();
    }
}
