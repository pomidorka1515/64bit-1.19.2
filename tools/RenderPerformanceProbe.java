package net.minecraft.client.renderer;

import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;
import com.sun.management.ThreadMXBean;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.management.ManagementFactory;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.world.phys.SectorVec3;
import sun.misc.Unsafe;

/** Headless real RenderChunk visibility path; supports the pre-fix classpath too. */
public final class RenderPerformanceProbe {
    private static volatile int sink;

    public static void main(String[] args) throws Throwable {
        var unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        var unsafe = (Unsafe) unsafeField.get(null);
        var originField = ChunkRenderDispatcher.RenderChunk.class.getDeclaredField("origin");
        originField.setAccessible(true);
        var memory = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        memory.setThreadAllocatedMemoryEnabled(true);
        Matrix4f identity = new Matrix4f();
        identity.setIdentity();
        MethodHandle update;
        try {
            update = MethodHandles.lookup().findVirtual(Frustum.class, "update", MethodType.methodType(void.class, Matrix4f.class, Matrix4f.class));
        } catch (NoSuchMethodException ignored) {
            update = null;
        }
        for (String workload : new String[] {"inside", "perspective"}) {
            Matrix4f projection = workload.equals("inside") ? Matrix4f.createScaleMatrix(0.002F, 0.002F, 0.002F) : Matrix4f.perspective(73.0D, 1.7F, 0.05F, 256.0F);
            Matrix4f view = identity.copy();
            if (workload.equals("perspective")) {
                view.multiply(Vector3f.YP.rotationDegrees(37));
                view.multiply(Vector3f.XP.rotationDegrees(19));
            }
            for (int bits : new int[] {0, 160, 1024}) {
                Int1088 base = bits == 0 ? Int1088.ZERO : Int1088.ONE.shiftLeftSaturated(bits);
                SectorVec3 position = SectorVec3.fromBlockAndFraction(base, 0.5, 128.5, base, 0.5);
                Camera camera =
                        new Camera() {
                            @Override
                            public SectorVec3 getExactPosition() {
                                return position;
                            }
                        };
                Frustum frustum = new Frustum(view, projection);
                frustum.prepare(camera);
                var chunks = new ChunkRenderDispatcher.RenderChunk[37 * 37 * 24];
                int index = 0;
                for (int z = -18; z <= 18; ++z)
                    for (int x = -18; x <= 18; ++x)
                        for (int y = -4; y < 20; ++y) {
                            var chunk = (ChunkRenderDispatcher.RenderChunk) unsafe.allocateInstance(ChunkRenderDispatcher.RenderChunk.class);
                            BlockPos origin = new BlockPos(base.add(Int1088.fromLong(x * 16L)), y * 16, base.add(Int1088.fromLong(z * 16L)));
                            originField.set(chunk, originField.getType() == BlockPos.MutableBlockPos.class ? origin.mutable() : origin);
                            chunks[index++] = chunk;
                        }
                for (int i = 0; i < 300; ++i) sink = cull(chunks, frustum);
                long allocated = memory.getThreadAllocatedBytes(Thread.currentThread().getId());
                long start = System.nanoTime();
                for (int i = 0; i < 300; ++i) sink = cull(chunks, frustum);
                System.out.printf(
                        "%s bits=%d sections=%d ms/cull=%.3f MB/cull=%.6f visible=%d%n", workload, bits, chunks.length, (System.nanoTime() - start) / 300e6, (memory.getThreadAllocatedBytes(Thread.currentThread().getId()) - allocated) / 300e6, sink);
                // Include per-frame preparation and tile classification; do not
                // measure only the repeated, already-classified frustum case.
                for (int i = 0; i < 300; ++i) {
                    frustum.prepare(camera);
                    sink = cull(chunks, frustum);
                }
                allocated = memory.getThreadAllocatedBytes(Thread.currentThread().getId());
                start = System.nanoTime();
                for (int i = 0; i < 300; ++i) {
                    frustum.prepare(camera);
                    sink = cull(chunks, frustum);
                }
                System.out.printf("%s bits=%d fresh-frame ms/cull=%.3f MB/cull=%.6f visible=%d%n", workload, bits, (System.nanoTime() - start) / 300e6, (memory.getThreadAllocatedBytes(Thread.currentThread().getId()) - allocated) / 300e6, sink);
                // Match LevelRenderer: rebuild the old implementation, update the
                // reusable implementation. Resolve the optional API outside timing.
                for (int i = 0; i < 300; ++i) {
                    frustum = update(frustum, update, view, projection);
                    frustum.prepare(camera);
                    sink = cull(chunks, frustum);
                }
                allocated = memory.getThreadAllocatedBytes(Thread.currentThread().getId());
                start = System.nanoTime();
                for (int i = 0; i < 300; ++i) {
                    frustum = update(frustum, update, view, projection);
                    frustum.prepare(camera);
                    sink = cull(chunks, frustum);
                }
                System.out.printf("%s bits=%d full-frame ms/cull=%.3f MB/cull=%.6f visible=%d%n", workload, bits, (System.nanoTime() - start) / 300e6, (memory.getThreadAllocatedBytes(Thread.currentThread().getId()) - allocated) / 300e6, sink);
            }
        }
    }

    private static Frustum update(Frustum frustum, MethodHandle update, Matrix4f view, Matrix4f projection) throws Throwable {
        if (update == null) return new Frustum(view, projection);
        update.invokeExact(frustum, view, projection);
        return frustum;
    }

    private static int cull(ChunkRenderDispatcher.RenderChunk[] chunks, Frustum frustum) {
        int count = 0;
        for (var chunk : chunks)
            if (chunk.isVisible(frustum))
                ++count;
        return count;
    }
}
