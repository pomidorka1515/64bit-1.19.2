package net.minecraft.client.renderer.chunk;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Matrix4f;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.minecraft.world.phys.SectorVec3;
import org.junit.jupiter.api.Test;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.system.MemoryUtil;

/** Opt-in integration test: EGL surfaceless Mesa software rendering, never a desktop/GPU context. */
class ChunkBufferArenaGlTest {
    @Test
    void multiDrawSurvivesGrowthResortingReuseAndShaderFallback() throws Exception {
        inLlvmPipe(this::exerciseArena);
    }

    @Test
    void computeTerrainPreservesDrawOrderAndCullsConservatively() throws Exception {
        inLlvmPipe(() -> {
            this.exerciseGpuTerrain(GpuTerrainPipeline.DrawCount.FIXED);
            if (GL.getCapabilities().GL_ARB_indirect_parameters) this.exerciseGpuTerrain(GpuTerrainPipeline.DrawCount.ARB);
            if (GL.getCapabilities().OpenGL46) this.exerciseGpuTerrain(GpuTerrainPipeline.DrawCount.CORE);
        });
    }

    @Test
    void numberedSamplersUseShaderTextureSlotsWithoutChangingSamplerOrder() throws Exception {
        inLlvmPipe(() -> {
            String name = "sampler_binding_test";
            String json = """
                    {"vertex":"sampler_binding_test","fragment":"sampler_binding_test","attributes":["Position"],
                     "samplers":[{"name":"Unused"},{"name":"Sampler2"},{"name":"Custom"},{"name":"Sampler0"}]}
                    """;
            String vertex = "#version 150\nin vec3 Position; void main(){gl_Position=vec4(Position,1);}";
            String fragment = """
                    #version 150
                    uniform sampler2D Sampler2, Custom, Sampler0;
                    out vec4 fragColor;
                    void main(){fragColor=texture(Sampler2,vec2(0))+texture(Custom,vec2(0))+texture(Sampler0,vec2(0));}
                    """;
            ResourceProvider provider = location -> Optional.of(new Resource("test", () -> new ByteArrayInputStream(
                    (location.getPath().endsWith(".json") ? json : location.getPath().endsWith(".vsh") ? vertex : fragment).getBytes(StandardCharsets.UTF_8))));
            int saved0 = RenderSystem.getShaderTexture(0);
            int saved2 = RenderSystem.getShaderTexture(2);
            int texture0 = GL11C.glGenTextures();
            int texture2 = GL11C.glGenTextures();
            TextureTarget custom = new TextureTarget(8, 8, false, false);
            try (ShaderInstance shader = new ShaderInstance(provider, name, DefaultVertexFormat.POSITION)) {
                RenderSystem.setShaderTexture(0, texture0);
                RenderSystem.setShaderTexture(2, texture2);
                shader.setSampler("Custom", custom);
                VertexBuffer.setupShaderSamplers(shader);
                shader.apply();
                assertSamplerUnit(0, texture2);
                assertSamplerUnit(1, custom.getColorTextureId());
                assertSamplerUnit(2, texture0);
                shader.clear();
                assertSamplerUnit(0, 0);
                assertSamplerUnit(1, 0);
                assertSamplerUnit(2, 0);
            } finally {
                custom.destroyBuffers();
                RenderSystem.activeTexture(GL13C.GL_TEXTURE0);
                RenderSystem.setShaderTexture(0, saved0);
                RenderSystem.setShaderTexture(2, saved2);
                GL11C.glDeleteTextures(texture0);
                GL11C.glDeleteTextures(texture2);
            }
        });
    }

    private static void assertSamplerUnit(int unit, int expectedTexture) {
        RenderSystem.activeTexture(GL13C.GL_TEXTURE0 + unit);
        assertEquals(expectedTexture, GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D));
    }

    private static void inLlvmPipe(GlTest test) throws Exception {
        assumeTrue("1".equals(System.getenv("LIBGL_ALWAYS_SOFTWARE"))
                && "llvmpipe".equals(System.getenv("GALLIUM_DRIVER")));
        Egl egl = Native.load("EGL", Egl.class);
        Pointer display = egl.eglGetPlatformDisplay(0x31DD, Pointer.NULL, Pointer.NULL);
        assertTrue(egl.eglInitialize(display, new IntByReference(), new IntByReference()) != 0);
        assertTrue(egl.eglBindAPI(0x30A2) != 0);
        Pointer[] configs = new Pointer[1];
        assertTrue(egl.eglChooseConfig(display, new int[] {0x3033, 1, 0x3040, 8, 0x3024, 8, 0x3023, 8, 0x3022, 8, 0x3038},
                configs, 1, new IntByReference()) != 0);
        Pointer surface = egl.eglCreatePbufferSurface(display, configs[0], new int[] {0x3057, 64, 0x3056, 64, 0x3038});
        Pointer context = egl.eglCreateContext(display, configs[0], Pointer.NULL,
                new int[] {0x3098, 4, 0x30FB, 3, 0x30FD, 1, 0x3038});
        assertNotNull(context);
        assertTrue(egl.eglMakeCurrent(display, surface, surface, context) != 0);
        GL.createCapabilities();
        var renderThread = RenderSystem.class.getDeclaredField("renderThread");
        renderThread.setAccessible(true);
        Object previousRenderThread = renderThread.get(null);
        renderThread.set(null, Thread.currentThread());
        try {
            assumeTrue(GL11C.glGetString(GL11C.GL_RENDERER).toLowerCase(Locale.ROOT).contains("llvmpipe"));
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            test.run();
        } finally {
            renderThread.set(null, previousRenderThread);
            GL.setCapabilities(null);
            egl.eglMakeCurrent(display, Pointer.NULL, Pointer.NULL, Pointer.NULL);
            egl.eglDestroyContext(display, context);
            egl.eglDestroySurface(display, surface);
            egl.eglTerminate(display);
        }
    }

    @FunctionalInterface
    private interface GlTest {
        void run() throws Exception;
    }

    private void exerciseArena() throws Exception {
        BufferBuilder builder = new BufferBuilder(256);
        try (ChunkBufferArena arena = new ChunkBufferArena(128, 24);
                ShaderInstance shader = shader(true);
                ShaderInstance fallback = shader(false)) {
            assertTrue(shader.CHUNK_OFFSET_INSTANCE);
            assertFalse(fallback.CHUNK_OFFSET_INSTANCE);
            beginQuad(builder, 1, 0, 0);
            builder.setQuadSortOrigin(0, 0, 1);
            BufferBuilder.SortState sort = builder.getSortState();
            BufferBuilder.RenderedBuffer first = builder.end();
            ChunkBufferArena.Slice red = upload(arena, first, null);
            ChunkBufferArena.Slice green = upload(arena, quad(builder, 0, 1, 0), null); // Grows both stores.
            draw(arena, shader, red, green);
            assertColor(16, 32, 255, 0, 0);
            assertColor(48, 32, 0, 255, 0);
            assertBindingsReset();

            try (ChunkBufferArena failedGrowth = new ChunkBufferArena(128, 24)) {
                ChunkBufferArena.Slice preserved = upload(failedGrowth, quad(builder, 1, 0, 0), null);
                var capacity = ChunkBufferArena.class.getDeclaredField("vertexCapacity");
                capacity.setAccessible(true);
                // Force the checked growth calculation to fail without asking
                // the driver to allocate an enormous buffer.
                capacity.setInt(failedGrowth, 1 << 30);
                try {
                    assertThrows(ArithmeticException.class,
                            () -> upload(failedGrowth, quad(builder, 0, 1, 0), null));
                } finally {
                    capacity.setInt(failedGrowth, 128);
                }
                draw(failedGrowth, shader, preserved, preserved);
                assertColor(16, 32, 255, 0, 0);
                failedGrowth.release(preserved); // No ranges from the live slice were freed on failure.
            }

            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            builder.restoreSortState(sort);
            builder.setQuadSortOrigin(3, 2, 1);
            red = upload(arena, builder.end(), red);
            draw(arena, shader, red, green);
            assertColor(16, 32, 255, 0, 0);

            arena.release(green);
            arena.release(green); // Cannot insert the free range twice.
            ChunkBufferArena.Slice stale = green;
            assertThrows(IllegalArgumentException.class, () -> arena.addCommand(stale, 0, 0, 0));
            green = upload(arena, quad(builder, 0, 0, 1), null);
            for (int i = 0; i < 32; ++i) draw(arena, shader, red, green);
            assertColor(48, 32, 0, 0, 255);
            draw(arena, fallback, red, green);
            assertColor(16, 32, 255, 0, 0);
            assertColor(48, 32, 0, 0, 255);
            arena.beginCommands(0);
            arena.draw(GL11C.GL_TRIANGLES, shader);
            arena.release(red);
            arena.release(green);
            assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());

            ResourceProvider assets = location -> Optional.of(new Resource("test", () -> {
                String path = "assets/" + location.getNamespace() + "/" + location.getPath();
                var stream = ChunkBufferArenaGlTest.class.getClassLoader().getResourceAsStream(path);
                if (stream == null) throw new IllegalStateException("Missing " + path);
                return stream;
            }));
            for (String type : new String[] {"solid", "cutout", "cutout_mipped", "translucent", "tripwire"}) {
                try (ShaderInstance terrain = new ShaderInstance(assets, "rendertype_" + type, DefaultVertexFormat.BLOCK)) {
                    assertTrue(terrain.CHUNK_OFFSET_INSTANCE);
                    assertEquals(1, GL20C.glGetProgrami(terrain.getId(), GL20C.GL_LINK_STATUS));
                }
            }
            assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());
        } finally {
            ChunkBufferArenaTest.freeBuilder(builder);
        }
    }

    private void exerciseGpuTerrain(GpuTerrainPipeline.DrawCount drawCount) throws Exception {
        BufferBuilder builder = new BufferBuilder(256);
        TextureTarget depth = new TextureTarget(67, 65, true, false);
        try (ChunkBufferArena arena = new ChunkBufferArena(128, 24);
                GpuTerrainPipeline gpu = new GpuTerrainPipeline(arena, 256, drawCount);
                ShaderInstance shader = shader(true)) {
            beginQuad(builder, 1, 0, 0);
            builder.setQuadSortOrigin(0, 0, 1);
            ChunkBufferArena.Slice sortedRed = upload(arena, builder.end(), null);
            beginQuad(builder, 0, 1, 0);
            builder.setQuadSortOrigin(0, 0, 1);
            ChunkBufferArena.Slice sortedGreen = upload(arena, builder.end(), null);
            ChunkBufferArena.Slice red = upload(arena, quad(builder, 1, 0, 0), null);
            ChunkBufferArena.Slice green = upload(arena, quad(builder, 0, 1, 0), null);
            BlockPos local = new BlockPos(0, 0, 0);
            TerrainMeshBounds bounds = new TerrainMeshBounds(-0.2F, -0.2F, 0, 16, 16, 16);
            gpu.updateSection(0, local, 1, false, bounds, layer -> layer == 3 ? sortedRed : null);
            gpu.appendWalk(0, 1);
            for (int i = 1; i < 128; ++i) gpu.appendWalk(i, 1);
            gpu.updateSection(128, local, 1, false, bounds, layer -> layer == 3 ? sortedGreen : null);
            gpu.appendWalk(128, 1);
            gpu.updateSection(127, local, 2, false, bounds, layer -> layer == 3 ? sortedGreen : null);
            Matrix4f identity = new Matrix4f();
            identity.setIdentity();
            Frustum frustum = new Frustum(identity, identity);
            frustum.prepare(0, 0, 0);
            SectorVec3 camera = SectorVec3.fromApproximate(0, 0, 0);
            assertTrue(gpu.beginFrame());
            gpu.cull(camera, frustum, identity, identity, null, false);
            depth.unbindWrite();
            clearFrame();
            gpuDraw(gpu, shader, 3);
            assertColor(32, 32, 255, 0, 0); // Green is emitted first, then red.
            assertBindingsReset();
            GL11C.glFinish();
            assertTrue(gpu.beginFrame());
            assertEquals(2, gpu.visibleSections()); // Recycled slot 127 is excluded.

            gpu.resetWalk();
            gpu.updateSection(0, local, 2, true, bounds, layer -> layer == 0 ? red : null);
            gpu.appendWalk(0, 2);
            assertTrue(gpu.beginFrame());
            depth.bindWrite(true);
            RenderSystem.enableDepthTest();
            GL11C.glClearDepth(1);
            GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT | GL11C.GL_DEPTH_BUFFER_BIT);
            gpu.cull(camera, frustum, identity, identity, null, true);
            gpuDraw(gpu, shader, 0);
            assertColor(32, 32, 255, 0, 0);
            gpu.cull(camera, frustum, identity, identity, depth, false);
            GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
            gpuDraw(gpu, shader, 0);
            assertColor(32, 32, 0, 0, 0); // No second draw for the already-seeded section.
            depth.unbindWrite();
            RenderSystem.disableDepthTest();
            // A dirty solid remains drawable, but must not contribute seed depth.
            gpu.updateSection(0, local, 2, false, bounds, layer -> layer == 0 ? red : null);
            assertTrue(gpu.beginFrame());
            gpu.cull(camera, frustum, identity, identity, null, true);
            clearFrame();
            gpuDraw(gpu, shader, 0);
            assertColor(32, 32, 0, 0, 0);
            gpu.cull(camera, frustum, identity, identity, null, false);
            gpuDraw(gpu, shader, 0);
            assertColor(32, 32, 255, 0, 0);

            Matrix4f ortho = Matrix4f.createScaleMatrix(1.0F / 32, 1.0F / 32, 1.0F / 32);
            frustum = new Frustum(identity, ortho);
            frustum.prepare(0, 0, 0);
            gpu.resetWalk();
            gpu.updateSection(0, local, 2, false, bounds, layer -> layer == 1 ? red : null);
            gpu.appendWalk(0, 2);
            gpu.updateSection(128, new BlockPos(256, 0, 0), 2, false, bounds, layer -> layer == 1 ? green : null);
            gpu.appendWalk(128, 2);
            // An odd-sized framebuffer exercises partial 4x4 cells at the edges.
            setDepth(depth, false);
            assertTrue(gpu.beginFrame());
            gpu.cull(camera, frustum, identity, ortho, depth, false);
            GL11C.glFinish();
            assertTrue(gpu.beginFrame());
            assertEquals(0, gpu.visibleSections());
            clearFrame();
            gpuDraw(gpu, shader, 1);
            assertColor(32, 32, 0, 0, 0);

            setDepth(depth, true);
            gpu.cull(camera, frustum, identity, ortho, depth, false);
            GL11C.glFinish();
            assertTrue(gpu.beginFrame());
            assertEquals(1, gpu.visibleSections());
            clearFrame();
            gpuDraw(gpu, shader, 1);
            assertColor(32, 32, 255, 0, 0);

            // Exercise low-word wrap and fractional camera subtraction at 2^230.
            Int1088 wide = Int1088.fromLong(1).shiftLeftSaturated(230);
            SectorVec3 wideCamera = SectorVec3.fromBlockAndFraction(wide.subtract(Int1088.fromLong(1)), 0.5, 0, Int1088.ZERO, 0);
            gpu.resetWalk();
            gpu.updateSection(0, new BlockPos(wide, 0, Int1088.ZERO), 3, false, bounds, layer -> layer == 4 ? green : null);
            gpu.appendWalk(0, 3);
            assertTrue(gpu.beginFrame());
            frustum.prepare(-0.5, 0, 0); // Equivalent low word, using the same local frustum.
            gpu.cull(wideCamera, frustum, identity, ortho, null, false);
            clearFrame();
            gpuDraw(gpu, shader, 4);
            assertColor(48, 32, 0, 255, 0);
            assertBindingsReset();
            assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());
        } finally {
            depth.destroyBuffers();
            ChunkBufferArenaTest.freeBuilder(builder);
        }
    }

    private static void setDepth(TextureTarget target, boolean hole) {
        target.bindWrite(true);
        GL11C.glDepthMask(true);
        GL11C.glClearDepth(0.2);
        GL11C.glClear(GL11C.GL_DEPTH_BUFFER_BIT);
        if (hole) {
            GL11C.glEnable(GL11C.GL_SCISSOR_TEST);
            GL11C.glScissor(38, 36, 1, 1);
            GL11C.glClearDepth(1);
            GL11C.glClear(GL11C.GL_DEPTH_BUFFER_BIT);
            GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
        }
        GL11C.glClearDepth(1);
        target.unbindWrite();
    }

    private static void clearFrame() {
        GL11C.glViewport(0, 0, 64, 64);
        GL11C.glClearColor(0, 0, 0, 1);
        GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
    }

    private static void gpuDraw(GpuTerrainPipeline gpu, ShaderInstance shader, int layer) {
        shader.CHUNK_OFFSET.set(0.0F, 0.0F, 0.0F);
        shader.apply();
        gpu.drawLayer(layer, GL11C.GL_TRIANGLES);
        shader.clear();
    }

    private static BufferBuilder.RenderedBuffer quad(BufferBuilder builder, float red, float green, float blue) {
        beginQuad(builder, red, green, blue);
        return builder.end();
    }

    private static void beginQuad(BufferBuilder builder, float red, float green, float blue) {
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
        for (float[] point : new float[][] {{-0.2F, -0.2F}, {0.2F, -0.2F}, {0.2F, 0.2F}, {-0.2F, 0.2F}}) {
            builder.vertex(point[0], point[1], 0, red, green, blue, 1, 0, 0, 0, 0, 0, 1, 0);
        }
    }

    private static ChunkBufferArena.Slice upload(ChunkBufferArena arena, BufferBuilder.RenderedBuffer buffer, ChunkBufferArena.Slice old) {
        try {
            return arena.upload(buffer, old);
        } finally {
            buffer.release();
        }
    }

    private static void draw(ChunkBufferArena arena, ShaderInstance shader, ChunkBufferArena.Slice left, ChunkBufferArena.Slice right) {
        GL11C.glViewport(0, 0, 64, 64);
        GL11C.glClearColor(0, 0, 0, 1);
        GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
        shader.CHUNK_OFFSET.set(0.0F, 0.0F, 0.0F);
        shader.apply();
        arena.beginCommands(2);
        arena.addCommand(left, -0.5F, 0, 0);
        arena.addCommand(right, 0.5F, 0, 0);
        arena.draw(GL11C.GL_TRIANGLES, shader);
        shader.clear();
    }

    private static void assertColor(int x, int y, int red, int green, int blue) {
        ByteBuffer pixel = MemoryUtil.memAlloc(4);
        try {
            GL11C.glReadPixels(x, y, 1, 1, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, pixel);
            assertEquals(red, pixel.get(0) & 255);
            assertEquals(green, pixel.get(1) & 255);
            assertEquals(blue, pixel.get(2) & 255);
        } finally {
            MemoryUtil.memFree(pixel);
        }
    }

    private static void assertBindingsReset() {
        assertEquals(0, GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING));
        assertEquals(0, GL11C.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING));
        assertEquals(0, GL11C.glGetInteger(GL43C.GL_DRAW_INDIRECT_BUFFER_BINDING));
        ByteBuffer value = MemoryUtil.memAlloc(16);
        try {
            GL20C.glGetVertexAttribfv(ChunkBufferArena.OFFSET_ATTRIBUTE, GL20C.GL_CURRENT_VERTEX_ATTRIB, value.asFloatBuffer());
            assertEquals(0.0F, value.getFloat(0));
            assertEquals(0.0F, value.getFloat(4));
            assertEquals(0.0F, value.getFloat(8));
        } finally {
            MemoryUtil.memFree(value);
        }
    }

    private static ShaderInstance shader(boolean instance) throws Exception {
        String name = instance ? "arena_test" : "arena_test_fallback";
        String json = """
                {"vertex":"%s","fragment":"%s","attributes":["Position","Color"],
                 "uniforms":[{"name":"ChunkOffset","type":"float","count":3,"values":[0,0,0]}]}
                """.formatted(name, name);
        String vertex = "#version 150\nin vec3 Position; in vec4 Color; uniform vec3 ChunkOffset; out vec4 color;\n"
                + (instance ? "in vec3 ChunkOffsetInstance;\n" : "")
                + "void main() { gl_Position=vec4(Position+ChunkOffset"
                + (instance ? "+ChunkOffsetInstance" : "") + ",1); color=Color; }";
        String fragment = "#version 150\nin vec4 color; out vec4 fragColor; void main(){fragColor=color;}";
        ResourceProvider provider = location -> Optional.of(new Resource("test", () -> new ByteArrayInputStream(
                (location.getPath().endsWith(".json") ? json : location.getPath().endsWith(".vsh") ? vertex : fragment)
                        .getBytes(StandardCharsets.UTF_8))));
        return new ShaderInstance(provider, name, DefaultVertexFormat.BLOCK);
    }

    public interface Egl extends Library {
        Pointer eglGetPlatformDisplay(int platform, Pointer nativeDisplay, Pointer attributes);
        int eglInitialize(Pointer display, IntByReference major, IntByReference minor);
        int eglBindAPI(int api);
        int eglChooseConfig(Pointer display, int[] attributes, Pointer[] configs, int size, IntByReference count);
        Pointer eglCreatePbufferSurface(Pointer display, Pointer config, int[] attributes);
        Pointer eglCreateContext(Pointer display, Pointer config, Pointer share, int[] attributes);
        int eglMakeCurrent(Pointer display, Pointer draw, Pointer read, Pointer context);
        int eglDestroyContext(Pointer display, Pointer context);
        int eglDestroySurface(Pointer display, Pointer surface);
        int eglTerminate(Pointer display);
    }
}
