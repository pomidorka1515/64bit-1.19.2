package net.minecraft.world.level.chunk;

import com.google.common.collect.Lists;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2ObjectArrayMap;
import it.unimi.dsi.fastutil.shorts.ShortList;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Int1088;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.BelowZeroRetrogen;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.blending.BlendingData;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.ProtoChunkTicks;
import net.minecraft.world.ticks.TickContainerAccess;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import javax.annotation.Nullable;

public class ProtoChunk extends ChunkAccess {
    // Cache values() once: both EnumSet iteration and values() allocate in this hot path.
    private static final Heightmap.Types[] HEIGHTMAP_TYPES = Heightmap.Types.values();
    @Nullable private volatile LevelLightEngine lightEngine;
    private volatile ChunkStatus status = ChunkStatus.EMPTY;
    private final List<CompoundTag> entities = Lists.newArrayList();
    // The low 12 bits hold the local block offset; the rest identify its section.
    // Keep insertion order without storing a full world position for every lava block.
    private final IntArrayList lights = new IntArrayList();
    private final Map<GenerationStep.Carving, CarvingMask> carvingMasks = new Object2ObjectArrayMap<>();
    @Nullable private BelowZeroRetrogen belowZeroRetrogen;
    private final ProtoChunkTicks<Block> blockTicks;
    private final ProtoChunkTicks<Fluid> fluidTicks;

    public ProtoChunk(ChunkPos pChunkPos, UpgradeData pUpgradeData, LevelHeightAccessor pLevelHeightAccessor, Registry<Biome> pBiomeRegistry, @Nullable BlendingData pBlendingData) {
        this(pChunkPos, pUpgradeData, (LevelChunkSection[]) null, new ProtoChunkTicks<>(), new ProtoChunkTicks<>(), pLevelHeightAccessor, pBiomeRegistry, pBlendingData);
    }

    public ProtoChunk(
            ChunkPos pChunkPos,
            UpgradeData pUpgradeData,
            @Nullable LevelChunkSection[] pSections,
            ProtoChunkTicks<Block> pBlockTicks,
            ProtoChunkTicks<Fluid> pLiquidTicks,
            LevelHeightAccessor pLevelHeightAccessor,
            Registry<Biome> pBiomeRegistry,
            @Nullable BlendingData pBlendingData) {
        super(pChunkPos, pUpgradeData, pLevelHeightAccessor, pBiomeRegistry, 0L, pSections, pBlendingData);
        this.blockTicks = pBlockTicks;
        this.fluidTicks = pLiquidTicks;
    }

    public TickContainerAccess<Block> getBlockTicks() {
        return this.blockTicks;
    }

    public TickContainerAccess<Fluid> getFluidTicks() {
        return this.fluidTicks;
    }

    public ChunkAccess.TicksToSave getTicksForSerialization() {
        return new ChunkAccess.TicksToSave(this.blockTicks, this.fluidTicks);
    }

    public BlockState getBlockState(BlockPos pPos) {
        int i = pPos.getY();
        if (this.isOutsideBuildHeight(i)) {
            return Blocks.VOID_AIR.defaultBlockState();
        } else {
            LevelChunkSection levelchunksection = this.getSection(this.getSectionIndex(i));
            return levelchunksection.hasOnlyAir() ? Blocks.AIR.defaultBlockState() : levelchunksection.getBlockState(SectionPos.sectionRelative(pPos.xLow()), i & 15, SectionPos.sectionRelative(pPos.zLow()));
        }
    }

    public FluidState getFluidState(BlockPos pPos) {
        int i = pPos.getY();
        if (this.isOutsideBuildHeight(i)) {
            return Fluids.EMPTY.defaultFluidState();
        } else {
            LevelChunkSection levelchunksection = this.getSection(this.getSectionIndex(i));
            return levelchunksection.hasOnlyAir() ? Fluids.EMPTY.defaultFluidState() : levelchunksection.getFluidState(SectionPos.sectionRelative(pPos.xLow()), i & 15, SectionPos.sectionRelative(pPos.zLow()));
        }
    }

    public Stream<BlockPos> getLights() {
        if (this.lights.isEmpty()) return Stream.empty();
        Int1088[] xs = new Int1088[16], zs = new Int1088[16];
        for (int i = 0; i < 16; ++i) {
            xs[i] = this.chunkPos.getBlockX(i);
            zs[i] = this.chunkPos.getBlockZ(i);
        }
        return this.lights.intStream().mapToObj(light -> new BlockPos(xs[light & 15],
                SectionPos.sectionToBlockCoord(this.getSectionYFromSectionIndex(light >> 12), light >>> 4 & 15), zs[light >>> 8 & 15]));
    }

    public ShortList[] getPackedLights() {
        ShortList[] ashortlist = new ShortList[this.getSectionsCount()];

        for (int i = 0; i < this.lights.size(); ++i) {
            int light = this.lights.getInt(i);
            ChunkAccess.getOrCreateOffsetList(ashortlist, light >> 12).add((short) (light & 4095));
        }

        return ashortlist;
    }

    public void addLight(short packedPosition, int sectionIndex) {
        this.lights.add(sectionIndex << 12 | packedPosition & 4095);
    }

    public void addLight(BlockPos pLightPos) {
        this.addLight(packOffsetCoordinates(pLightPos), this.getSectionIndex(pLightPos.getY()));
    }

    @Nullable
    public BlockState setBlockState(BlockPos pPos, BlockState pState, boolean pIsMoving) {
        long i = pPos.xLow();
        int j = pPos.getY();
        long k = pPos.zLow();
        if (j >= this.getMinBuildHeight() && j < this.getMaxBuildHeight()) {
            int l = this.getSectionIndex(j);
            if (this.sections[l].hasOnlyAir() && pState.is(Blocks.AIR)) {
                return pState;
            } else {
                if (pState.getLightEmission() > 0) {
                    this.addLight(packOffsetCoordinates((int) i, j, (int) k), l);
                }

                LevelChunkSection levelchunksection = this.getSection(l);
                BlockState blockstate = levelchunksection.setBlockState((int) i & 15, j & 15, (int) k & 15, pState);
                if (this.status.isOrAfter(ChunkStatus.FEATURES)
                        && pState != blockstate
                        && (pState.getLightBlock(this, pPos) != blockstate.getLightBlock(this, pPos)
                                || pState.getLightEmission() != blockstate.getLightEmission()
                                || pState.useShapeForLightOcclusion()
                                || blockstate.useShapeForLightOcclusion())) {
                    this.lightEngine.checkBlock(pPos);
                }

                EnumSet<Heightmap.Types> enumset = this.getStatus().heightmapsAfter();
                EnumSet<Heightmap.Types> enumset1 = null;

                for (Heightmap.Types heightmap$types : HEIGHTMAP_TYPES) {
                    if (!enumset.contains(heightmap$types)) {
                        continue;
                    }
                    Heightmap heightmap = this.heightmaps.get(heightmap$types);
                    if (heightmap == null) {
                        if (enumset1 == null) {
                            enumset1 = EnumSet.noneOf(Heightmap.Types.class);
                        }

                        enumset1.add(heightmap$types);
                    }
                }

                if (enumset1 != null) {
                    Heightmap.primeHeightmaps(this, enumset1);
                }

                for (Heightmap.Types heightmap$types1 : HEIGHTMAP_TYPES) {
                    if (enumset.contains(heightmap$types1)) {
                        this.heightmaps.get(heightmap$types1).update((int) i & 15, j, (int) k & 15, pState);
                    }
                }

                return blockstate;
            }
        } else {
            return Blocks.VOID_AIR.defaultBlockState();
        }
    }

    public void setBlockEntity(BlockEntity pBlockEntity) {
        this.blockEntities.put(pBlockEntity.getBlockPos(), pBlockEntity);
    }

    @Nullable
    public BlockEntity getBlockEntity(BlockPos pPos) {
        return this.blockEntities.get(pPos);
    }

    public Map<BlockPos, BlockEntity> getBlockEntities() {
        return this.blockEntities;
    }

    public void addEntity(CompoundTag pTag) {
        this.entities.add(pTag);
    }

    public void addEntity(Entity pEntity) {
        if (!pEntity.isPassenger()) {
            CompoundTag compoundtag = new CompoundTag();
            pEntity.save(compoundtag);
            this.addEntity(compoundtag);
        }
    }

    public void setStartForStructure(Structure pStructure, StructureStart pStructureStart) {
        BelowZeroRetrogen belowzeroretrogen = this.getBelowZeroRetrogen();
        if (belowzeroretrogen != null && pStructureStart.isValid()) {
            BoundingBox boundingbox = pStructureStart.getBoundingBox();
            LevelHeightAccessor levelheightaccessor = this.getHeightAccessorForGeneration();
            if (boundingbox.minY() < levelheightaccessor.getMinBuildHeight() || boundingbox.maxY() >= levelheightaccessor.getMaxBuildHeight()) {
                return;
            }
        }

        super.setStartForStructure(pStructure, pStructureStart);
    }

    public List<CompoundTag> getEntities() {
        return this.entities;
    }

    public ChunkStatus getStatus() {
        return this.status;
    }

    public void setStatus(ChunkStatus pStatus) {
        this.status = pStatus;
        if (this.belowZeroRetrogen != null && pStatus.isOrAfter(this.belowZeroRetrogen.targetStatus())) {
            this.setBelowZeroRetrogen((BelowZeroRetrogen) null);
        }

        this.setUnsaved(true);
    }

    public Holder<Biome> getNoiseBiome(Int1088 pX, int pY, Int1088 pZ) {
        if (!this.getStatus().isOrAfter(ChunkStatus.BIOMES) && (this.belowZeroRetrogen == null || !this.belowZeroRetrogen.targetStatus().isOrAfter(ChunkStatus.BIOMES))) {
            throw new IllegalStateException("Asking for biomes before we have biomes");
        } else {
            return super.getNoiseBiome(pX, pY, pZ);
        }
    }

    @Override
    public Holder<Biome> getNoiseBiome(long pX, int pY, long pZ) {
        if (!this.getStatus().isOrAfter(ChunkStatus.BIOMES) && (this.belowZeroRetrogen == null || !this.belowZeroRetrogen.targetStatus().isOrAfter(ChunkStatus.BIOMES))) {
            throw new IllegalStateException("Asking for biomes before we have biomes");
        }
        return super.getNoiseBiome(pX, pY, pZ);
    }

    public static short packOffsetCoordinates(BlockPos pPos) {
        return packOffsetCoordinates((int) pPos.xLow(), pPos.getY(), (int) pPos.zLow());
    }

    public static short packOffsetCoordinates(int x, int y, int z) {
        return (short) ((x & 15) | (y & 15) << 4 | (z & 15) << 8);
    }

    public static BlockPos unpackOffsetCoordinates(short pPackedPos, int pYOffset, ChunkPos pChunkPos) {
        Int1088 i = pChunkPos.getBlockX(pPackedPos & 15);
        int j = SectionPos.sectionToBlockCoord(pYOffset, pPackedPos >>> 4 & 15);
        Int1088 k = pChunkPos.getBlockZ(pPackedPos >>> 8 & 15);
        return new BlockPos(i, j, k);
    }

    public void markPosForPostprocessing(BlockPos pPos) {
        if (!this.isOutsideBuildHeight(pPos)) {
            ChunkAccess.getOrCreateOffsetList(this.postProcessing, this.getSectionIndex(pPos.getY())).add(packOffsetCoordinates(pPos));
        }
    }

    public void addPackedPostProcess(short pPackedPosition, int pIndex) {
        ChunkAccess.getOrCreateOffsetList(this.postProcessing, pIndex).add(pPackedPosition);
    }

    public Map<BlockPos, CompoundTag> getBlockEntityNbts() {
        return Collections.unmodifiableMap(this.pendingBlockEntities);
    }

    @Nullable
    public CompoundTag getBlockEntityNbtForSaving(BlockPos pPos) {
        BlockEntity blockentity = this.getBlockEntity(pPos);
        return blockentity != null ? blockentity.saveWithFullMetadata() : this.pendingBlockEntities.get(pPos);
    }

    public void removeBlockEntity(BlockPos pPos) {
        this.blockEntities.remove(pPos);
        this.pendingBlockEntities.remove(pPos);
    }

    @Nullable
    public CarvingMask getCarvingMask(GenerationStep.Carving pStep) {
        return this.carvingMasks.get(pStep);
    }

    public CarvingMask getOrCreateCarvingMask(GenerationStep.Carving pStep) {
        return this.carvingMasks.computeIfAbsent(
                pStep,
                p_188193_ -> {
                    return new CarvingMask(this.getHeight(), this.getMinBuildHeight());
                });
    }

    public void setCarvingMask(GenerationStep.Carving pStep, CarvingMask pCarvingMask) {
        this.carvingMasks.put(pStep, pCarvingMask);
    }

    public void setLightEngine(LevelLightEngine pLightEngine) {
        this.lightEngine = pLightEngine;
    }

    public void setBelowZeroRetrogen(@Nullable BelowZeroRetrogen pBelowZeroRetrogen) {
        this.belowZeroRetrogen = pBelowZeroRetrogen;
    }

    @Nullable
    public BelowZeroRetrogen getBelowZeroRetrogen() {
        return this.belowZeroRetrogen;
    }

    private static <T> LevelChunkTicks<T> unpackTicks(ProtoChunkTicks<T> pTicks) {
        return new LevelChunkTicks<>(pTicks.scheduledTicks());
    }

    public LevelChunkTicks<Block> unpackBlockTicks() {
        return unpackTicks(this.blockTicks);
    }

    public LevelChunkTicks<Fluid> unpackFluidTicks() {
        return unpackTicks(this.fluidTicks);
    }

    public LevelHeightAccessor getHeightAccessorForGeneration() {
        return (LevelHeightAccessor) (this.isUpgrading() ? BelowZeroRetrogen.UPGRADE_HEIGHT_ACCESSOR : this);
    }
}
