package net.minecraft.client.renderer.chunk;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

class ChunkBufferArenaTest {
    @Test
    void terrainBoundsIncludeMeshOverhangsAndTheNominalSection() throws Exception {
        BufferBuilder builder = new BufferBuilder(128);
        try {
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            builder.vertex(-0.25, 0, 0).endVertex();
            builder.vertex(3, 0, 17).endVertex();
            builder.vertex(3, 17.5, 17).endVertex();
            builder.vertex(-0.25, 17.5, 0).endVertex();
            BufferBuilder.RenderedBuffer mesh = builder.end();
            try {
                assertEquals(new TerrainMeshBounds(-0.25F, 0, 0, 16, 17.5F, 17), TerrainMeshBounds.SECTION.include(mesh));
            } finally {
                mesh.release();
            }
        } finally {
            freeBuilder(builder);
        }
    }

    @Test
    void fragmentedAllocationsAndGrowthCoalesceWithoutOverlappingLiveRanges() {
        ChunkBufferArena.FreeRanges ranges = new ChunkBufferArena.FreeRanges();
        int capacity = 4096;
        ranges.free(0, capacity);
        List<int[]> live = new ArrayList<>();
        Random random = new Random(78243);
        for (int i = 0; i < 10000; ++i) {
            if (!live.isEmpty() && random.nextBoolean()) {
                int[] range = live.remove(random.nextInt(live.size()));
                ranges.free(range[0], range[1]);
            } else {
                int size = (random.nextInt(12) + 1) * 4;
                int alignment = new int[] {4, 16, 32}[random.nextInt(3)];
                int offset = ranges.allocate(size, alignment);
                if (offset < 0) {
                    ranges.free(capacity, capacity);
                    capacity *= 2;
                    offset = ranges.allocate(size, alignment);
                }
                assertTrue(offset >= 0 && offset + size <= capacity);
                assertEquals(0, offset % alignment);
                for (int[] range : live) {
                    assertTrue(offset + size <= range[0] || offset >= range[0] + range[1]);
                }
                live.add(new int[] {offset, size});
            }
        }
        for (int[] range : live) ranges.free(range[0], range[1]);
        assertEquals(0, ranges.allocate(capacity, 32));
        assertEquals(-1, ranges.allocate(4, 4));
    }

    @Test
    void allocatorRejectsDoubleFreeAndSupportsNonPowerOfTwoAlignment() {
        ChunkBufferArena.FreeRanges ranges = new ChunkBufferArena.FreeRanges();
        ranges.free(5, 100);
        assertEquals(24, ranges.allocate(12, 24));
        ranges.free(24, 12);
        assertThrows(IllegalStateException.class, () -> ranges.free(24, 12));
        assertEquals(5, ranges.allocate(100, 1));
    }

    @Test
    void sequentialAndSortedIndicesKeepQuadTopologyAcrossAllIndexWidths() throws Exception {
        BufferBuilder builder = new BufferBuilder(128);
        try {
            for (int quads : new int[] {1, 42, 43, 10922, 10923}) {
                for (boolean sorted : new boolean[] {false, true}) {
                    builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
                    for (int quad = 0; quad < quads; ++quad) {
                        for (int vertex = 0; vertex < 4; ++vertex) builder.vertex(quad, vertex & 1, vertex >> 1).endVertex();
                    }
                    if (sorted) builder.setQuadSortOrigin(-1, 0, 0);
                    BufferBuilder.SortState state = sorted ? builder.getSortState() : null;
                    BufferBuilder.RenderedBuffer source = builder.end();
                    try {
                        checkIndices(source, quads, sorted);
                    } finally {
                        source.release();
                    }
                    if (sorted) {
                        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
                        builder.restoreSortState(state);
                        builder.setQuadSortOrigin(-1, 0, 0);
                        BufferBuilder.RenderedBuffer resort = builder.end();
                        try {
                            assertTrue(resort.indexOnly());
                            checkIndices(resort, quads, true);
                        } finally {
                            resort.release();
                        }
                    }
                }
            }
        } finally {
            freeBuilder(builder);
        }
    }

    @Test
    void invalidIndicesAreRejectedBeforeGpuUpload() throws Exception {
        BufferBuilder builder = new BufferBuilder(128);
        try {
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            for (int i = 0; i < 4; ++i) builder.vertex(i, 0, 0).endVertex();
            builder.setQuadSortOrigin(0, 0, 0);
            BufferBuilder.RenderedBuffer source = builder.end();
            try {
                source.indexBuffer().put(0, (byte) 255);
                assertThrows(IllegalArgumentException.class,
                        () -> ChunkBufferArena.writeIndices(source, ByteBuffer.allocate(24), 4));
            } finally {
                source.release();
            }
        } finally {
            freeBuilder(builder);
        }
    }

    private static void checkIndices(BufferBuilder.RenderedBuffer source, int quads, boolean sorted) {
        ByteBuffer actual = ByteBuffer.allocate(source.indexCount() * Integer.BYTES).order(ByteOrder.nativeOrder());
        ChunkBufferArena.writeIndices(source, actual, quads * 4);
        actual.flip();
        for (int i = 0; i < quads; ++i) {
            int vertex = (sorted ? quads - i - 1 : i) * 4;
            for (int index : new int[] {0, 1, 2, 2, 3, 0}) assertEquals(vertex + index, actual.getInt());
        }
        assertFalse(actual.hasRemaining());
    }

    static void freeBuilder(BufferBuilder builder) throws Exception {
        Field buffer = BufferBuilder.class.getDeclaredField("buffer");
        buffer.setAccessible(true);
        MemoryUtil.memFree((ByteBuffer) buffer.get(builder));
    }
}
