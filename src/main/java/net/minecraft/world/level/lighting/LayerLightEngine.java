package net.minecraft.world.level.lighting;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import org.apache.commons.lang3.mutable.MutableInt;

import javax.annotation.Nullable;

public abstract class LayerLightEngine<M extends DataLayerStorageMap<M>, S extends LayerLightSectionStorage<M>> extends DynamicGraphMinFixedPoint<BlockPos> implements LayerLightEventListener {
    private static final Direction[] DIRECTIONS = Direction.values();
    protected final LightChunkGetter chunkSource;
    protected final S storage;
    private boolean runningLightUpdates;
    private final Int1088[] chunkX = new Int1088[4];
    private final Int1088[] chunkZ = new Int1088[4];
    private final BlockGetter[] chunks = new BlockGetter[4];
    private boolean cacheChunks;
    private final BlockPos.MutableBlockPos checkBlockNeighbor = new BlockPos.MutableBlockPos();
    // Neighbor propagation repeatedly reads the same source and target. Keep
    // caller-owned snapshots, not immutable keys allocated per light edge.
    // Valid only during synchronous updates: never retain states across calls.
    private final BlockPos.MutableBlockPos statePos0 = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos statePos1 = new BlockPos.MutableBlockPos();
    private BlockState state0;
    private BlockState state1;

    /** Positive results only, scoped to one synchronous update invocation. */
    @Nullable
    protected final BlockGetter getChunk(BlockPos pos) {
        long xFirst = (pos.xLimb(0) >>> 4) | (pos.xLimb(1) << 60);
        long zFirst = (pos.zLimb(0) >>> 4) | (pos.zLimb(1) << 60);
        int slot = (int) (xFirst + 3 * zFirst) & 3;
        if (this.cacheChunks && this.chunks[slot] != null && matchesChunk(this.chunkX[slot], pos, true) && matchesChunk(this.chunkZ[slot], pos, false)) {
            return this.chunks[slot];
        }
        Int1088 x = pos.getX().shiftRight(4);
        Int1088 z = pos.getZ().shiftRight(4);
        BlockGetter chunk = this.chunkSource.getChunkForLighting(x, z);
        if (this.cacheChunks && chunk != null) {
            this.chunkX[slot] = x;
            this.chunkZ[slot] = z;
            this.chunks[slot] = chunk;
        }
        return chunk;
    }

    private static boolean matchesChunk(Int1088 chunk, BlockPos block, boolean x) {
        return SectionPos.matchesBlockCoordinate(chunk, block, x);
    }

    protected LayerLightEngine(LightChunkGetter chunkSource, LightLayer layer, S storage) {
        super(16, 256, 8192);
        this.chunkSource = chunkSource;
        this.storage = storage;
    }

    public static int getLightBlockInto(LevelReader level, BlockState state, BlockPos pos, BlockState neighborState, BlockPos neighborPos, Direction direction, int lightBlock) {
        boolean stateOccludes = state.canOcclude() && state.useShapeForLightOcclusion();
        boolean neighborOccludes = neighborState.canOcclude() && neighborState.useShapeForLightOcclusion();
        if (!stateOccludes && !neighborOccludes) {
            return lightBlock;
        }

        VoxelShape shape = stateOccludes ? state.getOcclusionShape(level, pos) : Shapes.empty();
        VoxelShape neighborShape = neighborOccludes ? neighborState.getOcclusionShape(level, neighborPos) : Shapes.empty();
        return Shapes.mergedFaceOccludes(shape, neighborShape, direction) ? 16 : lightBlock;
    }

    protected BlockState getStateAndOpacity(BlockPos blockPos, @Nullable MutableInt opacity) {
        BlockState state = null;
        if (this.cacheChunks) {
            if (this.state0 != null && this.statePos0.equals(blockPos)) state = this.state0;
            else if (this.state1 != null && this.statePos1.equals(blockPos)) state = this.state1;
        }
        if (state == null) {
            BlockGetter level = this.getChunk(blockPos);
            if (level == null) {
                if (opacity != null) {
                    opacity.setValue(16);
                }

                return Blocks.BEDROCK.defaultBlockState();
            }
            state = level.getBlockState(blockPos);
            if (this.cacheChunks) {
                this.statePos1.set(this.statePos0);
                this.state1 = this.state0;
                this.statePos0.set(blockPos);
                this.state0 = state;
            }
        }

        boolean useShape = state.canOcclude() && state.useShapeForLightOcclusion();
        if (opacity != null) {
            opacity.setValue(state.getLightBlock(this.chunkSource.getLevel(), blockPos));
        }

        return useShape ? state : Blocks.AIR.defaultBlockState();
    }

    protected final SectionPos sectionForBlock(BlockPos pos) {
        return this.storage.updatingSectionData.sectionForBlock(pos);
    }

    protected VoxelShape getShape(BlockState state, BlockPos blockPos, Direction direction) {
        return state.canOcclude() ? state.getFaceOcclusionShape(this.chunkSource.getLevel(), blockPos, direction) : Shapes.empty();
    }

    protected int getLevel(DataLayer dataLayer, BlockPos blockPos) {
        return 15 - dataLayer.get(SectionPos.sectionRelative(blockPos.xLimb(0)), SectionPos.sectionRelative(blockPos.getY()), SectionPos.sectionRelative(blockPos.zLimb(0)));
    }

    protected int getLevel(BlockPos blockPos) {
        return blockPos == null ? 0 : 15 - this.storage.getStoredLevel(blockPos);
    }

    @Override
    protected BlockPos queuedKey(BlockPos pos) {
        return pos == null ? null : pos.immutable();
    }

    @Override
    protected BlockPos queuedKey(BlockPos pos, BlockPos reusable) {
        if (pos == null) return null;
        BlockPos.MutableBlockPos key = reusable == null ? new BlockPos.MutableBlockPos() : (BlockPos.MutableBlockPos) reusable;
        return key.set(pos);
    }

    @Override
    protected boolean reuseQueuedKeys() {
        return true;
    }

    @Override
    protected BlockPos createQueuedKey() {
        return new BlockPos.MutableBlockPos();
    }

    protected void setLevel(BlockPos blockPos, int level) {
        this.storage.setStoredLevel(blockPos, Math.min(15, 15 - level));
    }

    protected void checkNode(BlockPos blockPos) {
        this.storage.runAllUpdates();
        if (this.storage.storingLightForSection(this.sectionForBlock(blockPos))) {
            super.checkNode(blockPos);
        }
    }

    public void checkBlock(BlockPos blockPos) {
        BlockPos immutablePos = blockPos.immutable();
        this.checkNode(immutablePos);

        for (Direction direction : DIRECTIONS) {
            this.checkNode(this.checkBlockNeighbor.setWithOffset(immutablePos, direction));
        }
    }

    public void onBlockEmissionIncrease(BlockPos blockPos, int emission) {}

    public boolean hasLightWork() {
        return this.hasWork() || this.storage.hasWork() || this.storage.hasInconsistencies();
    }

    public int runUpdates(int maxSteps, boolean updateSkyLight, boolean skipEdgeChecks) {
        this.cacheChunks = true;
        try {
            return this.runLightUpdates(maxSteps, updateSkyLight, skipEdgeChecks);
        } finally {
            this.cacheChunks = false;
            this.state0 = null;
            this.state1 = null;
            java.util.Arrays.fill(this.chunks, null);
            java.util.Arrays.fill(this.chunkX, null);
            java.util.Arrays.fill(this.chunkZ, null);
        }
    }

    private int runLightUpdates(int maxSteps, boolean updateSkyLight, boolean skipEdgeChecks) {
        if (!this.runningLightUpdates) {
            if (this.storage.hasWork()) {
                maxSteps = this.storage.runUpdates(maxSteps);
                if (maxSteps == 0) {
                    return maxSteps;
                }
            }

            this.storage.markNewInconsistencies(this, updateSkyLight, skipEdgeChecks);
        }

        this.runningLightUpdates = true;
        if (this.hasWork()) {
            maxSteps = this.runUpdates(maxSteps);
            if (maxSteps == 0) {
                return maxSteps;
            }
        }

        this.runningLightUpdates = false;
        this.storage.swapSectionMap();
        return maxSteps;
    }

    public void updateSectionStatus(SectionPos sectionPos, boolean isEmpty) {
        this.storage.updateSectionStatus(sectionPos, isEmpty);
    }

    public void enableLightSources(ChunkPos chunkPos, boolean enabled) {
        this.storage.enableLightSources(SectionPos.of(chunkPos, 0), enabled);
    }

    public void queueSectionData(SectionPos sectionPos, @Nullable DataLayer dataLayer, boolean trustEdges) {
        this.storage.queueSectionData(sectionPos, dataLayer, trustEdges);
    }

    public void retainData(ChunkPos chunkPos, boolean retain) {
        this.storage.retainData(SectionPos.of(chunkPos, 0), retain);
    }

    @Nullable
    public DataLayer getDataLayerData(SectionPos sectionPos) {
        return this.storage.getDataLayerData(sectionPos);
    }

    public int getLightValue(BlockPos blockPos) {
        return this.storage.getLightValue(blockPos);
    }

    public String getDebugData(BlockPos blockPos) {
        return Integer.toString(this.storage.getLightValue(blockPos));
    }

    public String getDebugData(SectionPos sectionPos) {
        return Integer.toString(this.storage.getLevel(sectionPos));
    }

    protected void checkNeighborsAfterUpdate(BlockPos blockPos, int level, boolean decreasing) {}

    protected boolean isSource(BlockPos blockPos) {
        return blockPos == null;
    }
}
