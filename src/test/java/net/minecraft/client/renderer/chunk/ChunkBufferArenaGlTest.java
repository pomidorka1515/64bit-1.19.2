package net.minecraft.client.renderer.chunk;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Matrix4f;
import com.mojang.math.Vector3f;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.client.Camera;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.minecraft.world.phys.SectorVec3;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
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
    void tileBoundsIncludeOverhangsAndMembershipSurvivesRingReuse() throws Exception {
        inLlvmPipe(() -> {
            BufferBuilder builder = new BufferBuilder(256);
            try (ChunkBufferArena arena = new ChunkBufferArena(128, 24);
                    GpuTerrainPipeline terrain = new GpuTerrainPipeline(arena, 5, 1, 1, GpuTerrainPipeline.DrawCount.FIXED)) {
                ChunkBufferArena.Slice slice = upload(arena, quad(builder, 1, 0, 0), null);
                Matrix4f identity = new Matrix4f();
                identity.setIdentity();

                // The nominal tile ends at x=0 and is offscreen. The mesh extends
                // past its edge and into the frustum centered on x=0.5.
                terrain.setViewOrigin(-64, 0, 0);
                TerrainMeshBounds overhang = new TerrainMeshBounds(0, 0, 0, 18, 16, 16);
                terrain.updateSection(2, new BlockPos(-16, 0, 0), false, overhang, layer -> layer == 1 ? slice : null);
                Matrix4f smallProjection = Matrix4f.createScaleMatrix(4, 1, 1);
                Frustum frustum = new Frustum(identity, smallProjection);
                frustum.prepare(0.5, 0, 0);
                assertTrue(terrain.beginFrame());
                terrain.cull(frustum.terrainCamera(), frustum, identity, smallProjection, null, false);
                GL11C.glFinish();
                assertTrue(terrain.beginFrame());
                assertEquals(1, terrain.visibleSections());

                // The tile ring is two tiles wide. Publish the replacement in
                // the same lane before removing the old section in another slot.
                terrain.setViewOrigin(64, 0, 0);
                BlockPos replacement = new BlockPos(112, 0, 0);
                terrain.updateSection(0, replacement, false, overhang, layer -> layer == 1 ? slice : null);
                terrain.updateSection(2, new BlockPos(144, 0, 0), false, TerrainMeshBounds.SECTION, layer -> null);
                frustum.prepare(128.5, 0, 0);
                assertTrue(terrain.beginFrame());
                terrain.cull(frustum.terrainCamera(), frustum, identity, smallProjection, null, false);
                GL11C.glFinish();
                assertTrue(terrain.beginFrame());
                assertEquals(1, terrain.visibleSections());

                terrain.updateSection(0, replacement, false, TerrainMeshBounds.SECTION, layer -> null);
                assertFalse(terrain.beginFrame());
                assertEquals(0, terrain.visibleSections());
                assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());
            } finally {
                ChunkBufferArenaTest.freeBuilder(builder);
            }
        });
    }

    @Test
    void blockEntityMaskHandlesSectionReuseWithoutTerrainGeometry() throws Exception {
        inLlvmPipe(() -> {
            TextureTarget target = new TextureTarget(67, 65, true, false);
            try (ChunkBufferArena arena = new ChunkBufferArena(128, 24);
                    GpuTerrainPipeline terrain = new GpuTerrainPipeline(arena, 8, 8, 1, GpuTerrainPipeline.DrawCount.FIXED)) {
                var origin = new BlockPos(0, 0, 0);
                terrain.setViewOrigin(-16, 0, 0);
                terrain.updateSection(32, origin, false, true, TerrainMeshBounds.SECTION, layer -> null);
                terrain.updateSection(33, new BlockPos(16, 0, 0), false, true, TerrainMeshBounds.SECTION, layer -> null);
                terrain.updateSection(33, new BlockPos(16, 0, 0), false, false, TerrainMeshBounds.SECTION, layer -> null);
                Matrix4f view = new Matrix4f();
                view.setIdentity();
                Matrix4f projection = Matrix4f.createScaleMatrix(1F / 32, 1F / 32, 1F / 32);
                Frustum frustum = new Frustum(view, projection);
                frustum.prepare(0, 0, 0);
                SectorVec3 camera = frustum.terrainCamera();

                setDepth(target, false);
                assertTrue(terrain.beginFrame());
                terrain.cull(camera, frustum, view, projection, target, false);
                assertEquals(0, readBlockEntityMask(terrain, 1));

                // Even a one-pixel opening makes the conservative result visible.
                setDepth(target, true);
                assertTrue(terrain.beginFrame());
                terrain.cull(camera, frustum, view, projection, target, false);
                assertEquals(1, readBlockEntityMask(terrain, 1));

                terrain.updateSection(32, new BlockPos(48, 0, 0), false, true, TerrainMeshBounds.SECTION, layer -> null);
                terrain.updateSection(33, origin, false, true, TerrainMeshBounds.SECTION, layer -> null);
                assertTrue(terrain.beginFrame());
                terrain.cull(camera, frustum, view, projection, null, false);
                assertEquals(2, readBlockEntityMask(terrain, 1));
                assertEquals(0, terrain.hiZTexture());
                assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());
            } finally {
                target.destroyBuffers();
            }
        });
    }

    private static int readBlockEntityMask(GpuTerrainPipeline terrain, int word) {
        int[] result = new int[1];
        GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, terrain.blockEntityVisibilityBuffer());
        GL15C.glGetBufferSubData(GL43C.GL_SHADER_STORAGE_BUFFER, (long) word * Integer.BYTES, result);
        GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, 0);
        return result[0];
    }

    @Test
    void retainedBlockEntitiesDrawAndAnimateFromTerrainVisibility() throws Exception {
        inLlvmPipe(() -> {
            this.exerciseRetainedBlockEntities(GpuTerrainPipeline.DrawCount.FIXED);
            if (GL.getCapabilities().GL_ARB_indirect_parameters) this.exerciseRetainedBlockEntities(GpuTerrainPipeline.DrawCount.ARB);
            if (GL.getCapabilities().OpenGL46) this.exerciseRetainedBlockEntities(GpuTerrainPipeline.DrawCount.CORE);
        });
    }

    private void exerciseRetainedBlockEntities(GpuTerrainPipeline.DrawCount mode) {
        int diffuse = GL11C.glGenTextures(), light = GL11C.glGenTextures();
        try (ChunkBufferArena arena = new ChunkBufferArena(128, 24);
                GpuTerrainPipeline terrain = new GpuTerrainPipeline(arena, 1, 1, 1, mode);
                GpuBlockEntityBatch batch = new GpuBlockEntityBatch(mode)) {
            makeTexture(diffuse, 255, 255, 255);
            makeTexture(light, 255, 255, 255);
            var type = modelType(diffuse, light);
            RenderSystem.setShaderLights(Vector3f.ZP, Vector3f.ZP);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.setShaderFogStart(100);
            RenderSystem.disableDepthTest();
            MeshDefinition definition = new MeshDefinition();
            definition.getRoot().addOrReplaceChild("moving", CubeListBuilder.create().addBox(-3, 4, 0, 6, 4, 0), PartPose.ZERO);
            definition.getRoot().addOrReplaceChild("base", CubeListBuilder.create().addBox(-3, -8, 0, 6, 4, 0), PartPose.ZERO);
            ModelPart root = LayerDefinition.create(definition, 16, 16).bakeRoot();
            PoseStack pose = new PoseStack();
            Matrix4f identity = pose.last().pose();
            var template = batch.template(root, 0, pose, GpuBlockEntityBatch.Motion.CHEST, root.getChild("moving"), null, null);
            Int1088 far = Int1088.ONE.shiftLeftSaturated(100).addSaturated(0xfffffff0L);
            BlockPos origin = new BlockPos(far, 0, far);
            BlockPos pos = new BlockPos(far.addSaturated(15), 0, far.addSaturated(15));
            var chest = new ChestBlockEntity(pos, Blocks.CHEST.defaultBlockState());
            var partner = new ChestBlockEntity(origin, Blocks.CHEST.defaultBlockState());
            terrain.setViewOrigin((int) origin.xLow(), 0, (int) origin.zLow());
            terrain.updateSection(0, origin, false, true, TerrainMeshBounds.SECTION, layer -> null);
            assertTrue(batch.addSprite(partner, 0, template, null, type, false, 0, 0, 0xffffff, 0, 0, 0, 0));
            assertTrue(batch.addSprite(chest, 0, template, null, type, false, 0, 0, 0xff, 0, 0, 0, 0));
            batch.trackChest(chest, partner, 0, 0, 0, 0);
            Frustum frustum = new Frustum(identity, identity);
            SectorVec3 camera = SectorVec3.fromBlockAndFraction(far.addSaturated(16), 0, 0, far.addSaturated(15), 0);
            frustum.prepare(new TestCamera(camera));
            assertTrue(terrain.beginFrame());
            terrain.cull(camera, frustum, identity, identity, null, false);
            clearFrame();
            // The camera-relative origin is exactly (-1,0,0), despite a 32-bit wrap and wide world location.
            Matrix4f view = Matrix4f.createTranslateMatrix(0.75F, 0, 0);
            batch.draw(terrain, view, identity, 0, 0);
            assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());
            assertColor(24, 44, 255, 0, 0);
            assertColor(24, 20, 255, 0, 0);

            batch.updateChest(partner, 0, 1);
            assertTrue(batch.remove(partner)); // compacts the tracked chest into its slot
            clearFrame();
            batch.draw(terrain, view, identity, 1, 0);
            assertColor(24, 44, 0, 0, 0);
            assertColor(24, 20, 255, 0, 0);

            // Reuse the slot outside the frustum. No stale command may draw.
            terrain.updateSection(0, new BlockPos(far, 32, far), false, true, TerrainMeshBounds.SECTION, layer -> null);
            assertTrue(terrain.beginFrame());
            terrain.cull(camera, frustum, identity, identity, null, false);
            clearFrame();
            batch.draw(terrain, view, identity, 0, 0);
            assertColor(24, 44, 0, 0, 0);
            assertBindingsReset();
            assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());
        } finally {
            GL11C.glDeleteTextures(diffuse);
            GL11C.glDeleteTextures(light);
        }
    }

    private static final class TestCamera extends Camera {
        TestCamera(SectorVec3 position) {
            this.setPosition(position);
        }
    }

    @Test
    void staticAtlasSlotsChangeMaterialAndSurviveActorReplacement() throws Exception {
        inLlvmPipe(() -> {
            int diffuse = GL11C.glGenTextures(), light = GL11C.glGenTextures();
            try (GpuModelBatch batch = new GpuModelBatch();
                    AtlasTestSprite left = new AtlasTestSprite(0); AtlasTestSprite right = new AtlasTestSprite(1)) {
                makeTexture(light, 255, 255, 255);
                RenderSystem.bindTexture(diffuse);
                GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, 2, 1, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE,
                        new int[] {0xff0000ff, 0xff00ff00});
                GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
                GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
                RenderType type = modelType(diffuse, light);
                RenderSystem.setShaderLights(Vector3f.ZP, Vector3f.ZP);
                RenderSystem.setShaderColor(1, 1, 1, 1);
                RenderSystem.setShaderFogStart(100);
                RenderSystem.disableDepthTest();
                MeshDefinition definition = new MeshDefinition();
                definition.getRoot().addOrReplaceChild("part", CubeListBuilder.create().addBox(-3, -3, 0, 6, 6, 0), PartPose.ZERO);
                ModelPart root = LayerDefinition.create(definition, 16, 16).bakeRoot();
                PoseStack pose = new PoseStack();
                var owner = new ChestBlockEntity(BlockPos.ZERO, Blocks.CHEST.defaultBlockState());
                for (int i = 0; i < 4; ++i) {
                    if (i == 3) {
                        owner.setRemoved();
                        owner = new ChestBlockEntity(BlockPos.ZERO, Blocks.CHEST.defaultBlockState());
                    }
                    batch.beginFrame();
                    batch.wrap(unused -> null, owner);
                    clearFrame();
                    assertTrue(batch.submit(root, type, true, i < 2 ? left : right, pose.last(), 0, 0));
                    batch.flush(pose.last().pose(), null);
                    assertColor(32, 32, i < 2 ? 255 : 0, i < 2 ? 0 : 255, 0);
                }
                assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());
            } finally {
                GL11C.glDeleteTextures(diffuse);
                GL11C.glDeleteTextures(light);
            }
        });
    }

    private static final class AtlasTestSprite extends TextureAtlasSprite {
        AtlasTestSprite(int x) {
            super(null, new Info(new ResourceLocation("test_sprite"), 1, 1, AnimationMetadataSection.EMPTY),
                    0, 2, 1, x, 0, new NativeImage(1, 1, false));
        }
    }

    @Test
    void instancedModelsCompactAndDrawIndependentPartPoses() throws Exception {
        inLlvmPipe(() -> {
            int[] textures = new int[4];
            GL11C.glGenTextures(textures);
            TextureTarget depth = new TextureTarget(67, 65, true, false);
            BufferBuilder builder = new BufferBuilder(256);
            try (GpuModelBatch batch = new GpuModelBatch(); ChunkBufferArena arena = new ChunkBufferArena(128, 24);
                    GpuTerrainPipeline terrain = new GpuTerrainPipeline(arena, 1, 1, 1, GpuTerrainPipeline.DrawCount.FIXED)) {
                makeTexture(textures[0], 0xff, 0, 0);
                makeTexture(textures[1], 0, 0xff, 0);
                makeTexture(textures[2], 0xff, 0xff, 0xff);
                makeTexture(textures[3], 0, 0, 0xff);
                RenderType red = modelType(textures[0], textures[2]);
                RenderType green = modelType(textures[1], textures[2]);
                RenderType blue = modelType(textures[3], textures[2]);
                RenderSystem.setShaderLights(Vector3f.ZP, Vector3f.ZP);
                RenderSystem.setShaderColor(1, 1, 1, 1);
                RenderSystem.setShaderFogStart(100);
                RenderSystem.disableDepthTest();

                MeshDefinition definition = new MeshDefinition();
                definition.getRoot().addOrReplaceChild("moving", CubeListBuilder.create().addBox(-3, -3, 0, 6, 6, 0), PartPose.ZERO);
                ModelPart root = LayerDefinition.create(definition, 16, 16).bakeRoot();
                ModelPart moving = root.getChild("moving");
                ModelPart otherMesh = new ModelPart(List.of(), Map.of("nested", root));
                PoseStack pose = new PoseStack();
                Matrix4f identity = pose.last().pose();

                ChunkBufferArena.Slice seed = upload(arena, quad(builder, 1, 1, 1), null);
                terrain.setViewOrigin(0, 0, 0);
                terrain.updateSection(0, BlockPos.ZERO, true, TerrainMeshBounds.SECTION, layer -> layer == 0 ? seed : null);
                Frustum frustum = new Frustum(identity, identity);
                frustum.prepare(0, 0, 0);
                setDepth(depth, false);
                assertTrue(terrain.beginFrame());
                terrain.cull(frustum.terrainCamera(), frustum, identity, identity, depth, false);
                clearFrame();

                moving.x = -13;
                moving.z = 8; // behind Hi-Z, well inside the frustum
                assertTrue(batch.submit(root, blue, true, null, pose.last(), 0, 0));
                moving.x = -8;
                moving.z = -12;
                assertTrue(batch.submit(root, red, true, null, pose.last(), 0, 0));
                moving.x = 8;
                assertTrue(batch.submit(otherMesh, green, true, null, pose.last(), 0, 0));
                moving.x = 64; // outside the frustum
                assertTrue(batch.submit(otherMesh, green, true, null, pose.last(), 0, 0));
                moving.x = 0;
                assertTrue(batch.submit(root, red, true, null, pose.last(), 0, 0));
                moving.y = -8;
                assertTrue(batch.submit(otherMesh, red, true, null, pose.last(), 0, 0)); // second mesh in the same multi-draw
                batch.flush(identity, terrain);
                assertColor(5, 32, 0, 0, 0);
                assertColor(16, 32, 255, 0, 0);
                assertColor(32, 32, 255, 0, 0);
                assertColor(32, 16, 255, 0, 0);
                assertColor(48, 32, 0, 255, 0);

                clearFrame();
                moving.x = 8;
                moving.y = 0;
                assertTrue(batch.submit(root, blue, true, null, pose.last(), 0, 0));
                batch.flush(identity, null);
                assertColor(16, 32, 0, 0, 0);
                assertColor(48, 32, 0, 0, 255);
                assertBindingsReset();
                assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());
            } finally {
                GL11C.glDeleteTextures(textures);
                depth.destroyBuffers();
                ChunkBufferArenaTest.freeBuilder(builder);
            }
        });
    }

    private static RenderType modelType(int diffuse, int light) {
        return new RenderType("test_model", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, false, false, () -> {
            RenderSystem.setShaderTexture(0, diffuse);
            RenderSystem.setShaderTexture(1, light);
            RenderSystem.setShaderTexture(2, light);
        }, () -> {}) {};
    }

    private static void makeTexture(int texture, int r, int g, int b) {
        RenderSystem.activeTexture(GL13C.GL_TEXTURE0);
        RenderSystem.bindTexture(texture);
        ByteBuffer pixels = MemoryUtil.memAlloc(4);
        try {
            pixels.put((byte) r).put((byte) g).put((byte) b).put((byte) 255).flip();
            GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, 1, 1, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, pixels);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        } finally {
            MemoryUtil.memFree(pixels);
        }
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
                GpuTerrainPipeline gpu = new GpuTerrainPipeline(arena, 17, 1, 5, drawCount);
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
            BlockPos far = new BlockPos(0, 0, 64);
            TerrainMeshBounds bounds = new TerrainMeshBounds(-0.2F, -0.2F, 0, 16, 16, 16);
            gpu.setViewOrigin(0, 0, 0);
            gpu.updateSection(0, local, false, bounds, layer -> layer == 3 ? sortedRed : null);
            gpu.updateSection(68, far, false, bounds, layer -> layer == 3 ? sortedGreen : null);
            gpu.updateSection(67, new BlockPos(256, 0, 48), false, bounds, layer -> layer == 3 ? sortedGreen : null);
            Matrix4f identity = new Matrix4f();
            identity.setIdentity();
            Matrix4f blendProjection = Matrix4f.createScaleMatrix(1, 1, 1F / 128);
            Frustum frustum = new Frustum(identity, blendProjection);
            frustum.prepare(0, 0, 0);
            SectorVec3 camera = SectorVec3.fromApproximate(0, 0, 0);
            assertTrue(gpu.beginFrame());
            gpu.cull(camera, frustum, identity, blendProjection, null, false);
            depth.unbindWrite();
            clearFrame();
            gpuDraw(gpu, shader, 3, blendProjection);
            assertColor(32, 32, 255, 0, 0); // Green is emitted first, then red.
            assertBindingsReset();
            GL11C.glFinish();
            assertTrue(gpu.beginFrame());
            assertEquals(2, gpu.visibleSections()); // The offscreen tile contributes no commands.

            gpu.updateSection(67, new BlockPos(256, 0, 48), false, bounds, layer -> null);
            gpu.updateSection(68, far, false, bounds, layer -> null);
            gpu.updateSection(0, local, true, bounds, layer -> layer == 0 ? red : null);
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
            gpu.updateSection(0, local, false, bounds, layer -> layer == 0 ? red : null);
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
            gpu.updateSection(0, local, false, bounds, layer -> layer == 1 ? red : null);
            gpu.updateSection(16, new BlockPos(256, 0, 0), false, bounds, layer -> layer == 1 ? green : null);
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
            gpu.setViewOrigin(-16, 0, 0);
            gpu.updateSection(16, new BlockPos(wide.subtract(Int1088.fromLong(16)), 0, Int1088.ZERO), false, bounds, layer -> null);
            gpu.updateSection(0, new BlockPos(wide, 0, Int1088.ZERO), false, bounds, layer -> layer == 4 ? green : null);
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
        Matrix4f identity = new Matrix4f();
        identity.setIdentity();
        gpuDraw(gpu, shader, layer, identity);
    }

    private static void gpuDraw(GpuTerrainPipeline gpu, ShaderInstance shader, int layer, Matrix4f projection) {
        shader.PROJECTION_MATRIX.set(projection);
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
                 "uniforms":[{"name":"ChunkOffset","type":"float","count":3,"values":[0,0,0]},
                             {"name":"ProjMat","type":"matrix4x4","count":16,"values":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}]}
                """.formatted(name, name);
        String vertex = "#version 150\nin vec3 Position; in vec4 Color; uniform vec3 ChunkOffset; uniform mat4 ProjMat; out vec4 color;\n"
                + (instance ? "in vec3 ChunkOffsetInstance;\n" : "")
                + "void main() { gl_Position=ProjMat*vec4(Position+ChunkOffset"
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
