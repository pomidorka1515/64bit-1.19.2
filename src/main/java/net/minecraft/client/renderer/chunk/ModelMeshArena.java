package net.minecraft.client.renderer.chunk;

import com.mojang.blaze3d.vertex.BufferUploader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.IdentityHashMap;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.RenderType;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryUtil;

/** Append-only local-space model geometry. Parts are baked once per model lifetime. */
final class ModelMeshArena implements AutoCloseable {
    private static final int STRIDE = 9 * Integer.BYTES;
    private final IdentityHashMap<ModelPart, Mesh> meshes = new IdentityHashMap<>();
    private final int vao = GL30C.glGenVertexArrays();
    private int vertices, indices;
    private int vertexBytes, indexBytes, vertexCapacity, indexCapacity;

    Mesh mesh(ModelPart root) {
        Mesh mesh = this.meshes.get(root);
        if (mesh != null) return mesh;
        int[] counts = new int[2];
        count(root, counts);
        mesh = new Mesh(this.vertexBytes / STRIDE, this.indexBytes / Integer.BYTES, counts[1] / 4 * 6, new Part[counts[0]]);
        ByteBuffer vertexData = MemoryUtil.memAlloc(counts[1] * STRIDE).order(ByteOrder.nativeOrder());
        ByteBuffer indexData = MemoryUtil.memAlloc(mesh.indexCount * Integer.BYTES).order(ByteOrder.nativeOrder());
        try {
            bake(root, 0, mesh.parts, vertexData);
            for (int i = 0; i < counts[1]; i += 4) {
                indexData.putInt(i).putInt(i + 1).putInt(i + 2).putInt(i + 2).putInt(i + 3).putInt(i);
            }
            vertexData.flip();
            indexData.flip();
            int nextVertices = this.vertexBytes + vertexData.remaining();
            int nextIndices = this.indexBytes + indexData.remaining();
            if (nextVertices > this.vertexCapacity) {
                int capacity = growCapacity(nextVertices);
                this.vertices = grow(this.vertices, this.vertexBytes, capacity);
                this.vertexCapacity = capacity;
            }
            if (nextIndices > this.indexCapacity) {
                int capacity = growCapacity(nextIndices);
                this.indices = grow(this.indices, this.indexBytes, capacity);
                this.indexCapacity = capacity;
            }
            if (mesh.indexCount != 0) {
                GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, this.vertices);
                GL15C.glBufferSubData(GL31C.GL_COPY_WRITE_BUFFER, this.vertexBytes, vertexData);
                GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, this.indices);
                GL15C.glBufferSubData(GL31C.GL_COPY_WRITE_BUFFER, this.indexBytes, indexData);
            }
            this.vertexBytes = nextVertices;
            this.indexBytes = nextIndices;
            this.meshes.put(root, mesh);
            return mesh;
        } finally {
            GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, 0);
            GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, 0);
            MemoryUtil.memFree(vertexData);
            MemoryUtil.memFree(indexData);
        }
    }

    private static void count(ModelPart part, int[] counts) {
        ++counts[0];
        counts[1] += part.meshVertexCount();
        for (int i = 0; i < part.childCount(); ++i) count(part.childAt(i), counts);
    }

    private static int bake(ModelPart part, int id, Part[] parts, ByteBuffer data) {
        int start = data.position();
        part.writeMesh(data, id);
        float minX = Float.POSITIVE_INFINITY, minY = minX, minZ = minX;
        float maxX = Float.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        for (int at = start; at < data.position(); at += STRIDE) {
            float x = data.getFloat(at), y = data.getFloat(at + 4), z = data.getFloat(at + 8);
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }
        int end = id + 1;
        for (int i = 0; i < part.childCount(); ++i) end = bake(part.childAt(i), end, parts, data);
        parts[id] = new Part(part, end, part.meshVertexCount() != 0, minX, minY, minZ, maxX, maxY, maxZ);
        return end;
    }

    private static int growCapacity(int used) {
        return Math.max(4096, Math.multiplyExact(Integer.highestOneBit(used - 1), 2));
    }

    private static int grow(int old, int used, int capacity) {
        int next = GL15C.glGenBuffers();
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, next);
        GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, capacity, GL15C.GL_STATIC_DRAW);
        if (old != 0) {
            GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, old);
            GL31C.glCopyBufferSubData(GL31C.GL_COPY_READ_BUFFER, GL31C.GL_COPY_WRITE_BUFFER, 0, 0, used);
            GL15C.glDeleteBuffers(old);
        }
        return next;
    }

    void bind(int visibleIndices) {
        BufferUploader.invalidate();
        GL30C.glBindVertexArray(this.vao);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, this.vertices);
        GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, this.indices);
        for (int attribute = 0; attribute < 5; ++attribute) GL20C.glEnableVertexAttribArray(attribute);
        GL20C.glVertexAttribPointer(0, 3, GL11C.GL_FLOAT, false, STRIDE, 0L);
        GL20C.glVertexAttribPointer(1, 2, GL11C.GL_FLOAT, false, STRIDE, 12L);
        GL20C.glVertexAttribPointer(2, 3, GL11C.GL_FLOAT, false, STRIDE, 20L);
        GL30C.glVertexAttribIPointer(3, 1, GL11C.GL_UNSIGNED_INT, STRIDE, 32L);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, visibleIndices);
        GL30C.glVertexAttribIPointer(4, 1, GL11C.GL_UNSIGNED_INT, Integer.BYTES, 0L);
        GL33C.glVertexAttribDivisor(4, 1);
    }

    static void unbind() {
        GL30C.glBindVertexArray(0);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, 0);
        BufferUploader.invalidate();
    }

    @Override
    public void close() {
        GL30C.glDeleteVertexArrays(this.vao);
        GL15C.glDeleteBuffers(this.vertices);
        GL15C.glDeleteBuffers(this.indices);
        this.meshes.clear();
    }

    record Part(ModelPart model, int end, boolean hasMesh, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {}

    static final class Mesh {
        final int baseVertex, firstIndex, indexCount;
        final Part[] parts;
        final IdentityHashMap<RenderType, GpuModelBatch.Bin> bins = new IdentityHashMap<>();

        Mesh(int baseVertex, int firstIndex, int indexCount, Part[] parts) {
            this.baseVertex = baseVertex;
            this.firstIndex = firstIndex;
            this.indexCount = indexCount;
            this.parts = parts;
        }
    }
}
