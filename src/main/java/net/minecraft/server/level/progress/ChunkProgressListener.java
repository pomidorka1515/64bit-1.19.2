package net.minecraft.server.level.progress;

import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;

import javax.annotation.Nullable;

public interface ChunkProgressListener {
    void updateSpawnPos(ChunkPos pCenter);

    void onStatusChange(ChunkPos pChunkPosition, @Nullable ChunkStatus pNewStatus);

    void start();

    void stop();
}
