package net.minecraft.world.level.chunk;

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;

import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

public class BulkSectionAccess implements AutoCloseable {
    private static final int REUSABLE_SECTION_LIMIT = 16;
    private static final ThreadLocal<Object2ObjectOpenHashMap<SectionPos, LevelChunkSection>> SECTION_CACHE = new ThreadLocal<>();
    private final LevelAccessor level;
    private final boolean reuseCache;
    private Object2ObjectOpenHashMap<SectionPos, LevelChunkSection> acquiredSections;
    @Nullable private LevelChunkSection lastSection;
    private SectionPos lastSectionKey;

    public BulkSectionAccess(LevelAccessor pLevel) {
        this(pLevel, new Object2ObjectOpenHashMap<>(), false);
    }

    private BulkSectionAccess(LevelAccessor pLevel, Object2ObjectOpenHashMap<SectionPos, LevelChunkSection> sections, boolean reuseCache) {
        this.level = pLevel;
        this.acquiredSections = sections;
        this.reuseCache = reuseCache;
    }

    /** Opens a scoped access that returns its scratch map on close. */
    public static BulkSectionAccess open(LevelAccessor level) {
        Object2ObjectOpenHashMap<SectionPos, LevelChunkSection> sections = SECTION_CACHE.get();
        if (sections == null) {
            sections = new Object2ObjectOpenHashMap<>(REUSABLE_SECTION_LIMIT);
        } else {
            // Detach it while in use so nested accesses cannot share acquired sections.
            SECTION_CACHE.set(null);
        }
        return new BulkSectionAccess(level, sections, true);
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
        if (this.acquiredSections == null) return;
        for (LevelChunkSection levelchunksection : this.acquiredSections.values()) {
            levelchunksection.release();
        }
        if (this.reuseCache) {
            if (this.acquiredSections.size() <= REUSABLE_SECTION_LIMIT) {
                this.acquiredSections.clear();
                SECTION_CACHE.set(this.acquiredSections);
            }
            this.acquiredSections = null;
            this.lastSection = null;
            this.lastSectionKey = null;
        }
    }
}
