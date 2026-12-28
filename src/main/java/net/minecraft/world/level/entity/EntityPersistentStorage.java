package net.minecraft.world.level.entity;

import net.minecraft.world.level.ChunkPos;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;

public interface EntityPersistentStorage<T> extends AutoCloseable {
    CompletableFuture<ChunkEntities<T>> loadEntities(ChunkPos pPos);

    void storeEntities(ChunkEntities<T> pEntities);

    void flush(boolean pSynchronize);

    default void close() throws IOException {}
}
