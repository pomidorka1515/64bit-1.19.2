package net.minecraft.client.renderer.chunk;

import com.google.common.collect.Lists;
import com.google.common.collect.Queues;
import com.google.common.collect.Sets;
import com.google.common.primitives.Doubles;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.objects.Reference2ObjectArrayMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nullable;
import net.minecraft.CrashReport;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.CameraRelativePosition;
import net.minecraft.client.renderer.ChunkBufferBuilderPack;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.culling.OcclusionMesh;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Int1088;
import net.minecraft.util.RandomSource;
import net.minecraft.util.thread.ProcessorMailbox;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.SectorAABB;
import net.minecraft.world.phys.SectorVec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;

@OnlyIn(Dist.CLIENT)
public class ChunkRenderDispatcher {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_WORKERS_32_BIT = 4;
    private static final VertexFormat VERTEX_FORMAT = DefaultVertexFormat.BLOCK;
    private static final int MAX_HIGH_PRIORITY_QUOTA = 2;
    private final PriorityBlockingQueue<ChunkRenderDispatcher.RenderChunk.ChunkCompileTask> toBatchHighPriority = Queues.newPriorityBlockingQueue();
    private final Queue<ChunkRenderDispatcher.RenderChunk.ChunkCompileTask> toBatchLowPriority = Queues.newLinkedBlockingDeque();
    private int highPriorityQuota = 2;
    private final Queue<ChunkBufferBuilderPack> freeBuffers;
    private final Queue<Runnable> toUpload = Queues.newConcurrentLinkedQueue();
    private volatile int toBatchCount;
    private volatile int freeBufferCount;
    private volatile boolean disposed;
    final ChunkBufferBuilderPack fixedBuffers;
    private final ProcessorMailbox<Runnable> mailbox;
    private final Executor executor;
    ClientLevel level;
    final LevelRenderer renderer;
    private volatile SectorVec3 exactCamera = SectorVec3.fromApproximate(0.0D, 0.0D, 0.0D);
    private volatile CameraRelativePosition cameraRelativePosition = CameraRelativePosition.of(this.exactCamera);

    public ChunkRenderDispatcher(ClientLevel pLevel, LevelRenderer pRenderer, Executor pExecutor, boolean pIs64Bit, ChunkBufferBuilderPack pFixedBuffers) {
        this.level = pLevel;
        this.renderer = pRenderer;
        int i = Math.max(1, (int) ((double) Runtime.getRuntime().maxMemory() * 0.3D) / (RenderType.chunkBufferLayers().stream().mapToInt(RenderType::bufferSize).sum() * 4) - 1);
        int j = Runtime.getRuntime().availableProcessors();
        int k = pIs64Bit ? j : Math.min(j, 4);
        int l = Math.max(1, Math.min(k, i));
        this.fixedBuffers = pFixedBuffers;
        List<ChunkBufferBuilderPack> list = Lists.newArrayListWithExpectedSize(l);

        try {
            for (int i1 = 0; i1 < l; ++i1) {
                list.add(new ChunkBufferBuilderPack());
            }
        } catch (OutOfMemoryError outofmemoryerror) {
            LOGGER.warn("Allocated only {}/{} buffers", list.size(), l);
            int j1 = Math.min(list.size() * 2 / 3, list.size() - 1);

            for (int k1 = 0; k1 < j1; ++k1) {
                list.remove(list.size() - 1);
            }

            System.gc();
        }

        this.freeBuffers = Queues.newArrayDeque(list);
        this.freeBufferCount = this.freeBuffers.size();
        this.executor = pExecutor;
        this.mailbox = ProcessorMailbox.create(pExecutor, "Chunk Renderer");
        this.mailbox.tell(this::runTask);
    }

    public void setLevel(ClientLevel pLevel) {
        this.level = pLevel;
    }

    private void runTask() {
        if (!this.disposed && !this.freeBuffers.isEmpty()) {
            ChunkRenderDispatcher.RenderChunk.ChunkCompileTask chunkrenderdispatcher$renderchunk$chunkcompiletask = this.pollTask();
            this.toBatchCount = this.toBatchHighPriority.size() + this.toBatchLowPriority.size();
            if (chunkrenderdispatcher$renderchunk$chunkcompiletask != null) {
                ChunkBufferBuilderPack chunkbufferbuilderpack = this.freeBuffers.poll();
                this.freeBufferCount = this.freeBuffers.size();
                CompletableFuture.supplyAsync(
                                Util.wrapThreadWithTaskName(
                                        chunkrenderdispatcher$renderchunk$chunkcompiletask.name(),
                                        () -> {
                                            return chunkrenderdispatcher$renderchunk$chunkcompiletask.doTask(chunkbufferbuilderpack);
                                        }),
                                this.executor)
                        .thenCompose(p_194416_ -> {
                            return p_194416_;
                        })
                        .whenComplete((p_234458_, p_234459_) -> {
                            if (p_234459_ != null) {
                                Minecraft.getInstance().delayCrash(CrashReport.forThrowable(p_234459_, "Batching chunks"));
                            } else if (!this.disposed) {
                                this.mailbox.tell(() -> {
                                    if (this.disposed) return;
                                    if (p_234458_ == ChunkRenderDispatcher.ChunkTaskResult.SUCCESSFUL) {
                                        chunkbufferbuilderpack.clearAll();
                                    } else {
                                        chunkbufferbuilderpack.discardAll();
                                    }

                                    this.freeBuffers.add(chunkbufferbuilderpack);
                                    this.freeBufferCount = this.freeBuffers.size();
                                    this.runTask();
                                });
                            }
                        });
            }
        }
    }

    @Nullable
    private ChunkRenderDispatcher.RenderChunk.ChunkCompileTask pollTask() {
        ChunkRenderDispatcher.RenderChunk.ChunkCompileTask task;
        do {
            task = this.pollTaskWithPriority();
        } while (task != null && task.isCancelled.get());
        // Cancelled rebuilds are common after movement/light updates. Drain
        // them here instead of scheduling a worker/future/buffer cycle each.
        return task;
    }

    @Nullable
    private ChunkRenderDispatcher.RenderChunk.ChunkCompileTask pollTaskWithPriority() {
        if (this.highPriorityQuota <= 0) {
            ChunkRenderDispatcher.RenderChunk.ChunkCompileTask chunkrenderdispatcher$renderchunk$chunkcompiletask = this.toBatchLowPriority.poll();
            if (chunkrenderdispatcher$renderchunk$chunkcompiletask != null) {
                this.highPriorityQuota = 2;
                return chunkrenderdispatcher$renderchunk$chunkcompiletask;
            }
        }

        ChunkRenderDispatcher.RenderChunk.ChunkCompileTask chunkrenderdispatcher$renderchunk$chunkcompiletask1 = this.toBatchHighPriority.poll();
        if (chunkrenderdispatcher$renderchunk$chunkcompiletask1 != null) {
            --this.highPriorityQuota;
            return chunkrenderdispatcher$renderchunk$chunkcompiletask1;
        } else {
            this.highPriorityQuota = 2;
            return this.toBatchLowPriority.poll();
        }
    }

    public String getStats() {
        return String.format(Locale.ROOT, "pC: %03d, pU: %02d, aB: %02d", this.toBatchCount, this.toUpload.size(), this.freeBufferCount);
    }

    public int getToBatchCount() {
        return this.toBatchCount;
    }

    public int getToUpload() {
        return this.toUpload.size();
    }

    public int getFreeBufferCount() {
        return this.freeBufferCount;
    }

    public void setCamera(SectorVec3 exactCamera) {
        if (exactCamera.equals(this.exactCamera)) return;
        this.setCamera(exactCamera, CameraRelativePosition.of(exactCamera));
    }

    public void setCamera(SectorVec3 exactCamera, CameraRelativePosition relative) {
        this.exactCamera = exactCamera;
        this.cameraRelativePosition = relative;
    }

    public SectorVec3 getCameraPosition() {
        return this.exactCamera;
    }

    public CameraRelativePosition getCameraRelativePosition() {
        return this.cameraRelativePosition;
    }

    public void uploadAllPendingUploads() {
        Runnable runnable;
        while ((runnable = this.toUpload.poll()) != null) {
            runnable.run();
        }
    }

    public void rebuildChunkSync(ChunkRenderDispatcher.RenderChunk pChunk, RenderRegionCache pRegionCache) {
        pChunk.compileSync(pRegionCache);
    }

    public void blockUntilClear() {
        this.clearBatchQueue();
    }

    public void schedule(ChunkRenderDispatcher.RenderChunk.ChunkCompileTask pTask) {
        if (this.disposed) {
            pTask.cancel();
            return;
        }
        this.mailbox.tell(() -> {
            if (this.disposed || pTask.isCancelled.get()) return;
            if (pTask.isHighPriority) {
                this.toBatchHighPriority.offer(pTask);
            } else {
                this.toBatchLowPriority.offer(pTask);
            }

            this.toBatchCount = this.toBatchHighPriority.size() + this.toBatchLowPriority.size();
            this.runTask();
        });
    }

    public CompletableFuture<Void> uploadChunkLayer(BufferBuilder.RenderedBuffer pBuilder, VertexBuffer pBuffer) {
        return CompletableFuture.runAsync(
                () -> {
                    if (!this.disposed && !pBuffer.isInvalid()) {
                        pBuffer.bind();
                        try {
                            pBuffer.upload(pBuilder);
                        } finally {
                            VertexBuffer.unbind();
                        }
                    } else {
                        pBuilder.release();
                    }
                },
                this::queueUpload);
    }

    private void queueUpload(Runnable upload) {
        if (this.disposed) {
            // Both chunk upload closures check disposed before touching GL and
            // release their retained CPU buffers on this path.
            upload.run();
        } else {
            this.toUpload.add(upload);
            if (this.disposed && this.toUpload.remove(upload)) upload.run();
        }
    }

    private void uploadChunkLayer(BufferBuilder.RenderedBuffer builder, RenderChunk chunk, RenderType renderType) {
        RenderSystem.assertOnRenderThread();
        if (this.renderer.isChunkArenaEnabled()) {
            chunk.uploadArenaLayer(renderType, builder);
        } else {
            VertexBuffer buffer = chunk.getBuffer(renderType);
            if (buffer != null && !buffer.isInvalid()) {
                buffer.bind();
                try {
                    buffer.upload(builder);
                } finally {
                    VertexBuffer.unbind();
                }
            } else {
                builder.release();
            }
        }
    }

    private void clearBatchQueue() {
        while (!this.toBatchHighPriority.isEmpty()) {
            ChunkRenderDispatcher.RenderChunk.ChunkCompileTask chunkrenderdispatcher$renderchunk$chunkcompiletask = this.toBatchHighPriority.poll();
            if (chunkrenderdispatcher$renderchunk$chunkcompiletask != null) {
                chunkrenderdispatcher$renderchunk$chunkcompiletask.cancel();
            }
        }

        while (!this.toBatchLowPriority.isEmpty()) {
            ChunkRenderDispatcher.RenderChunk.ChunkCompileTask chunkrenderdispatcher$renderchunk$chunkcompiletask1 = this.toBatchLowPriority.poll();
            if (chunkrenderdispatcher$renderchunk$chunkcompiletask1 != null) {
                chunkrenderdispatcher$renderchunk$chunkcompiletask1.cancel();
            }
        }

        this.toBatchCount = 0;
    }

    public boolean isQueueEmpty() {
        return this.toBatchCount == 0 && this.toUpload.isEmpty();
    }

    public void dispose() {
        this.disposed = true;
        this.clearBatchQueue();
        this.uploadAllPendingUploads();
        this.mailbox.close();
        this.freeBuffers.clear();
    }

    @OnlyIn(Dist.CLIENT)
    static enum ChunkTaskResult {
        SUCCESSFUL,
        CANCELLED;
    }

    @OnlyIn(Dist.CLIENT)
    public static class CompiledChunk {
        public static final ChunkRenderDispatcher.CompiledChunk UNCOMPILED =
                new ChunkRenderDispatcher.CompiledChunk() {
                    public boolean facesCanSeeEachother(Direction p_112782_, Direction p_112783_) {
                        return false;
                    }
                };
        private final int renderLayerMask;
        final List<BlockEntity> renderableBlockEntities;
        final VisibilitySet visibilitySet;
        private final OcclusionMesh occlusionMesh;
        @Nullable BufferBuilder.SortState transparencyState;

        public CompiledChunk() {
            this(new VisibilitySet(), Lists.newArrayList(), null, 0, OcclusionMesh.EMPTY);
        }

        private CompiledChunk(VisibilitySet pVisibilitySet, List<BlockEntity> pRenderableBlockEntities, @Nullable BufferBuilder.SortState pTransparencyState, int pRenderLayerMask, OcclusionMesh occlusionMesh) {
            this.visibilitySet = pVisibilitySet;
            this.renderableBlockEntities = pRenderableBlockEntities;
            this.transparencyState = pTransparencyState;
            this.renderLayerMask = pRenderLayerMask;
            this.occlusionMesh = occlusionMesh;
        }

        public boolean hasNoRenderableLayers() {
            return this.renderLayerMask == 0;
        }

        public boolean isEmpty(RenderType pRenderType) {
            return !this.hasRenderLayer(layerBit(pRenderType));
        }

        public boolean hasRenderLayer(int pLayerBit) {
            return pLayerBit != 0 && (this.renderLayerMask & pLayerBit) != 0;
        }

        public int getRenderLayerMask() {
            return this.renderLayerMask;
        }

        public static int layerBit(RenderType pRenderType) {
            if (pRenderType == RenderType.solid()) return 1;
            if (pRenderType == RenderType.cutoutMipped()) return 2;
            if (pRenderType == RenderType.cutout()) return 4;
            if (pRenderType == RenderType.translucent()) return 8;
            if (pRenderType == RenderType.tripwire()) return 16;
            return 0;
        }

        public List<BlockEntity> getRenderableBlockEntities() {
            return this.renderableBlockEntities;
        }

        public boolean facesCanSeeEachother(Direction pFace, Direction pOtherFace) {
            return this.visibilitySet.visibilityBetween(pFace, pOtherFace);
        }

        public boolean facesCanSeeAny(int pFaceMask, Direction pOtherFace) {
            return this.visibilitySet.visibleFromAny(pFaceMask, pOtherFace);
        }
    }

    @OnlyIn(Dist.CLIENT)
    public class RenderChunk {
        private static final Direction[] DIRECTIONS = Direction.values();
        public static final int SIZE = 16;
        public final int index;
        public volatile ChunkRenderDispatcher.CompiledChunk compiled = ChunkRenderDispatcher.CompiledChunk.UNCOMPILED;
        final AtomicInteger initialCompilationCancelCount = new AtomicInteger(0);
        private final AtomicInteger geometryRevision = new AtomicInteger();
        private volatile int occlusionRevision = -1;
        @Nullable private ChunkRenderDispatcher.RenderChunk.RebuildTask lastRebuildTask;
        @Nullable private ChunkRenderDispatcher.RenderChunk.ResortTransparencyTask lastResortTransparencyTask;
        private final Set<BlockEntity> globalBlockEntities = Sets.newHashSet();
        private final VertexBuffer[] buffers = new VertexBuffer[RenderType.chunkBufferLayers().size()];
        private final ChunkBufferArena.Slice[] arenaSlices = new ChunkBufferArena.Slice[RenderType.chunkBufferLayers().size()];
        private boolean buffersReleased;
        private volatile BoundsSnapshot boundingBox;
        private volatile boolean dirty = true;
        // Origins change only when the view ring is repositioned. Keep a stable
        // snapshot, rather than copying 1088-bit mutable axes on every read.
        private volatile BlockPos origin = new BlockPos(-1, -1, -1);
        private volatile int terrainSlotRevision;
        private TerrainMeshBounds terrainBounds = TerrainMeshBounds.SECTION;
        private Frustum.SectionBounds frustumBounds;
        private final BlockPos.MutableBlockPos[] relativeOrigins =
                Util.make(
                        new BlockPos.MutableBlockPos[6],
                        p_112831_ -> {
                            for (int i = 0; i < p_112831_.length; ++i) {
                                p_112831_[i] = new BlockPos.MutableBlockPos();
                            }
                        });
        private boolean playerChanged;

        public RenderChunk(int p_202436_, long p_202437_, int p_202438_, long p_202439_) {
            this(p_202436_, Int1088.fromLong(p_202437_), p_202438_, Int1088.fromLong(p_202439_));
        }

        public RenderChunk(int p_202436_, Int1088 p_202437_, int p_202438_, Int1088 p_202439_) {
            this.index = p_202436_;
            if (!ChunkRenderDispatcher.this.renderer.isChunkArenaEnabled()) {
                for (int i = 0; i < this.buffers.length; ++i) {
                    this.buffers[i] = new VertexBuffer();
                }
            }
            this.setOrigin(p_202437_, p_202438_, p_202439_);
        }

        private boolean doesChunkExistAt(BlockPos pPos) {
            return ChunkRenderDispatcher.this.level.hasChunkAt(pPos);
        }

        public boolean hasAllNeighbors() {
            int i = 24;
            if (!(this.getDistToPlayerSqr() > 576.0D)) {
                return true;
            } else {
                return this.doesChunkExistAt(this.relativeOrigins[Direction.WEST.ordinal()])
                        && this.doesChunkExistAt(this.relativeOrigins[Direction.NORTH.ordinal()])
                        && this.doesChunkExistAt(this.relativeOrigins[Direction.EAST.ordinal()])
                        && this.doesChunkExistAt(this.relativeOrigins[Direction.SOUTH.ordinal()]);
            }
        }

        public AABB getBoundingBox() {
            BlockPos pos = this.origin;
            BoundsSnapshot cached = this.boundingBox;
            if (cached != null && cached.origin() == pos) return cached.bounds();
            Int1088 x = pos.getX(), z = pos.getZ();
            int y = pos.getY();
            AABB bounds = AABB.fromSectorBounds(SectorAABB.of(x, 0.0D, y, z, 0.0D, x, 16.0D, (double) y + 16.0D, z, 16.0D));
            this.boundingBox = new BoundsSnapshot(pos, bounds);
            return bounds;
        }

        private record BoundsSnapshot(BlockPos origin, AABB bounds) {}

        public boolean isVisible(Frustum p_234467_) {
            if (this.frustumBounds == null) this.frustumBounds = p_234467_.createSectionBounds(this.origin);
            return p_234467_.isRenderSectionVisible(this.frustumBounds);
        }

        public void writeRelativeOrigin(Frustum frustum, float[] target, int offset) {
            if (this.frustumBounds == null) this.frustumBounds = frustum.createSectionBounds(this.origin);
            frustum.writeRelativeOrigin(this.frustumBounds, target, offset);
        }

        public VertexBuffer getBuffer(RenderType pRenderType) {
            int layerBit = ChunkRenderDispatcher.CompiledChunk.layerBit(pRenderType);
            if (layerBit == 0 || this.buffersReleased) return null;
            int layer = Integer.numberOfTrailingZeros(layerBit);
            if (this.buffers[layer] == null) this.buffers[layer] = new VertexBuffer();
            return this.buffers[layer];
        }

        public ChunkBufferArena.Slice getArenaSlice(RenderType renderType) {
            int layerBit = ChunkRenderDispatcher.CompiledChunk.layerBit(renderType);
            return layerBit == 0 ? null : this.arenaSlices[Integer.numberOfTrailingZeros(layerBit)];
        }

        public ChunkBufferArena.Slice getArenaSlice(int layer) {
            return this.arenaSlices[layer];
        }

        public ChunkBufferArena.Slice uploadArenaLayer(RenderType renderType, BufferBuilder.RenderedBuffer renderedBuffer) {
            RenderSystem.assertOnRenderThread();
            int layerBit = ChunkRenderDispatcher.CompiledChunk.layerBit(renderType);
            if (layerBit == 0 || this.buffersReleased) {
                renderedBuffer.release();
                return null;
            }
            int layer = Integer.numberOfTrailingZeros(layerBit);
            ChunkBufferArena.Slice old = this.arenaSlices[layer];
            ChunkBufferArena.Slice next = ChunkRenderDispatcher.this.renderer.uploadChunkBuffer(renderedBuffer, old);
            this.arenaSlices[layer] = next;
            ChunkRenderDispatcher.this.renderer.queueTerrainSectionUpdate(this);
            return next;
        }

        public void clearArenaLayers(int renderLayerMask) {
            RenderSystem.assertOnRenderThread();
            for (int i = 0; i < this.arenaSlices.length; ++i) {
                if ((renderLayerMask & (1 << i)) == 0 && this.arenaSlices[i] != null) {
                    ChunkRenderDispatcher.this.renderer.releaseChunkBuffer(this.arenaSlices[i]);
                    this.arenaSlices[i] = null;
                }
            }
        }

        public void setOrigin(long pX, int pY, long pZ) {
            this.setOrigin(Int1088.fromLong(pX), pY, Int1088.fromLong(pZ));
        }

        public void setOrigin(Int1088 pX, int pY, Int1088 pZ) {
            this.reset();
            this.origin = new BlockPos(pX, pY, pZ);
            ++this.terrainSlotRevision;
            this.frustumBounds = null;
            this.boundingBox = null;

            for (Direction direction : DIRECTIONS) {
                this.relativeOrigins[direction.ordinal()].setWithOffset(this.origin, direction.getStepX() * 16L, direction.getStepY() * 16, direction.getStepZ() * 16L);
            }
            ChunkRenderDispatcher.this.renderer.queueTerrainSectionUpdate(this);
            ChunkRenderDispatcher.this.renderer.queueDirtyTerrainSection(this);
        }

        protected double getDistToPlayerSqr() {
            CameraRelativePosition camerarelativeposition = ChunkRenderDispatcher.this.getCameraRelativePosition();
            double d0 = camerarelativeposition.relativeX(this.origin.getX()) + 8.0D;
            double d1 = camerarelativeposition.relativeY(this.origin.getY()) + 8.0D;
            double d2 = camerarelativeposition.relativeZ(this.origin.getZ()) + 8.0D;
            return d0 * d0 + d1 * d1 + d2 * d2;
        }

        void beginLayer(BufferBuilder pBuilder) {
            pBuilder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
        }

        public ChunkRenderDispatcher.CompiledChunk getCompiledChunk() {
            return this.compiled;
        }

        public OcclusionMesh getOcclusionMesh() {
            return this.hasCurrentTerrainGeometry() ? this.compiled.occlusionMesh : OcclusionMesh.EMPTY;
        }

        public boolean hasCurrentTerrainGeometry() {
            return this.occlusionRevision == this.geometryRevision.get();
        }

        public int terrainSlotRevision() {
            return this.terrainSlotRevision;
        }

        TerrainMeshBounds terrainBounds() {
            return this.terrainBounds;
        }

        private void reset() {
            RenderSystem.assertOnRenderThread();
            this.geometryRevision.incrementAndGet();
            this.cancelTasks();
            this.compiled = ChunkRenderDispatcher.CompiledChunk.UNCOMPILED;
            this.terrainBounds = TerrainMeshBounds.SECTION;
            this.clearArenaLayers(0);
            this.dirty = true;
        }

        public void releaseBuffers() {
            this.buffersReleased = true;
            this.reset();
            for (VertexBuffer buffer : this.buffers) {
                if (buffer != null) buffer.close();
            }
        }

        public void invalidateTerrain() {
            this.reset();
            ++this.terrainSlotRevision;
            if (!this.globalBlockEntities.isEmpty()) this.updateGlobalBlockEntities(List.of());
            ChunkRenderDispatcher.this.renderer.queueTerrainSectionUpdate(this);
            ChunkRenderDispatcher.this.renderer.queueDirtyTerrainSection(this);
        }

        public BlockPos getOrigin() {
            return this.origin;
        }

        public void setDirty(boolean pReRenderOnMainThread) {
            this.geometryRevision.incrementAndGet();
            boolean flag = this.dirty;
            this.dirty = true;
            this.playerChanged = pReRenderOnMainThread | (flag && this.playerChanged);
            ChunkRenderDispatcher.this.renderer.queueDirtyTerrainSection(this);
            ChunkRenderDispatcher.this.renderer.queueTerrainSectionUpdate(this);
        }

        public void setNotDirty() {
            this.dirty = false;
            this.playerChanged = false;
        }

        public boolean isDirty() {
            return this.dirty;
        }

        public boolean isDirtyFromPlayer() {
            return this.dirty && this.playerChanged;
        }

        public BlockPos getRelativeOrigin(Direction pDirection) {
            return this.relativeOrigins[pDirection.ordinal()];
        }

        public boolean resortTransparency(RenderType pType, ChunkRenderDispatcher pDispatcher) {
            ChunkRenderDispatcher.CompiledChunk chunkrenderdispatcher$compiledchunk = this.getCompiledChunk();
            if (this.lastResortTransparencyTask != null) {
                this.lastResortTransparencyTask.cancel();
            }

            if (chunkrenderdispatcher$compiledchunk.isEmpty(pType)) {
                return false;
            } else {
                this.lastResortTransparencyTask = new ChunkRenderDispatcher.RenderChunk.ResortTransparencyTask(this.getDistToPlayerSqr(), chunkrenderdispatcher$compiledchunk);
                pDispatcher.schedule(this.lastResortTransparencyTask);
                return true;
            }
        }

        protected boolean cancelTasks() {
            boolean flag = false;
            if (this.lastRebuildTask != null) {
                this.lastRebuildTask.cancel();
                this.lastRebuildTask = null;
                flag = true;
            }

            if (this.lastResortTransparencyTask != null) {
                this.lastResortTransparencyTask.cancel();
                this.lastResortTransparencyTask = null;
            }

            return flag;
        }

        public ChunkRenderDispatcher.RenderChunk.ChunkCompileTask createCompileTask(RenderRegionCache p_200438_) {
            boolean flag = this.cancelTasks();
            BlockPos blockpos = this.origin.immutable();
            int i = 1;
            int geometryRevision = this.geometryRevision.get();
            RenderChunkRegion renderchunkregion = p_200438_.createRegion(ChunkRenderDispatcher.this.level, blockpos.offset(-1, -1, -1), blockpos.offset(16, 16, 16), 1);
            boolean flag1 = this.compiled == ChunkRenderDispatcher.CompiledChunk.UNCOMPILED;
            if (flag1 && flag) {
                this.initialCompilationCancelCount.incrementAndGet();
            }

            this.lastRebuildTask = new ChunkRenderDispatcher.RenderChunk.RebuildTask(this.getDistToPlayerSqr(), renderchunkregion, !flag1 || this.initialCompilationCancelCount.get() > 2, geometryRevision);
            return this.lastRebuildTask;
        }

        public void rebuildChunkAsync(ChunkRenderDispatcher p_200435_, RenderRegionCache p_200436_) {
            ChunkRenderDispatcher.RenderChunk.ChunkCompileTask chunkrenderdispatcher$renderchunk$chunkcompiletask = this.createCompileTask(p_200436_);
            this.setNotDirty();
            p_200435_.schedule(chunkrenderdispatcher$renderchunk$chunkcompiletask);
        }

        void updateGlobalBlockEntities(Collection<BlockEntity> pBlockEntities) {
            Set<BlockEntity> set = Sets.newHashSet(pBlockEntities);
            Set<BlockEntity> set1;
            synchronized (this.globalBlockEntities) {
                set1 = Sets.newHashSet(this.globalBlockEntities);
                set.removeAll(this.globalBlockEntities);
                set1.removeAll(pBlockEntities);
                this.globalBlockEntities.clear();
                this.globalBlockEntities.addAll(pBlockEntities);
            }

            ChunkRenderDispatcher.this.renderer.updateGlobalBlockEntities(set1, set);
        }

        public void compileSync(RenderRegionCache p_200440_) {
            ChunkRenderDispatcher.RenderChunk.ChunkCompileTask chunkrenderdispatcher$renderchunk$chunkcompiletask = this.createCompileTask(p_200440_);
            this.setNotDirty();
            chunkrenderdispatcher$renderchunk$chunkcompiletask.doTask(ChunkRenderDispatcher.this.fixedBuffers);
        }

        @OnlyIn(Dist.CLIENT)
        abstract class ChunkCompileTask implements Comparable<ChunkRenderDispatcher.RenderChunk.ChunkCompileTask> {
            protected final double distAtCreation;
            protected final AtomicBoolean isCancelled = new AtomicBoolean(false);
            protected final boolean isHighPriority;

            public ChunkCompileTask(double p_194423_, boolean p_194424_) {
                this.distAtCreation = p_194423_;
                this.isHighPriority = p_194424_;
            }

            public abstract CompletableFuture<ChunkRenderDispatcher.ChunkTaskResult> doTask(ChunkBufferBuilderPack pBuffers);

            public abstract void cancel();

            protected abstract String name();

            public int compareTo(ChunkRenderDispatcher.RenderChunk.ChunkCompileTask pOther) {
                return Doubles.compare(this.distAtCreation, pOther.distAtCreation);
            }
        }

        @OnlyIn(Dist.CLIENT)
        class RebuildTask extends ChunkRenderDispatcher.RenderChunk.ChunkCompileTask {
            @Nullable protected RenderChunkRegion region;
            private final int geometryRevision;

            public RebuildTask(@Nullable double p_194427_, RenderChunkRegion p_194428_, boolean p_194429_, int geometryRevision) {
                super(p_194427_, p_194429_);
                this.region = p_194428_;
                this.geometryRevision = geometryRevision;
            }

            protected String name() {
                return "rend_chk_rebuild";
            }

            public CompletableFuture<ChunkRenderDispatcher.ChunkTaskResult> doTask(ChunkBufferBuilderPack pBuffers) {
                if (this.isCancelled.get()) {
                    return CompletableFuture.completedFuture(ChunkRenderDispatcher.ChunkTaskResult.CANCELLED);
                } else if (!RenderChunk.this.hasAllNeighbors()) {
                    this.region = null;
                    RenderChunk.this.setDirty(false);
                    this.isCancelled.set(true);
                    return CompletableFuture.completedFuture(ChunkRenderDispatcher.ChunkTaskResult.CANCELLED);
                } else if (this.isCancelled.get()) {
                    return CompletableFuture.completedFuture(ChunkRenderDispatcher.ChunkTaskResult.CANCELLED);
                } else {
                    CameraRelativePosition camerarelativeposition = ChunkRenderDispatcher.this.getCameraRelativePosition();
                    ChunkRenderDispatcher.RenderChunk.RebuildTask.CompileResults chunkrenderdispatcher$renderchunk$rebuildtask$compileresults = this.compile(camerarelativeposition, pBuffers);
                    if (this.isCancelled.get()) {
                        chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.renderedLayers.values().forEach(BufferBuilder.RenderedBuffer::release);
                        return CompletableFuture.completedFuture(ChunkRenderDispatcher.ChunkTaskResult.CANCELLED);
                    } else {
                        int renderLayerMask = 0;
                        for (Map.Entry<RenderType, BufferBuilder.RenderedBuffer> entry : chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.renderedLayers.entrySet()) {
                            RenderType renderType = entry.getKey();
                            renderLayerMask |= ChunkRenderDispatcher.CompiledChunk.layerBit(renderType);
                        }
                        ChunkRenderDispatcher.CompiledChunk chunkrenderdispatcher$compiledchunk = new ChunkRenderDispatcher.CompiledChunk(
                                chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.visibilitySet,
                                chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.blockEntities,
                                chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.transparencyState,
                                renderLayerMask,
                                chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.occlusionMesh);
                        final int completedRenderLayerMask = renderLayerMask;
                        return CompletableFuture.supplyAsync(() -> {
                                    Map<RenderType, BufferBuilder.RenderedBuffer> layers = chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.renderedLayers;
                                    try {
                                        if (ChunkRenderDispatcher.this.disposed || this.isCancelled.get() || RenderChunk.this.buffersReleased
                                                || RenderChunk.this.lastRebuildTask != this) {
                                            return ChunkRenderDispatcher.ChunkTaskResult.CANCELLED;
                                        }
                                        // All layer uploads and publication happen in one render-thread turn.
                                        // A draw can never see a new index slice with an old compiled mesh.
                                        var iterator = layers.entrySet().iterator();
                                        while (iterator.hasNext()) {
                                            Map.Entry<RenderType, BufferBuilder.RenderedBuffer> entry = iterator.next();
                                            RenderType type = entry.getKey();
                                            BufferBuilder.RenderedBuffer buffer = entry.getValue();
                                            iterator.remove(); // uploadChunkLayer consumes this buffer, including on failure.
                                            ChunkRenderDispatcher.this.uploadChunkLayer(buffer, RenderChunk.this, type);
                                        }
                                        RenderChunk.this.clearArenaLayers(completedRenderLayerMask);
                                        RenderChunk.this.terrainBounds = chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.bounds;
                                        RenderChunk.this.compiled = chunkrenderdispatcher$compiledchunk;
                                        RenderChunk.this.occlusionRevision = this.geometryRevision;
                                        RenderChunk.this.initialCompilationCancelCount.set(0);
                                        RenderChunk.this.updateGlobalBlockEntities(chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.globalBlockEntities);
                                        ChunkRenderDispatcher.this.renderer.addRecentlyCompiledChunk(RenderChunk.this);
                                        ChunkRenderDispatcher.this.renderer.queueTerrainSectionUpdate(RenderChunk.this);
                                        return ChunkRenderDispatcher.ChunkTaskResult.SUCCESSFUL;
                                    } catch (RuntimeException | Error failure) {
                                        // A partial multi-layer update cannot be drawn with the old mask.
                                        RenderChunk.this.compiled = ChunkRenderDispatcher.CompiledChunk.UNCOMPILED;
                                        RenderChunk.this.clearArenaLayers(0);
                                        ChunkRenderDispatcher.this.renderer.queueTerrainSectionUpdate(RenderChunk.this);
                                        throw failure;
                                    } finally {
                                        layers.values().forEach(BufferBuilder.RenderedBuffer::release);
                                        layers.clear();
                                    }
                                }, ChunkRenderDispatcher.this::queueUpload)
                                .handle((result, failure) -> {
                                    if (failure != null) {
                                        Minecraft.getInstance().delayCrash(CrashReport.forThrowable(failure, "Rendering chunk"));
                                        return ChunkRenderDispatcher.ChunkTaskResult.CANCELLED;
                                    }
                                    return result;
                                });
                    }
                }
            }

            private ChunkRenderDispatcher.RenderChunk.RebuildTask.CompileResults compile(CameraRelativePosition p_234469_, ChunkBufferBuilderPack p_234471_) {
                ChunkRenderDispatcher.RenderChunk.RebuildTask.CompileResults chunkrenderdispatcher$renderchunk$rebuildtask$compileresults = new ChunkRenderDispatcher.RenderChunk.RebuildTask.CompileResults();
                int i = 1;
                BlockPos blockpos = RenderChunk.this.origin.immutable();
                BlockPos blockpos1 = blockpos.offset(15, 15, 15);
                VisGraph visgraph = new VisGraph();
                RenderChunkRegion renderchunkregion = this.region;
                this.region = null;
                if (renderchunkregion != null) {
                    ModelBlockRenderer.enableCaching();
                    int startedLayerMask = 0;
                    RandomSource randomsource = RandomSource.create();
                    BlockRenderDispatcher blockrenderdispatcher = Minecraft.getInstance().getBlockRenderer();

                    int sectionOrdinal = 0;
                    for (BlockPos blockpos2 : BlockPos.betweenClosed(blockpos, blockpos1)) {
                        // betweenClosed walks X, then Y, then Z. VisGraph packs X/Z/Y;
                        // section origins are aligned, so no world-coordinate reads are needed.
                        int ordinal = sectionOrdinal++;
                        int visibilityIndex = (ordinal & 15) | (ordinal & 240) << 4 | (ordinal >>> 8) << 4;
                        BlockState blockstate = renderchunkregion.getBlockState(blockpos2);
                        if (blockstate.isSolidRender(renderchunkregion, blockpos2)) {
                            visgraph.setOpaque(visibilityIndex);
                        }

                        if (blockstate.hasBlockEntity()) {
                            BlockEntity blockentity = renderchunkregion.getBlockEntity(blockpos2);
                            if (blockentity != null) {
                                this.handleBlockEntity(chunkrenderdispatcher$renderchunk$rebuildtask$compileresults, blockentity);
                            }
                        }

                        FluidState fluidstate = blockstate.getFluidState();
                        if (!fluidstate.isEmpty()) {
                            RenderType rendertype = ItemBlockRenderTypes.getRenderLayer(fluidstate);
                            BufferBuilder bufferbuilder = p_234471_.builder(rendertype);
                            int layerBit = ChunkRenderDispatcher.CompiledChunk.layerBit(rendertype);
                            if ((startedLayerMask & layerBit) == 0) {
                                startedLayerMask |= layerBit;
                                RenderChunk.this.beginLayer(bufferbuilder);
                            }

                            blockrenderdispatcher.renderLiquid(blockpos2, renderchunkregion, bufferbuilder, blockstate, fluidstate);
                        }

                        if (blockstate.getRenderShape() != RenderShape.INVISIBLE) {
                            RenderType rendertype2 = ItemBlockRenderTypes.getChunkRenderType(blockstate);
                            BufferBuilder bufferbuilder2 = p_234471_.builder(rendertype2);
                            int layerBit = ChunkRenderDispatcher.CompiledChunk.layerBit(rendertype2);
                            if ((startedLayerMask & layerBit) == 0) {
                                startedLayerMask |= layerBit;
                                RenderChunk.this.beginLayer(bufferbuilder2);
                            }

                            blockrenderdispatcher.renderBatched(blockstate, blockpos2, renderchunkregion, bufferbuilder2, true, randomsource, (int) (blockpos2.xLow() & 15), blockpos2.getY() & 15, (int) (blockpos2.zLow() & 15));
                        }
                    }

                    if ((startedLayerMask & ChunkRenderDispatcher.CompiledChunk.layerBit(RenderType.translucent())) != 0) {
                        BufferBuilder bufferbuilder1 = p_234471_.builder(RenderType.translucent());
                        if (!bufferbuilder1.isCurrentBatchEmpty()) {
                            bufferbuilder1.setQuadSortOrigin((float) p_234469_.cameraRelativeToX(blockpos.getX()), (float) p_234469_.cameraRelativeToY(blockpos.getY()), (float) p_234469_.cameraRelativeToZ(blockpos.getZ()));

                            chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.transparencyState = bufferbuilder1.getSortState();
                        }
                    }

                    List<RenderType> chunkBufferLayers = RenderType.chunkBufferLayers();
                    boolean gpuTerrain = ChunkRenderDispatcher.this.renderer.hasGpuTerrain();
                    for (int layerIndex = 0; layerIndex < chunkBufferLayers.size(); ++layerIndex) {
                        RenderType rendertype1 = chunkBufferLayers.get(layerIndex);
                        if ((startedLayerMask & ChunkRenderDispatcher.CompiledChunk.layerBit(rendertype1)) == 0) continue;
                        BufferBuilder.RenderedBuffer bufferbuilder$renderedbuffer = p_234471_.builder(rendertype1).endOrDiscardIfEmpty();
                        if (bufferbuilder$renderedbuffer != null) {
                            if (gpuTerrain) {
                                chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.bounds =
                                        chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.bounds.include(bufferbuilder$renderedbuffer);
                            } else if (rendertype1 == RenderType.solid()) {
                                BufferBuilder.DrawState state = bufferbuilder$renderedbuffer.drawState();
                                chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.occlusionMesh = OcclusionMesh.build(
                                        bufferbuilder$renderedbuffer.vertexBuffer(), state.vertexCount(), state.format().getVertexSize());
                            }
                            chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.renderedLayers.put(rendertype1, bufferbuilder$renderedbuffer);
                        }
                    }

                    ModelBlockRenderer.clearCache();
                }

                chunkrenderdispatcher$renderchunk$rebuildtask$compileresults.visibilitySet = visgraph.resolve();
                return chunkrenderdispatcher$renderchunk$rebuildtask$compileresults;
            }

            private <E extends BlockEntity> void handleBlockEntity(ChunkRenderDispatcher.RenderChunk.RebuildTask.CompileResults pCompileResults, E pBlockEntity) {
                BlockEntityRenderer<E> blockentityrenderer = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(pBlockEntity);
                if (blockentityrenderer != null) {
                    pCompileResults.blockEntities.add(pBlockEntity);
                    if (blockentityrenderer.shouldRenderOffScreen(pBlockEntity)) {
                        pCompileResults.globalBlockEntities.add(pBlockEntity);
                    }
                }
            }

            public void cancel() {
                this.region = null;
                if (this.isCancelled.compareAndSet(false, true)) {
                    RenderChunk.this.setDirty(false);
                }
            }

            @OnlyIn(Dist.CLIENT)
            static final class CompileResults {
                public final List<BlockEntity> globalBlockEntities = new ArrayList<>();
                public final List<BlockEntity> blockEntities = new ArrayList<>();
                public final Map<RenderType, BufferBuilder.RenderedBuffer> renderedLayers = new Reference2ObjectArrayMap<>();
                public VisibilitySet visibilitySet;
                public OcclusionMesh occlusionMesh = OcclusionMesh.EMPTY;
                public TerrainMeshBounds bounds = TerrainMeshBounds.SECTION;
                @Nullable public BufferBuilder.SortState transparencyState;
            }
        }

        @OnlyIn(Dist.CLIENT)
        class ResortTransparencyTask extends ChunkRenderDispatcher.RenderChunk.ChunkCompileTask {
            private final ChunkRenderDispatcher.CompiledChunk compiledChunk;

            public ResortTransparencyTask(double p_112889_, ChunkRenderDispatcher.CompiledChunk p_112890_) {
                super(p_112889_, true);
                this.compiledChunk = p_112890_;
            }

            protected String name() {
                return "rend_chk_sort";
            }

            public CompletableFuture<ChunkRenderDispatcher.ChunkTaskResult> doTask(ChunkBufferBuilderPack pBuffers) {
                if (this.isCancelled.get()) {
                    return CompletableFuture.completedFuture(ChunkRenderDispatcher.ChunkTaskResult.CANCELLED);
                } else if (!RenderChunk.this.hasAllNeighbors()) {
                    this.isCancelled.set(true);
                    return CompletableFuture.completedFuture(ChunkRenderDispatcher.ChunkTaskResult.CANCELLED);
                } else if (this.isCancelled.get()) {
                    return CompletableFuture.completedFuture(ChunkRenderDispatcher.ChunkTaskResult.CANCELLED);
                } else {
                    CameraRelativePosition camerarelativeposition = ChunkRenderDispatcher.this.getCameraRelativePosition();
                    BufferBuilder.SortState bufferbuilder$sortstate = this.compiledChunk.transparencyState;
                    if (bufferbuilder$sortstate != null && !this.compiledChunk.isEmpty(RenderType.translucent())) {
                        BufferBuilder bufferbuilder = pBuffers.builder(RenderType.translucent());
                        RenderChunk.this.beginLayer(bufferbuilder);
                        bufferbuilder.restoreSortState(bufferbuilder$sortstate);
                        bufferbuilder.setQuadSortOrigin(
                                (float) camerarelativeposition.cameraRelativeToX(RenderChunk.this.origin.getX()),
                                (float) camerarelativeposition.cameraRelativeToY(RenderChunk.this.origin.getY()),
                                (float) camerarelativeposition.cameraRelativeToZ(RenderChunk.this.origin.getZ()));

                        BufferBuilder.SortState sortedState = bufferbuilder.getSortState();
                        BufferBuilder.RenderedBuffer bufferbuilder$renderedbuffer = bufferbuilder.end();
                        if (this.isCancelled.get()) {
                            bufferbuilder$renderedbuffer.release();
                            return CompletableFuture.completedFuture(ChunkRenderDispatcher.ChunkTaskResult.CANCELLED);
                        } else {
                            CompletableFuture<ChunkRenderDispatcher.ChunkTaskResult> completablefuture = CompletableFuture.supplyAsync(() -> {
                                if (ChunkRenderDispatcher.this.disposed || this.isCancelled.get() || RenderChunk.this.buffersReleased
                                        || RenderChunk.this.compiled != this.compiledChunk || RenderChunk.this.lastResortTransparencyTask != this) {
                                    bufferbuilder$renderedbuffer.release();
                                    return ChunkRenderDispatcher.ChunkTaskResult.CANCELLED;
                                }
                                ChunkRenderDispatcher.this.uploadChunkLayer(bufferbuilder$renderedbuffer, RenderChunk.this, RenderType.translucent());
                                this.compiledChunk.transparencyState = sortedState;
                                return ChunkRenderDispatcher.ChunkTaskResult.SUCCESSFUL;
                            }, ChunkRenderDispatcher.this::queueUpload);
                            return completablefuture.handle((p_234491_, p_234492_) -> {
                                if (p_234492_ != null && !(p_234492_ instanceof CancellationException) && !(p_234492_ instanceof InterruptedException)) {
                                    Minecraft.getInstance().delayCrash(CrashReport.forThrowable(p_234492_, "Rendering chunk"));
                                }

                                return p_234492_ != null || this.isCancelled.get() ? ChunkRenderDispatcher.ChunkTaskResult.CANCELLED : p_234491_;
                            });
                        }
                    } else {
                        return CompletableFuture.completedFuture(ChunkRenderDispatcher.ChunkTaskResult.CANCELLED);
                    }
                }
            }

            public void cancel() {
                this.isCancelled.set(true);
            }
        }
    }
}
