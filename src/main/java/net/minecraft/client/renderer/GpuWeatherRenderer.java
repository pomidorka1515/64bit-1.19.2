package net.minecraft.client.renderer;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import java.nio.IntBuffer;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Int1088;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.WorldBounds;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.system.MemoryUtil;

/** Draws both precipitation types in column order from an integer texture and an empty VAO. */
final class GpuWeatherRenderer implements AutoCloseable {
    private final WeatherColumnCache cache;
    private final int texture;
    private final int vao;
    private final IntBuffer columns;
    private final int[] pendingRows = new int[WeatherColumnCache.SIZE];
    private final BlockPos.MutableBlockPos sample = new BlockPos.MutableBlockPos();

    static boolean hasUniforms(ShaderInstance shader) {
        for (String uniform : List.of("ModelViewMat", "ProjMat", "FogStart", "FogEnd", "FogColor", "FogShape",
                "GameTime", "CameraBlock", "CameraFraction", "Radius", "RainLevel")) {
            if (shader.getUniform(uniform) == null) return false;
        }
        return true;
    }

    GpuWeatherRenderer(WeatherColumnCache cache) {
        this.cache = cache;
        this.cache.invalidate();
        this.columns = MemoryUtil.memAllocInt(WeatherColumnCache.SIZE * WeatherColumnCache.SIZE);
        this.vao = GL30C.glGenVertexArrays();
        this.texture = GlStateManager._genTexture();
        int previousTexture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager._bindTexture(this.texture);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
            GlStateManager._texImage2D(GL11C.GL_TEXTURE_2D, 0, GL30C.GL_R32UI, WeatherColumnCache.SIZE,
                    WeatherColumnCache.SIZE, 0, GL30C.GL_RED_INTEGER, GL11C.GL_UNSIGNED_INT, null);
        } finally {
            GlStateManager._bindTexture(previousTexture);
        }
    }

    void draw(ClientLevel level, CameraRelativePosition camera, int radius, int ticks, float partialTick, float rainLevel,
              ShaderInstance shader, int rainTexture, int snowTexture, int lightTexture) {
        int x = WeatherColumnCache.slot(camera.baseX());
        int z = WeatherColumnCache.slot(camera.baseZ());
        this.cache.moveTo(camera.baseX(), camera.baseY(), camera.baseZ(), radius);
        this.updateColumns(level, camera, x, z, radius);

        shader.setSampler("RainSampler", rainTexture);
        shader.setSampler("SnowSampler", snowTexture);
        shader.setSampler("LightSampler", lightTexture);
        shader.setSampler("ColumnSampler", this.texture);
        shader.MODEL_VIEW_MATRIX.set(RenderSystem.getModelViewMatrix());
        shader.PROJECTION_MATRIX.set(RenderSystem.getProjectionMatrix());
        shader.FOG_START.set(RenderSystem.getShaderFogStart());
        shader.FOG_END.set(RenderSystem.getShaderFogEnd());
        shader.FOG_COLOR.set(RenderSystem.getShaderFogColor());
        shader.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
        shader.GAME_TIME.set((ticks & 4095) + partialTick);
        shader.getUniform("CameraBlock").set(x, camera.baseY(), z);
        shader.getUniform("CameraFraction").set((float) -camera.relativeX(camera.baseX()),
                (float) -camera.relativeY(camera.baseY()), (float) -camera.relativeZ(camera.baseZ()));
        shader.getUniform("Radius").set(radius);
        shader.getUniform("RainLevel").set(rainLevel);

        int diameter = radius * 2 + 1;
        BufferUploader.reset();
        shader.apply();
        try {
            GlStateManager._glBindVertexArray(this.vao);
            GL31C.glDrawArraysInstanced(GL11C.GL_TRIANGLES, 0, 6, diameter * diameter);
        } finally {
            GlStateManager._glBindVertexArray(0);
            shader.clear();
        }
    }

    private void updateColumns(ClientLevel level, CameraRelativePosition camera, int centerX, int centerZ, int radius) {
        boolean changed = false;
        for (int row = 0; row < WeatherColumnCache.SIZE; ++row) {
            int dirty = this.cache.takeRow(row);
            this.pendingRows[row] = dirty;
            if (dirty == 0) continue;

            changed = true;
            Int1088 z = WorldBounds.addBlockOffset(camera.baseZ(), WeatherColumnCache.offset(row, centerZ, radius));
            for (; dirty != 0; dirty &= dirty - 1) {
                int col = Integer.numberOfTrailingZeros(dirty);
                Int1088 x = WorldBounds.addBlockOffset(camera.baseX(), WeatherColumnCache.offset(col, centerX, radius));
                this.columns.put(row * WeatherColumnCache.SIZE + col, this.sampleColumn(level, x, camera.baseY(), z, radius));
            }
        }

        if (changed) this.uploadColumns();
    }

    private int sampleColumn(ClientLevel level, Int1088 x, int cameraY, Int1088 z, int radius) {
        this.sample.set(x, cameraY, z);
        Biome biome = level.getBiome(this.sample).value();
        if (biome.getPrecipitation() == Biome.Precipitation.NONE) return 0;

        LevelChunk chunk = level.getChunkSource().getChunkAt(this.sample, false);
        int height = chunk == null ? level.getMinBuildHeight()
                : chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, SectionPos.sectionRelative(x), SectionPos.sectionRelative(z)) + 1;
        if (height >= cameraY + radius) return 0;

        this.sample.setY(Math.max(height, cameraY - radius));
        int type = biome.warmEnoughToRain(this.sample) ? 1 : 2;
        this.sample.setY(Math.max(height, cameraY));
        int light = LevelRenderer.getLightColor(level, this.sample);
        int seedX = x.fitsLong() ? (int) x.lowLimb() : (int) x.hash();
        int seedZ = z.fitsLong() ? (int) z.lowLimb() : (int) z.hash();
        int phaseX = seedX * seedX * 3121 + seedX * 45238971;
        int phaseZ = seedZ * seedZ * 418711 + seedZ * 13761;
        int seed = ((phaseX + phaseZ) & 31) | (Mth.murmurHash3Mixer(phaseX ^ phaseZ) & 31) << 5;
        // Signed height (12), block light (4), sky light (4), type (2), animation seed (10).
        return (height & 4095) | ((light >> 4) & 15) << 12 | ((light >> 20) & 15) << 16 | type << 20 | seed << 22;
    }

    private void uploadColumns() {
        int previousTexture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        int alignment = GL11C.glGetInteger(GL11C.GL_UNPACK_ALIGNMENT);
        int rowLength = GL11C.glGetInteger(GL11C.GL_UNPACK_ROW_LENGTH);
        int skipPixels = GL11C.glGetInteger(GL11C.GL_UNPACK_SKIP_PIXELS);
        int skipRows = GL11C.glGetInteger(GL11C.GL_UNPACK_SKIP_ROWS);
        try {
            GlStateManager._bindTexture(this.texture);
            GlStateManager._pixelStore(GL11C.GL_UNPACK_ALIGNMENT, Integer.BYTES);
            GlStateManager._pixelStore(GL11C.GL_UNPACK_ROW_LENGTH, WeatherColumnCache.SIZE);
            GlStateManager._pixelStore(GL11C.GL_UNPACK_SKIP_PIXELS, 0);
            GlStateManager._pixelStore(GL11C.GL_UNPACK_SKIP_ROWS, 0);
            long address = MemoryUtil.memAddress(this.columns);
            // Merge adjacent dirty texels into rectangles, splitting only where the torus wraps or a row ends.
            for (int z = 0; z < WeatherColumnCache.SIZE; ++z) {
                while (this.pendingRows[z] != 0) {
                    int x = Integer.numberOfTrailingZeros(this.pendingRows[z]);
                    int width = Integer.numberOfTrailingZeros(~(this.pendingRows[z] >>> x));
                    int mask = (-1 >>> (32 - width)) << x;
                    int endZ = z;
                    do {
                        this.pendingRows[endZ++] &= ~mask;
                    } while (endZ < WeatherColumnCache.SIZE && (this.pendingRows[endZ] & mask) == mask);
                    GlStateManager._texSubImage2D(GL11C.GL_TEXTURE_2D, 0, x, z, width, endZ - z,
                            GL30C.GL_RED_INTEGER, GL11C.GL_UNSIGNED_INT, address + (long) (z * WeatherColumnCache.SIZE + x) * Integer.BYTES);
                }
            }
        } finally {
            GlStateManager._pixelStore(GL11C.GL_UNPACK_ALIGNMENT, alignment);
            GlStateManager._pixelStore(GL11C.GL_UNPACK_ROW_LENGTH, rowLength);
            GlStateManager._pixelStore(GL11C.GL_UNPACK_SKIP_PIXELS, skipPixels);
            GlStateManager._pixelStore(GL11C.GL_UNPACK_SKIP_ROWS, skipRows);
            GlStateManager._bindTexture(previousTexture);
        }
    }

    @Override
    public void close() {
        GlStateManager._deleteTexture(this.texture);
        GL30C.glDeleteVertexArrays(this.vao);
        MemoryUtil.memFree(this.columns);
    }
}
