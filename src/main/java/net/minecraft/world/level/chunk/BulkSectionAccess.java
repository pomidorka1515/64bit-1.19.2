package net.minecraft.world.level.chunk;

import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;

import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

public class BulkSectionAccess implements AutoCloseable {
    private final LevelAccessor level;
    private final Object2ObjectMap<SectionPos, LevelChunkSection> acquiredSections = new Object2ObjectOpenHashMap<>();
    @Nullable private LevelChunkSection lastSection;
    private SectionPos lastSectionKey;

    public BulkSectionAccess(LevelAccessor pLevel) {
        this.level = pLevel;
    }

    @Nullable
    public LevelChunkSection getSection(BlockPos pPos) {
        int i = this.level.getSectionIndex(pPos.getY());
        if (i >= 0 && i < this.level.getSectionsCount()) {
            SectionPos j = SectionPos.of(pPos);
            if (this.lastSection == null || Util.safeCompare(j, lastSectionKey)) {
                this.lastSection =
                        this.acquiredSections.computeIfAbsent(
                                j,
                                p_156109_ -> {
                                    ChunkAccess chunkaccess = this.level.getChunk(SectionPos.blockToSectionCoord(pPos.getX()), SectionPos.blockToSectionCoord(pPos.getZ()));
                                    LevelChunkSection levelchunksection = chunkaccess.getSection(i);
                                    levelchunksection.acquire();
                                    return levelchunksection;
                                });
                this.lastSectionKey = j;
            }

            return this.lastSection;
        } else {
            return null;
        }
    }

    public BlockState getBlockState(BlockPos pPos) {
        LevelChunkSection levelchunksection = this.getSection(pPos);
        if (levelchunksection == null) {
            return Blocks.AIR.defaultBlockState();
        } else {
            int i = SectionPos.sectionRelative(pPos.getX());
            int j = SectionPos.sectionRelative(pPos.getY());
            int k = SectionPos.sectionRelative(pPos.getZ());
            return levelchunksection.getBlockState(i, j, k);
        }
    }

    public void close() {
        for (LevelChunkSection levelchunksection : this.acquiredSections.values()) {
            levelchunksection.release();
        }
    }
}
