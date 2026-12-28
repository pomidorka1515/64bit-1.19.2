package net.minecraft.world.level.chunk.storage;

import net.minecraft.nbt.StreamTagVisitor;
import net.minecraft.world.level.ChunkPos;

import java.util.concurrent.CompletableFuture;

public interface ChunkScanAccess {
    CompletableFuture<Void> scanChunk(ChunkPos pChunkPos, StreamTagVisitor pVisitor);
}
