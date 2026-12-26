package net.minecraft.world.level.chunk;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import net.minecraft.core.Int1088;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.lighting.LevelLightEngine;

public abstract class ChunkSource implements LightChunkGetter, AutoCloseable {
    @Nullable
    public LevelChunk getChunk(long pChunkX, long pChunkZ, boolean pLoad) {
        return (LevelChunk) this.getChunk(pChunkX, pChunkZ, ChunkStatus.FULL, pLoad);
    }

    @Nullable
    public LevelChunk getChunkNow(long pChunkX, long pChunkZ) {
        return this.getChunk(pChunkX, pChunkZ, false);
    }

    @Nullable
    public LevelChunk getChunkNow(Int1088 pChunkX, Int1088 pChunkZ) {
        return (LevelChunk) this.getChunk(pChunkX, pChunkZ, ChunkStatus.FULL, false);
    }

    @Nullable
    public BlockGetter getChunkForLighting(long pChunkX, long pChunkZ) {
        return this.getChunkForLighting(Int1088.fromLong(pChunkX), Int1088.fromLong(pChunkZ));
    }

    @Nullable
    public BlockGetter getChunkForLighting(Int1088 pChunkX, Int1088 pChunkZ) {
        return this.getChunk(pChunkX, pChunkZ, ChunkStatus.EMPTY, false);
    }

    public boolean hasChunk(long pChunkX, long pChunkZ) {
        return this.hasChunk(Int1088.fromLong(pChunkX), Int1088.fromLong(pChunkZ));
    }

    public boolean hasChunk(Int1088 pChunkX, Int1088 pChunkZ) {
        return this.getChunk(pChunkX, pChunkZ, ChunkStatus.FULL, false) != null;
    }

    @Nullable
    public ChunkAccess getChunk(long pChunkX, long pChunkZ, ChunkStatus pRequiredStatus, boolean pLoad) {
        return this.getChunk(Int1088.fromLong(pChunkX), Int1088.fromLong(pChunkZ), pRequiredStatus, pLoad);
    }

    @Nullable
    public abstract ChunkAccess getChunk(Int1088 pChunkX, Int1088 pChunkZ, ChunkStatus pRequiredStatus, boolean pLoad);

    /** Borrowed limb views; the default materializes values at the retaining API boundary. */
    @Nullable
    public ChunkAccess getChunk(long[] x, int xl, long[] z, int zl, ChunkStatus status, boolean load) {
        return this.getChunk(Int1088.fromLimbs(x, 0, xl), Int1088.fromLimbs(z, 0, zl), status, load);
    }

    public abstract void tick(BooleanSupplier pHasTimeLeft, boolean pTickChunks);

    public abstract String gatherStats();

    public abstract int getLoadedChunksCount();

    public void close() throws IOException {
    }

    public abstract LevelLightEngine getLightEngine();

    public void setSpawnSettings(boolean pHostile, boolean pPeaceful) {
    }

    public void updateChunkForced(ChunkPos pPos, boolean pAdd) {
    }
}
