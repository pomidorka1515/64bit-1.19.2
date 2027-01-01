package net.minecraft.client.renderer.chunk;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.junit.jupiter.api.Test;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.system.MemoryUtil;

/** Opt-in integration test: EGL surfaceless Mesa software rendering, never a desktop/GPU context. */
class ChunkBufferArenaGlTest {
    @Test
    void multiDrawSurvivesGrowthResortingReuseAndShaderFallback() throws Exception {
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
        assertTrue(GL11C.glGetString(GL11C.GL_RENDERER).toLowerCase(Locale.ROOT).contains("llvmpipe"));
        var renderThread = RenderSystem.class.getDeclaredField("renderThread");
        renderThread.setAccessible(true);
        Object previousRenderThread = renderThread.get(null);
        renderThread.set(null, Thread.currentThread());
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
            renderThread.set(null, previousRenderThread);
            GL.setCapabilities(null);
            egl.eglMakeCurrent(display, Pointer.NULL, Pointer.NULL, Pointer.NULL);
            egl.eglDestroyContext(display, context);
            egl.eglDestroySurface(display, surface);
            egl.eglTerminate(display);
        }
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
