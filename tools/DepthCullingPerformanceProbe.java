package net.minecraft.client.renderer.culling;

import com.mojang.math.Matrix4f;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import net.minecraft.core.BlockPos;

/** Headless frame cost and warmed allocation count; does not measure GPU FPS. */
public final class DepthCullingPerformanceProbe {
    private static volatile int sink;

    public static void main(String[] args) {
        Matrix4f view = new Matrix4f();
        view.setIdentity();
        Matrix4f projection = Matrix4f.perspective(70, 1.6F, 0.05F, 1024);
        ByteBuffer vertices = ByteBuffer.allocate(48).order(ByteOrder.nativeOrder());
        vertices.putFloat(0).putFloat(0).putFloat(16);
        vertices.putFloat(16).putFloat(0).putFloat(16);
        vertices.putFloat(16).putFloat(16).putFloat(16);
        vertices.putFloat(0).putFloat(16).putFloat(16);
        OcclusionMesh wall = OcclusionMesh.build(vertices, 4, 12);
        ByteBuffer terrainVertices = ByteBuffer.allocate(16 * 16 * 48).order(ByteOrder.nativeOrder());
        for (int z = 0; z < 16; ++z) {
            for (int x = 0; x < 16; ++x) {
                float y = 4 + (x * 3 + z * 5) % 8;
                terrainVertices.putFloat(x).putFloat(y).putFloat(z);
                terrainVertices.putFloat(x).putFloat(y).putFloat(z + 1);
                terrainVertices.putFloat(x + 1).putFloat(y).putFloat(z + 1);
                terrainVertices.putFloat(x + 1).putFloat(y).putFloat(z);
            }
        }
        OcclusionMesh terrain = OcclusionMesh.build(terrainVertices, 16 * 16 * 4, 12);
        float[] source = new float[2049 * 4];
        source[0] = -8; source[1] = -8; source[2] = -18;
        Frustum frustum = new Frustum(view, projection);
        frustum.prepare(0, 0, 0);
        int count = 1;
        for (int z = -32; z >= -1024; z -= 16)
            for (int y = -8; y <= 8; y += 16)
                for (int x = -128; x < 128; x += 16) {
                    if (!frustum.isRenderSectionVisible(new BlockPos(x, y, z))) continue;
                    source[count * 4] = x;
                    source[count * 4 + 1] = y;
                    source[count * 4 + 2] = z;
                    ++count;
                }
        ThreadMXBean memory = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        memory.setThreadAllocatedMemoryEnabled(true);
        long thread = Thread.currentThread().getId();
        boolean legacy = Boolean.getBoolean("depthCulling.legacy");
        for (String workload : new String[] {"open", "wall", "terrain"}) {
            DepthOcclusionCuller culler = new DepthOcclusionCuller();
            OcclusionMesh mesh = workload.equals("wall") ? wall : workload.equals("terrain") ? terrain : OcclusionMesh.EMPTY;
            int frames = workload.equals("terrain") ? 200 : 2000;
            for (int i = 0; i < frames; ++i) sink = frame(culler, view, projection, source, count, mesh, workload.equals("terrain"), legacy);
            int samples = Integer.getInteger("hotspot.samples", 7);
            long[] elapsed = new long[samples], bytes = new long[samples];
            int expected = sink;
            for (int sample = 0; sample < samples; ++sample) {
                long allocated = memory.getThreadAllocatedBytes(thread);
                long start = System.nanoTime();
                for (int i = 0; i < frames; ++i) sink = frame(culler, view, projection, source, count, mesh, workload.equals("terrain"), legacy);
                elapsed[sample] = System.nanoTime() - start;
                bytes[sample] = memory.getThreadAllocatedBytes(thread) - allocated;
                if (sink != expected) throw new AssertionError("Unstable visibility count for " + workload);
            }
            Arrays.sort(elapsed);
            Arrays.sort(bytes);
            System.out.printf("%s legacy=%s sections=%d visible=%d median-ms/frame=%.3f bytes/frame=%.1f samples=%d%n", workload, legacy, count, sink, elapsed[samples / 2] / (frames * 1e6), bytes[samples / 2] / (double) frames, samples);
        }
        meshBuild("wall", vertices, 4, memory, thread);
        meshBuild("terrain", terrainVertices, 16 * 16 * 4, memory, thread);
    }

    private static void meshBuild(String workload, ByteBuffer vertices, int count, ThreadMXBean memory, long thread) {
        int builds = 2000;
        for (int i = 0; i < builds; ++i) sink = OcclusionMesh.build(vertices, count, 12).rectangles.length;
        int samples = Integer.getInteger("hotspot.samples", 7);
        long[] elapsed = new long[samples], bytes = new long[samples];
        for (int sample = 0; sample < samples; ++sample) {
            long allocated = memory.getThreadAllocatedBytes(thread);
            long start = System.nanoTime();
            for (int i = 0; i < builds; ++i) sink = OcclusionMesh.build(vertices, count, 12).rectangles.length;
            elapsed[sample] = System.nanoTime() - start;
            bytes[sample] = memory.getThreadAllocatedBytes(thread) - allocated;
        }
        Arrays.sort(elapsed);
        Arrays.sort(bytes);
        System.out.printf("mesh-%s rectangles=%d median-us/build=%.3f bytes/build=%.1f samples=%d%n", workload, sink, elapsed[samples / 2] / (builds * 1e3), bytes[samples / 2] / (double) builds, samples);
    }

    private static int frame(DepthOcclusionCuller culler, Matrix4f view, Matrix4f projection, float[] source, int count, OcclusionMesh mesh, boolean terrain, boolean legacy) {
        culler.begin(view, projection, count);
        float[] origins = culler.sectionOrigins();
        System.arraycopy(source, 0, origins, 0, count * 4);
        culler.sortSections();
        int visible = 0, index;
        int candidates = legacy ? count : Math.min(count, 64);
        for (int candidate = 0; candidate < candidates && (index = culler.nextSection()) >= 0; ++candidate) {
            int offset = index * 4;
            float x = origins[offset], y = origins[offset + 1], z = origins[offset + 2];
            if (culler.isSectionVisible(x, y, z)) {
                if (legacy) ++visible;
                if (index == 0 || terrain && y < 0) culler.rasterize(mesh, x, y, z);
            }
        }
        if (!legacy) {
            for (int i = 0; i < count; ++i) {
                int offset = i * 4;
                if (culler.isSectionVisible(origins[offset], origins[offset + 1], origins[offset + 2])) ++visible;
            }
        }
        return visible;
    }
}
