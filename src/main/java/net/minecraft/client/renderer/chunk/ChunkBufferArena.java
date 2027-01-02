package net.minecraft.client.renderer.chunk;

import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.ARBIndirectParameters;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GL46C;
import org.lwjgl.system.MemoryUtil;

/** Shared GPU storage. Only the render thread owns allocations and submits draws. */
public final class ChunkBufferArena implements AutoCloseable {
    public static final int OFFSET_ATTRIBUTE = 6;
    private static final int VERTEX_STRIDE = DefaultVertexFormat.BLOCK.getVertexSize();
    static final int COMMAND_SIZE = 5 * Integer.BYTES;
    private static final int OFFSET_SIZE = 3 * Float.BYTES;
    private static final int INITIAL_COMMANDS = 1024;

    private int vertexBuffer;
    private int indexBuffer;
    private int sequentialIndexBuffer;
    private final int offsetBuffer;
    private final int vertexArray;
    private final int commandBuffer;
    private final CommandBatch[] layerCommands;
    private ByteBuffer indices;
    private int vertexCapacity;
    private int indexCapacity;
    private int sequentialIndexCapacity;
    private int sequentialIndexSize;
    private final FreeRanges vertexRanges = new FreeRanges();
    private final FreeRanges indexRanges = new FreeRanges();
    private boolean closed;

    public ChunkBufferArena() {
        this(16 * 1024 * 1024, 256 * 1024);
    }

    ChunkBufferArena(int vertexCapacity, int indexCapacity) {
        RenderSystem.assertOnRenderThread();
        if (vertexCapacity <= 0 || indexCapacity <= 0) throw new IllegalArgumentException("Chunk arena capacities must be positive");
        this.vertexCapacity = vertexCapacity;
        this.indexCapacity = indexCapacity;
        ByteBuffer indexData = null;
        int vertices = 0;
        int index = 0;
        int sequentialIndex = 0;
        int offset = 0;
        int commands = 0;
        int array = 0;
        boolean initialized = false;
        try {
            indexData = MemoryUtil.memAlloc(4096);
            vertices = createBuffer(this.vertexCapacity);
            index = createBuffer(this.indexCapacity);
            sequentialIndex = createBuffer(6 * Integer.BYTES);
            offset = GL15C.glGenBuffers();
            commands = GL15C.glGenBuffers();
            array = GL30C.glGenVertexArrays();
            if (offset == 0 || commands == 0 || array == 0) throw new IllegalStateException("Unable to create chunk arena GL objects");
            this.vertexRanges.free(0, this.vertexCapacity);
            this.indexRanges.free(0, this.indexCapacity);
            this.vertexBuffer = vertices;
            this.indexBuffer = index;
            this.sequentialIndexBuffer = sequentialIndex;
            this.sequentialIndexCapacity = 6 * Integer.BYTES;
            this.offsetBuffer = offset;
            this.commandBuffer = commands;
            this.vertexArray = array;
            this.indices = indexData;
            initialized = true;
        } finally {
            if (!initialized) {
                if (vertices != 0) GL15C.glDeleteBuffers(vertices);
                if (index != 0) GL15C.glDeleteBuffers(index);
                if (sequentialIndex != 0) GL15C.glDeleteBuffers(sequentialIndex);
                if (offset != 0) GL15C.glDeleteBuffers(offset);
                if (commands != 0) GL15C.glDeleteBuffers(commands);
                if (array != 0) GL30C.glDeleteVertexArrays(array);
                if (indexData != null) MemoryUtil.memFree(indexData);
            }
        }
        this.layerCommands = new CommandBatch[RenderType.chunkBufferLayers().size()];
        for (int layer = 0; layer < this.layerCommands.length; ++layer) {
            this.layerCommands[layer] = new CommandBatch();
        }
    }

    public Slice upload(BufferBuilder.RenderedBuffer source, @Nullable Slice old) {
        this.checkOpen();
        if (old != null) this.checkSlice(old);
        if (!DefaultVertexFormat.BLOCK.equals(source.format()) || source.drawState().mode() != VertexFormat.Mode.QUADS) {
            throw new IllegalArgumentException("Chunk arena requires BLOCK quads");
        }
        int vertexSize = source.vertexBufferSize();
        if (vertexSize % (4 * VERTEX_STRIDE) != 0 || source.indexCount() != vertexSize / VERTEX_STRIDE / 4 * 6) {
            throw new IllegalArgumentException("Incomplete chunk quads");
        }
        if (source.indexOnly() && (old == null || old.vertexBytes != vertexSize)) {
            throw new IllegalArgumentException("Transparency sort has no matching vertex slice");
        }

        // Sequential topology is common and identical across slices, so only
        // sorted index streams are decoded and allocated per upload.
        boolean sequential = source.sequentialIndex();
        int indexSize = sequential ? 0 : Math.multiplyExact(source.indexCount(), Integer.BYTES);
        if (sequential) {
            this.ensureSequentialIndices(source.indexCount());
        } else {
            this.indices = ensureCapacity(this.indices, indexSize);
            this.indices.order(ByteOrder.nativeOrder()).clear();
            writeIndices(source, this.indices, vertexSize / VERTEX_STRIDE);
            this.indices.flip();
        }
        // Copy-on-write keeps the previous slice intact until both uploads
        // succeed. Transparency resorts replace indices and share vertices.
        boolean newVertices = !source.indexOnly() && vertexSize > 0;
        boolean newIndices = indexSize > 0;
        int vertexOffset = newVertices ? -1 : source.indexOnly() ? old.vertexOffset : 0;
        int indexOffset = newIndices ? -1 : 0;
        try {
            if (newVertices) {
                // baseVertex is in vertices, so every allocation must be stride aligned.
                vertexOffset = this.vertexRanges.allocate(vertexSize, VERTEX_STRIDE);
                if (vertexOffset < 0) {
                    this.growVertices(vertexSize);
                    vertexOffset = this.vertexRanges.allocate(vertexSize, VERTEX_STRIDE);
                }
                if (vertexOffset < 0) throw new IllegalStateException("Unable to allocate chunk vertices");
            }
            if (newIndices) {
                indexOffset = this.indexRanges.allocate(indexSize, Integer.BYTES);
                if (indexOffset < 0) {
                    this.growIndices(indexSize);
                    indexOffset = this.indexRanges.allocate(indexSize, Integer.BYTES);
                }
                if (indexOffset < 0) throw new IllegalStateException("Unable to allocate chunk indices");
            }
            clearErrors();
            if (!source.indexOnly() && vertexSize > 0) {
                GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, this.vertexBuffer);
                GL15C.glBufferSubData(GL15C.GL_ARRAY_BUFFER, vertexOffset, source.vertexBuffer());
            }
            if (newIndices) {
                GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, this.indexBuffer);
                GL15C.glBufferSubData(GL15C.GL_ARRAY_BUFFER, indexOffset, this.indices);
            }
            int error = GL11C.glGetError();
            if (error != GL11C.GL_NO_ERROR) {
                throw new IllegalStateException("Unable to upload chunk data (GL error 0x" + Integer.toHexString(error) + ")");
            }
        } catch (Throwable failure) {
            if (newVertices && vertexOffset >= 0) this.vertexRanges.free(vertexOffset, vertexSize);
            if (newIndices && indexOffset >= 0) this.indexRanges.free(indexOffset, indexSize);
            throw failure;
        } finally {
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, 0);
        }
        if (old != null) {
            if (!source.indexOnly()) this.vertexRanges.free(old.vertexOffset, old.vertexSize);
            this.indexRanges.free(old.indexOffset, old.indexSize);
            old.released = true;
        }
        int vertexAllocation = source.indexOnly() ? old.vertexSize : vertexSize;
        return new Slice(this, vertexOffset, vertexAllocation, vertexSize, indexOffset, indexSize,
                source.indexCount(), sequential);
    }

    public void release(@Nullable Slice slice) {
        RenderSystem.assertOnRenderThread();
        if (slice == null) return;
        if (slice.owner != this) throw new IllegalArgumentException("Slice belongs to another arena");
        if (slice.released) return;
        slice.released = true;
        if (!this.closed) {
            this.vertexRanges.free(slice.vertexOffset, slice.vertexSize);
            this.indexRanges.free(slice.indexOffset, slice.indexSize);
        }
    }

    public void beginLayerCommands(int layer, int maxCommands) {
        this.checkOpen();
        this.layerCommands[layer].begin(maxCommands);
    }

    public void addLayerCommand(int layer, Slice slice, float x, float y, float z, boolean reverse) {
        this.checkOpen();
        this.layerCommands[layer].add(slice, x, y, z, reverse, this);
    }

    public void finishLayerCommands(int layer, boolean reverse) {
        this.checkOpen();
        this.layerCommands[layer].finish(reverse);
    }

    public void beginCommands(int maxCommands) {
        this.beginLayerCommands(0, maxCommands);
    }

    public void addCommand(Slice slice, float x, float y, float z) {
        this.addLayerCommand(0, slice, x, y, z, false);
    }

    public void draw(int drawMode, ShaderInstance shader) {
        this.drawLayer(0, drawMode, shader);
    }

    public void drawLayer(int layer, int drawMode, ShaderInstance shader) {
        this.checkOpen();
        CommandBatch batch = this.layerCommands[layer];
        batch.finish(false);
        int commandCount = batch.sequentialCommandCount + batch.sortedCommandCount;
        if (commandCount == 0) return;
        ByteBuffer sequentialCommands = batch.sequentialCommands;
        ByteBuffer sortedCommands = batch.sortedCommands;
        ByteBuffer sequentialOffsets = batch.sequentialOffsets;
        ByteBuffer sortedOffsets = batch.sortedOffsets;
        int sequentialCommandCount = batch.sequentialCommandCount;
        int sortedCommandCount = batch.sortedCommandCount;
        BufferUploader.invalidate();
        GL30C.glBindVertexArray(this.vertexArray);
        try {
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, this.vertexBuffer);
            DefaultVertexFormat.BLOCK.setupBufferState();
            if (shader.CHUNK_OFFSET_INSTANCE) {
                // glBufferData replaces the entire store; previous frames/layers retain
                // their own storage until the GPU finishes. Never overwrite an in-flight map.
                GL15C.glBindBuffer(GL43C.GL_DRAW_INDIRECT_BUFFER, this.commandBuffer);
                int commandBytes = Math.multiplyExact(commandCount, COMMAND_SIZE);
                GL15C.glBufferData(GL43C.GL_DRAW_INDIRECT_BUFFER, (long) commandBytes, GL15C.GL_STREAM_DRAW);
                if (sequentialCommandCount > 0) {
                    GL15C.glBufferSubData(GL43C.GL_DRAW_INDIRECT_BUFFER, 0L, sequentialCommands);
                }
                if (sortedCommandCount > 0) {
                    GL15C.glBufferSubData(GL43C.GL_DRAW_INDIRECT_BUFFER,
                            (long) sequentialCommandCount * COMMAND_SIZE, sortedCommands);
                }
                GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, this.offsetBuffer);
                int offsetBytes = Math.multiplyExact(commandCount, OFFSET_SIZE);
                GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, (long) offsetBytes, GL15C.GL_STREAM_DRAW);
                if (sequentialCommandCount > 0) {
                    GL15C.glBufferSubData(GL15C.GL_ARRAY_BUFFER, 0L, sequentialOffsets);
                }
                if (sortedCommandCount > 0) {
                    GL15C.glBufferSubData(GL15C.GL_ARRAY_BUFFER,
                            (long) sequentialCommandCount * OFFSET_SIZE, sortedOffsets);
                }
                GL20C.glEnableVertexAttribArray(OFFSET_ATTRIBUTE);
                GL20C.glVertexAttribPointer(OFFSET_ATTRIBUTE, 3, GL11C.GL_FLOAT, false, OFFSET_SIZE, 0L);
                GL33C.glVertexAttribDivisor(OFFSET_ATTRIBUTE, 1);
                if (sequentialCommandCount > 0) {
                    GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, this.sequentialIndexBuffer);
                    GL43C.glMultiDrawElementsIndirect(drawMode, GL11C.GL_UNSIGNED_INT, 0L,
                            sequentialCommandCount, COMMAND_SIZE);
                }
                if (sortedCommandCount > 0) {
                    GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, this.indexBuffer);
                    GL20C.glVertexAttribPointer(OFFSET_ATTRIBUTE, 3, GL11C.GL_FLOAT, false, OFFSET_SIZE,
                            (long) sequentialCommandCount * OFFSET_SIZE);
                    GL43C.glMultiDrawElementsIndirect(drawMode, GL11C.GL_UNSIGNED_INT,
                            (long) sequentialCommandCount * COMMAND_SIZE, sortedCommandCount, COMMAND_SIZE);
                }
            } else {
                // Resource packs may replace a terrain shader without the instance attribute.
                // Keep their ChunkOffset contract while drawing from the same shared storage.
                GL20C.glDisableVertexAttribArray(OFFSET_ATTRIBUTE);
                Uniform offset = shader.CHUNK_OFFSET;
                this.drawCommands(drawMode, offset, sequentialCommands, sequentialOffsets,
                        sequentialCommandCount, this.sequentialIndexBuffer);
                this.drawCommands(drawMode, offset, sortedCommands, sortedOffsets,
                        sortedCommandCount, this.indexBuffer);
            }
        } finally {
            GL20C.glDisableVertexAttribArray(OFFSET_ATTRIBUTE);
            GL33C.glVertexAttribDivisor(OFFSET_ATTRIBUTE, 0);
            // Generic values are undefined after drawing an enabled array. Other
            // users of these terrain shaders (falling blocks, etc.) need zero.
            GL20C.glVertexAttrib3f(OFFSET_ATTRIBUTE, 0.0F, 0.0F, 0.0F);
            GL30C.glBindVertexArray(0);
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, 0);
            GL15C.glBindBuffer(GL43C.GL_DRAW_INDIRECT_BUFFER, 0);
            BufferUploader.invalidate();
        }
    }

    void drawGpuLayer(int drawMode, int commands, int offsets, int counts, int layer,
            int[] starts, int[] limits, GpuTerrainPipeline.DrawCount drawCount) {
        this.checkOpen();
        int bin = layer * 2;
        if (limits[bin] == 0 && limits[bin + 1] == 0) return;
        BufferUploader.invalidate();
        GL30C.glBindVertexArray(this.vertexArray);
        try {
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, this.vertexBuffer);
            DefaultVertexFormat.BLOCK.setupBufferState();
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, offsets);
            GL20C.glEnableVertexAttribArray(OFFSET_ATTRIBUTE);
            GL20C.glVertexAttribPointer(OFFSET_ATTRIBUTE, 3, GL11C.GL_FLOAT, false, 4 * Float.BYTES, 0L);
            GL33C.glVertexAttribDivisor(OFFSET_ATTRIBUTE, 1);
            GL15C.glBindBuffer(GL43C.GL_DRAW_INDIRECT_BUFFER, commands);
            if (drawCount != GpuTerrainPipeline.DrawCount.FIXED) GL15C.glBindBuffer(ARBIndirectParameters.GL_PARAMETER_BUFFER_ARB, counts);
            for (int type = 0; type < 2; ++type) {
                int index = bin + type;
                if (limits[index] == 0) continue;
                GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, type == 0 ? this.sequentialIndexBuffer : this.indexBuffer);
                long command = (long) starts[index] * COMMAND_SIZE;
                switch (drawCount) {
                    case CORE -> GL46C.glMultiDrawElementsIndirectCount(drawMode, GL11C.GL_UNSIGNED_INT,
                            command, (long) index * Integer.BYTES, limits[index], COMMAND_SIZE);
                    case ARB -> ARBIndirectParameters.glMultiDrawElementsIndirectCountARB(drawMode, GL11C.GL_UNSIGNED_INT,
                            command, (long) index * Integer.BYTES, limits[index], COMMAND_SIZE);
                    case FIXED -> GL43C.glMultiDrawElementsIndirect(drawMode, GL11C.GL_UNSIGNED_INT, command, limits[index], COMMAND_SIZE);
                }
            }
        } finally {
            GL20C.glDisableVertexAttribArray(OFFSET_ATTRIBUTE);
            GL33C.glVertexAttribDivisor(OFFSET_ATTRIBUTE, 0);
            GL20C.glVertexAttrib3f(OFFSET_ATTRIBUTE, 0.0F, 0.0F, 0.0F);
            GL30C.glBindVertexArray(0);
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, 0);
            GL15C.glBindBuffer(GL43C.GL_DRAW_INDIRECT_BUFFER, 0);
            if (drawCount != GpuTerrainPipeline.DrawCount.FIXED) GL15C.glBindBuffer(ARBIndirectParameters.GL_PARAMETER_BUFFER_ARB, 0);
            BufferUploader.invalidate();
        }
    }

    static void writeIndices(BufferBuilder.RenderedBuffer source, ByteBuffer target, int vertexCount) {
        int count = source.indexCount();
        if (source.sequentialIndex()) {
            writeSequentialIndices(target, vertexCount);
        } else {
            ByteBuffer input = source.indexBuffer().order(ByteOrder.nativeOrder());
            VertexFormat.IndexType type = source.indexType();
            for (int i = 0; i < count; ++i) {
                int value = switch (type) {
                    case BYTE -> input.get(i) & 255;
                    case SHORT -> input.getShort(i * Short.BYTES) & 65535;
                    case INT -> input.getInt(i * Integer.BYTES);
                };
                if (value < 0 || value >= vertexCount) throw new IllegalArgumentException("Chunk index outside vertex slice: " + value);
                target.putInt(value);
            }
        }
    }

    private static void writeSequentialIndices(ByteBuffer target, int vertexCount) {
        for (int vertex = 0; vertex < vertexCount; vertex += 4) {
            target.putInt(vertex).putInt(vertex + 1).putInt(vertex + 2)
                    .putInt(vertex + 2).putInt(vertex + 3).putInt(vertex);
        }
    }

    private void ensureSequentialIndices(int indexCount) {
        int needed = Math.multiplyExact(indexCount, Integer.BYTES);
        if (needed <= this.sequentialIndexSize) return;
        if (needed > this.sequentialIndexCapacity) {
            int next = growBy(this.sequentialIndexCapacity, needed - this.sequentialIndexCapacity);
            this.sequentialIndexBuffer = growBuffer(this.sequentialIndexBuffer, this.sequentialIndexCapacity, next);
            this.sequentialIndexCapacity = next;
        }
        this.indices = ensureCapacity(this.indices, needed);
        this.indices.order(ByteOrder.nativeOrder()).clear();
        writeSequentialIndices(this.indices, indexCount / 6 * 4);
        this.indices.flip();
        clearErrors();
        try {
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, this.sequentialIndexBuffer);
            GL15C.glBufferSubData(GL15C.GL_ARRAY_BUFFER, 0L, this.indices);
            int error = GL11C.glGetError();
            if (error != GL11C.GL_NO_ERROR) {
                throw new IllegalStateException("Unable to upload shared sequential chunk indices (GL error 0x"
                        + Integer.toHexString(error) + ")");
            }
            this.sequentialIndexSize = needed;
        } finally {
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, 0);
        }
    }

    private void drawCommands(int drawMode, @Nullable Uniform offset, ByteBuffer commands, ByteBuffer offsets,
            int count, int elementBuffer) {
        if (count == 0) return;
        GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, elementBuffer);
        for (int i = 0; i < count; ++i) {
            int command = i * COMMAND_SIZE;
            int origin = i * OFFSET_SIZE;
            if (offset != null) {
                offset.set(offsets.getFloat(origin), offsets.getFloat(origin + 4), offsets.getFloat(origin + 8));
                offset.upload();
            }
            GL32C.glDrawElementsBaseVertex(drawMode, commands.getInt(command), GL11C.GL_UNSIGNED_INT,
                    (long) commands.getInt(command + 8) * Integer.BYTES, commands.getInt(command + 12));
        }
    }

    private void growIndices(int minimum) {
        int next = growBy(this.indexCapacity, minimum);
        this.indexBuffer = growBuffer(this.indexBuffer, this.indexCapacity, next);
        this.indexRanges.free(this.indexCapacity, next - this.indexCapacity);
        this.indexCapacity = next;
    }

    private void growVertices(int minimum) {
        int next = growBy(this.vertexCapacity, Math.addExact(minimum, VERTEX_STRIDE - 1));
        this.vertexBuffer = growBuffer(this.vertexBuffer, this.vertexCapacity, next);
        this.vertexRanges.free(this.vertexCapacity, next - this.vertexCapacity);
        this.vertexCapacity = next;
    }

    private static int createBuffer(int capacity) {
        clearErrors();
        int previous = GL11C.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
        int buffer = GL15C.glGenBuffers();
        boolean allocated = false;
        try {
            if (buffer == 0) throw new IllegalStateException("Unable to create chunk storage buffer");
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, buffer);
            GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, capacity, GL15C.GL_DYNAMIC_DRAW);
            int actualCapacity = GL15C.glGetBufferParameteri(GL15C.GL_ARRAY_BUFFER, GL15C.GL_BUFFER_SIZE);
            int error = GL11C.glGetError();
            if (actualCapacity != capacity || error != GL11C.GL_NO_ERROR) {
                throw new IllegalStateException("Unable to allocate " + capacity + " bytes for chunk storage (allocated "
                        + actualCapacity + ", GL error 0x" + Integer.toHexString(error) + ")");
            }
            allocated = true;
            return buffer;
        } finally {
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, previous);
            if (!allocated && buffer != 0) GL15C.glDeleteBuffers(buffer);
        }
    }

    private static int growBuffer(int previous, int capacity, int next) {
        int replacement = createBuffer(next);
        clearErrors();
        int previousRead = GL11C.glGetInteger(GL31C.GL_COPY_READ_BUFFER);
        int previousWrite = GL11C.glGetInteger(GL31C.GL_COPY_WRITE_BUFFER);
        boolean copied = false;
        try {
            GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, previous);
            GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, replacement);
            GL31C.glCopyBufferSubData(GL31C.GL_COPY_READ_BUFFER, GL31C.GL_COPY_WRITE_BUFFER, 0L, 0L, capacity);
            int error = GL11C.glGetError();
            if (error != GL11C.GL_NO_ERROR) throw new IllegalStateException("Unable to preserve chunk storage while growing buffer (GL error 0x" + Integer.toHexString(error) + ")");
            copied = true;
            return replacement;
        } finally {
            GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, previousRead);
            GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, previousWrite);
            if (copied) GL15C.glDeleteBuffers(previous);
            else GL15C.glDeleteBuffers(replacement);
        }
    }

    private static ByteBuffer ensureCapacity(ByteBuffer buffer, int needed) {
        if (needed <= buffer.capacity()) return buffer;
        int capacity = buffer.capacity();
        while (capacity < needed) capacity = Math.multiplyExact(capacity, 2);
        return MemoryUtil.memRealloc(buffer, capacity);
    }

    private static void clearErrors() {
        for (int i = 0; i < 16 && GL11C.glGetError() != GL11C.GL_NO_ERROR; ++i) {
            // Ignore errors from earlier renderer work; attribute errors to the operation below.
        }
    }

    private static int growBy(int current, int minimumFreeRange) {
        int next = current;
        while (next - current < minimumFreeRange) next = Math.multiplyExact(next, 2);
        return next;
    }

    private void checkOpen() {
        RenderSystem.assertOnRenderThread();
        if (this.closed) throw new IllegalStateException("Chunk arena is closed");
    }

    private void checkSlice(Slice slice) {
        if (slice.owner != this || slice.released) throw new IllegalArgumentException("Stale chunk slice");
    }

    @Override
    public void close() {
        RenderSystem.assertOnRenderThread();
        if (this.closed) return;
        this.closed = true;
        GL15C.glDeleteBuffers(this.commandBuffer);
        GL15C.glDeleteBuffers(this.vertexBuffer);
        GL15C.glDeleteBuffers(this.indexBuffer);
        GL15C.glDeleteBuffers(this.sequentialIndexBuffer);
        GL15C.glDeleteBuffers(this.offsetBuffer);
        GL30C.glDeleteVertexArrays(this.vertexArray);
        for (CommandBatch batch : this.layerCommands) batch.close();
        MemoryUtil.memFree(this.indices);
    }

    private void addCommand(CommandBatch batch, Slice slice, float x, float y, float z, boolean reverse) {
        this.checkSlice(slice);
        if (batch.commandCount >= batch.commandLimit) throw new IllegalStateException("Chunk command buffer is full");
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) {
            throw new IllegalArgumentException("Nonfinite chunk origin");
        }
        ByteBuffer commands = slice.sequentialIndex ? batch.sequentialCommands : batch.sortedCommands;
        ByteBuffer offsets = slice.sequentialIndex ? batch.sequentialOffsets : batch.sortedOffsets;
        int instance = slice.sequentialIndex ? batch.sequentialCommandCount++ : batch.sortedCommandCount++;
        offsets.putFloat(x).putFloat(y).putFloat(z);
        commands.putInt(slice.indexCount).putInt(1).putInt(slice.sequentialIndex ? 0 : slice.indexOffset / Integer.BYTES)
                .putInt(slice.vertexOffset / VERTEX_STRIDE).putInt(instance);
        ++batch.commandCount;
        batch.reverse |= reverse;
    }

    private static final class CommandBatch {
        private ByteBuffer sequentialCommands = MemoryUtil.memAlloc(INITIAL_COMMANDS * COMMAND_SIZE);
        private ByteBuffer sortedCommands = MemoryUtil.memAlloc(INITIAL_COMMANDS * COMMAND_SIZE);
        private ByteBuffer sequentialOffsets = MemoryUtil.memAlloc(INITIAL_COMMANDS * OFFSET_SIZE);
        private ByteBuffer sortedOffsets = MemoryUtil.memAlloc(INITIAL_COMMANDS * OFFSET_SIZE);
        private int commandLimit;
        private int commandCount;
        private int sequentialCommandCount;
        private int sortedCommandCount;
        private boolean reverse;
        private boolean finished;

        private void begin(int maxCommands) {
            if (maxCommands < 0) throw new IllegalArgumentException("Negative command count");
            int commandBytes = Math.multiplyExact(maxCommands, COMMAND_SIZE);
            int offsetBytes = Math.multiplyExact(maxCommands, OFFSET_SIZE);
            this.sequentialCommands = ensureCapacity(this.sequentialCommands, commandBytes);
            this.sortedCommands = ensureCapacity(this.sortedCommands, commandBytes);
            this.sequentialOffsets = ensureCapacity(this.sequentialOffsets, offsetBytes);
            this.sortedOffsets = ensureCapacity(this.sortedOffsets, offsetBytes);
            this.sequentialCommands.clear();
            this.sortedCommands.clear();
            this.sequentialOffsets.clear();
            this.sortedOffsets.clear();
            this.commandLimit = maxCommands;
            this.commandCount = 0;
            this.sequentialCommandCount = 0;
            this.sortedCommandCount = 0;
            this.reverse = false;
            this.finished = false;
        }

        private void add(Slice slice, float x, float y, float z, boolean reverse, ChunkBufferArena arena) {
            arena.addCommand(this, slice, x, y, z, reverse);
        }

        private void finish(boolean reverse) {
            if (this.finished) return;
            this.reverse |= reverse;
            if (this.reverse) {
                reverseRecords(this.sequentialCommands, this.sequentialOffsets, this.sequentialCommandCount);
                reverseRecords(this.sortedCommands, this.sortedOffsets, this.sortedCommandCount);
            }
            this.sequentialCommands.flip();
            this.sortedCommands.flip();
            this.sequentialOffsets.flip();
            this.sortedOffsets.flip();
            this.finished = true;
        }

        private static void reverseRecords(ByteBuffer commands, ByteBuffer offsets, int count) {
            for (int left = 0, right = count - 1; left < right; ++left, --right) {
                int leftCommand = left * COMMAND_SIZE;
                int rightCommand = right * COMMAND_SIZE;
                for (int byteIndex = 0; byteIndex < COMMAND_SIZE; ++byteIndex) {
                    byte value = commands.get(leftCommand + byteIndex);
                    commands.put(leftCommand + byteIndex, commands.get(rightCommand + byteIndex));
                    commands.put(rightCommand + byteIndex, value);
                }
                int leftOffset = left * OFFSET_SIZE;
                int rightOffset = right * OFFSET_SIZE;
                for (int byteIndex = 0; byteIndex < OFFSET_SIZE; ++byteIndex) {
                    byte value = offsets.get(leftOffset + byteIndex);
                    offsets.put(leftOffset + byteIndex, offsets.get(rightOffset + byteIndex));
                    offsets.put(rightOffset + byteIndex, value);
                }
            }
            for (int index = 0; index < count; ++index) {
                commands.putInt(index * COMMAND_SIZE + 4 * Integer.BYTES, index);
            }
        }

        private void close() {
            MemoryUtil.memFree(this.sequentialCommands);
            MemoryUtil.memFree(this.sortedCommands);
            MemoryUtil.memFree(this.sequentialOffsets);
            MemoryUtil.memFree(this.sortedOffsets);
        }
    }

    public static final class Slice {
        private final ChunkBufferArena owner;
        private final int vertexOffset;
        private final int vertexSize;
        private final int vertexBytes;
        private final int indexOffset;
        private final int indexSize;
        private final int indexCount;
        private final boolean sequentialIndex;
        private boolean released;

        private Slice(ChunkBufferArena owner, int vertexOffset, int vertexSize, int vertexBytes, int indexOffset, int indexSize,
                int indexCount, boolean sequentialIndex) {
            this.owner = owner;
            this.vertexOffset = vertexOffset;
            this.vertexSize = vertexSize;
            this.vertexBytes = vertexBytes;
            this.indexOffset = indexOffset;
            this.indexSize = indexSize;
            this.indexCount = indexCount;
            this.sequentialIndex = sequentialIndex;
        }

        public int indexCount() { return this.indexCount; }

        int topology() { return this.sequentialIndex ? 0 : 1; }

        void putGpuSlice(IntBuffer target) {
            if (this.released) throw new IllegalStateException("Stale GPU terrain slice");
            target.put(this.indexCount).put(this.sequentialIndex ? 0 : this.indexOffset / Integer.BYTES)
                    .put(this.vertexOffset / VERTEX_STRIDE).put(this.topology());
        }

    }

    static final class FreeRanges {
        private final List<Range> ranges = new ArrayList<>();

        int allocate(int size, int alignment) {
            if (size <= 0 || alignment <= 0) throw new IllegalArgumentException("Invalid arena allocation");
            for (int i = 0; i < this.ranges.size(); ++i) {
                Range range = this.ranges.get(i);
                long aligned = ((long) range.offset + alignment - 1) / alignment * alignment;
                int padding = (int) (aligned - range.offset);
                if ((long) padding + size > range.size) continue;
                int start = (int) aligned;
                int tail = range.size - padding - size;
                if (padding == 0) {
                    if (tail == 0) this.ranges.remove(i);
                    else this.ranges.set(i, new Range(start + size, tail));
                } else {
                    this.ranges.set(i, new Range(range.offset, padding));
                    if (tail > 0) this.ranges.add(i + 1, new Range(start + size, tail));
                }
                return start;
            }
            return -1;
        }

        void free(int offset, int size) {
            if (size < 0) throw new IllegalArgumentException("Negative arena range size");
            if (size == 0) return;
            if (offset < 0) throw new IllegalArgumentException("Negative arena offset");
            int end = Math.addExact(offset, size);
            int i = 0;
            while (i < this.ranges.size() && this.ranges.get(i).offset < offset) ++i;
            if ((i > 0 && this.ranges.get(i - 1).end() > offset)
                    || (i < this.ranges.size() && end > this.ranges.get(i).offset)) {
                throw new IllegalStateException("Overlapping free chunk ranges");
            }
            if (i > 0 && this.ranges.get(i - 1).end() == offset) {
                Range previous = this.ranges.remove(--i);
                offset = previous.offset;
            }
            if (i < this.ranges.size() && end == this.ranges.get(i).offset) {
                end = this.ranges.remove(i).end();
            }
            this.ranges.add(i, new Range(offset, end - offset));
        }
    }

    private record Range(int offset, int size) {
        int end() { return this.offset + this.size; }
    }
}
