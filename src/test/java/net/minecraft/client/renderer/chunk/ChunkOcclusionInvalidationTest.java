package net.minecraft.client.renderer.chunk;

import static org.junit.jupiter.api.Assertions.assertSame;

import com.mojang.blaze3d.vertex.BufferBuilder;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.OcclusionMesh;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

class ChunkOcclusionInvalidationTest {
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @Test
    void schedulingAndFinishingAnOlderRebuildCannotRestoreInvalidOccluders() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Unsafe unsafe = (Unsafe) field.get(null);
        ChunkRenderDispatcher.RenderChunk chunk = (ChunkRenderDispatcher.RenderChunk) unsafe.allocateInstance(ChunkRenderDispatcher.RenderChunk.class);
        ChunkRenderDispatcher dispatcher = (ChunkRenderDispatcher) unsafe.allocateInstance(ChunkRenderDispatcher.class);
        LevelRenderer renderer = (LevelRenderer) unsafe.allocateInstance(LevelRenderer.class);
        set(chunk, "this$0", dispatcher);
        set(dispatcher, "renderer", renderer);
        set(renderer, "dirtyTerrainUpdates", new HashSet<>());
        set(renderer, "terrainSectionUpdates", new HashSet<>());
        AtomicInteger revision = new AtomicInteger(7);
        set(chunk, "geometryRevision", revision);
        set(chunk, "occlusionRevision", 7);
        ByteBuffer vertices = ByteBuffer.allocate(48).order(ByteOrder.nativeOrder());
        vertices.putFloat(0).putFloat(0).putFloat(16);
        vertices.putFloat(16).putFloat(0).putFloat(16);
        vertices.putFloat(16).putFloat(16).putFloat(16);
        vertices.putFloat(0).putFloat(16).putFloat(16);
        OcclusionMesh mesh = OcclusionMesh.build(vertices, 4, 12);
        var constructor = ChunkRenderDispatcher.CompiledChunk.class.getDeclaredConstructor(
                VisibilitySet.class, List.class, BufferBuilder.SortState.class, int.class, OcclusionMesh.class);
        constructor.setAccessible(true);
        chunk.compiled = constructor.newInstance(new VisibilitySet(), List.of(), null, 1, mesh);
        assertSame(mesh, chunk.getOcclusionMesh());
        chunk.setDirty(true);
        assertSame(OcclusionMesh.EMPTY, chunk.getOcclusionMesh());
        chunk.setNotDirty(); // Scheduling is not completion.
        assertSame(OcclusionMesh.EMPTY, chunk.getOcclusionMesh());
        int pending = revision.get();
        chunk.setDirty(true); // A second edit arrives before the pending upload.
        set(chunk, "occlusionRevision", pending);
        assertSame(OcclusionMesh.EMPTY, chunk.getOcclusionMesh());
        set(chunk, "occlusionRevision", revision.get());
        assertSame(mesh, chunk.getOcclusionMesh());
    }
}
