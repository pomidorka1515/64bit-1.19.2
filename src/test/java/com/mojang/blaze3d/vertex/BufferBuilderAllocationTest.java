package com.mojang.blaze3d.vertex;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.Arrays;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.lwjgl.system.MemoryUtil;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class BufferBuilderAllocationTest {
    private static final Field BUFFER = field(BufferBuilder.class, "buffer");
    private static final Field DRAW_STATE = field(BufferBuilder.RenderedBuffer.class, "drawState");
    private static volatile BufferBuilder.RenderedBuffer escaped;
    private static volatile long checksum;

    @Test
    void translationOnlyBulkWritesAllocateNothingPerQuad() {
        Assumptions.assumeTrue(ManagementFactory.getThreadMXBean() instanceof ThreadMXBean);
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        int[] data = new int[32];
        for (int vertex = 0; vertex < 4; ++vertex) {
            data[vertex * 8] = Float.floatToRawIntBits(vertex * 0.25F);
            data[vertex * 8 + 1] = Float.floatToRawIntBits(vertex & 1);
            data[vertex * 8 + 2] = Float.floatToRawIntBits(vertex >>> 1);
            data[vertex * 8 + 3] = 0xffabcdef;
        }
        BakedQuad quad = new BakedQuad(data, -1, Direction.WEST, null, true);
        float[] brightness = {1, 0.75F, 0.5F, 0.25F};
        int[] lights = {0, 0x12345678, -1, 0x80000000};
        BufferBuilder builder = new BufferBuilder(700000);
        try {
            long thread = Thread.currentThread().getId();
            for (VertexFormat format : new VertexFormat[] {DefaultVertexFormat.BLOCK, DefaultVertexFormat.NEW_ENTITY}) {
                for (int warmup = 0; warmup < 20; ++warmup) {
                    emitTranslated(builder, format, quad, brightness, lights, 8192);
                }
                for (int count : new int[] {1, 4096, 24576}) {
                    long minimum = Long.MAX_VALUE;
                    for (int trial = 0; trial < 5; ++trial) {
                        builder.begin(VertexFormat.Mode.QUADS, format);
                        long before = bean.getThreadAllocatedBytes(thread);
                        writeTranslated(builder, quad, brightness, lights, count);
                        long allocated = bean.getThreadAllocatedBytes(thread) - before;
                        minimum = Math.min(minimum, allocated);
                        // Keep the writes observable, outside the measured interval.
                        checksum += buffer(builder).getInt((count - 1) * format.getVertexSize() * 4);
                        builder.end().release();
                    }
                    assertEquals(0, minimum, "translation-only bulk allocations: quads=" + count + ", format=" + format);
                }
            }
        } finally {
            MemoryUtil.memFree(buffer(builder));
        }
    }

    private static void emitTranslated(BufferBuilder builder, VertexFormat format, BakedQuad quad, float[] brightness, int[] lights, int count) {
        builder.begin(VertexFormat.Mode.QUADS, format);
        writeTranslated(builder, quad, brightness, lights, count);
        builder.end().release();
    }

    private static void writeTranslated(BufferBuilder builder, BakedQuad quad, float[] brightness, int[] lights, int count) {
        for (int i = 0; i < count; ++i) {
            builder.putBulkData(quad, i & 15, i >>> 4 & 15, i >>> 8 & 15, -0.125F, 0.0F, 0.25F, brightness, 0.3F, 0.7F, 0.9F, lights, -1, (i & 1) == 0);
        }
    }

    @Test
    void uploadUsesNativeRangesWithoutPublicSnapshotOrViewAllocations() throws Exception {
        int[] nativeUploads = {0};
        try (InputStream input = VertexBuffer.class.getResourceAsStream("VertexBuffer.class")) {
            assertNotNull(input);
            new ClassReader(input).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    if (!name.equals("upload") && !name.equals("uploadVertexBuffer") && !name.equals("uploadIndexBuffer")) return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
                            if (owner.equals("com/mojang/blaze3d/vertex/BufferBuilder$RenderedBuffer")) {
                                assertNotEquals("drawState", name);
                                assertNotEquals("vertexBuffer", name);
                                assertNotEquals("indexBuffer", name);
                            }
                            if (owner.equals("com/mojang/blaze3d/systems/RenderSystem") && name.equals("glBufferData")) {
                                assertEquals("(IJJI)V", descriptor);
                                nativeUploads[0]++;
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        assertEquals(2, nativeUploads[0]);
    }

    @Test
    void steadyStateEndAllocationsAreIndependentOfBatchSizeAndSorting() {
        Assumptions.assumeTrue(ManagementFactory.getThreadMXBean() instanceof ThreadMXBean);
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        long thread = Thread.currentThread().getId();
        long wrapperBytes = -1;
        for (int quads : new int[] {1, 255, 16385}) {
            for (boolean sorted : new boolean[] {false, true}) {
                BufferBuilder builder = new BufferBuilder((quads * 72 + 128) / 6);
                try {
                    int iterations = quads > 1024 ? 10 : 2000;
                    probe(builder, quads, sorted, Math.max(100, iterations));
                    long minimum = Long.MAX_VALUE;
                    for (int trial = 0; trial < 3; trial++) {
                        long before = bean.getThreadAllocatedBytes(thread);
                        checksum = probe(builder, quads, sorted, iterations);
                        minimum = Math.min(minimum, bean.getThreadAllocatedBytes(thread) - before);
                    }
                    long bytes = minimum / iterations;
                    if (wrapperBytes < 0) wrapperBytes = bytes;
                    assertEquals(wrapperBytes, bytes, "end() must allocate only its escaping wrapper: quads=" + quads + ", sorted=" + sorted);
                    assertTrue(bytes <= 64, "Unexpected per-batch metadata allocation: " + bytes);
                } finally {
                    MemoryUtil.memFree(buffer(builder));
                }
            }
        }
    }

    @Test
    void metadataAndNativeRangesDoNotMaterializeDrawState() throws Exception {
        BufferBuilder builder = new BufferBuilder(256);
        try {
            emit(builder, 3, true);
            BufferBuilder.RenderedBuffer batch = builder.end();
            assertNull(DRAW_STATE.get(batch));
            assertFalse(batch.isEmpty());
            assertSame(DefaultVertexFormat.POSITION, batch.format());
            assertEquals(18, batch.indexCount());
            assertSame(VertexFormat.Mode.QUADS, batch.mode());
            assertSame(VertexFormat.IndexType.BYTE, batch.indexType());
            assertFalse(batch.indexOnly());
            assertFalse(batch.sequentialIndex());
            assertEquals(batch.vertexBuffer().remaining(), batch.vertexBufferSize());
            assertEquals(MemoryUtil.memAddress(batch.vertexBuffer()), batch.vertexBufferAddress());
            assertEquals(batch.indexBuffer().remaining(), batch.indexBufferSize());
            assertEquals(MemoryUtil.memAddress(batch.indexBuffer()), batch.indexBufferAddress());
            assertNull(DRAW_STATE.get(batch));

            BufferBuilder.DrawState state = batch.drawState();
            assertSame(state, batch.drawState());
            assertEquals(new BufferBuilder.DrawState(DefaultVertexFormat.POSITION, 12, 18, VertexFormat.Mode.QUADS, VertexFormat.IndexType.BYTE, false, false), state);
            batch.release();
            emit(builder, 1, false);
            BufferBuilder.RenderedBuffer next = builder.end();
            assertNotSame(batch, next);
            assertThrows(IllegalStateException.class, batch::release);
            assertSame(state, batch.drawState());
            next.release();
        } finally {
            MemoryUtil.memFree(buffer(builder));
        }
    }

    @Test
    void nativeRangesFollowBackingBufferGrowthAndIndexOnlyRestores() {
        BufferBuilder builder = new BufferBuilder(64);
        try {
            emit(builder, 1, true);
            BufferBuilder.SortState sort = builder.getSortState();
            BufferBuilder.RenderedBuffer first = builder.end();
            byte[] expected = new byte[first.indexBufferSize()];
            first.indexBuffer().get(expected);

            emit(builder, 16385, false);
            BufferBuilder.RenderedBuffer large = builder.end();
            assertEquals(MemoryUtil.memAddress(buffer(builder)), first.vertexBufferAddress());
            assertEquals(first.vertexBufferAddress() + first.vertexBufferSize(), first.indexBufferAddress());
            assertArrayEquals(expected, bytesAt(first.indexBufferAddress(), first.indexBufferSize()));

            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            builder.restoreSortState(sort);
            builder.setQuadSortOrigin(4, 5, 6);
            BufferBuilder.RenderedBuffer indices = builder.end();
            assertTrue(indices.indexOnly());
            assertEquals(indices.vertexBufferAddress(), indices.indexBufferAddress());
            assertEquals(MemoryUtil.memAddress(indices.indexBuffer()), indices.indexBufferAddress());
            assertArrayEquals(expected, bytesAt(indices.indexBufferAddress(), indices.indexBufferSize()));
            large.release();
            first.release();
            indices.release();
        } finally {
            MemoryUtil.memFree(buffer(builder));
        }
    }

    private static byte[] bytesAt(long address, int size) {
        byte[] result = new byte[size];
        MemoryUtil.memByteBuffer(address, size).get(result);
        return result;
    }

    private static Field field(Class<?> owner, String name) {
        try {
            Field result = owner.getDeclaredField(name);
            result.setAccessible(true);
            return result;
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private static ByteBuffer buffer(BufferBuilder builder) {
        try {
            return (ByteBuffer) BUFFER.get(builder);
        } catch (IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
    }

    private static void emit(BufferBuilder builder, int quads, boolean sorted) {
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        for (int quad = 0; quad < quads; quad++) {
            float x = (quad * 31 % 127) - 63;
            for (int vertex = 0; vertex < 4; vertex++) {
                builder.vertex(x, vertex & 1, vertex >>> 1).endVertex();
            }
        }
        if (sorted) builder.setQuadSortOrigin(3, -2, 1);
    }

    // Headless allocation diagnostic. Run against either this tree or its
    // original classes first on the classpath; never materialize public views or
    // DrawState here. The volatile escape prevents scalar replacement of end().
    public static void main(String[] args) {
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (!bean.isThreadAllocatedMemorySupported()) throw new IllegalStateException("Allocation counters unavailable");
        bean.setThreadAllocatedMemoryEnabled(true);
        long thread = Thread.currentThread().getId();
        for (int count : new int[] {1, 43, 255, 1024, 16385}) {
            for (boolean sorted : new boolean[] {false, true}) {
                BufferBuilder builder = new BufferBuilder((count * (48 + 24) + 128) / 6);
                try {
                    int iterations = Math.max(50, 100000 / count);
                    probe(builder, count, sorted, Math.max(200, iterations));
                    long[] times = new long[5];
                    long[] allocations = new long[5];
                    for (int trial = 0; trial < times.length; trial++) {
                        long before = bean.getThreadAllocatedBytes(thread);
                        long start = System.nanoTime();
                        checksum = probe(builder, count, sorted, iterations);
                        times[trial] = System.nanoTime() - start;
                        allocations[trial] = bean.getThreadAllocatedBytes(thread) - before;
                    }
                    Arrays.sort(times);
                    Arrays.sort(allocations);
                    System.out.printf("quads=%d sorted=%s bytes_per_batch=%.2f ns_per_batch=%.2f checksum=%d%n", count, sorted, allocations[2] / (double) iterations, times[2] / (double) iterations, checksum);
                } finally {
                    MemoryUtil.memFree(buffer(builder));
                }
            }
        }
    }

    private static long probe(BufferBuilder builder, int quads, boolean sorted, int iterations) {
        long result = 0;
        ByteBuffer data = buffer(builder);
        for (int i = 0; i < iterations; i++) {
            emit(builder, quads, sorted);
            BufferBuilder.RenderedBuffer batch = builder.end();
            escaped = batch;
            result += data.getInt(0);
            if (sorted) result += data.get(quads * 48) & 255;
            batch.release();
        }
        return result;
    }
}
