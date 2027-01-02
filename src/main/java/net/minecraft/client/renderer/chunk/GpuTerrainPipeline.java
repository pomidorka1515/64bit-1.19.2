package net.minecraft.client.renderer.chunk;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.math.Matrix4f;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.BitSet;
import java.util.function.IntFunction;
import javax.annotation.Nullable;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.SectorVec3;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/** Render-thread owner of persistent per-section metadata and GPU-generated draw streams. */
public final class GpuTerrainPipeline implements AutoCloseable {
    private static final int LAYERS = 5;
    private static final int BINS = LAYERS * 2;
    private static final int SECTION_WORDS = 12 + 4 * LAYERS;
    private static final int SECTION_BYTES = SECTION_WORDS * Integer.BYTES;
    private static final int GROUP_SIZE = 64;
    private static final int SSBO = GL43C.GL_SHADER_STORAGE_BUFFER;
    private static final int STORAGE_BARRIER = GL43C.GL_SHADER_STORAGE_BARRIER_BIT;
    private static final int DRAW_BARRIERS = STORAGE_BARRIER | GL42C.GL_COMMAND_BARRIER_BIT | GL42C.GL_VERTEX_ATTRIB_ARRAY_BARRIER_BIT;

    private final ChunkBufferArena arena;
    enum DrawCount { CORE, ARB, FIXED }

    private final DrawCount drawCount;
    private final int[] buffers = new int[8]; // SSBO binding indices shared with terrain shaders
    private final int[] programs = new int[4];
    private final int[] cullUniforms, hizUniforms;
    private final int scanGroups, scanActiveBins, emitStart, emitActiveBins;
    private final ByteBuffer sectionData;
    private final IntBuffer sectionWords;
    private final FloatBuffer sectionFloats;
    private final BitSet dirtySections;
    private final IntArrayList walk = new IntArrayList();
    @Nullable private IntBuffer walkUpload;
    private final int[] limits = new int[BINS];
    private final int[] capacities = new int[BINS];
    private final int[] starts = new int[BINS];
    private final long maxStorageBlockSize;
    private final Matrix4f viewProjection = new Matrix4f();
    private final BlockEntityVisibility blockEntityVisibility;
    private final int[] readback = new int[3];
    private final long[] fences = new long[this.readback.length];
    private int readHead, queuedReadbacks, visibleSections;
    private int uploadedWalkWords;
    private int pyramid, pyramidWidth, pyramidHeight, topMip;
    private int screenWidth, screenHeight;
    private int groups;
    private boolean commandLayoutDirty;
    private int blockEntitySections;
    private boolean hiZReady;
    private long visibilityRevision;

    public GpuTerrainPipeline(ChunkBufferArena arena, int slots) {
        this(arena, slots, defaultDrawCount());
    }

    private static DrawCount defaultDrawCount() {
        var capabilities = GL.getCapabilities();
        return capabilities.OpenGL46 ? DrawCount.CORE : capabilities.GL_ARB_indirect_parameters ? DrawCount.ARB : DrawCount.FIXED;
    }

    GpuTerrainPipeline(ChunkBufferArena arena, int slots, DrawCount drawCount) {
        if (RenderType.chunkBufferLayers().size() != LAYERS) throw new IllegalStateException("Unexpected terrain layers");
        this.arena = arena;
        this.drawCount = drawCount;
        this.dirtySections = new BitSet(slots);
        int bytes = Math.multiplyExact(slots, SECTION_BYTES);
        this.maxStorageBlockSize = GL32C.glGetInteger64(GL43C.GL_MAX_SHADER_STORAGE_BLOCK_SIZE);
        if (bytes > this.maxStorageBlockSize || divideUp(slots, GROUP_SIZE) > GL30C.glGetIntegeri(GL43C.GL_MAX_COMPUTE_WORK_GROUP_COUNT, 0)) {
            throw new IllegalStateException("ViewArea exceeds GPU terrain storage or dispatch limits");
        }
        this.sectionData = MemoryUtil.memCalloc(bytes).order(ByteOrder.nativeOrder());
        this.sectionWords = this.sectionData.asIntBuffer();
        this.sectionFloats = this.sectionData.asFloatBuffer();
        this.blockEntityVisibility = new BlockEntityVisibility(slots);
        try {
            this.programs[0] = program("cull");
            this.programs[1] = program("hiz");
            this.programs[2] = program("blend_scan");
            this.programs[3] = program("blend_emit");
            this.cullUniforms = locations(this.programs[0], "WalkSize", "BinStart", "CameraBlock", "CameraFraction",
                    "FrustumBlock", "FrustumFraction", "Planes", "ViewProjection", "ScreenSize", "TopMip", "Pass", "TestBlockEntities");
            this.hizUniforms = locations(this.programs[1], "SourceMip", "ScreenSize");
            this.scanGroups = GL20C.glGetUniformLocation(this.programs[2], "Groups");
            this.scanActiveBins = GL20C.glGetUniformLocation(this.programs[2], "ActiveBins");
            this.emitStart = GL20C.glGetUniformLocation(this.programs[3], "BlendStart");
            this.emitActiveBins = GL20C.glGetUniformLocation(this.programs[3], "ActiveBins");
            GL15C.glGenBuffers(this.buffers);
            GL15C.glBindBuffer(SSBO, this.buffers[0]);
            GL15C.glBufferData(SSBO, this.sectionData, GL15C.GL_DYNAMIC_DRAW);
            this.allocate(2, (long) slots * 4 * Float.BYTES);
            this.allocate(4, (BINS + 1L) * Integer.BYTES);
            this.allocate(5, (long) divideUp(slots, GROUP_SIZE) * 8 * Integer.BYTES);
            this.allocate(6, (long) divideUp(slots, GROUP_SIZE) * 4 * Integer.BYTES);
            this.allocate(7, this.blockEntityVisibility.bytes());
            GL15C.glGenBuffers(this.readback);
            for (int id : this.readback) {
                GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, id);
                GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, Integer.BYTES, GL15C.GL_STREAM_READ);
            }
            int error = GL11C.glGetError();
            if (error != GL11C.GL_NO_ERROR) throw new IllegalStateException("Terrain GPU allocation failed: GL error 0x" + Integer.toHexString(error));
        } catch (RuntimeException | Error failure) {
            this.close();
            throw failure;
        } finally {
            GL15C.glBindBuffer(SSBO, 0);
            GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, 0);
        }
    }

    public void updateSection(ChunkRenderDispatcher.RenderChunk chunk, boolean boundedBlockEntities) {
        this.updateSection(chunk.index, chunk.getOrigin(), chunk.terrainSlotRevision(), chunk.hasCurrentTerrainGeometry(), boundedBlockEntities,
                chunk.terrainBounds(), chunk::getArenaSlice);
    }

    void updateSection(int slot, BlockPos origin, int revision, boolean clean, TerrainMeshBounds bounds, IntFunction<ChunkBufferArena.Slice> layers) {
        this.updateSection(slot, origin, revision, clean, false, bounds, layers);
    }

    void updateSection(int slot, BlockPos origin, int revision, boolean clean, boolean boundedBlockEntities, TerrainMeshBounds bounds,
            IntFunction<ChunkBufferArena.Slice> layers) {
        int word = slot * SECTION_WORDS;
        IntBuffer ints = this.sectionWords.position(word);
        ints.put((int) origin.xLow()).put(origin.getY()).put((int) origin.zLow()).put(revision);
        FloatBuffer floats = this.sectionFloats;
        int oldFlags = (int) floats.get(word + 7);
        int flags = boundedBlockEntities ? 2 : 0;
        this.blockEntitySections += (flags >> 1) - (oldFlags >> 1);
        floats.put(word + 4, bounds.minX()).put(word + 5, bounds.minY()).put(word + 6, bounds.minZ());
        floats.put(word + 8, bounds.maxX()).put(word + 9, bounds.maxY()).put(word + 10, bounds.maxZ()).put(word + 11, clean ? 1 : 0);
        ints.position(word + 12);
        for (int layer = 0; layer < LAYERS; ++layer) {
            int oldCount = ints.get(ints.position());
            int oldTopology = ints.get(ints.position() + 3);
            ChunkBufferArena.Slice slice = layers.apply(layer);
            if (oldCount != 0) --this.limits[layer * 2 + oldTopology];
            if (slice == null || slice.indexCount() == 0) {
                ints.put(0).put(0).put(0).put(0);
            } else {
                slice.putGpuSlice(ints);
                flags |= 1;
                int bin = layer * 2 + slice.topology();
                if (++this.limits[bin] > this.capacities[bin]) this.commandLayoutDirty = true;
            }
        }
        floats.put(word + 7, flags);
        this.dirtySections.set(slot);
        ++this.visibilityRevision;
    }

    public void resetWalk() {
        this.walk.clear();
        this.uploadedWalkWords = 0;
        ++this.visibilityRevision;
    }

    public void appendWalk(int slot, int revision) {
        this.walk.add(slot);
        this.walk.add(revision);
        ++this.visibilityRevision;
    }

    public int visibleSections() {
        return this.visibleSections;
    }

    /** Upload only changed metadata and new connectivity entries, not camera-dependent data. */
    public boolean beginFrame() {
        this.hiZReady = false;
        this.collectStatistics();
        this.groups = divideUp(this.walk.size() / 2, GROUP_SIZE);
        int slices = 0;
        for (int count : this.limits) slices += count;
        if (this.groups == 0 || slices == 0) {
            this.blockEntityVisibility.invalidate();
            this.groups = 0;
            this.visibleSections = 0;
            return false;
        }
        if (this.commandLayoutDirty) {
            int total = 0;
            for (int bin = 0; bin < BINS; ++bin) {
                this.capacities[bin] = Math.max(this.capacities[bin], nextPowerOfTwo(this.limits[bin]));
                this.starts[bin] = total;
                total += this.capacities[bin];
            }
            this.allocate(3, (long) total * ChunkBufferArena.COMMAND_SIZE);
            this.commandLayoutDirty = false;
        }
        GL15C.glBindBuffer(SSBO, this.buffers[0]);
        for (int start = this.dirtySections.nextSetBit(0); start >= 0; ) {
            int end = this.dirtySections.nextClearBit(start);
            this.sectionData.limit(end * SECTION_BYTES).position(start * SECTION_BYTES);
            GL15C.glBufferSubData(SSBO, (long) start * SECTION_BYTES, this.sectionData);
            start = this.dirtySections.nextSetBit(end);
        }
        this.sectionData.clear();
        this.dirtySections.clear();
        if (this.uploadedWalkWords != this.walk.size()) {
            GL15C.glBindBuffer(SSBO, this.buffers[1]);
            // The Java walk is append-only within a graph publication. Orphan on replacement.
            if (this.uploadedWalkWords == 0) this.allocate(1, (long) this.sectionWords.capacity() / SECTION_WORDS * 2 * Integer.BYTES);
            int words = this.walk.size() - this.uploadedWalkWords;
            if (this.walkUpload == null || this.walkUpload.capacity() < words) {
                this.walkUpload = MemoryUtil.memRealloc(this.walkUpload, nextPowerOfTwo(words));
            }
            this.walkUpload.clear().put(this.walk.elements(), this.uploadedWalkWords, words).flip();
            GL15C.glBufferSubData(SSBO, (long) this.uploadedWalkWords * Integer.BYTES, this.walkUpload);
            this.uploadedWalkWords = this.walk.size();
        }
        GL15C.glBindBuffer(SSBO, 0);
        return true;
    }

    public boolean hasDepthSeed() {
        return this.limits[0] != 0 || this.limits[1] != 0;
    }

    public void cull(SectorVec3 camera, Frustum frustum, Matrix4f view, Matrix4f projection,
            @Nullable RenderTarget depth, boolean seedPass) {
        if (this.groups == 0) return;
        int activeTexture = 0, texture = 0, sampler = 0;
        if (depth != null) {
            activeTexture = GlStateManager._getActiveTexture();
            GlStateManager._activeTexture(GL13C.GL_TEXTURE0);
            texture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
            sampler = GL30C.glGetIntegeri(GL33C.GL_SAMPLER_BINDING, 0);
            GL33C.glBindSampler(0, 0);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            if (depth != null) this.buildHiZ(depth);

            GL42C.glMemoryBarrier(GL42C.GL_BUFFER_UPDATE_BARRIER_BIT | STORAGE_BARRIER);
            GL15C.glBindBuffer(SSBO, this.buffers[4]);
            GL43C.glClearBufferData(SSBO, GL30C.GL_R32UI, GL30C.GL_RED_INTEGER, GL11C.GL_UNSIGNED_INT, (IntBuffer) null);
            if (this.drawCount == DrawCount.FIXED) {
                // Core 4.3 has no GPU draw-count argument. The unused commands must be no-ops.
                GL15C.glBindBuffer(SSBO, this.buffers[3]);
                if (seedPass) {
                    long bytes = (long) (this.capacities[0] + this.capacities[1]) * ChunkBufferArena.COMMAND_SIZE;
                    if (bytes != 0) GL43C.glClearBufferSubData(SSBO, GL30C.GL_R32UI, 0, bytes,
                            GL30C.GL_RED_INTEGER, GL11C.GL_UNSIGNED_INT, (IntBuffer) null);
                } else {
                    GL43C.glClearBufferData(SSBO, GL30C.GL_R32UI, GL30C.GL_RED_INTEGER, GL11C.GL_UNSIGNED_INT, (IntBuffer) null);
                }
            }
            for (int index = 0; index < this.buffers.length; ++index) GL30C.glBindBufferBase(SSBO, index, this.buffers[index]);

            GL20C.glUseProgram(this.programs[0]);
            int[] u = this.cullUniforms;
            GL30C.glUniform1ui(u[0], this.walk.size() / 2);
            GL30C.glUniform1uiv(u[1], this.starts);
            setCamera(u[2], u[3], camera);
            setCamera(u[4], u[5], frustum.terrainCamera());
            FloatBuffer planes = stack.mallocFloat(24);
            frustum.putTerrainPlanes(planes);
            GL20C.glUniform4fv(u[6], planes.flip());
            FloatBuffer matrix = stack.mallocFloat(16);
            this.viewProjection.load(projection);
            this.viewProjection.multiply(view);
            this.viewProjection.store(matrix);
            GL20C.glUniformMatrix4fv(u[7], false, matrix);
            GL20C.glUniform2i(u[8], this.screenWidth, this.screenHeight);
            GL20C.glUniform1i(u[9], this.topMip);
            GL20C.glUniform1i(u[10], seedPass ? 0 : depth != null ? 2 : 1);
            if (!seedPass && depth == null) this.blockEntityVisibility.invalidate();
            boolean testBlocks = depth != null && this.blockEntitySections != 0
                    && this.blockEntityVisibility.prepare(this.visibilityRevision, camera, frustum, this.viewProjection, this.screenWidth, this.screenHeight);
            GL20C.glUniform1i(u[11], testBlocks ? 1 : 0);
            if (testBlocks) {
                GL15C.glBindBuffer(SSBO, this.buffers[7]);
                GL43C.glClearBufferData(SSBO, GL30C.GL_R32UI, GL30C.GL_RED_INTEGER, GL11C.GL_UNSIGNED_INT, (IntBuffer) null);
            }
            GL43C.glDispatchCompute(this.groups, 1, 1);
            int blendedBins = 0;
            for (int bin = 6; bin < BINS; ++bin) if (this.limits[bin] != 0) blendedBins |= 1 << (bin - 6);
            if (!seedPass && blendedBins != 0) {
                GL42C.glMemoryBarrier(STORAGE_BARRIER);
                GL20C.glUseProgram(this.programs[2]);
                GL30C.glUniform1ui(this.scanGroups, this.groups);
                GL30C.glUniform1ui(this.scanActiveBins, blendedBins);
                GL43C.glDispatchCompute(4, 1, 1);
                GL42C.glMemoryBarrier(STORAGE_BARRIER);
                GL20C.glUseProgram(this.programs[3]);
                GL30C.glUniform4ui(this.emitStart, this.starts[6], this.starts[7], this.starts[8], this.starts[9]);
                GL30C.glUniform1ui(this.emitActiveBins, blendedBins);
                GL43C.glDispatchCompute(this.groups, 1, 1);
            }
            GL42C.glMemoryBarrier(DRAW_BARRIERS | GL42C.GL_BUFFER_UPDATE_BARRIER_BIT);
            if (testBlocks) this.blockEntityVisibility.submit(this.buffers[7]);
            this.hiZReady = depth != null;
            if (!seedPass) this.submitStatistics();
        } finally {
            GL20C.glUseProgram(0);
            for (int index = 0; index < this.buffers.length; ++index) GL30C.glBindBufferBase(SSBO, index, 0);
            // The raw bind restores the exact driver binding without disturbing Blaze3D's cache.
            if (depth != null) {
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
                GL33C.glBindSampler(0, sampler);
                GlStateManager._activeTexture(activeTexture);
            }
        }
    }

    public boolean isBlockEntitySectionHidden(int slot) {
        return this.hiZReady && this.blockEntityVisibility.hidden(slot);
    }

    public void collectBlockEntityVisibility() {
        if (this.hiZReady) this.blockEntityVisibility.collect();
    }

    /** The texture is usable only after the final terrain cull of the current frame. */
    public int hiZTexture() { return this.hiZReady ? this.pyramid : 0; }
    public int hiZWidth() { return this.screenWidth; }
    public int hiZHeight() { return this.screenHeight; }
    public int hiZTopMip() { return this.topMip; }

    public void drawLayer(int layer, int mode) {
        if (this.groups != 0) this.arena.drawGpuLayer(mode, this.buffers[3], this.buffers[2], this.buffers[4],
                layer, this.starts, this.limits, this.drawCount);
    }

    private void buildHiZ(RenderTarget depth) {
        this.screenWidth = depth.viewWidth;
        this.screenHeight = depth.viewHeight;
        int width = nextPowerOfTwo(divideUp(this.screenWidth, 4));
        int height = nextPowerOfTwo(divideUp(this.screenHeight, 4));
        if (width != this.pyramidWidth || height != this.pyramidHeight) {
            if (this.pyramid != 0) GL11C.glDeleteTextures(this.pyramid);
            this.pyramidWidth = width;
            this.pyramidHeight = height;
            this.topMip = Integer.numberOfTrailingZeros(Math.max(width, height));
            this.pyramid = GL11C.glGenTextures();
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, this.pyramid);
            GL42C.glTexStorage2D(GL11C.GL_TEXTURE_2D, this.topMip + 1, GL30C.GL_R32F, width, height);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST_MIPMAP_NEAREST);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        }
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, depth.getDepthTextureId());
        GL20C.glUseProgram(this.programs[1]);
        GL20C.glUniform2i(this.hizUniforms[1], this.screenWidth, this.screenHeight);
        for (int mip = 0; mip <= this.topMip; ++mip) {
            GL20C.glUniform1i(this.hizUniforms[0], mip - 1);
            GL42C.glBindImageTexture(0, this.pyramid, mip, false, 0, GL15C.GL_WRITE_ONLY, GL30C.GL_R32F);
            GL43C.glDispatchCompute(divideUp(Math.max(1, width >> mip), 8), divideUp(Math.max(1, height >> mip), 8), 1);
            GL42C.glMemoryBarrier(GL42C.GL_TEXTURE_FETCH_BARRIER_BIT | GL42C.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
            if (mip == 0) GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, this.pyramid);
        }
        GL42C.glBindImageTexture(0, 0, 0, false, 0, GL15C.GL_WRITE_ONLY, GL30C.GL_R32F);
    }

    private void submitStatistics() {
        if (this.queuedReadbacks == this.readback.length) return;
        int slot = (this.readHead + this.queuedReadbacks) % this.readback.length;
        GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, this.buffers[4]);
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, this.readback[slot]);
        GL31C.glCopyBufferSubData(GL31C.GL_COPY_READ_BUFFER, GL31C.GL_COPY_WRITE_BUFFER, BINS * Integer.BYTES, 0, Integer.BYTES);
        GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, 0);
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, 0);
        this.fences[slot] = GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        if (this.fences[slot] != 0) ++this.queuedReadbacks;
    }

    private void collectStatistics() {
        while (this.queuedReadbacks != 0) {
            long fence = this.fences[this.readHead];
            int state = GL32C.glClientWaitSync(fence, 0, 0);
            if (state == GL32C.GL_TIMEOUT_EXPIRED) return;
            if (state == GL32C.GL_ALREADY_SIGNALED || state == GL32C.GL_CONDITION_SATISFIED) {
                try (MemoryStack stack = MemoryStack.stackPush()) {
                    IntBuffer result = stack.mallocInt(1);
                    GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, this.readback[this.readHead]);
                    GL15C.glGetBufferSubData(GL31C.GL_COPY_READ_BUFFER, 0, result);
                    GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, 0);
                    this.visibleSections = result.get(0);
                }
            }
            GL32C.glDeleteSync(fence);
            this.fences[this.readHead] = 0;
            this.readHead = (this.readHead + 1) % this.readback.length;
            --this.queuedReadbacks;
        }
    }

    private void allocate(int index, long size) {
        if (size > this.maxStorageBlockSize) throw new IllegalStateException("GPU terrain buffer exceeds GL_MAX_SHADER_STORAGE_BLOCK_SIZE");
        GL15C.glBindBuffer(SSBO, this.buffers[index]);
        GL15C.glBufferData(SSBO, size, GL15C.GL_DYNAMIC_DRAW);
    }

    private static void setCamera(int block, int fraction, SectorVec3 camera) {
        int y = (int) Math.floor(camera.y());
        GL30C.glUniform3ui(block, (int) camera.blockX().lowLimb(), y, (int) camera.blockZ().lowLimb());
        GL20C.glUniform3f(fraction, (float) camera.subX(), (float) (camera.y() - y), (float) camera.subZ());
    }

    private static int divideUp(int value, int divisor) {
        return (value + divisor - 1) / divisor;
    }

    private static int nextPowerOfTwo(int value) {
        return value <= 1 ? value : Integer.highestOneBit(value - 1) * 2;
    }

    private static int[] locations(int program, String... names) {
        return Arrays.stream(names).mapToInt(name -> GL20C.glGetUniformLocation(program, name)).toArray();
    }

    private static int program(String name) {
        return GpuRenderProgram.link(name + ".comp", GL43C.GL_COMPUTE_SHADER);
    }

    @Override
    public void close() {
        this.blockEntityVisibility.close();
        for (long fence : this.fences) if (fence != 0) GL32C.glDeleteSync(fence);
        GL15C.glDeleteBuffers(this.readback);
        GL15C.glDeleteBuffers(this.buffers);
        for (int program : this.programs) if (program != 0) GL20C.glDeleteProgram(program);
        if (this.pyramid != 0) GL11C.glDeleteTextures(this.pyramid);
        MemoryUtil.memFree(this.walkUpload);
        MemoryUtil.memFree(this.sectionData);
    }
}
