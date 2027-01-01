package net.minecraft.client.renderer.chunk;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.CameraRelativePosition;
import net.minecraft.client.renderer.ChunkBufferBuilderPack;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.OcclusionMesh;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.SectorVec3;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

class ChunkUploadLifecycleTest {
    @Test
    void staleSortUploadsReleaseTheirCpuBufferWithoutTouchingGlOrNewGeometry() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Unsafe unsafe = (Unsafe) field.get(null);
        for (String invalidation : new String[] {"cancel", "rebuild", "new-sort", "release", "dispose", "already-disposed"}) {
            ChunkRenderDispatcher dispatcher = (ChunkRenderDispatcher) unsafe.allocateInstance(ChunkRenderDispatcher.class);
            set(dispatcher, ChunkRenderDispatcher.class, "toUpload", new ConcurrentLinkedQueue<>());
            set(dispatcher, ChunkRenderDispatcher.class, "cameraRelativePosition",
                    CameraRelativePosition.of(SectorVec3.fromApproximate(0, 0, 0)));
            NeighborChunk chunk = (NeighborChunk) unsafe.allocateInstance(NeighborChunk.class);
            set(chunk, ChunkRenderDispatcher.RenderChunk.class, "this$0", dispatcher);
            set(chunk, ChunkRenderDispatcher.RenderChunk.class, "origin", new BlockPos(0, 0, 0));
            BufferBuilder builder = new BufferBuilder(128);
            try {
                builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
                for (int i = 0; i < 4; ++i) builder.vertex(i & 1, i >> 1, 0, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 1);
                builder.setQuadSortOrigin(0, 0, 0);
                BufferBuilder.SortState original = builder.getSortState();
                builder.end().release();
                var constructor = ChunkRenderDispatcher.CompiledChunk.class.getDeclaredConstructor(
                        VisibilitySet.class, List.class, BufferBuilder.SortState.class, int.class, OcclusionMesh.class);
                constructor.setAccessible(true);
                ChunkRenderDispatcher.CompiledChunk compiled = constructor.newInstance(new VisibilitySet(), List.of(), original, 8, OcclusionMesh.EMPTY);
                chunk.compiled = compiled;
                ChunkBufferBuilderPack pack = (ChunkBufferBuilderPack) unsafe.allocateInstance(ChunkBufferBuilderPack.class);
                set(pack, ChunkBufferBuilderPack.class, "builders", Map.of(RenderType.translucent(), builder));
                var sort = chunk.new ResortTransparencyTask(0, compiled);
                set(chunk, ChunkRenderDispatcher.RenderChunk.class, "lastResortTransparencyTask", sort);
                if (invalidation.equals("already-disposed")) set(dispatcher, ChunkRenderDispatcher.class, "disposed", true);
                var result = sort.doTask(pack);
                if (!invalidation.equals("already-disposed")) {
                    assertFalse(result.isDone());
                    assertEquals(1, retainedBuffers(builder));
                }
                switch (invalidation) {
                    case "cancel" -> sort.cancel();
                    case "rebuild" -> chunk.compiled = new ChunkRenderDispatcher.CompiledChunk();
                    case "new-sort" -> set(chunk, ChunkRenderDispatcher.RenderChunk.class, "lastResortTransparencyTask", chunk.new ResortTransparencyTask(0, compiled));
                    case "release" -> set(chunk, ChunkRenderDispatcher.RenderChunk.class, "buffersReleased", true);
                    case "dispose" -> set(dispatcher, ChunkRenderDispatcher.class, "disposed", true);
                }
                dispatcher.uploadAllPendingUploads();
                assertEquals(ChunkRenderDispatcher.ChunkTaskResult.CANCELLED, result.get(5, TimeUnit.SECONDS), invalidation);
                assertEquals(0, retainedBuffers(builder), invalidation);
                assertSame(original, compiled.transparencyState, invalidation);
            } finally {
                ChunkBufferArenaTest.freeBuilder(builder);
            }
        }
    }

    private static int retainedBuffers(BufferBuilder builder) throws Exception {
        Field field = BufferBuilder.class.getDeclaredField("renderedBufferCount");
        field.setAccessible(true);
        return field.getInt(builder);
    }

    private static void set(Object target, Class<?> owner, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static class NeighborChunk extends ChunkRenderDispatcher.RenderChunk {
        private NeighborChunk(ChunkRenderDispatcher dispatcher) {
            dispatcher.super(0, 0L, 0, 0L); // Unsafe allocates the test shell without GPU buffers.
        }

        @Override
        public boolean hasAllNeighbors() { return true; }
    }
}
