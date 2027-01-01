package net.minecraft.client.renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.math.Matrix4f;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.client.renderer.culling.DepthOcclusionCuller;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.culling.OcclusionMesh;
import net.minecraft.core.BlockPos;
import net.minecraft.util.profiling.InactiveProfiler;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

class DepthCullingReuseTest {
    private static void set(Object object, String name, Object value) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    private static Object get(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    private static Matrix4f identity() {
        Matrix4f matrix = new Matrix4f();
        matrix.setIdentity();
        return matrix;
    }

    private static final class Fixture {
        final Unsafe unsafe;
        final Minecraft minecraft;
        final LevelRenderer renderer;
        final DepthOcclusionCuller culler = new DepthOcclusionCuller();
        final ObjectArrayList<LevelRenderer.RenderChunkInfo> sections = new ObjectArrayList<>();
        final ObjectArrayList<LevelRenderer.RenderChunkInfo> visible = new ObjectArrayList<>();
        final Matrix4f view = identity();
        final Matrix4f projection = Matrix4f.perspective(70, 1.6F, 0.05F, 1024);
        final Frustum frustum = new Frustum(this.view, this.projection);
        final OcclusionMesh wall;
        final Method apply;

        Fixture() throws Exception {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            this.unsafe = (Unsafe) field.get(null);
            this.minecraft = (Minecraft) this.unsafe.allocateInstance(Minecraft.class);
            this.minecraft.smartCull = true;
            set(this.minecraft, "profiler", InactiveProfiler.INSTANCE);
            this.renderer = (LevelRenderer) this.unsafe.allocateInstance(LevelRenderer.class);
            set(this.renderer, "minecraft", this.minecraft);
            set(this.renderer, "depthCuller", this.culler);
            set(this.renderer, "renderChunksInFrustum", this.sections);
            set(this.renderer, "visibleRenderChunks", this.visible);
            set(this.renderer, "lastDepthView", new Matrix4f());
            set(this.renderer, "lastDepthProjection", new Matrix4f());
            set(this.renderer, "depthCandidates", new ChunkRenderDispatcher.RenderChunk[512]);
            set(this.renderer, "depthMeshes", new OcclusionMesh[512]);
            this.frustum.prepare(8, 8, 18);
            ByteBuffer vertices = ByteBuffer.allocate(48).order(ByteOrder.nativeOrder());
            vertices.putFloat(0).putFloat(0).putFloat(16);
            vertices.putFloat(16).putFloat(0).putFloat(16);
            vertices.putFloat(16).putFloat(16).putFloat(16);
            vertices.putFloat(0).putFloat(16).putFloat(16);
            this.wall = OcclusionMesh.build(vertices, 4, 12);
            this.apply = LevelRenderer.class.getDeclaredMethod("applyDepthCulling", Frustum.class, Matrix4f.class, Matrix4f.class, boolean.class);
            this.apply.setAccessible(true);
        }

        ChunkRenderDispatcher.RenderChunk section(BlockPos origin, OcclusionMesh mesh) throws Exception {
            var chunk = (ChunkRenderDispatcher.RenderChunk) this.unsafe.allocateInstance(ChunkRenderDispatcher.RenderChunk.class);
            set(chunk, "origin", origin);
            set(chunk, "geometryRevision", new AtomicInteger());
            set(chunk, "occlusionRevision", 0);
            this.mesh(chunk, mesh);
            this.sections.add(new LevelRenderer.RenderChunkInfo(chunk, null, 0));
            return chunk;
        }

        void mesh(ChunkRenderDispatcher.RenderChunk chunk, OcclusionMesh mesh) throws Exception {
            var constructor = ChunkRenderDispatcher.CompiledChunk.class.getDeclaredConstructor(
                    VisibilitySet.class, List.class, BufferBuilder.SortState.class, int.class, OcclusionMesh.class);
            constructor.setAccessible(true);
            chunk.compiled = constructor.newInstance(new VisibilitySet(), List.of(), null, 1, mesh);
        }

        void apply(boolean captured) throws Exception {
            this.apply.invoke(this.renderer, this.frustum, this.view, this.projection, captured);
        }
    }

    @Test
    void unchangedFrameReusesDepthButDirtyAndRebuiltCandidatesInvalidateIt() throws Exception {
        Fixture fixture = new Fixture();
        var wall = fixture.section(new BlockPos(0, 0, 0), fixture.wall);
        fixture.section(new BlockPos(0, 0, -48), OcclusionMesh.EMPTY);
        fixture.apply(false);
        assertEquals(1, fixture.visible.size());
        int rectangles = (int) get(fixture.culler, "rectanglesRemaining");
        // A reused frame must not call begin/rasterize at all.
        set(fixture.culler, "rectanglesRemaining", -123);
        fixture.apply(false);
        assertEquals(-123, get(fixture.culler, "rectanglesRemaining"));
        assertEquals(1, fixture.visible.size());
        wall.setDirty(true);
        fixture.apply(false);
        assertEquals(2, fixture.visible.size(), "a broken wall must invalidate cached depth immediately");
        assertTrue((int) get(fixture.culler, "rectanglesRemaining") > rectangles);
        set(wall, "occlusionRevision", ((AtomicInteger) get(wall, "geometryRevision")).get());
        fixture.apply(false);
        assertEquals(1, fixture.visible.size(), "an empty candidate gaining a valid mesh must also invalidate reuse");
    }

    @Test
    void matrixPositionAndCullingModeChangesCannotReuseOldResults() throws Exception {
        Fixture fixture = new Fixture();
        fixture.section(new BlockPos(0, 0, 0), fixture.wall);
        fixture.section(new BlockPos(0, 0, -48), OcclusionMesh.EMPTY);
        fixture.apply(false);
        set(fixture.culler, "rectanglesRemaining", -123);
        fixture.projection.multiply(Matrix4f.createScaleMatrix(1.01F, 1, 1));
        fixture.apply(false);
        assertTrue((int) get(fixture.culler, "rectanglesRemaining") > 0);
        set(fixture.culler, "rectanglesRemaining", -123);
        fixture.view.multiply(Matrix4f.createScaleMatrix(1, 1.01F, 1));
        fixture.apply(false);
        assertTrue((int) get(fixture.culler, "rectanglesRemaining") > 0);
        set(fixture.culler, "rectanglesRemaining", -123);
        fixture.frustum.prepare(8.125, 8, 18);
        fixture.apply(false);
        assertTrue((int) get(fixture.culler, "rectanglesRemaining") > 0);
        fixture.apply(true);
        assertEquals(2, fixture.visible.size());
        assertFalse((boolean) get(fixture.renderer, "depthCullingValid"));
        fixture.apply(false);
        assertEquals(1, fixture.visible.size());
        fixture.minecraft.smartCull = false;
        fixture.apply(false);
        assertEquals(2, fixture.visible.size());
        fixture.minecraft.smartCull = true;
        fixture.apply(false);
        assertEquals(1, fixture.visible.size());
    }

    @Test
    void clearingForANewSectionListDropsOldCandidatesAndResults() throws Exception {
        Fixture fixture = new Fixture();
        fixture.section(new BlockPos(0, 0, 0), fixture.wall);
        fixture.section(new BlockPos(0, 0, -48), OcclusionMesh.EMPTY);
        fixture.apply(false);
        assertEquals(1, fixture.visible.size());
        Method clear = LevelRenderer.class.getDeclaredMethod("clearDepthCullingCache");
        clear.setAccessible(true);
        clear.invoke(fixture.renderer);
        assertEquals(0, get(fixture.renderer, "depthCandidateCount"));
        for (Object candidate : (Object[]) get(fixture.renderer, "depthCandidates")) assertNull(candidate);
        fixture.sections.clear();
        fixture.section(new BlockPos(0, 0, -48), OcclusionMesh.EMPTY);
        fixture.section(new BlockPos(0, 16, -48), OcclusionMesh.EMPTY);
        fixture.apply(false);
        assertEquals(2, fixture.visible.size(), "new section lists must not retain the wall's cached visibility");
        // applyFrustum invalidates even when its output has the same size.
        fixture.mesh(fixture.sections.get(0).chunk, fixture.wall);
        set(fixture.renderer, "depthCullingValid", false);
        set(fixture.culler, "rectanglesRemaining", -123);
        fixture.apply(false);
        assertTrue((int) get(fixture.culler, "rectanglesRemaining") > 0);
    }

    @Test
    void cachedVisibilityMatchesAForcedRebuildAcrossChangingFrames() throws Exception {
        Fixture fixture = new Fixture();
        Random random = new Random(0xcac4e);
        fixture.section(new BlockPos(0, 0, 0), fixture.wall);
        for (int i = 0; i < 255; ++i) {
            fixture.section(new BlockPos(random.nextInt(16) * 16 - 128, random.nextInt(8) * 16 - 64,
                    -random.nextInt(16) * 16), OcclusionMesh.EMPTY);
        }
        for (int frame = 0; frame < 160; ++frame) {
            var chunk = fixture.sections.get(random.nextInt(fixture.sections.size())).chunk;
            switch (frame % 10) {
                case 0 -> chunk.setDirty(true);
                case 1 -> {
                    fixture.mesh(chunk, fixture.wall);
                    set(chunk, "occlusionRevision", ((AtomicInteger) get(chunk, "geometryRevision")).get());
                }
                case 2 -> fixture.frustum.prepare(8 + random.nextFloat(), 8, 18);
                case 3 -> fixture.projection.multiply(Matrix4f.createScaleMatrix(0.99F + random.nextFloat() * 0.02F, 1, 1));
                case 4 -> {
                    // A connectivity/frustum list refresh also invalidates reuse.
                    var first = fixture.sections.set(0, fixture.sections.get(1));
                    fixture.sections.set(1, first);
                    set(fixture.renderer, "depthCullingValid", false);
                }
                case 5 -> fixture.minecraft.smartCull = !fixture.minecraft.smartCull;
                default -> { } // Unchanged frames must take the reuse path.
            }
            boolean captured = frame % 23 == 0;
            fixture.apply(captured);
            List<LevelRenderer.RenderChunkInfo> expected = List.copyOf(fixture.visible);
            set(fixture.renderer, "depthCullingValid", false);
            fixture.apply(captured);
            assertEquals(expected, fixture.visible, "section visibility/order changed in frame " + frame);
        }
    }
}
