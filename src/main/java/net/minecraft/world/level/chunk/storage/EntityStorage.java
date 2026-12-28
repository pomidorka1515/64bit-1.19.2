package net.minecraft.world.level.chunk.storage;

import com.google.common.collect.ImmutableList;
import com.mojang.logging.LogUtils;

import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectSet;

import net.minecraft.SharedConstants;
import net.minecraft.core.Int1088;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.thread.ProcessorMailbox;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.ChunkEntities;
import net.minecraft.world.level.entity.EntityPersistentStorage;

import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public class EntityStorage implements EntityPersistentStorage<Entity> {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String ENTITIES_TAG = "Entities";
    private static final String POSITION_TAG = "Position";
    private final ServerLevel level;
    private final IOWorker worker;
    private final ObjectSet<ChunkPos> emptyChunks = new ObjectOpenHashSet<>();
    private final ProcessorMailbox<Runnable> entityDeserializerQueue;

    public EntityStorage(ServerLevel pLevel, Path pFolder, boolean pSync, Executor pMainThreadExecutor) {
        this.level = pLevel;
        this.entityDeserializerQueue = ProcessorMailbox.create(pMainThreadExecutor, "entity-deserializer");
        this.worker = new IOWorker(pFolder, pSync, "entities");
    }

    public CompletableFuture<ChunkEntities<Entity>> loadEntities(ChunkPos pPos) {
        return this.emptyChunks.contains(pPos)
                ? CompletableFuture.completedFuture(emptyChunk(pPos))
                : this.worker
                        .loadAsync(pPos)
                        .thenApplyAsync(
                                p_223458_ -> {
                                    if (p_223458_.isEmpty()) {
                                        this.emptyChunks.add(pPos);
                                        return emptyChunk(pPos);
                                    } else {
                                        ChunkPos chunkpos = readChunkPos(p_223458_.get());
                                        if (!Objects.equals(pPos, chunkpos)) {
                                            LOGGER.error("Chunk file at {} is in the wrong location. (Expected {}, got {})", pPos, pPos, chunkpos);
                                        }

                                        CompoundTag compoundtag = p_223458_.get();
                                        ListTag listtag = compoundtag.getList("Entities", 10);
                                        List<Entity> list = EntityType.loadEntitiesRecursive(listtag, this.level).collect(ImmutableList.toImmutableList());
                                        return new ChunkEntities<>(pPos, list);
                                    }
                                },
                                this.entityDeserializerQueue::tell);
    }

    private static ChunkPos readChunkPos(CompoundTag pTag) {
        CompoundTag position = pTag.getCompound("Position");
        Int1088 x = NbtUtils.readInt1088(position, "x");
        Int1088 z = NbtUtils.readInt1088(position, "z");
        if (x.compareTo(ChunkPos.MIN_CHUNK_COORDINATE) < 0 || x.compareTo(ChunkPos.MAX_CHUNK_COORDINATE) > 0 || z.compareTo(ChunkPos.MIN_CHUNK_COORDINATE) < 0 || z.compareTo(ChunkPos.MAX_CHUNK_COORDINATE) > 0) {
            throw new IllegalArgumentException("Entity chunk Position is outside the chunk coordinate domain");
        }
        return new ChunkPos(x, z);
    }

    private static void writeChunkPos(CompoundTag pTag, ChunkPos pPos) {
        CompoundTag position = new CompoundTag();
        NbtUtils.writeInt1088(position, "x", pPos.x());
        NbtUtils.writeInt1088(position, "z", pPos.z());
        pTag.put("Position", position);
    }

    private static ChunkEntities<Entity> emptyChunk(ChunkPos pPos) {
        return new ChunkEntities<>(pPos, ImmutableList.of());
    }

    public void storeEntities(ChunkEntities<Entity> pEntities) {
        ChunkPos chunkpos = pEntities.getPos();
        if (pEntities.isEmpty()) {
            if (this.emptyChunks.add(chunkpos)) {
                this.worker.store(chunkpos, (CompoundTag) null);
            }

        } else {
            ListTag listtag = new ListTag();
            pEntities
                    .getEntities()
                    .forEach(p_156567_ -> {
                        CompoundTag compoundtag1 = new CompoundTag();
                        if (p_156567_.save(compoundtag1)) {
                            listtag.add(compoundtag1);
                        }
                    });
            CompoundTag compoundtag = new CompoundTag();
            compoundtag.putInt("DataVersion", SharedConstants.getCurrentVersion().getWorldVersion());
            compoundtag.put("Entities", listtag);
            writeChunkPos(compoundtag, chunkpos);
            this.worker
                    .store(chunkpos, compoundtag)
                    .exceptionally(p_156554_ -> {
                        LOGGER.error("Failed to store chunk {}", chunkpos, p_156554_);
                        return null;
                    });
            this.emptyChunks.remove(chunkpos);
        }
    }

    public void flush(boolean pSynchronize) {
        this.worker.synchronize(pSynchronize).join();
        this.entityDeserializerQueue.runAll();
    }

    public void close() throws IOException {
        this.worker.close();
    }
}
