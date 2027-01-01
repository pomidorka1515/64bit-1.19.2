package com.mojang.blaze3d.vertex;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.math.Vector4f;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

class VertexConsumerBulkAllocationTest {
    private static BakedQuad quad() {
        int[] data = new int[32];
        for (int i = 0; i < 4; i++) {
            data[i * 8] = Float.floatToRawIntBits(i + 0.25F);
            data[i * 8 + 1] = Float.floatToRawIntBits(i - 0.5F);
            data[i * 8 + 2] = Float.floatToRawIntBits(-i);
            data[i * 8 + 3] = 0xff123456;
            data[i * 8 + 4] = Float.floatToRawIntBits(i / 4.0F);
            data[i * 8 + 5] = Float.floatToRawIntBits(1 - i / 4.0F);
        }
        return new BakedQuad(data, -1, Direction.UP, null, true);
    }

    @Test
    void emittedVerticesMatchReferenceAndSnapshotInputsAcrossCallbacks() {
        PoseStack pose = new PoseStack();
        pose.translate(1.25, -3.5, 7);
        pose.scale(2, 3, 4);
        BakedQuad quad = quad();
        for (boolean multiply : new boolean[] {false, true}) {
            float[] brightness = {0.25F, 0.5F, 0.75F, 1};
            int[] lights = {1, 2, 3, 4};
            List<float[]> emitted = new ArrayList<>();
            Sink sink = new Sink() {
                public void vertex(float x, float y, float z, float r, float g, float b, float a, float u, float v, int overlay, int light, float nx, float ny, float nz) {
                    emitted.add(new float[] {x, y, z, r, g, b, a, u, v, overlay, light, nx, ny, nz});
                    // A wrapper can trigger another render and reuse the input
                    // arrays. Values for the remaining vertices must not change.
                    java.util.Arrays.fill(brightness, -99);
                    java.util.Arrays.fill(lights, -99);
                    if (emitted.size() == 1) {
                        new Sink().putBulkData(pose.last(), quad, brightness, 1, 1, 1, lights, 0, true);
                    }
                }
            };
            sink.putBulkData(pose.last(), quad, brightness, 0.7F, 0.8F, 0.9F, lights, 42, multiply);
            assertEquals(4, emitted.size());
            for (int i = 0; i < 4; i++) {
                int[] data = quad.getVertices();
                Vector4f position = new Vector4f(Float.intBitsToFloat(data[i * 8]), Float.intBitsToFloat(data[i * 8 + 1]), Float.intBitsToFloat(data[i * 8 + 2]), 1);
                position.transform(pose.last().pose());
                int color = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? data[i * 8 + 3] : Integer.reverseBytes(data[i * 8 + 3]);
                float brightnessValue = (i + 1) / 4.0F;
                float r = multiply ? (color & 255) / 255.0F * brightnessValue * 0.7F : brightnessValue * 0.7F;
                float g = multiply ? (color >>> 8 & 255) / 255.0F * brightnessValue * 0.8F : brightnessValue * 0.8F;
                float b = multiply ? (color >>> 16 & 255) / 255.0F * brightnessValue * 0.9F : brightnessValue * 0.9F;
                var normal = pose.last().normal();
                assertArrayEquals(new float[] {position.x(), position.y(), position.z(), r, g, b, 1, Float.intBitsToFloat(data[i * 8 + 4]), Float.intBitsToFloat(data[i * 8 + 5]), 42, i + 1, normal.transformX(0, 1, 0), normal.transformY(0, 1, 0), normal.transformZ(0, 1, 0)}, emitted.get(i));
            }
        }
    }

    @Test
    void invalidLightingArraysFailBeforeEmittingVertices() {
        Sink sink = new Sink();
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> sink.putBulkData(new PoseStack().last(), quad(), new float[3], 1, 1, 1, new int[4], 0, true));
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> sink.putBulkData(new PoseStack().last(), quad(), new float[4], 1, 1, 1, new int[3], 0, true));
        assertEquals(0, sink.checksum);
    }

    @Test
    void translationOnlyBulkPathNeedsNoPoseAndLooksUpFaceNormal() {
        BakedQuad quad = quad();
        int[] data = quad.getVertices();
        int[] vertices = {0};
        Sink sink = new Sink() {
            @Override
            public void vertex(float x, float y, float z, float r, float g, float b, float a, float u, float v, int overlay, int light, float nx, float ny, float nz) {
                int offset = vertices[0]++ * 8;
                assertEquals(Float.intBitsToFloat(data[offset]) + 5.25F, x);
                assertEquals(Float.intBitsToFloat(data[offset + 1]) + 6.5F, y);
                assertEquals(Float.intBitsToFloat(data[offset + 2]) + 11.125F, z);
                assertEquals(0, nx);
                assertEquals(1, ny);
                assertEquals(0, nz);
            }
        };
        float[] brightness = {1, 1, 1, 1};
        int[] lights = {1, 2, 3, 4};
        sink.putBulkData(quad, 5, 7, 11, 0.25F, -0.5F, 0.125F, brightness, 1, 1, 1, lights, 0, false);
        assertEquals(4, vertices[0]);
    }

    @Test
    void bulkAllocation() {
        Sink sink = new Sink();
        PoseStack pose = new PoseStack();
        BakedQuad quad = quad();
        float[] brightness = {0.25F, 0.5F, 0.75F, 1};
        int[] lights = {1, 2, 3, 4};
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        bean.setThreadAllocatedMemoryEnabled(true);
        for (boolean uniform : new boolean[] {true, false}) {
            for (int i = 0; i < 100000; i++) emit(sink, pose, quad, brightness, lights, uniform);
            long before = bean.getThreadAllocatedBytes(Thread.currentThread().getId());
            for (int i = 0; i < 100000; i++) emit(sink, pose, quad, brightness, lights, uniform);
            long bytes = bean.getThreadAllocatedBytes(Thread.currentThread().getId()) - before;
            System.out.println("bulk uniform=" + uniform + ": " + bytes / 100000.0 + " B/quad; checksum=" + sink.checksum);
            // Generous allowance for tiered compilation; the old implementation
            // allocated at least 128 bytes per quad after warmup.
            assertTrue(bytes < 32L * 100000, "Temporary bulk-render allocations returned: " + bytes);
        }
    }

    private static void emit(Sink sink, PoseStack pose, BakedQuad quad, float[] brightness, int[] lights, boolean uniform) {
        if (uniform) sink.putBulkData(pose.last(), quad, 0.7F, 0.8F, 0.9F, 15728880, 42);
        else sink.putBulkData(pose.last(), quad, brightness, 0.7F, 0.8F, 0.9F, lights, 42, true);
    }

    static class Sink implements VertexConsumer {
        long checksum;
        public VertexConsumer vertex(double x, double y, double z) { return this; }
        public VertexConsumer color(int r, int g, int b, int a) { return this; }
        public VertexConsumer uv(float u, float v) { return this; }
        public VertexConsumer overlayCoords(int u, int v) { return this; }
        public VertexConsumer uv2(int u, int v) { return this; }
        public VertexConsumer normal(float x, float y, float z) { return this; }
        public void endVertex() {}
        public void defaultColor(int r, int g, int b, int a) {}
        public void unsetDefaultColor() {}
        public void vertex(float x, float y, float z, float r, float g, float b, float a, float u, float v, int overlay, int light, float nx, float ny, float nz) {
            checksum += Float.floatToRawIntBits(x) + (long) Float.floatToRawIntBits(r) + light;
        }
    }
}
