package net.minecraft.client.renderer.chunk;

import com.mojang.math.Matrix4f;
import java.nio.IntBuffer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.SectorVec3;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.system.MemoryUtil;

/** Only consumes completed, matching Hi-Z snapshots. Never waits for the GPU on the render thread. */
final class BlockEntityVisibility implements AutoCloseable {
    private final int[] buffers = new int[3];
    private final long[] fences = new long[this.buffers.length];
    private final long[] epochs = new long[this.buffers.length];
    private final int words;
    private final Matrix4f viewProjection = new Matrix4f();
    private SectorVec3 camera;
    private Frustum frustum;
    private long frustumVersion;
    private IntBuffer hidden;
    private int width, height, head, pending;
    private long revision, epoch;
    private boolean valid;

    BlockEntityVisibility(int slots) {
        this.words = (slots + 31) / 32;
    }

    long bytes() {
        return (long) this.words * Integer.BYTES;
    }

    boolean prepare(long revision, SectorVec3 camera, Frustum frustum, Matrix4f viewProjection, int width, int height) {
        if (this.hidden == null) {
            this.hidden = MemoryUtil.memAllocInt(this.words);
            GL15C.glGenBuffers(this.buffers);
            for (int buffer : this.buffers) {
                GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, buffer);
                GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, this.bytes(), GL15C.GL_STREAM_READ);
            }
            GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, 0);
        }
        if (revision != this.revision || !camera.equals(this.camera) || frustum != this.frustum || frustum.version() != this.frustumVersion || !viewProjection.equals(this.viewProjection)
                || width != this.width || height != this.height) {
            this.valid = false;
            ++this.epoch;
            this.revision = revision;
            this.camera = camera;
            this.frustum = frustum;
            this.frustumVersion = frustum.version();
            this.viewProjection.load(viewProjection);
            this.width = width;
            this.height = height;
        }
        this.collect();
        // With an unchanged view and depth seed, one valid snapshot is enough.
        return !this.valid && this.pending < this.buffers.length;
    }

    void collect() {
        while (this.pending != 0) {
            long fence = this.fences[this.head];
            int state = GL32C.glClientWaitSync(fence, 0, 0);
            if (state == GL32C.GL_TIMEOUT_EXPIRED) break;
            if ((state == GL32C.GL_ALREADY_SIGNALED || state == GL32C.GL_CONDITION_SATISFIED) && this.epochs[this.head] == this.epoch) {
                GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, this.buffers[this.head]);
                GL15C.glGetBufferSubData(GL31C.GL_COPY_READ_BUFFER, 0, this.hidden);
                GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, 0);
                this.valid = true;
            }
            GL32C.glDeleteSync(fence);
            this.fences[this.head] = 0;
            this.head = (this.head + 1) % this.buffers.length;
            --this.pending;
        }
    }

    void invalidate() {
        if (this.valid || this.pending != 0) {
            this.valid = false;
            ++this.epoch;
        }
    }

    void submit(int source) {
        int tail = (this.head + this.pending) % this.buffers.length;
        GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, source);
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, this.buffers[tail]);
        GL31C.glCopyBufferSubData(GL31C.GL_COPY_READ_BUFFER, GL31C.GL_COPY_WRITE_BUFFER, 0, 0, this.bytes());
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, 0);
        GL15C.glBindBuffer(GL31C.GL_COPY_READ_BUFFER, 0);
        this.epochs[tail] = this.epoch;
        this.fences[tail] = GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        if (this.fences[tail] != 0) ++this.pending;
    }

    boolean hidden(int slot) {
        return this.valid && (this.hidden.get(slot >> 5) & 1 << (slot & 31)) != 0;
    }

    @Override
    public void close() {
        for (long fence : this.fences) if (fence != 0) GL32C.glDeleteSync(fence);
        GL15C.glDeleteBuffers(this.buffers);
        MemoryUtil.memFree(this.hidden);
    }
}
